package com.formmirror.core.pose

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeometryTest {
    @Test
    fun `angle3 on known points is accurate to 0_1 degree`() {
        val b = Vec3(0.0, 0.0, 0.0)
        val a = Vec3(0.0, -1.0, 0.0)
        for (deg in listOf(30.0, 45.0, 90.0, 100.0, 135.0, 179.0)) {
            val r = Math.toRadians(deg)
            // c повёрнут от a на deg градусов в плоскости xy
            val c = Vec3(sin(r), -cos(r), 0.0)
            assertEquals(deg, Geometry.angle3(a, b, c), 0.1, "angle $deg")
        }
    }

    @Test
    fun `straight leg is 180 degrees and 3D angle does not depend on rotation around vertical`() {
        val hip = Vec3(0.0, 0.0, 0.0); val knee = Vec3(0.0, 0.45, 0.0); val ankle = Vec3(0.0, 0.9, 0.0)
        assertEquals(180.0, Geometry.angle3(hip, knee, ankle), 1e-9)

        val k = Vec3(0.3, 0.3, 0.0); val a = Vec3(0.0, 0.7, 0.0); val h = Vec3(-0.2, -0.1, 0.0)
        val flat = Geometry.angle3(h, k, a)
        fun rotY(v: Vec3, deg: Double): Vec3 { val r = Math.toRadians(deg); return Vec3(v.x * cos(r) + v.z * sin(r), v.y, -v.x * sin(r) + v.z * cos(r)) }
        assertEquals(flat, Geometry.angle3(rotY(h, 45.0), rotY(k, 45.0), rotY(a, 45.0)), 1e-9)
    }

    @Test
    fun `lean to vertical`() {
        val hip = Vec3(0.0, 0.0, 0.0)
        assertEquals(0.0, Geometry.leanToVertical(hip, Vec3(0.0, -0.5, 0.0)), 1e-9)
        assertEquals(45.0, Geometry.leanToVertical(hip, Vec3(0.5, -0.5, 0.0)), 1e-9)
        assertEquals(90.0, Geometry.leanToVertical(hip, Vec3(0.0, 0.0, 0.5)), 1e-9)
    }

    @Test
    fun `degenerate vectors give NaN`() {
        val p = Vec3(1.0, 1.0, 1.0)
        assertTrue(Geometry.angle3(p, p, Vec3(0.0, 0.0, 0.0)).isNaN())
    }
}
