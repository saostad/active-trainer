package com.activetrainer.game.motion

import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DemoCycleTest {
    private val move = 1500L
    private val hold = DemoCycle.POSE_HOLD_MS

    @Before
    fun english() = AppLocale.set(AppLanguage.ENGLISH)

    @After
    fun restore() = AppLocale.set(AppLanguage.ENGLISH)

    @Test
    fun `the demo rests on each end pose before moving on`() {
        for (t in listOf(0L, hold / 2, hold - 1)) {
            assertEquals("at $t ms", DemoFrame(0f), DemoCycle.at(t, move))
        }
        for (t in listOf(hold + move, hold + move + hold / 2, 2 * hold + move - 1)) {
            assertEquals("at $t ms", DemoFrame(1f), DemoCycle.at(t, move))
        }
        // And it moves at the exercise's tempo in between, eased at both ends.
        assertEquals(0.5f, DemoCycle.at(hold + move / 2, move).blend, 0.01f)
        assertEquals(0.5f, DemoCycle.at(2 * hold + move + move / 2, move).blend, 0.01f)
        assertTrue(DemoCycle.at(hold + move / 10, move).blend < 0.1f)
    }

    @Test
    fun `on the way back the demo names the pose it is leaving first`() {
        val out = DemoCycle.at(hold + move / 3, move)
        assertFalse(out.returning)
        assertEquals(Triple("A", "B", out.blend), out.along("A", "B"))
        val back = DemoCycle.at(2 * hold + move + move / 3, move)
        assertTrue(back.returning)
        val (from, to, t) = back.along("A", "B")
        assertEquals("B", from)
        assertEquals("A", to)
        // The same place in the move, counted from the pose it is leaving.
        assertEquals(1f - back.blend, t, 1e-6f)
        assertTrue("a third of the way back", t in 0.1f..0.5f)
    }

    @Test
    fun `the step caption follows the pose the figure is nearer to`() {
        assertFalse(DemoCycle.at(hold + move / 3, move).secondStep)
        assertTrue(DemoCycle.at(hold + move * 2 / 3, move).secondStep)
        assertTrue(DemoCycle.at(hold + move + hold / 2, move).secondStep)
        assertTrue(DemoCycle.at(2 * hold + move + move / 3, move).secondStep)
        assertFalse(DemoCycle.at(2 * hold + move + move * 2 / 3, move).secondStep)
        // One whole cycle later it is back where it started.
        val period = 2 * (hold + move)
        assertEquals(DemoCycle.at(hold / 2, move), DemoCycle.at(period + hold / 2, move))
    }

    @Test
    fun `every hand close-up says what to do in each of its poses`() {
        for (ex in DeskExercise.entries.filter { it.closeUp != null }) {
            val steps = ex.steps
            assertNotNull("${ex.name} has no step captions", steps)
            steps!!
            val moves = ex.guideA != ex.guideB
            assertEquals("${ex.name}: one caption per pose", if (moves) 2 else 1, steps.count)
            if (moves) assertNotEquals(ex.name, steps.caption(secondStep = false), steps.caption(secondStep = true))
            AppLocale.set(AppLanguage.PERSIAN)
            val persian = steps.caption(secondStep = false)
            AppLocale.set(AppLanguage.ENGLISH)
            assertNotEquals("${ex.name} has no Persian caption", steps.caption(secondStep = false), persian)
        }
    }
}
