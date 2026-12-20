package com.formmirror.core.exercise.fsm

import kotlinx.serialization.Serializable

@Serializable
enum class Phase { TOP, DESCENDING, BOTTOM, ASCENDING, LOST }

sealed interface FsmEvent {
    data class PhaseChanged(val phase: Phase) : FsmEvent
    /** Разворот без достижения целевой глубины («недосед»). Эмитится один раз за повтор. */
    data class ShallowRep(val extreme: Double) : FsmEvent
    /** Возврат в стойку после спуска. [extreme] — самое глубокое значение драйвера за повтор. */
    data class RepCompleted(val reachedTarget: Boolean, val durationMs: Long, val extreme: Double) : FsmEvent
}

/**
 * Конечный автомат повторов на одном признаке-драйвере с гистерезисом.
 *
 * Работает в «нормализованном» пространстве v = sign × driver, где движение всегда идёт вниз:
 * для decreasing (угол колена в приседе) sign = 1, для increasing sign = −1 и пороги зеркалятся.
 *
 * ```
 * TOP ──v<start──▶ DESCENDING ──v<target──▶ BOTTOM
 *                     │ разворот (v > min + reversal)      │ разворот
 *                     ▼ + ShallowRep                       ▼
 *                  ASCENDING ◀─────────────────────────────┘
 *                     │ v > finish ──▶ TOP + RepCompleted
 *                     │ v < max − reversal (пружинит) ──▶ DESCENDING
 * любое ──lost()──▶ LOST ──visible() и v > finish──▶ TOP
 * ```
 */
class RepFsm(
    startAt: Double,
    targetAt: Double,
    finishAt: Double,
    private val reversal: Double,
    private val sign: Double = 1.0,
) {
    private val start = sign * startAt
    private val target = sign * targetAt
    private val finish = sign * finishAt

    init {
        require(target < start) { "targetAt must be beyond startAt in the movement direction" }
        require(finish > start) { "finishAt must be before startAt (hysteresis)" }
        require(reversal > 0)
    }

    var phase: Phase = Phase.TOP
        private set

    private var repStartMs = 0L
    private var reachedTarget = false
    private var shallowEmitted = false
    private var localExtreme = 0.0   // экстремум текущего участка (для разворота)
    private var repExtreme = 0.0     // самое глубокое значение за повтор

    /** Повтор начат и ещё не завершён. */
    val inRep: Boolean get() = phase == Phase.DESCENDING || phase == Phase.BOTTOM || phase == Phase.ASCENDING

    fun step(driver: Double, tMs: Long): List<FsmEvent> {
        if (driver.isNaN()) return emptyList()
        val v = sign * driver
        val out = ArrayList<FsmEvent>(2)
        fun go(p: Phase) { phase = p; out += FsmEvent.PhaseChanged(p) }

        when (phase) {
            Phase.TOP -> if (v < start) {
                repStartMs = tMs; reachedTarget = false; shallowEmitted = false
                localExtreme = v; repExtreme = v
                go(Phase.DESCENDING)
                if (v < target) { reachedTarget = true; go(Phase.BOTTOM) }
            }
            Phase.DESCENDING -> {
                trackMin(v)
                when {
                    v < target -> { reachedTarget = true; go(Phase.BOTTOM) }
                    v > localExtreme + reversal -> {
                        if (!reachedTarget && !shallowEmitted) {
                            shallowEmitted = true
                            out += FsmEvent.ShallowRep(sign * repExtreme)
                        }
                        localExtreme = v
                        go(Phase.ASCENDING)
                    }
                }
            }
            Phase.BOTTOM -> {
                trackMin(v)
                if (v > localExtreme + reversal) { localExtreme = v; go(Phase.ASCENDING) }
            }
            Phase.ASCENDING -> {
                localExtreme = maxOf(localExtreme, v)
                when {
                    v > finish -> {
                        go(Phase.TOP)
                        out += FsmEvent.RepCompleted(reachedTarget, tMs - repStartMs, sign * repExtreme)
                    }
                    v < localExtreme - reversal -> { localExtreme = v; go(Phase.DESCENDING) }
                }
            }
            Phase.LOST -> Unit
        }
        return out
    }

    /** Точки ног потеряны дольше допустимого: текущий повтор сбрасывается. */
    fun lost(): List<FsmEvent> {
        if (phase == Phase.LOST) return emptyList()
        phase = Phase.LOST
        return listOf(FsmEvent.PhaseChanged(Phase.LOST))
    }

    /** Точки снова видны. Из LOST выходим только в стойке, чтобы не засчитать половину повтора. */
    fun recover(driver: Double): List<FsmEvent> {
        if (phase != Phase.LOST || driver.isNaN() || sign * driver <= finish) return emptyList()
        phase = Phase.TOP
        return listOf(FsmEvent.PhaseChanged(Phase.TOP))
    }

    private fun trackMin(v: Double) {
        localExtreme = minOf(localExtreme, v)
        repExtreme = minOf(repExtreme, v)
    }
}
