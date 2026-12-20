package com.formmirror.core.exercise

import com.formmirror.core.exercise.engine.CalibrationProfile
import com.formmirror.core.exercise.spec.View
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.PoseFrame
import com.formmirror.core.pose.Side
import com.formmirror.core.pose.Vec3
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Синтетический человек в профиль: кинематика ноги и корпуса по углу колена, с шумом точек.
 * Заменяет записи с устройства (S1-04), пока их нет; replay-тесты на реальных записях добавятся в S1-07.
 */
class SquatSynth(
    seed: Long = 7,
    private val noiseWorldM: Double = 0.004,
    private val noiseImage: Double = 0.0015,
    val fps: Int = 30,
) {
    private val rnd = Random(seed)
    private val frames = ArrayList<PoseFrame>()
    var tMs: Long = 0
        private set

    /** Как ведёт себя человек в одном повторе. */
    data class Rep(
        val depthDeg: Double = 85.0,
        val durationMs: Long = 2400,
        /** Насколько корпус наклонён сильнее голени в нижней точке (норма ~10°, завал 30°+). */
        val torsoExtraDeg: Double = 10.0,
        /** Подъём пятки в нижней точке, метры. */
        val heelLiftM: Double = 0.0,
    )

    fun stand(ms: Long, kneeDeg: Double = 175.0): SquatSynth {
        val n = ms * fps / 1000
        repeat(n.toInt()) { add(pose(kneeDeg, 10.0, 0.0)) }
        return this
    }

    fun rep(r: Rep = Rep(), standingDeg: Double = 175.0): SquatSynth {
        val n = (r.durationMs * fps / 1000).toInt()
        for (i in 0 until n) {
            val k = (1 - cos(2 * PI * i / n)) / 2            // 0 → 1 → 0
            val knee = standingDeg - (standingDeg - r.depthDeg) * k
            add(pose(knee, r.torsoExtraDeg * k + 10.0 * (1 - k), r.heelLiftM * k))
        }
        return this
    }

    /** Человек вышел из кадра: точки ног невидимы. */
    fun gone(ms: Long): SquatSynth {
        val n = ms * fps / 1000
        repeat(n.toInt()) { add(pose(175.0, 10.0, 0.0), visibility = 0.05f) }
        return this
    }

    fun frames(): List<PoseFrame> = frames

    private fun add(points: Map<Landmark, Vec3>, visibility: Float = 0.95f) {
        val world = FloatArray(99); val image = FloatArray(99)
        for (lm in Landmark.entries) {
            val p = points[lm] ?: points.getValue(Landmark.NOSE)
            val i = lm.index * 3
            world[i] = (p.x + rnd.nextGaussian() * noiseWorldM).toFloat()
            world[i + 1] = (p.y + rnd.nextGaussian() * noiseWorldM).toFloat()
            world[i + 2] = (p.z + rnd.nextGaussian() * noiseWorldM).toFloat()
            image[i] = (toImageX(p.x) + rnd.nextGaussian() * noiseImage).toFloat()
            image[i + 1] = (toImageY(p.y) + rnd.nextGaussian() * noiseImage).toFloat()
            image[i + 2] = 0f
        }
        frames += PoseFrame(tMs * 1_000_000, image, world, FloatArray(33) { visibility }, FloatArray(33) { visibility })
        tMs += 1000L / fps
    }

    /**
     * Поза по углу колена. Голень наклоняется вперёд пропорционально глубине (до ~30°),
     * корпус — на голень + [torsoExtraDeg].
     */
    private fun pose(kneeDeg: Double, torsoExtraDeg: Double, heelLiftM: Double): Map<Landmark, Vec3> {
        val depth = ((175.0 - kneeDeg) / 90.0).coerceIn(0.0, 1.2)
        val shinLean = Math.toRadians(30.0 * depth)
        val ankle = Vec3(0.0, 0.85 - heelLiftM * 0.3, 0.0)
        val knee = ankle + Vec3(sin(shinLean), -cos(shinLean), 0.0) * SHIN
        val u = Vec3(-sin(shinLean), cos(shinLean), 0.0)          // колено → лодыжка
        val th = Math.toRadians(kneeDeg)
        val thighDir = Vec3(u.x * cos(th) - u.y * sin(th), u.x * sin(th) + u.y * cos(th), 0.0)
        val hip = knee + thighDir * THIGH
        val torso = Math.toRadians(30.0 * depth + torsoExtraDeg)
        val shoulder = hip + Vec3(sin(torso), -cos(torso), 0.0) * TORSO
        val head = shoulder + Vec3(0.06, -0.22, 0.0)
        val heel = ankle + Vec3(-0.06, 0.05 - heelLiftM, 0.0)
        val toe = ankle + Vec3(0.15, 0.07, 0.0)

        val m = HashMap<Landmark, Vec3>()
        fun both(l: Landmark, r: Landmark, p: Vec3) { m[l] = p + Vec3(0.0, 0.0, 0.1); m[r] = p + Vec3(0.0, 0.0, -0.1) }
        m[Landmark.NOSE] = head
        both(Landmark.LEFT_EAR, Landmark.RIGHT_EAR, head + Vec3(-0.08, 0.0, 0.0))
        both(Landmark.LEFT_SHOULDER, Landmark.RIGHT_SHOULDER, shoulder)
        both(Landmark.LEFT_HIP, Landmark.RIGHT_HIP, hip)
        both(Landmark.LEFT_KNEE, Landmark.RIGHT_KNEE, knee)
        both(Landmark.LEFT_ANKLE, Landmark.RIGHT_ANKLE, ankle)
        both(Landmark.LEFT_HEEL, Landmark.RIGHT_HEEL, heel)
        both(Landmark.LEFT_FOOT_INDEX, Landmark.RIGHT_FOOT_INDEX, toe)
        return m
    }

    companion object {
        const val SHIN = 0.45
        const val THIGH = 0.45
        const val TORSO = 0.5
        private const val SCALE = 0.4

        fun toImageX(x: Double) = 0.5 + x * SCALE
        fun toImageY(y: Double) = 0.5 + y * SCALE

        /** Профиль калибровки для синтетического человека в профиль. */
        fun profile(view: View = View.SIDE, standingKnee: Double = 175.0) = CalibrationProfile(
            view = view,
            side = Side.LEFT,
            figureHeight = 0.75,
            baselines = mapOf("heel" to toImageY(0.85 + 0.05)),
            standingDriver = standingKnee,
        )
    }
}
