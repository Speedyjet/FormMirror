package com.formmirror.core.exercise

import com.formmirror.core.exercise.audio.CueArbiter
import com.formmirror.core.exercise.engine.CalibrationProfile
import com.formmirror.core.exercise.engine.ExerciseEngine
import com.formmirror.core.exercise.engine.RejectReason
import com.formmirror.core.exercise.engine.WorkoutEvent
import com.formmirror.core.exercise.feature.FeatureExtractor
import com.formmirror.core.exercise.spec.ExerciseSpecParser
import com.formmirror.core.pose.PoseSmoother
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Сквозные тесты ядра: синтетический человек → сглаживание → признаки → FSM + правила → события. */
class SquatEngineTest {
    private val spec = ExerciseSpecParser.loadResource("exercises/squat.json")

    private fun run(synth: SquatSynth, profile: CalibrationProfile = SquatSynth.profile()): Pair<ExerciseEngine, List<WorkoutEvent>> {
        val engine = ExerciseEngine(spec, profile)
        val smoother = PoseSmoother()
        val events = synth.frames().flatMap { engine.onFrame(smoother.smooth(it)) }
        return engine to events
    }

    private inline fun <reified T : WorkoutEvent> List<WorkoutEvent>.of() = filterIsInstance<T>()

    @Test
    fun `three clean squats - three clean reps, no faults, no cues`() {
        val synth = SquatSynth().stand(1000)
        repeat(3) { synth.rep().stand(800) }
        val (engine, ev) = run(synth)
        assertEquals(3, engine.counted)
        assertEquals(3, engine.clean)
        assertEquals(listOf(1, 2, 3), ev.of<WorkoutEvent.RepCounted>().map { it.count })
        assertTrue(ev.of<WorkoutEvent.FaultRaised>().isEmpty(), "faults: ${ev.of<WorkoutEvent.FaultRaised>()}")
        assertTrue(ev.of<WorkoutEvent.CueRequested>().isEmpty())
        assertTrue(engine.reps.all { it.extreme < 95 })
    }

    @Test
    fun `shallow squat is rejected with exactly one cue`() {
        val (engine, ev) = run(SquatSynth().stand(1000).rep(SquatSynth.Rep(depthDeg = 118.0)).stand(800))
        assertEquals(0, engine.counted)
        val rejected = ev.of<WorkoutEvent.RepRejected>().single()
        assertEquals(RejectReason.NOT_DEEP_ENOUGH, rejected.reason)
        assertTrue("shallow" in rejected.rep.faults)
        assertEquals(listOf("cue_lower"), ev.of<WorkoutEvent.CueRequested>().map { it.cue.id })
    }

    @Test
    fun `torso lean - rep counts but is not clean, back cue and highlight`() {
        val (engine, ev) = run(SquatSynth().stand(1000).rep(SquatSynth.Rep(torsoExtraDeg = 35.0)).stand(800))
        assertEquals(1, engine.counted)
        assertEquals(0, engine.clean)
        val fault = ev.of<WorkoutEvent.FaultRaised>().single()
        assertEquals("torso_lean", fault.ruleId)
        assertEquals(listOf("left_shoulder", "left_hip"), fault.joints.map { it.id })
        assertEquals(listOf("cue_back"), ev.of<WorkoutEvent.CueRequested>().map { it.cue.id })
        assertTrue(ev.of<WorkoutEvent.FaultCleared>().any { it.ruleId == "torso_lean" })
    }

    @Test
    fun `heel lift is detected`() {
        val (engine, ev) = run(SquatSynth().stand(1000).rep(SquatSynth.Rep(heelLiftM = 0.08)).stand(800))
        assertEquals(1, engine.counted)
        assertEquals(0, engine.clean)
        assertEquals(listOf("heel_lift"), ev.of<WorkoutEvent.FaultRaised>().map { it.ruleId })
    }

    @Test
    fun `standing with jitter for 20 seconds gives zero reps and zero faults`() {
        val (engine, ev) = run(SquatSynth(noiseWorldM = 0.008, noiseImage = 0.003).stand(20_000))
        assertEquals(0, engine.reps.size)
        assertTrue(ev.of<WorkoutEvent.FaultRaised>().isEmpty())
    }

    @Test
    fun `too fast rep is rejected`() {
        val (engine, ev) = run(SquatSynth().stand(1000).rep(SquatSynth.Rep(durationMs = 600)).stand(800))
        assertEquals(0, engine.counted)
        assertEquals(RejectReason.TOO_FAST, ev.of<WorkoutEvent.RepRejected>().single().reason)
    }

    @Test
    fun `person lost mid-rep resets the rep and resumes when standing`() {
        val synth = SquatSynth().stand(1000)
        // половина повтора, потом человек пропал на секунду, потом вернулся и сделал чистый повтор
        val half = SquatSynth().rep().frames().size / 2
        val full = SquatSynth().stand(1000).rep().frames()
        val frames = full.take(SquatSynth().stand(1000).frames().size + half)
        val gone = synth.gone(1000).frames().takeLast(30)
        val engine = ExerciseEngine(spec, SquatSynth.profile())
        val smoother = PoseSmoother()
        var t = 0L
        fun feed(fs: List<com.formmirror.core.pose.PoseFrame>) = fs.flatMap { f ->
            t += 33
            engine.onFrame(smoother.smooth(f.copy(timestampNs = t * 1_000_000)))
        }
        val ev = feed(frames) + feed(gone) + feed(SquatSynth().stand(500).rep().stand(800).frames())
        assertEquals(1, ev.of<WorkoutEvent.PersonLost>().size)
        assertEquals(1, ev.of<WorkoutEvent.PersonFound>().size)
        assertEquals(1, engine.counted, "only the full rep after return counts")
    }

    @Test
    fun `slightly bent standing knees still return to TOP thanks to calibration`() {
        // Человек стоит с коленями 158°: фиксированный порог 160° никогда бы не сработал.
        val synth = SquatSynth().stand(1000, kneeDeg = 158.0)
        repeat(2) { synth.rep(standingDeg = 158.0).stand(800, kneeDeg = 158.0) }
        val (engine, _) = run(synth, SquatSynth.profile(standingKnee = 158.0))
        assertEquals(150.0, engine.finishAt)
        assertEquals(2, engine.counted)
    }

    /** Критерий S1-05: дрожание стоящего человека после сглаживания — СКО угла колена ≤ 0.5°. */
    @Test
    fun `knee angle jitter at rest after smoothing is within half a degree`() {
        val frames = SquatSynth(noiseWorldM = 0.005).stand(10_000).frames()
        val features = FeatureExtractor(spec, SquatSynth.profile())
        val smoother = PoseSmoother()
        val raw = frames.map { features.compute(it).getValue("knee_angle") }.drop(30)
        val smooth = frames.map { features.compute(smoother.smooth(it)).getValue("knee_angle") }.drop(30)
        fun std(xs: List<Double>) = xs.average().let { m -> sqrt(xs.sumOf { (it - m) * (it - m) } / xs.size) }
        assertTrue(std(smooth) <= 0.5, "raw std=${std(raw)}, smoothed std=${std(smooth)}")
        assertTrue(std(smooth) < std(raw))
    }

    @Test
    fun `cues from a sloppy set go through the arbiter without spam`() {
        val synth = SquatSynth().stand(1000)
        repeat(6) { i -> synth.rep(SquatSynth.Rep(torsoExtraDeg = if (i % 2 == 0) 35.0 else 10.0, depthDeg = if (i % 3 == 2) 118.0 else 85.0)).stand(300) }
        val engine = ExerciseEngine(spec, SquatSynth.profile())
        val smoother = PoseSmoother()
        var now = 0L
        val arbiter = CueArbiter(clock = { now })
        val spokenAt = ArrayList<Long>()
        for (f in synth.frames()) {
            now = f.timestampMs
            engine.onFrame(smoother.smooth(f)).filterIsInstance<WorkoutEvent.CueRequested>().forEach { arbiter.request(it.cue) }
            arbiter.poll()?.let { spokenAt += now }
        }
        assertTrue(spokenAt.isNotEmpty())
        assertTrue(spokenAt.zipWithNext().all { (a, b) -> b - a >= 4_500 })
    }
}
