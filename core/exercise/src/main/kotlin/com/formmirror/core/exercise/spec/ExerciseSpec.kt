package com.formmirror.core.exercise.spec

import com.formmirror.core.exercise.audio.CuePriority
import com.formmirror.core.exercise.fsm.Phase
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/**
 * Описание одного упражнения. Загружается из JSON (см. resources/exercises/squat.json и
 * exercise.schema.json). Логика движка общая, упражнение задаётся только данными.
 */
@Serializable
data class ExerciseSpec(
    @SerialName("\$schema") val schema: String? = null,
    val id: String,
    val version: Int = 1,
    val name: Map<String, String>,
    /** Допустимые ракурсы камеры. */
    val views: List<View>,
    val calibration: CalibrationSpec,
    /** Именованные признаки, которые считаются один раз за кадр. */
    val features: Map<String, FeatureSpec>,
    val phases: PhasesSpec,
    /** Пороги, на которые правила ссылаются как "\$имя". */
    val params: Map<String, Double> = emptyMap(),
    /** Подмена params для конкретного ракурса. */
    val viewOverrides: Map<View, Map<String, Double>> = emptyMap(),
    val rules: List<RuleSpec>,
    val cues: Map<String, CueSpec>,
    val defaults: DefaultsSpec = DefaultsSpec(),
)

@Serializable
enum class View {
    @SerialName("front") FRONT,
    @SerialName("diag45") DIAG45,
    @SerialName("side") SIDE,
}

@Serializable
data class CalibrationSpec(
    /** Точки, которые должны быть видны для старта (имена без стороны разрешаются по рабочей стороне). */
    val requiredVisible: List<String>,
    /** Условие «человек стоит в исходной позе». */
    val standing: ConditionSpec,
    val holdMs: Long = 1500,
)

/**
 * Признак. Закрытый список типов (см. [FeatureType]) вместо свободных выражений:
 * файл валидируется при загрузке и не может выполнить произвольный код.
 */
@Serializable
data class FeatureSpec(
    val type: FeatureType,
    /** angle3: [a, b, c] (угол в b); distance_ratio: [a, b, c, d] = |ab| / |cd|. */
    val points: List<String> = emptyList(),
    /** lean_to_vertical: отрезок from → to. */
    val from: String? = null,
    val to: String? = null,
    /** rise_from_baseline: точка, чей подъём над уровнем калибровки измеряется. */
    val point: String? = null,
    /** diff: [f1, f2] = f1 − f2. */
    val of: List<String> = emptyList(),
    val space: SpaceName = SpaceName.WORLD,
)

@Serializable
enum class FeatureType {
    @SerialName("angle3") ANGLE3,
    @SerialName("lean_to_vertical") LEAN_TO_VERTICAL,
    @SerialName("diff") DIFF,
    @SerialName("rise_from_baseline") RISE_FROM_BASELINE,
    @SerialName("distance_ratio") DISTANCE_RATIO,
}

@Serializable
enum class SpaceName {
    @SerialName("world") WORLD,
    @SerialName("image") IMAGE,
}

@Serializable
enum class Direction {
    /** Драйвер уменьшается к нижней точке (угол колена в приседе). */
    @SerialName("decreasing") DECREASING,
    /** Драйвер растёт к верхней точке (подъём рук). Пороги зеркалятся. */
    @SerialName("increasing") INCREASING,
}

@Serializable
enum class PhaseKind {
    @SerialName("reps") REPS,
    /** Зарезервировано под статические упражнения (планка), этап 2. */
    @SerialName("hold") HOLD,
}

/**
 * Пороги конечного автомата. Для direction = decreasing:
 * стойка → спуск, когда драйвер < [startAt]; нижняя точка, когда < [targetAt];
 * разворот, когда драйвер отошёл от экстремума на [reversal]; возврат в стойку, когда > [finishAt].
 */
@Serializable
data class PhasesSpec(
    val kind: PhaseKind = PhaseKind.REPS,
    val driver: String,
    val direction: Direction = Direction.DECREASING,
    val startAt: Double,
    val targetAt: Double,
    val reversal: Double = 10.0,
    val finishAt: FinishSpec,
    val minRepMs: Long = 800,
    val maxRepMs: Long = 8000,
    /** Сколько точки могут быть невидимы, прежде чем повтор сбрасывается. */
    val lostAfterMs: Long = 500,
    /** Точки, без которых драйвер не считается. */
    val requiredVisible: List<String>,
)

/**
 * Порог возврата в стойку. Либо фиксированный [value], либо от калибровки:
 * значение драйвера в стойке минус [margin] (в сторону движения), но не дальше [limit].
 */
@Serializable
data class FinishSpec(
    val value: Double? = null,
    val fromCalibration: Boolean = false,
    val margin: Double = 8.0,
    val limit: Double? = null,
)

/** Условие правила. op: > < >= <= between (min/max), any / all (conditions). */
@Serializable
data class ConditionSpec(
    val feature: String? = null,
    val op: String,
    val value: JsonPrimitive? = null,
    val min: JsonPrimitive? = null,
    val max: JsonPrimitive? = null,
    val conditions: List<ConditionSpec> = emptyList(),
)

@Serializable
enum class Severity {
    /** Повтор засчитывается, но не считается чистым. */
    @SerialName("warning") WARNING,
    @SerialName("critical") CRITICAL,
}

@Serializable
data class RuleSpec(
    val id: String,
    /** Покадровое условие. Ровно одно из [condition] и [onEvent]. */
    @SerialName("when") val condition: ConditionSpec? = null,
    /** Правило на событие FSM, например "ShallowRep". */
    val onEvent: String? = null,
    val phases: List<Phase> = listOf(Phase.DESCENDING, Phase.BOTTOM, Phase.ASCENDING),
    val views: List<View> = View.entries,
    /** Сколько условие должно держаться непрерывно, чтобы ошибка сработала. */
    val holdMs: Long = 0,
    /** Сколько должно быть чисто, чтобы снять ошибку (и подсветку). */
    val releaseMs: Long = 0,
    val severity: Severity = Severity.WARNING,
    /** Ошибка не даёт засчитать повтор. */
    val blocksRep: Boolean = false,
    val highlight: List<String> = emptyList(),
    val cue: String? = null,
    val priority: CuePriority = CuePriority.TECHNIQUE,
)

@Serializable
data class CueSpec(
    val ru: String,
    val en: String? = null,
    /** Заранее записанная фраза на случай, если офлайн-TTS недоступен. */
    val sample: String? = null,
)

@Serializable
data class DefaultsSpec(
    val sets: Int = 3,
    val reps: Int = 12,
    val restSec: Int = 60,
)

/** События FSM, на которые можно повесить правило через onEvent. */
object FsmEventNames {
    const val SHALLOW_REP = "ShallowRep"
    val all = setOf(SHALLOW_REP)
}
