package com.formmirror.app.session

import com.formmirror.core.exercise.engine.CalibrationProfile
import com.formmirror.core.exercise.spec.View
import com.formmirror.core.pose.Geometry
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.PoseFrame
import com.formmirror.core.pose.Side
import com.formmirror.core.pose.Space
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Упрощённая калибровка для S1-02: ждём, пока видны голова и стопы и человек спокойно стоит 1.5 с,
 * затем фиксируем ракурс, рабочую сторону, высоту фигуры, уровень пяток и угол колена в стойке.
 * Полная калибровка с силуэтом и подсказками — задача S1-08.
 */
class QuickCalibration(private val holdMs: Long = 1500, private val minVis: Float = 0.5f) {

    sealed interface Status {
        data class Waiting(val hint: String) : Status
        data class Holding(val progress: Float) : Status
        data class Done(val profile: CalibrationProfile) : Status
    }

    private var holdStartMs: Long? = null
    private val kneeSamples = ArrayList<Double>()
    private var hipStartX = 0.0

    fun reset() { holdStartMs = null; kneeSamples.clear() }

    fun onFrame(f: PoseFrame): Status {
        val t = f.timestampMs
        val side = workingSide(f)
        fun lm(n: String) = Landmark.resolve(n, side)!!
        fun vis(n: String) = f.visibility(lm(n)) >= minVis

        val hint = when {
            f.visibility(Landmark.NOSE) < 0.6f || f.point(Landmark.NOSE, Space.IMAGE).y < 0.03 -> "Отойди назад: не видно головы"
            !vis("heel") || !vis("foot_index") || f.point(lm("foot_index"), Space.IMAGE).y > 0.97 -> "Отойди назад: не видно стоп"
            !vis("hip") || !vis("knee") || !vis("ankle") -> "Встань перед камерой"
            figureHeight(f, side) < 0.55 -> "Подойди ближе"
            else -> null
        }
        val knee = Geometry.angle3(
            f.point(lm("hip"), Space.WORLD), f.point(lm("knee"), Space.WORLD), f.point(lm("ankle"), Space.WORLD),
        )
        if (hint != null) { reset(); return Status.Waiting(hint) }
        if (knee.isNaN() || knee < 160) { reset(); return Status.Waiting("Выпрямись и постой спокойно") }

        val hipX = f.point(lm("hip"), Space.IMAGE).x
        val start = holdStartMs
        if (start == null || abs(hipX - hipStartX) > 0.04) {
            holdStartMs = t; hipStartX = hipX; kneeSamples.clear()
            return Status.Holding(0f)
        }
        kneeSamples += knee
        val elapsed = t - start
        if (elapsed < holdMs) return Status.Holding(elapsed.toFloat() / holdMs)

        return Status.Done(
            CalibrationProfile(
                view = classifyView(f),
                side = side,
                figureHeight = figureHeight(f, side),
                baselines = mapOf("heel" to f.point(lm("heel"), Space.IMAGE).y),
                standingDriver = kneeSamples.average(),
            ),
        )
    }

    /** Ближняя к камере сторона: у неё выше суммарная видимость бедра, колена и лодыжки. */
    private fun workingSide(f: PoseFrame): Side {
        fun sum(s: Side) = listOf("hip", "knee", "ankle").sumOf { f.visibility(Landmark.resolve(it, s)!!).toDouble() }
        return if (sum(Side.LEFT) >= sum(Side.RIGHT)) Side.LEFT else Side.RIGHT
    }

    private fun figureHeight(f: PoseFrame, side: Side): Double {
        val top = f.point(Landmark.NOSE, Space.IMAGE).y
        val bottom = f.point(Landmark.resolve("foot_index", side)!!, Space.IMAGE).y
        return (bottom - top) * 1.1 // нос не макушка: добавляем ~10% на голову
    }

    /** Ракурс по повороту плеч в world-координатах: анфас < 25°, 45° — 25…65°, профиль > 65°. */
    private fun classifyView(f: PoseFrame): View {
        val l = f.point(Landmark.LEFT_SHOULDER, Space.WORLD)
        val r = f.point(Landmark.RIGHT_SHOULDER, Space.WORLD)
        val yaw = Math.toDegrees(atan2(abs(r.z - l.z), abs(r.x - l.x)))
        return when {
            yaw < 25 -> View.FRONT
            yaw < 65 -> View.DIAG45
            else -> View.SIDE
        }
    }
}
