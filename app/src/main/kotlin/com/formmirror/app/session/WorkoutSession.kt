package com.formmirror.app.session

import android.util.Log
import com.formmirror.core.exercise.audio.Cue
import com.formmirror.core.exercise.audio.CueArbiter
import com.formmirror.core.exercise.engine.ExerciseEngine
import com.formmirror.core.exercise.engine.WorkoutEvent
import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.exercise.spec.ExerciseSpec
import com.formmirror.core.exercise.spec.View
import com.formmirror.core.pose.Geometry
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.PoseFrame
import com.formmirror.core.pose.PoseSmoother
import com.formmirror.core.pose.Space
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Всё, что нужно нарисовать на экране тренировки. */
data class HudState(
    val image: FloatArray? = null,
    val visibility: FloatArray? = null,
    val redJoints: Set<Landmark> = emptySet(),
    val status: String = "Встань перед камерой",
    val calibrationProgress: Float = 0f,
    val calibrated: Boolean = false,
    val view: View? = null,
    val kneeAngle: Double = Double.NaN,
    val phase: Phase? = null,
    val reps: Int = 0,
    val cleanReps: Int = 0,
    val lastMessage: String? = null,
    val fps: Int = 0,
    val inferenceMs: Long = 0,
    val engineInfo: String = "",
)

/**
 * Связывает кадры позы с ядром: сглаживание → калибровка → ExerciseEngine → события → HUD и голос.
 * Вызывается на потоке MediaPipe; UI читает только [hud].
 */
class WorkoutSession(
    private val spec: ExerciseSpec,
    private val clock: () -> Long,
    private val speak: (Cue) -> Unit,
    private val repSound: (counted: Boolean) -> Unit,
) {
    private val _hud = MutableStateFlow(HudState())
    val hud: StateFlow<HudState> = _hud

    private val smoother = PoseSmoother()
    private val calibration = QuickCalibration(holdMs = spec.calibration.holdMs)
    private val arbiter = CueArbiter(clock)
    private var engine: ExerciseEngine? = null
    private val red = HashMap<String, List<Landmark>>()

    private var fpsWindowStart = 0L
    private var fpsCount = 0
    private var lostSinceMs: Long? = null

    fun setEngineInfo(info: String) = _hud.update { it.copy(engineInfo = info) }

    @Volatile private var resetRequested = false

    /** Можно вызывать из UI: сброс выполнится на потоке MediaPipe перед следующим кадром. */
    fun requestReset() { resetRequested = true }

    private fun applyReset() {
        resetRequested = false
        engine = null
        calibration.reset()
        smoother.reset()
        red.clear()
        arbiter.reset()
        _hud.update { HudState(engineInfo = it.engineInfo) }
    }

    fun onNoPose(tNs: Long) {
        if (resetRequested) applyReset()
        smoother.onNoPose(tNs)
        val t = tNs / 1_000_000
        val since = lostSinceMs ?: t.also { lostSinceMs = it }
        // Человек пропал больше чем на 2 с: калибруемся заново (S1-08 сделает это мягче).
        if (engine != null && t - since > 2_000) applyReset()
        _hud.update { it.copy(image = null, visibility = null, status = "Встань перед камерой") }
        tickFps(t)
    }

    fun onFrame(raw: PoseFrame, inferenceMs: Long) {
        if (resetRequested) applyReset()
        lostSinceMs = null
        val f = smoother.smooth(raw)
        val t = f.timestampMs
        tickFps(t)
        val eng = engine
        if (eng == null) {
            when (val s = calibration.onFrame(f)) {
                is QuickCalibration.Status.Waiting -> _hud.update {
                    it.copy(image = f.image, visibility = f.visibility, status = s.hint, calibrationProgress = 0f, inferenceMs = inferenceMs)
                }
                is QuickCalibration.Status.Holding -> _hud.update {
                    it.copy(image = f.image, visibility = f.visibility, status = "Стой ровно…", calibrationProgress = s.progress, inferenceMs = inferenceMs)
                }
                is QuickCalibration.Status.Done -> {
                    engine = ExerciseEngine(spec, s.profile)
                    Log.i(TAG, "calibrated ${s.profile}")
                    _hud.update {
                        it.copy(image = f.image, visibility = f.visibility, status = "Приседай!", calibrated = true,
                            calibrationProgress = 1f, view = s.profile.view, inferenceMs = inferenceMs)
                    }
                }
            }
            return
        }

        var message: String? = null
        for (e in eng.onFrame(f)) when (e) {
            is WorkoutEvent.FaultRaised -> red[e.ruleId] = e.joints
            is WorkoutEvent.FaultCleared -> red.remove(e.ruleId)
            is WorkoutEvent.CueRequested -> { arbiter.request(e.cue); message = e.cue.text }
            is WorkoutEvent.RepCounted -> {
                repSound(true); if (e.rep.clean) message = "Чисто!"
                Log.i(TAG, "rep counted n=${e.count} clean=${e.rep.clean} min=${e.rep.extreme.toInt()} ms=${e.rep.durationMs} faults=${e.rep.faults}")
            }
            is WorkoutEvent.RepRejected -> {
                repSound(false)
                Log.i(TAG, "rep rejected reason=${e.reason} min=${e.rep.extreme.toInt()} ms=${e.rep.durationMs} faults=${e.rep.faults}")
            }
            is WorkoutEvent.PersonLost -> { red.clear(); message = "Не вижу ноги" }
            is WorkoutEvent.PersonFound, is WorkoutEvent.PhaseChanged -> Unit
        }
        arbiter.poll()?.let(speak)

        val side = eng.profile.side
        val knee = Geometry.angle3(
            f.point(Landmark.resolve("hip", side)!!, Space.WORLD),
            f.point(Landmark.resolve("knee", side)!!, Space.WORLD),
            f.point(Landmark.resolve("ankle", side)!!, Space.WORLD),
        )
        _hud.update {
            it.copy(
                image = f.image, visibility = f.visibility,
                redJoints = red.values.flatten().toSet(),
                status = if (eng.phase == Phase.LOST) "Вернись в кадр и встань ровно" else "",
                kneeAngle = knee, phase = eng.phase,
                reps = eng.counted, cleanReps = eng.clean,
                lastMessage = message ?: it.lastMessage,
                inferenceMs = inferenceMs,
            )
        }
    }

    private fun tickFps(t: Long) {
        if (fpsWindowStart == 0L) fpsWindowStart = t
        fpsCount++
        if (t - fpsWindowStart >= 1000) {
            val fps = (fpsCount * 1000 / (t - fpsWindowStart)).toInt()
            fpsCount = 0; fpsWindowStart = t
            _hud.update { it.copy(fps = fps) }
            val h = _hud.value
            Log.i(TAG, "perf fps=$fps inferenceMs=${h.inferenceMs} delegate=${h.engineInfo.ifEmpty { "none" }}")
        }
    }

    private companion object {
        const val TAG = "FormMirror"
    }
}
