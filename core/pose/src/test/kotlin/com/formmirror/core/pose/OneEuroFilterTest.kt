package com.formmirror.core.pose

import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OneEuroFilterTest {
    private val frameNs = 33_333_333L

    private fun std(xs: List<Double>): Double {
        val m = xs.average()
        return sqrt(xs.sumOf { (it - m) * (it - m) } / xs.size)
    }

    @Test
    fun `first sample passes through and constant signal stays constant`() {
        val f = OneEuroFilter()
        assertEquals(0.42, f.filter(0.42, 0))
        repeat(100) { assertEquals(0.42, f.filter(0.42, (it + 1) * frameNs), 1e-12) }
    }

    @Test
    fun `jitter at rest is strongly reduced`() {
        val rnd = Random(1)
        val f = OneEuroFilter(minCutoff = 1.5, beta = 0.5)
        val raw = List(300) { 0.5 + rnd.nextGaussian() * 0.003 }
        val out = raw.mapIndexed { i, x -> f.filter(x, i * frameNs) }.drop(30)
        assertTrue(std(out) < std(raw.drop(30)) / 2.5, "raw=${std(raw)} filtered=${std(out)}")
    }

    /**
     * Критерий S1-05: запаздывание на движении в темпе приседа (период 2 с) не больше 1 кадра.
     * Задержку меряем по взаимной корреляции с шагом 1 мс на интерполированном сигнале.
     */
    @Test
    fun `lag on squat tempo motion is at most one frame`() {
        val w = PoseSmoother.DEFAULT_WORLD
        val lagMs = measureLagMs(OneEuroFilter(w.minCutoff, w.beta, w.dCutoff), amplitude = 0.2, periodS = 2.0)
        assertTrue(lagMs <= 33.4, "lag=$lagMs ms")
    }

    @Test
    fun `adaptive cutoff - faster motion gives smaller lag than slow motion with the same filter`() {
        val slow = measureLagMs(OneEuroFilter(minCutoff = 1.0, beta = 2.0), amplitude = 0.02, periodS = 2.0)
        val fast = measureLagMs(OneEuroFilter(minCutoff = 1.0, beta = 2.0), amplitude = 0.3, periodS = 2.0)
        assertTrue(fast < slow, "fast=$fast slow=$slow")
    }

    @Test
    fun `reset forgets previous state`() {
        val f = OneEuroFilter()
        f.filter(0.0, 0); f.filter(0.0, frameNs)
        f.reset()
        assertEquals(1.0, f.filter(1.0, 2 * frameNs))
    }

    private fun measureLagMs(f: OneEuroFilter, amplitude: Double, periodS: Double): Double {
        val n = 300
        val signal = { tS: Double -> amplitude * sin(2 * PI * tS / periodS) }
        val out = DoubleArray(n) { i -> f.filter(signal(i * frameNs / 1e9), i * frameNs) }
        // Ищем сдвиг d (мс), при котором signal(t − d) лучше всего совпадает с выходом фильтра.
        var best = 0; var bestErr = Double.MAX_VALUE
        for (d in 0..200) {
            var err = 0.0
            for (i in 60 until n) {
                val t = i * frameNs / 1e9
                val e = out[i] - signal(t - d / 1000.0)
                err += e * e
            }
            if (err < bestErr) { bestErr = err; best = d }
        }
        return best.toDouble()
    }
}
