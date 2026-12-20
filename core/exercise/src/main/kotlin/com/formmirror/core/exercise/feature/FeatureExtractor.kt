package com.formmirror.core.exercise.feature

import com.formmirror.core.exercise.engine.CalibrationProfile
import com.formmirror.core.exercise.spec.ExerciseSpec
import com.formmirror.core.exercise.spec.FeatureSpec
import com.formmirror.core.exercise.spec.FeatureType
import com.formmirror.core.exercise.spec.SpaceName
import com.formmirror.core.pose.Geometry
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.PoseFrame
import com.formmirror.core.pose.Space

/**
 * Считает именованные признаки упражнения для кадра. Признак, у которого хотя бы одна точка
 * видна хуже [minVisibility], равен NaN; условия правил с NaN всегда ложны.
 */
class FeatureExtractor(
    private val spec: ExerciseSpec,
    private val profile: CalibrationProfile,
    private val minVisibility: Float = 0.5f,
) {
    private val order: List<String> = topoOrder(spec.features)
    private val compiled: Map<String, (PoseFrame, Map<String, Double>) -> Double> =
        spec.features.mapValues { (_, f) -> compile(f) }

    fun compute(frame: PoseFrame): Map<String, Double> {
        val out = LinkedHashMap<String, Double>(order.size)
        for (name in order) out[name] = compiled.getValue(name)(frame, out)
        return out
    }

    private fun lm(name: String): Landmark =
        Landmark.resolve(name, profile.side) ?: error("Unknown point '$name'")

    private fun compile(f: FeatureSpec): (PoseFrame, Map<String, Double>) -> Double {
        val space = if (f.space == SpaceName.WORLD) Space.WORLD else Space.IMAGE
        return when (f.type) {
            FeatureType.ANGLE3 -> {
                val (a, b, c) = f.points.map(::lm)
                val fn: (PoseFrame, Map<String, Double>) -> Double = { fr, _ ->
                    if (visible(fr, a, b, c)) Geometry.angle3(fr.point(a, space), fr.point(b, space), fr.point(c, space)) else Double.NaN
                }
                fn
            }
            FeatureType.LEAN_TO_VERTICAL -> {
                val from = lm(f.from!!); val to = lm(f.to!!)
                val fn: (PoseFrame, Map<String, Double>) -> Double = { fr, _ ->
                    if (visible(fr, from, to)) Geometry.leanToVertical(fr.point(from, space), fr.point(to, space)) else Double.NaN
                }
                fn
            }
            FeatureType.DISTANCE_RATIO -> {
                val (a, b, c, d) = f.points.map(::lm)
                val fn: (PoseFrame, Map<String, Double>) -> Double = { fr, _ ->
                    if (!visible(fr, a, b, c, d)) Double.NaN else {
                        val den = Geometry.distance(fr.point(c, space), fr.point(d, space))
                        if (den < 1e-9) Double.NaN else Geometry.distance(fr.point(a, space), fr.point(b, space)) / den
                    }
                }
                fn
            }
            FeatureType.RISE_FROM_BASELINE -> {
                val pointName = f.point!!
                val p = lm(pointName)
                val baseline = profile.baselines[pointName] ?: profile.baselines[p.id]
                val fn: (PoseFrame, Map<String, Double>) -> Double = { fr, _ ->
                    if (baseline == null || profile.figureHeight <= 0 || !visible(fr, p)) Double.NaN
                    else (baseline - fr.point(p, Space.IMAGE).y) / profile.figureHeight
                }
                fn
            }
            FeatureType.DIFF -> {
                val (x, y) = f.of
                val fn: (PoseFrame, Map<String, Double>) -> Double = { _, done ->
                    (done[x] ?: Double.NaN) - (done[y] ?: Double.NaN)
                }
                fn
            }
        }
    }

    private fun visible(fr: PoseFrame, vararg pts: Landmark) = pts.all { fr.visibility(it) >= minVisibility }

    private companion object {
        /** diff зависит от других признаков: считаем их раньше. Циклы отсекает валидатор спецификации. */
        fun topoOrder(features: Map<String, FeatureSpec>): List<String> {
            val out = LinkedHashSet<String>()
            fun visit(n: String) {
                if (n in out) return
                features[n]?.takeIf { it.type == FeatureType.DIFF }?.of?.forEach(::visit)
                out += n
            }
            features.keys.forEach(::visit)
            return out.toList()
        }
    }
}
