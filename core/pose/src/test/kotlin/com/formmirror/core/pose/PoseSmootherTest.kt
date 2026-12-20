package com.formmirror.core.pose

import kotlin.test.Test
import kotlin.test.assertEquals

class PoseSmootherTest {
    private fun frame(tMs: Long, x: Float, vis: Float = 0.9f) = PoseFrame(
        timestampNs = tMs * 1_000_000,
        image = FloatArray(99) { x },
        world = FloatArray(99) { x },
        visibility = FloatArray(33) { vis },
        presence = FloatArray(33) { vis },
    )

    @Test
    fun `invisible points keep last good value`() {
        val s = PoseSmoother()
        s.smooth(frame(0, 0.5f))
        val out = s.smooth(frame(33, 0.9f, vis = 0.1f))
        assertEquals(0.5f, out.image[0])
    }

    @Test
    fun `filters reset after a long gap`() {
        val s = PoseSmoother(resetAfterMs = 500)
        repeat(10) { s.smooth(frame(it * 33L, 0.2f)) }
        val out = s.smooth(frame(2_000, 0.8f))
        assertEquals(0.8f, out.image[0], "after a gap the new pose is taken as is")
    }
}
