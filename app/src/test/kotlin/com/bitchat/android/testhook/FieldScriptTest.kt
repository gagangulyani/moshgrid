package com.bitchat.android.testhook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The spoken field-test walk: which step is running at each second, and when it ends. */
class FieldScriptTest {
    private val script = FieldScript(listOf(
        FieldScript.Step("ready", 5, "Get ready"),
        FieldScript.Step("touching", 20, "Phones together"),
        FieldScript.Step("1m", 20, "One metre"),
    ))

    @Test fun `steps follow each other by their length`() {
        assertEquals("ready", script.stepAt(0)?.id)
        assertEquals("ready", script.stepAt(4)?.id)
        assertEquals("touching", script.stepAt(5)?.id)
        assertEquals("touching", script.stepAt(24)?.id)
        assertEquals("1m", script.stepAt(25)?.id)
        assertEquals("1m", script.stepAt(44)?.id)
    }

    @Test fun `nothing after the last step`() {
        assertEquals(45, script.totalSeconds)
        assertNull(script.stepAt(45))
        assertNull(script.stepAt(-1))
    }

    @Test fun `a step starts only at its first second`() {
        assertTrue(script.startsAt(0)); assertTrue(script.startsAt(5)); assertTrue(script.startsAt(25))
        assertTrue(!script.startsAt(6))
    }

    @Test fun `the distance walk covers touching to ten metres, walking back, and a turn`() {
        val ids = FieldScript.DISTANCE.steps.map { it.id }
        assertTrue(ids.containsAll(listOf("touching", "1m", "3m", "6m", "10m", "walk_back", "turn")))
        assertTrue(FieldScript.DISTANCE.totalSeconds in 120..420)
    }

    @Test fun `every spot is held still, with moving to it labelled apart`() {
        val d = FieldScript.DISTANCE.steps
        listOf("touching", "1m", "3m", "6m", "10m").forEach { id -> assertTrue(id, d.single { it.id == id }.still) }
        listOf("1m_move", "3m_move", "6m_move", "10m_move", "walk_back", "turn").forEach { id -> assertTrue(id, !d.single { it.id == id }.still) }
    }

    @Test fun `spoken cues - the instruction, ten seconds left, then three two one`() {
        assertEquals("Get ready", script.cueAt(0))
        assertEquals("Phones together", script.cueAt(5))
        assertEquals("10 seconds left.", script.cueAt(15))
        assertEquals("3", script.cueAt(22)); assertEquals("2", script.cueAt(23)); assertEquals("1", script.cueAt(24))
        assertNull(script.cueAt(10))
        assertNull(script.cueAt(1))   // a 5 s step gets no "10 seconds left"
    }

    // Walk 5: one recording for everything. Facing the other phone gives the true direction; back to it, body shadow.
    @Test fun `the full walk faces the other phone and turns its back at every distance`() {
        val ids = FieldScript.FULL.steps.map { it.id }
        listOf("1m", "2m", "4m", "8m").forEach { d ->
            assertTrue("face_$d", "face_$d" in ids); assertTrue("back_$d", "back_$d" in ids)
        }
        assertTrue(ids.containsAll(listOf("together", "turn_4m", "sideways", "walk_to", "walk_away_fast", "walk_back_fast")))
        assertTrue(FieldScript.FULL.steps.filter { it.id.startsWith("face_") || it.id.startsWith("back_") }.all { it.still })
        assertTrue(FieldScript.FULL.totalSeconds in 360..480)
    }

    // Walk 6: checks the fixes. Turns only where the body's shadow is big enough (1 and 2 m), walks in and out.
    @Test fun `the check walk turns at one and two metres and walks in and out`() {
        val c = FieldScript.CHECK.steps
        listOf("face_1m", "turn_1m", "face_2m", "turn_2m", "walk_out", "walk_in").forEach { id -> assertTrue(id, c.any { it.id == id }) }
        assertTrue(FieldScript.CHECK.totalSeconds in 150..300)
    }
}
