package com.formmirror.core.exercise.rules

import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.exercise.spec.RuleSpec
import com.formmirror.core.exercise.spec.View

/**
 * Debounce одного правила: ошибка включается, когда условие держится [holdMs] непрерывно,
 * и выключается, когда условие ложно [releaseMs] непрерывно.
 */
class Debouncer(private val holdMs: Long, private val releaseMs: Long) {
    var active = false
        private set
    private var trueSince = NONE
    private var falseSince = NONE

    /** @return true ровно в момент включения ошибки. Выключение видно по [active]. */
    fun update(conditionMet: Boolean, tMs: Long): Boolean {
        if (conditionMet) {
            falseSince = NONE
            if (trueSince == NONE) trueSince = tMs
            if (!active && tMs - trueSince >= holdMs) { active = true; return true }
        } else {
            trueSince = NONE
            if (active) {
                if (falseSince == NONE) falseSince = tMs
                if (tMs - falseSince >= releaseMs) active = false
            }
        }
        return false
    }

    fun reset() { active = false; trueSince = NONE; falseSince = NONE }

    private companion object { const val NONE = Long.MIN_VALUE }
}

sealed interface RuleEvent {
    val rule: RuleSpec
    data class Raised(override val rule: RuleSpec) : RuleEvent
    data class Cleared(override val rule: RuleSpec) : RuleEvent
}

/**
 * Проверяет правила техники. Покадровые правила (when) идут через [Debouncer]; правила на события
 * FSM (onEvent) срабатывают сразу и гаснут через max(releaseMs, [eventHighlightMs]).
 * Вне своих фаз и ракурсов правило получает «условие ложно», то есть тоже снимается по releaseMs.
 */
class RuleEngine(
    rules: List<RuleSpec>,
    private val view: View,
    params: Map<String, Double>,
    private val eventHighlightMs: Long = 800,
) {
    private class FrameRule(val spec: RuleSpec, val condition: Condition, val debouncer: Debouncer)

    private val frameRules = rules.filter { it.condition != null && view in it.views }
        .map { FrameRule(it, Conditions.compile(it.condition!!, params), Debouncer(it.holdMs, it.releaseMs)) }
    private val eventRules = rules.filter { it.onEvent != null && view in it.views }.groupBy { it.onEvent!! }
    private val eventActiveUntil = HashMap<String, Long>()

    val active: Set<String>
        get() = frameRules.filter { it.debouncer.active }.map { it.spec.id }.toSet() + eventActiveUntil.keys

    fun onFrame(features: Map<String, Double>, phase: Phase, tMs: Long): List<RuleEvent> {
        val out = ArrayList<RuleEvent>(0)
        for (r in frameRules) {
            val met = phase in r.spec.phases && r.condition.test(features)
            val wasActive = r.debouncer.active
            if (r.debouncer.update(met, tMs)) out += RuleEvent.Raised(r.spec)
            else if (wasActive && !r.debouncer.active) out += RuleEvent.Cleared(r.spec)
        }
        val it = eventActiveUntil.entries.iterator()
        while (it.hasNext()) {
            val (id, until) = it.next()
            if (tMs >= until) {
                it.remove()
                eventRules.values.flatten().firstOrNull { r -> r.id == id }?.let { r -> out += RuleEvent.Cleared(r) }
            }
        }
        return out
    }

    fun onEvent(eventName: String, tMs: Long): List<RuleEvent> =
        eventRules[eventName].orEmpty().map { r ->
            eventActiveUntil[r.id] = tMs + maxOf(r.releaseMs, eventHighlightMs)
            RuleEvent.Raised(r)
        }

    /** Снимает все ошибки (человек пропал из кадра). Возвращает Cleared для активных. */
    fun reset(): List<RuleEvent> {
        val out = frameRules.filter { it.debouncer.active }.map { RuleEvent.Cleared(it.spec) } +
            eventActiveUntil.keys.mapNotNull { id -> eventRules.values.flatten().firstOrNull { it.id == id } }.map { RuleEvent.Cleared(it) }
        frameRules.forEach { it.debouncer.reset() }
        eventActiveUntil.clear()
        return out
    }
}
