package com.formmirror.core.exercise

import com.formmirror.core.exercise.fsm.Phase
import com.formmirror.core.exercise.rules.Debouncer
import com.formmirror.core.exercise.rules.RuleEngine
import com.formmirror.core.exercise.rules.RuleEvent
import com.formmirror.core.exercise.spec.ExerciseSpecParser
import com.formmirror.core.exercise.spec.View
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RuleEngineTest {
    @Test
    fun `debouncer needs the condition to hold for holdMs`() {
        val d = Debouncer(holdMs = 300, releaseMs = 500)
        assertFalse(d.update(true, 0))
        assertFalse(d.update(true, 200))
        assertFalse(d.update(false, 250))     // прервалось — отсчёт заново
        assertFalse(d.update(true, 300))
        assertFalse(d.update(true, 550))
        assertTrue(d.update(true, 600))       // 300 мс подряд
        assertFalse(d.update(true, 700), "raised only once")
        assertTrue(d.active)
    }

    @Test
    fun `debouncer releases after releaseMs clean`() {
        val d = Debouncer(holdMs = 0, releaseMs = 500)
        assertTrue(d.update(true, 0))
        d.update(false, 100)
        d.update(true, 300)                   // снова плохо — отсчёт снятия сброшен
        d.update(false, 400)
        d.update(false, 800)
        assertTrue(d.active)
        d.update(false, 900)
        assertFalse(d.active)
    }

    private val spec = ExerciseSpecParser.loadResource("exercises/squat.json")

    private fun features(torsoVsShin: Double = 5.0, torso: Double = 30.0, heel: Double = 0.0, valgus: Double = 1.0) =
        mapOf("torso_vs_shin" to torsoVsShin, "torso_lean" to torso, "heel_lift" to heel, "knee_valgus_ratio" to valgus)

    @Test
    fun `lean rule fires after hold and only in active phases`() {
        val engine = RuleEngine(spec.rules, View.SIDE, spec.params)
        val bad = features(torsoVsShin = 30.0)
        assertTrue(engine.onFrame(bad, Phase.TOP, 0).isEmpty())
        assertTrue(engine.onFrame(bad, Phase.TOP, 1000).isEmpty(), "TOP is not an active phase")
        assertTrue(engine.onFrame(bad, Phase.DESCENDING, 1100).isEmpty())
        val ev = engine.onFrame(bad, Phase.BOTTOM, 1400)
        assertEquals(listOf("torso_lean"), ev.filterIsInstance<RuleEvent.Raised>().map { it.rule.id })
        val cleared = engine.onFrame(features(), Phase.ASCENDING, 1500) + engine.onFrame(features(), Phase.ASCENDING, 2000)
        assertEquals(listOf("torso_lean"), cleared.filterIsInstance<RuleEvent.Cleared>().map { it.rule.id })
    }

    @Test
    fun `view filters rules and view overrides change thresholds`() {
        val side = RuleEngine(spec.rules, View.SIDE, spec.params)
        val front = RuleEngine(spec.rules, View.FRONT, spec.params)
        val valgus = features(valgus = 0.5)
        side.onFrame(valgus, Phase.BOTTOM, 0)
        assertTrue(side.onFrame(valgus, Phase.BOTTOM, 1000).isEmpty(), "valgus is not checked in profile")
        front.onFrame(valgus, Phase.BOTTOM, 0)
        assertEquals("knee_valgus", (front.onFrame(valgus, Phase.BOTTOM, 400).single() as RuleEvent.Raised).rule.id)

        // diag45: порог завала 23° вместо 20°
        val diagParams = spec.params + spec.viewOverrides.getValue(View.DIAG45)
        val diag = RuleEngine(spec.rules, View.DIAG45, diagParams)
        val f = features(torsoVsShin = 21.0)
        diag.onFrame(f, Phase.BOTTOM, 0)
        assertTrue(diag.onFrame(f, Phase.BOTTOM, 500).isEmpty())
        side.onFrame(f, Phase.BOTTOM, 2000)
        assertEquals(1, side.onFrame(f, Phase.BOTTOM, 2400).size)
    }

    @Test
    fun `NaN feature never fires`() {
        val engine = RuleEngine(spec.rules, View.SIDE, spec.params)
        val f = features(torsoVsShin = Double.NaN, torso = Double.NaN, heel = Double.NaN)
        engine.onFrame(f, Phase.BOTTOM, 0)
        assertTrue(engine.onFrame(f, Phase.BOTTOM, 2000).isEmpty())
    }

    @Test
    fun `event rule fires immediately and clears later`() {
        val engine = RuleEngine(spec.rules, View.SIDE, spec.params)
        val raised = engine.onEvent("ShallowRep", 1000)
        assertEquals("shallow", (raised.single() as RuleEvent.Raised).rule.id)
        assertTrue("shallow" in engine.active)
        assertTrue(engine.onFrame(features(), Phase.ASCENDING, 1500).isEmpty())
        assertEquals("shallow", (engine.onFrame(features(), Phase.TOP, 1800).single() as RuleEvent.Cleared).rule.id)
    }
}
