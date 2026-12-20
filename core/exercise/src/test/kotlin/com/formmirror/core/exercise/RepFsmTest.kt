package com.formmirror.core.exercise

import com.formmirror.core.exercise.fsm.FsmEvent
import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.exercise.fsm.RepFsm
import kotlin.math.PI
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepFsmTest {
    private fun fsm() = RepFsm(startAt = 150.0, targetAt = 100.0, finishAt = 160.0, reversal = 10.0)

    private fun run(f: RepFsm, angles: List<Double>, dtMs: Long = 33): List<FsmEvent> =
        angles.flatMapIndexed { i, a -> f.step(a, i * dtMs) }

    private fun squat(depth: Double, n: Int = 60, top: Double = 175.0) =
        List(n) { i -> top - (top - depth) * (1 - cos(2 * PI * i / n)) / 2 }

    @Test
    fun `clean squats are counted`() {
        val f = fsm()
        val ev = run(f, List(3) { squat(85.0) }.flatten() + List(10) { 175.0 })
        val reps = ev.filterIsInstance<FsmEvent.RepCompleted>()
        assertEquals(3, reps.size)
        assertTrue(reps.all { it.reachedTarget })
        assertTrue(reps.all { it.extreme < 86 })
        assertEquals(Phase.TOP, f.phase)
    }

    @Test
    fun `shallow squat emits ShallowRep once and completes without target`() {
        val ev = run(fsm(), squat(115.0) + List(5) { 175.0 })
        assertEquals(1, ev.count { it is FsmEvent.ShallowRep })
        val rep = ev.filterIsInstance<FsmEvent.RepCompleted>().single()
        assertEquals(false, rep.reachedTarget)
    }

    @Test
    fun `jitter around a threshold does not produce reps`() {
        val angles = List(600) { i -> 150.0 + if (i % 2 == 0) 4.0 else -4.0 }
        val ev = run(fsm(), angles)
        assertEquals(0, ev.count { it is FsmEvent.RepCompleted })
    }

    @Test
    fun `standing still produces nothing`() {
        assertTrue(run(fsm(), List(300) { 172.0 }).isEmpty())
    }

    @Test
    fun `bouncing at the bottom is one rep, not two`() {
        val down = (175 downTo 85 step 3).map { it.toDouble() }
        val bounce = listOf(85.0, 92.0, 100.0, 105.0, 98.0, 90.0, 84.0)  // подъём на 20°, снова вниз
        val up = (84..175 step 3).map { it.toDouble() }
        val ev = run(fsm(), down + bounce + up)
        assertEquals(1, ev.count { it is FsmEvent.RepCompleted })
        assertTrue(ev.contains(FsmEvent.PhaseChanged(Phase.DESCENDING)))
    }

    @Test
    fun `lost resets the rep and recovery happens only standing`() {
        val f = fsm()
        run(f, squat(85.0).take(30))
        assertTrue(f.inRep)
        f.lost()
        assertEquals(Phase.LOST, f.phase)
        assertTrue(f.recover(120.0).isEmpty(), "must not resume mid-squat")
        assertEquals(listOf<FsmEvent>(FsmEvent.PhaseChanged(Phase.TOP)), f.recover(170.0))
    }

    @Test
    fun `increasing driver mirrors thresholds`() {
        // Подъём рук: угол плеча растёт от 20° до 170°.
        val f = RepFsm(startAt = 40.0, targetAt = 150.0, finishAt = 30.0, reversal = 10.0, sign = -1.0)
        val n = 60
        val lift = List(n) { i -> 20.0 + 150.0 * (1 - cos(2 * PI * i / n)) / 2 }
        val ev = run(f, lift + lift + List(5) { 20.0 })
        val reps = ev.filterIsInstance<FsmEvent.RepCompleted>()
        assertEquals(2, reps.size)
        assertTrue(reps.all { it.reachedTarget && it.extreme > 165 })
    }

    @Test
    fun `NaN driver is ignored`() {
        val f = fsm()
        assertTrue(f.step(Double.NaN, 0).isEmpty())
        assertEquals(Phase.TOP, f.phase)
    }
}
