package com.formmirror.core.exercise.engine

import com.formmirror.core.exercise.spec.View
import com.formmirror.core.pose.Side

/**
 * Результат калибровки (S1-08): ракурс, рабочая сторона, масштаб фигуры и базовые уровни.
 *
 * @param figureHeight высота фигуры в кадре (доли высоты кадра), для нормализации признаков в image-пространстве
 * @param baselines y-координата точки в стойке (image), по имени точки, как в JSON ("heel" и т. п.)
 * @param standingDriver значение драйвера FSM в стойке (например, угол колена), для порога возврата
 */
data class CalibrationProfile(
    val view: View,
    val side: Side,
    val figureHeight: Double,
    val baselines: Map<String, Double> = emptyMap(),
    val standingDriver: Double? = null,
)
