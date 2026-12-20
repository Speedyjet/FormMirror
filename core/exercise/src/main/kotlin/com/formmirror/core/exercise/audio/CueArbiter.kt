package com.formmirror.core.exercise.audio

import kotlinx.serialization.Serializable

@Serializable
enum class CuePriority(val level: Int) { GUIDANCE(1), TECHNIQUE(2), SAFETY(3) }

data class Cue(val id: String, val text: String, val priority: CuePriority, val sample: String? = null)

/**
 * Решает, какую голосовую подсказку произнести и когда.
 *
 * - глобальный cooldown между любыми речевыми подсказками ([globalCooldownMs], жёсткое требование:
 *   не чаще 1 подсказки в 4–5 с, его не обходит ни один приоритет);
 * - cooldown на одну и ту же подсказку ([sameCueCooldownMs]), чтобы не повторять «Ниже» каждый повтор;
 * - в очереди одна подсказка; более приоритетная вытесняет менее приоритетную;
 * - запрос старше [maxAgeMs] выбрасывается: он относится к уже другому повтору.
 *
 * Звуковые сэмплы (щелчок за повтор) идут мимо арбитра. Платформа вызывает [poll] на каждом кадре
 * или по таймеру и произносит возвращённую подсказку.
 */
class CueArbiter(
    private val clock: () -> Long,
    private val globalCooldownMs: Long = 4_500,
    private val sameCueCooldownMs: Long = 12_000,
    private val maxAgeMs: Long = 1_500,
) {
    private data class Pending(val cue: Cue, val requestedAt: Long)

    private var pending: Pending? = null
    private var lastSpokenAt: Long? = null
    private val lastByCue = HashMap<String, Long>()

    fun request(cue: Cue) {
        val now = clock()
        val last = lastByCue[cue.id]
        if (last != null && now - last < sameCueCooldownMs) return
        val p = pending
        if (p == null || now - p.requestedAt > maxAgeMs || cue.priority.level >= p.cue.priority.level) {
            pending = Pending(cue, now)
        }
    }

    /** @return подсказка, которую нужно произнести сейчас, или null. */
    fun poll(): Cue? {
        val p = pending ?: return null
        val now = clock()
        if (now - p.requestedAt > maxAgeMs) { pending = null; return null }
        val last = lastSpokenAt
        if (last != null && now - last < globalCooldownMs) return null
        pending = null
        lastSpokenAt = now
        lastByCue[p.cue.id] = now
        return p.cue
    }

    fun reset() { pending = null }
}
