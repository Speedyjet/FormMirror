package com.formmirror.core.pose

import kotlin.math.abs

/**
 * One-Euro filter (Casiez, Roussel, Vogel, CHI 2012): адаптивный фильтр нижних частот.
 * В покое частота среза = [minCutoff] (сильное сглаживание дрожания), при быстром движении
 * она растёт пропорционально скорости с коэффициентом [beta] (меньше запаздывание).
 *
 * Время передаётся реальное, в наносекундах: кадры приходят неравномерно.
 */
class OneEuroFilter(
    private val minCutoff: Double = 1.5,
    private val beta: Double = 0.5,
    private val dCutoff: Double = 1.0,
) {
    private var xPrev = 0.0
    private var dxPrev = 0.0
    private var tPrevNs = 0L
    private var initialized = false

    fun filter(x: Double, tNs: Long): Double {
        if (!initialized) {
            xPrev = x; dxPrev = 0.0; tPrevNs = tNs; initialized = true
            return x
        }
        val dt = (tNs - tPrevNs) / 1e9
        if (dt <= 0.0) return xPrev
        tPrevNs = tNs

        val dx = (x - xPrev) / dt
        val dxHat = lowPass(dx, dxPrev, alpha(dCutoff, dt))
        dxPrev = dxHat

        val cutoff = minCutoff + beta * abs(dxHat)
        val xHat = lowPass(x, xPrev, alpha(cutoff, dt))
        xPrev = xHat
        return xHat
    }

    fun reset() { initialized = false }

    private fun lowPass(x: Double, prev: Double, a: Double) = a * x + (1 - a) * prev

    private fun alpha(cutoff: Double, dt: Double): Double {
        val tau = 1.0 / (2 * Math.PI * cutoff)
        return 1.0 / (1.0 + tau / dt)
    }
}

/**
 * Сглаживает все координаты всех 33 точек кадра. Точки с низкой видимостью не обновляют фильтр
 * (сохраняется последнее хорошее значение), а после пропажи человека дольше [resetAfterMs]
 * фильтры сбрасываются, чтобы не «тянуть» старую позу.
 */
class PoseSmoother(
    imageParams: Params = DEFAULT_IMAGE,
    worldParams: Params = DEFAULT_WORLD,
    private val minVisibility: Float = 0.3f,
    private val resetAfterMs: Long = 500,
) {
    data class Params(val minCutoff: Double, val beta: Double, val dCutoff: Double = 1.0)

    companion object {
        /** Нормализованные координаты кадра [0..1]. */
        val DEFAULT_IMAGE = Params(minCutoff = 1.5, beta = 0.5)

        /**
         * World-координаты в метрах. Подобрано на синтетике (шум 5 мм, присед с периодом 2 с):
         * запаздывание ~26 мс (< 1 кадра), дрожание падает в ~3 раза. Уточняется на записях S1-04.
         */
        val DEFAULT_WORLD = Params(minCutoff = 0.5, beta = 8.0)
    }

    private val n = Landmark.COUNT * 3
    private val imageFilters = Array(n) { OneEuroFilter(imageParams.minCutoff, imageParams.beta, imageParams.dCutoff) }
    private val worldFilters = Array(n) { OneEuroFilter(worldParams.minCutoff, worldParams.beta, worldParams.dCutoff) }
    private val lastImage = FloatArray(n)
    private val lastWorld = FloatArray(n)
    private val hasValue = BooleanArray(Landmark.COUNT)
    private var lastSeenNs = Long.MIN_VALUE

    fun smooth(frame: PoseFrame): PoseFrame {
        if (lastSeenNs != Long.MIN_VALUE && (frame.timestampNs - lastSeenNs) / 1_000_000 > resetAfterMs) reset()
        lastSeenNs = frame.timestampNs

        val outImage = FloatArray(n)
        val outWorld = FloatArray(n)
        for (lm in 0 until Landmark.COUNT) {
            val visible = frame.visibility[lm] >= minVisibility
            if (visible) hasValue[lm] = true
            for (k in 0 until 3) {
                val j = lm * 3 + k
                if (visible) {
                    lastImage[j] = imageFilters[j].filter(frame.image[j].toDouble(), frame.timestampNs).toFloat()
                    lastWorld[j] = worldFilters[j].filter(frame.world[j].toDouble(), frame.timestampNs).toFloat()
                }
                outImage[j] = if (hasValue[lm]) lastImage[j] else frame.image[j]
                outWorld[j] = if (hasValue[lm]) lastWorld[j] else frame.world[j]
            }
        }
        return frame.copy(image = outImage, world = outWorld)
    }

    /** Вызывать, когда поза потеряна (MediaPipe не нашёл человека). */
    fun onNoPose(tNs: Long) {
        if (lastSeenNs != Long.MIN_VALUE && (tNs - lastSeenNs) / 1_000_000 > resetAfterMs) reset()
    }

    fun reset() {
        imageFilters.forEach { it.reset() }
        worldFilters.forEach { it.reset() }
        hasValue.fill(false)
        lastSeenNs = Long.MIN_VALUE
    }
}
