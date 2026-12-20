package com.formmirror.core.exercise

import com.formmirror.core.exercise.spec.ExerciseSpecException
import com.formmirror.core.exercise.spec.ExerciseSpecParser
import com.formmirror.core.exercise.spec.View
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExerciseSpecParserTest {
    private val squatText = javaClass.classLoader.getResource("exercises/squat.json")!!.readText()

    private fun assertInvalid(text: String, vararg fragments: String) {
        val e = assertFailsWith<ExerciseSpecException> { ExerciseSpecParser.parse(text) }
        for (f in fragments) assertTrue(e.errors.any { f in it }, "expected error containing '$f', got ${e.errors}")
    }

    @Test
    fun `squat json loads and is valid`() {
        val spec = ExerciseSpecParser.loadResource("exercises/squat.json")
        assertEquals("squat", spec.id)
        assertEquals("knee_angle", spec.phases.driver)
        assertEquals(listOf(View.SIDE, View.DIAG45, View.FRONT), spec.views)
        assertEquals(4, spec.rules.size)
        assertTrue(ExerciseSpecParser.validate(spec).isEmpty())
    }

    @Test
    fun `round trip keeps the spec`() {
        val spec = ExerciseSpecParser.parse(squatText)
        assertEquals(spec, ExerciseSpecParser.parse(ExerciseSpecParser.encode(spec)))
    }

    @Test
    fun `unknown feature in a rule`() =
        assertInvalid(squatText.replace("\"feature\": \"heel_lift\"", "\"feature\": \"heel_lifft\""), "unknown feature 'heel_lifft'")

    @Test
    fun `unknown operator`() =
        assertInvalid(squatText.replace("\"op\": \"<\", \"value\": \"\$valgus_min\"", "\"op\": \"~\", \"value\": \"\$valgus_min\""), "unknown op '~'")

    @Test
    fun `unknown cue`() =
        assertInvalid(squatText.replace("\"cue\": \"cue_heels\"", "\"cue\": \"cue_toes\""), "unknown cue 'cue_toes'")

    @Test
    fun `unknown param reference`() =
        assertInvalid(squatText.replace("\"\$heel_lift_max\"", "\"\$heel_max\""), "unknown param '\$heel_max'")

    @Test
    fun `unknown point`() =
        assertInvalid(squatText.replace("[\"hip\", \"knee\", \"ankle\"], \"space\"", "[\"hip\", \"kneee\", \"ankle\"], \"space\""), "unknown point 'kneee'")

    @Test
    fun `unknown key is rejected instead of silently ignored`() =
        assertInvalid(squatText.replace("\"holdMs\": 250", "\"holdMS\": 250"), "holdMS")

    @Test
    fun `thresholds in wrong order`() =
        assertInvalid(squatText.replace("\"targetAt\": 100", "\"targetAt\": 155"), "targetAt must be beyond startAt")

    @Test
    fun `rule view outside exercise views and unknown event`() {
        val text = squatText
            .replace("\"views\": [\"side\", \"diag45\", \"front\"]", "\"views\": [\"side\", \"diag45\"]")
            .replace("\"onEvent\": \"ShallowRep\"", "\"onEvent\": \"Shallow\"")
        assertInvalid(text, "view 'front' is not in exercise views", "unknown event 'Shallow'")
    }

    @Test
    fun `diff cycle is detected`() {
        val text = squatText.replace(
            "\"torso_vs_shin\": { \"type\": \"diff\", \"of\": [\"torso_lean\", \"shin_lean\"] }",
            "\"torso_vs_shin\": { \"type\": \"diff\", \"of\": [\"torso_lean\", \"loop\"] }, \"loop\": { \"type\": \"diff\", \"of\": [\"torso_vs_shin\", \"shin_lean\"] }",
        )
        assertInvalid(text, "cyclic diff dependency")
    }
}
