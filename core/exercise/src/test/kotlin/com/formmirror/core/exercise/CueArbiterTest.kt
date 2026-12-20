package com.formmirror.core.exercise

import com.formmirror.core.exercise.audio.Cue
import com.formmirror.core.exercise.audio.CueArbiter
import com.formmirror.core.exercise.audio.CuePriority
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CueArbiterTest {
    private var now = 0L
    private val arbiter = CueArbiter(clock = { now })

    private val lower = Cue("cue_lower", "Ниже", CuePriority.TECHNIQUE)
    private val back = Cue("cue_back", "Не заваливай спину", CuePriority.TECHNIQUE)
    private val knees = Cue("cue_knees", "Колени наружу", CuePriority.SAFETY)
    private val count = Cue("cue_count", "Пять", CuePriority.GUIDANCE)

    @Test
    fun `speech is never more frequent than the global cooldown`() {
        val spoken = ArrayList<Long>()
        val cues = listOf(lower, back, knees, count)
        // Запросы каждые 300 мс в течение минуты, подсказки разные.
        while (now < 60_000) {
            arbiter.request(cues[((now / 300) % cues.size).toInt()].copy(id = "c${now / 300 % 40}"))
            arbiter.poll()?.let { spoken += now }
            now += 100
        }
        assertTrue(spoken.size > 5)
        assertTrue(spoken.zipWithNext().all { (a, b) -> b - a >= 4_500 }, "intervals: ${spoken.zipWithNext { a, b -> b - a }}")
    }

    @Test
    fun `same cue is not repeated within its cooldown`() {
        arbiter.request(lower); assertEquals(lower, arbiter.poll())
        now = 5_000; arbiter.request(lower); assertNull(arbiter.poll())
        now = 12_500; arbiter.request(lower); assertEquals(lower, arbiter.poll())
    }

    @Test
    fun `stale requests are dropped`() {
        arbiter.request(lower); arbiter.poll()       // говорим, включается глобальный cooldown
        now = 1_000; arbiter.request(back)
        now = 4_600                                   // cooldown прошёл, но запросу уже 3.6 с
        assertNull(arbiter.poll())
    }

    @Test
    fun `higher priority replaces pending lower priority, not the other way`() {
        arbiter.request(count)
        arbiter.request(knees)
        arbiter.request(back)
        assertEquals(knees, arbiter.poll())
    }

    @Test
    fun `priority does not bypass the global cooldown`() {
        arbiter.request(lower); arbiter.poll()
        now = 1_000; arbiter.request(knees)
        assertNull(arbiter.poll())
    }
}
