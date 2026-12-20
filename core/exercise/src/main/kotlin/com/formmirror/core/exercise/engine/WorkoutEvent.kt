package com.formmirror.core.exercise.engine

import com.formmirror.core.exercise.audio.Cue
import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.exercise.spec.Severity
import com.formmirror.core.pose.Landmark

/** Что ядро сообщает UI и аудио. Платформа только подписывается на эти события. */
sealed interface WorkoutEvent {
    val tMs: Long

    data class PhaseChanged(override val tMs: Long, val phase: Phase) : WorkoutEvent
    /** Засчитанный повтор. [count] — сколько засчитано в подходе, [cleanCount] — из них без ошибок. */
    data class RepCounted(override val tMs: Long, val rep: RepRecord, val count: Int, val cleanCount: Int) : WorkoutEvent
    data class RepRejected(override val tMs: Long, val rep: RepRecord, val reason: RejectReason) : WorkoutEvent
    /** Ошибка техники: подсветить [joints] красным, пока не придёт [FaultCleared]. */
    data class FaultRaised(override val tMs: Long, val ruleId: String, val severity: Severity, val joints: List<Landmark>) : WorkoutEvent
    data class FaultCleared(override val tMs: Long, val ruleId: String) : WorkoutEvent
    /** Запрос голосовой подсказки; что и когда звучит, решает CueArbiter. */
    data class CueRequested(override val tMs: Long, val cue: Cue) : WorkoutEvent
    data class PersonLost(override val tMs: Long) : WorkoutEvent
    data class PersonFound(override val tMs: Long) : WorkoutEvent
}

enum class RejectReason { NOT_DEEP_ENOUGH, BLOCKING_FAULT, TOO_FAST, TOO_SLOW }

data class RepRecord(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    /** Самое глубокое значение драйвера (для приседа — минимальный угол колена). */
    val extreme: Double,
    val faults: Set<String>,
    val counted: Boolean,
    val clean: Boolean,
) {
    val durationMs: Long get() = endMs - startMs
}
