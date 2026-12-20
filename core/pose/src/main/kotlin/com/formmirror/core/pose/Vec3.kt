package com.formmirror.core.pose

import kotlin.math.acos
import kotlin.math.sqrt

data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun times(k: Double) = Vec3(x * k, y * k, z * k)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun length() = sqrt(this dot this)
    fun isFinite() = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        /** «Вверх» в системах координат MediaPipe: ось y направлена вниз и в кадре, и в world. */
        val UP = Vec3(0.0, -1.0, 0.0)
    }
}

object Geometry {
    private const val RAD_TO_DEG = 180.0 / Math.PI

    /** Угол между векторами в градусах [0..180]; NaN, если один из векторов нулевой. */
    fun angleBetween(u: Vec3, v: Vec3): Double {
        val n = u.length() * v.length()
        if (n < 1e-12) return Double.NaN
        return acos(((u dot v) / n).coerceIn(-1.0, 1.0)) * RAD_TO_DEG
    }

    /** Угол в вершине [b] треугольника a–b–c, например бедро–колено–лодыжка. 180° = прямая линия. */
    fun angle3(a: Vec3, b: Vec3, c: Vec3): Double = angleBetween(a - b, c - b)

    /** Наклон отрезка from→to к вертикали в градусах: 0° = вертикально вверх. */
    fun leanToVertical(from: Vec3, to: Vec3): Double = angleBetween(to - from, Vec3.UP)

    fun distance(a: Vec3, b: Vec3): Double = (a - b).length()
}
