package com.formmirror.core.exercise.spec

import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.pose.Landmark
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

class ExerciseSpecException(val errors: List<String>) :
    IllegalArgumentException("Invalid exercise spec:\n" + errors.joinToString("\n") { " - $it" })

/**
 * Загружает и проверяет описание упражнения. Синтаксис и типы проверяет kotlinx.serialization
 * (неизвестные ключи запрещены, чтобы опечатка не стала молча проигнорированным полем),
 * смысловые связи (ссылки на признаки, точки, подсказки, параметры, порядок порогов) — [validate].
 */
object ExerciseSpecParser {
    val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        prettyPrint = true
        encodeDefaults = false
    }

    fun parse(text: String): ExerciseSpec {
        val spec = try {
            json.decodeFromString(ExerciseSpec.serializer(), text)
        } catch (e: SerializationException) {
            throw ExerciseSpecException(listOf(e.message ?: "malformed JSON"))
        } catch (e: IllegalArgumentException) {
            throw ExerciseSpecException(listOf(e.message ?: "malformed JSON"))
        }
        val errors = validate(spec)
        if (errors.isNotEmpty()) throw ExerciseSpecException(errors)
        return spec
    }

    fun loadResource(path: String): ExerciseSpec {
        val stream = ExerciseSpecParser::class.java.classLoader.getResourceAsStream(path)
            ?: throw IllegalArgumentException("Resource not found: $path")
        return parse(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    fun encode(spec: ExerciseSpec): String = json.encodeToString(ExerciseSpec.serializer(), spec)

    fun validate(spec: ExerciseSpec): List<String> {
        val errors = mutableListOf<String>()
        fun point(ctx: String, name: String?) {
            if (name == null) errors += "$ctx: point is required"
            else if (!Landmark.isKnownName(name)) errors += "$ctx: unknown point '$name'"
        }

        if (spec.id.isBlank()) errors += "id must not be blank"
        if (spec.views.isEmpty()) errors += "views must not be empty"
        if (spec.phases.kind != PhaseKind.REPS) errors += "phases.kind '${spec.phases.kind}' is not supported yet"

        // Признаки
        for ((name, f) in spec.features) {
            val ctx = "features.$name"
            when (f.type) {
                FeatureType.ANGLE3 ->
                    if (f.points.size != 3) errors += "$ctx: angle3 needs exactly 3 points" else f.points.forEach { point(ctx, it) }
                FeatureType.DISTANCE_RATIO ->
                    if (f.points.size != 4) errors += "$ctx: distance_ratio needs exactly 4 points" else f.points.forEach { point(ctx, it) }
                FeatureType.LEAN_TO_VERTICAL -> { point("$ctx.from", f.from); point("$ctx.to", f.to) }
                FeatureType.RISE_FROM_BASELINE -> {
                    point("$ctx.point", f.point)
                    if (f.space != SpaceName.IMAGE) errors += "$ctx: rise_from_baseline works in image space only"
                }
                FeatureType.DIFF ->
                    if (f.of.size != 2) errors += "$ctx: diff needs exactly 2 features in 'of'"
                    else f.of.filterNot { it in spec.features }.forEach { errors += "$ctx: unknown feature '$it'" }
            }
        }
        findDiffCycle(spec.features)?.let { errors += "features: cyclic diff dependency through '$it'" }

        // Фазы
        val p = spec.phases
        if (p.driver !in spec.features) errors += "phases.driver: unknown feature '${p.driver}'"
        p.requiredVisible.forEach { point("phases.requiredVisible", it) }
        val sign = if (p.direction == Direction.DECREASING) 1.0 else -1.0
        if (sign * p.targetAt >= sign * p.startAt) errors += "phases: targetAt must be beyond startAt in the movement direction"
        if (p.reversal <= 0) errors += "phases.reversal must be > 0"
        if (p.minRepMs >= p.maxRepMs) errors += "phases: minRepMs must be < maxRepMs"
        val fin = p.finishAt
        if (fin.value == null && !fin.fromCalibration) errors += "phases.finishAt: set value or fromCalibration"
        fin.value?.let { if (sign * it <= sign * p.startAt) errors += "phases.finishAt.value must be before startAt (hysteresis)" }
        fin.limit?.let { if (sign * it <= sign * p.startAt) errors += "phases.finishAt.limit must be before startAt (hysteresis)" }

        // Калибровка
        spec.calibration.requiredVisible.forEach { point("calibration.requiredVisible", it) }
        validateCondition("calibration.standing", spec.calibration.standing, spec, errors)

        // Параметры
        for ((view, overrides) in spec.viewOverrides) {
            overrides.keys.filterNot { it in spec.params }.forEach { errors += "viewOverrides.${view.name.lowercase()}: unknown param '$it'" }
        }

        // Правила
        val ids = HashSet<String>()
        for (r in spec.rules) {
            val ctx = "rules.${r.id}"
            if (!ids.add(r.id)) errors += "$ctx: duplicate rule id"
            when {
                r.condition == null && r.onEvent == null -> errors += "$ctx: set either 'when' or 'onEvent'"
                r.condition != null && r.onEvent != null -> errors += "$ctx: 'when' and 'onEvent' are mutually exclusive"
                r.condition != null -> validateCondition("$ctx.when", r.condition, spec, errors)
                r.onEvent !in FsmEventNames.all -> errors += "$ctx: unknown event '${r.onEvent}'"
            }
            if (Phase.LOST in r.phases) errors += "$ctx: rules cannot be active in LOST"
            r.views.filterNot { it in spec.views }.forEach { errors += "$ctx: view '${it.name.lowercase()}' is not in exercise views" }
            r.highlight.forEach { point("$ctx.highlight", it) }
            if (r.cue != null && r.cue !in spec.cues) errors += "$ctx: unknown cue '${r.cue}'"
            if (r.holdMs < 0 || r.releaseMs < 0) errors += "$ctx: holdMs/releaseMs must be >= 0"
        }
        return errors
    }

    private val COMPARISONS = setOf(">", "<", ">=", "<=")

    private fun validateCondition(ctx: String, c: ConditionSpec, spec: ExerciseSpec, errors: MutableList<String>) {
        fun operand(name: String, v: JsonPrimitive?) {
            when {
                v == null -> errors += "$ctx: '$name' is required for op '${c.op}'"
                v.isString && v.content.startsWith("$") ->
                    if (v.content.drop(1) !in spec.params) errors += "$ctx: unknown param '${v.content}'"
                v.isString || v.doubleOrNull == null -> errors += "$ctx: '$name' must be a number or \"\$param\""
            }
        }
        when (c.op) {
            in COMPARISONS -> { featureRef(ctx, c.feature, spec, errors); operand("value", c.value) }
            "between" -> { featureRef(ctx, c.feature, spec, errors); operand("min", c.min); operand("max", c.max) }
            "any", "all" -> {
                if (c.conditions.isEmpty()) errors += "$ctx: '${c.op}' needs non-empty 'conditions'"
                c.conditions.forEachIndexed { i, sub -> validateCondition("$ctx.conditions[$i]", sub, spec, errors) }
            }
            else -> errors += "$ctx: unknown op '${c.op}'"
        }
    }

    private fun featureRef(ctx: String, f: String?, spec: ExerciseSpec, errors: MutableList<String>) {
        if (f == null) errors += "$ctx: 'feature' is required"
        else if (f !in spec.features) errors += "$ctx: unknown feature '$f'"
    }

    private fun findDiffCycle(features: Map<String, FeatureSpec>): String? {
        val state = HashMap<String, Int>() // 1 = в обходе, 2 = готово
        fun visit(n: String): String? {
            when (state[n]) { 1 -> return n; 2 -> return null }
            state[n] = 1
            val f = features[n]
            if (f?.type == FeatureType.DIFF) for (d in f.of) if (d in features) visit(d)?.let { return it }
            state[n] = 2
            return null
        }
        for (n in features.keys) visit(n)?.let { return it }
        return null
    }
}
