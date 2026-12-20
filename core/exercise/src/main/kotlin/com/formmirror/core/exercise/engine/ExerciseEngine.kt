package com.formmirror.core.exercise.engine

import com.formmirror.core.exercise.audio.Cue
import com.formmirror.core.exercise.feature.FeatureExtractor
import com.formmirror.core.exercise.fsm.FsmEvent
import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.exercise.fsm.RepFsm
import com.formmirror.core.exercise.rules.RuleEngine
import com.formmirror.core.exercise.rules.RuleEvent
import com.formmirror.core.exercise.spec.Direction
import com.formmirror.core.exercise.spec.ExerciseSpec
import com.formmirror.core.exercise.spec.FsmEventNames
import com.formmirror.core.exercise.spec.RuleSpec
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.PoseFrame

/**
 * Движок одного подхода: PoseFrame (уже сглаженный) → признаки → FSM + правила → [WorkoutEvent].
 * Не знает ни об Android, ни о MediaPipe, ни о том, как звучат и рисуются события.
 */
class ExerciseEngine(
    val spec: ExerciseSpec,
    val profile: CalibrationProfile,
    private val minVisibility: Float = 0.5f,
    private val language: String = "ru",
) {
    private val params: Map<String, Double> = spec.params + spec.viewOverrides[profile.view].orEmpty()
    private val features = FeatureExtractor(spec, profile, minVisibility)
    private val sign = if (spec.phases.direction == Direction.DECREASING) 1.0 else -1.0
    /** Порог возврата в стойку; персонализируется от стойки в калибровке, чтобы слегка согнутые колени не ломали счёт. */
    val finishAt: Double = resolveFinish()

    /** Порог начала спуска: сдвигается, если персональный finishAt подошёл к нему ближе минимального гистерезиса. */
    val startAt: Double = sign * minOf(sign * spec.phases.startAt, sign * finishAt - MIN_HYSTERESIS)

    private val fsm = RepFsm(
        startAt = startAt,
        targetAt = spec.phases.targetAt,
        finishAt = finishAt,
        reversal = spec.phases.reversal,
        sign = sign,
    )
    private val rules = RuleEngine(spec.rules, profile.view, params)
    private val required: List<Landmark> = spec.phases.requiredVisible.map {
        Landmark.resolve(it, profile.side) ?: error("Unknown point '$it'")
    }

    private var invisibleSince: Long? = null
    private var repFaults = LinkedHashSet<String>()
    private var repIndex = 0

    var counted = 0
        private set
    var clean = 0
        private set
    private val _reps = ArrayList<RepRecord>()
    val reps: List<RepRecord> get() = _reps

    val phase: Phase get() = fsm.phase
    /** Активные ошибки (id правил) — для подсветки суставов. */
    val activeFaults: Set<String> get() = rules.active

    fun onFrame(frame: PoseFrame): List<WorkoutEvent> {
        val t = frame.timestampMs
        val out = ArrayList<WorkoutEvent>(2)
        val f = features.compute(frame)
        val driver = f[spec.phases.driver] ?: Double.NaN
        val visible = !driver.isNaN() && required.all { frame.visibility(it) >= minVisibility }

        if (!visible) {
            val since = invisibleSince ?: t.also { invisibleSince = it }
            if (fsm.phase != Phase.LOST && t - since > spec.phases.lostAfterMs) {
                fsm.lost().forEach { out += map(it, t) }
                out += WorkoutEvent.PersonLost(t)
                rules.reset().forEach { out += WorkoutEvent.FaultCleared(t, it.rule.id) }
                repFaults.clear()
            }
            return out
        }
        invisibleSince = null

        if (fsm.phase == Phase.LOST) {
            val ev = fsm.recover(driver)
            if (ev.isNotEmpty()) { out += WorkoutEvent.PersonFound(t); ev.forEach { out += map(it, t) } }
            return out
        }

        for (e in fsm.step(driver, t)) out += map(e, t)
        for (e in rules.onFrame(f, fsm.phase, t)) out += map(e, t)
        return out
    }

    private fun map(e: FsmEvent, t: Long): List<WorkoutEvent> = when (e) {
        is FsmEvent.PhaseChanged -> listOf(WorkoutEvent.PhaseChanged(t, e.phase))
        is FsmEvent.ShallowRep -> rules.onEvent(FsmEventNames.SHALLOW_REP, t).flatMap { map(it, t) }
        is FsmEvent.RepCompleted -> listOf(finishRep(e, t))
    }

    private fun map(e: RuleEvent, t: Long): List<WorkoutEvent> = when (e) {
        is RuleEvent.Raised -> {
            if (fsm.inRep) repFaults += e.rule.id
            listOfNotNull(
                WorkoutEvent.FaultRaised(t, e.rule.id, e.rule.severity, joints(e.rule)),
                cue(e.rule)?.let { WorkoutEvent.CueRequested(t, it) },
            )
        }
        is RuleEvent.Cleared -> listOf(WorkoutEvent.FaultCleared(t, e.rule.id))
    }

    private fun finishRep(e: FsmEvent.RepCompleted, t: Long): WorkoutEvent {
        val ruleById = spec.rules.associateBy { it.id }
        val blocking = repFaults.any { ruleById[it]?.blocksRep == true }
        val reason = when {
            !e.reachedTarget -> RejectReason.NOT_DEEP_ENOUGH
            blocking -> RejectReason.BLOCKING_FAULT
            e.durationMs < spec.phases.minRepMs -> RejectReason.TOO_FAST
            e.durationMs > spec.phases.maxRepMs -> RejectReason.TOO_SLOW
            else -> null
        }
        val isClean = reason == null && repFaults.isEmpty()
        val rec = RepRecord(
            index = repIndex++,
            startMs = t - e.durationMs,
            endMs = t,
            extreme = e.extreme,
            faults = repFaults.toSet(),
            counted = reason == null,
            clean = isClean,
        )
        _reps += rec
        // Ошибка, ещё активная при возврате в стойку, попадёт в следующий повтор, только если сработает снова.
        repFaults = LinkedHashSet()
        return if (reason == null) {
            counted++
            if (isClean) clean++
            WorkoutEvent.RepCounted(t, rec, counted, clean)
        } else {
            WorkoutEvent.RepRejected(t, rec, reason)
        }
    }

    private fun joints(rule: RuleSpec): List<Landmark> = rule.highlight.mapNotNull { Landmark.resolve(it, profile.side) }

    private fun cue(rule: RuleSpec): Cue? {
        val c = rule.cue?.let { spec.cues[it] } ?: return null
        val text = if (language == "en" && c.en != null) c.en else c.ru
        return Cue(rule.cue, text, rule.priority, c.sample)
    }

    private fun resolveFinish(): Double {
        val fin = spec.phases.finishAt
        fin.value?.let { return it }
        val standing = profile.standingDriver
        val limit = fin.limit
        if (standing == null) return limit ?: error("finishAt.fromCalibration needs standingDriver or limit")
        // В нормализованном пространстве (движение «вниз»): min(limit, стойка − margin).
        val fromCal = sign * standing - fin.margin
        val v = if (limit == null) fromCal else minOf(sign * limit, fromCal)
        return sign * v
    }

    private companion object {
        const val MIN_HYSTERESIS = 5.0
    }
}
