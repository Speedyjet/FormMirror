package com.formmirror.core.exercise.rules

import com.formmirror.core.exercise.spec.ConditionSpec
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double

/** Скомпилированное условие: признаки кадра → да/нет. NaN в признаке всегда даёт «нет». */
fun interface Condition {
    fun test(features: Map<String, Double>): Boolean
}

object Conditions {
    /** Превращает ConditionSpec в [Condition], подставляя параметры "\$имя" из [params]. */
    fun compile(spec: ConditionSpec, params: Map<String, Double>): Condition {
        fun num(v: JsonPrimitive?): Double {
            requireNotNull(v) { "operand missing for op '${spec.op}'" }
            return if (v.isString && v.content.startsWith("$")) {
                params[v.content.drop(1)] ?: error("Unknown param '${v.content}'")
            } else v.double
        }
        fun value(f: Map<String, Double>): Double = f[spec.feature] ?: Double.NaN

        return when (spec.op) {
            ">" -> { val t = num(spec.value); Condition { value(it) > t } }
            "<" -> { val t = num(spec.value); Condition { value(it) < t } }
            ">=" -> { val t = num(spec.value); Condition { value(it) >= t } }
            "<=" -> { val t = num(spec.value); Condition { value(it) <= t } }
            "between" -> {
                val lo = num(spec.min); val hi = num(spec.max)
                Condition { value(it).let { v -> v >= lo && v <= hi } }
            }
            "any" -> { val subs = spec.conditions.map { compile(it, params) }; Condition { f -> subs.any { it.test(f) } } }
            "all" -> { val subs = spec.conditions.map { compile(it, params) }; Condition { f -> subs.all { it.test(f) } } }
            else -> error("Unknown op '${spec.op}'")
        }
    }
}
