package com.activetrainer.game

import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.Arm
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pain question is answered by a held hand or a tap, and never holds the session up for good. */
class PainCheckTest {
    private val said = mutableListOf<VoiceClip>()
    private val check = PainCheck(holdMs = 800L, answerMs = 10_000L, leadMs = 0L, language = { AppLanguage.ENGLISH }) { said += it }

    @After
    fun restoreEnglish() = AppLocale.set(AppLanguage.ENGLISH)

    /** Someone mid-picture with the right-hand hand [across] body lengths out, raised or hanging. */
    private fun person(across: Float, raised: Boolean = true) = MotionPose(
        Arm(Point(900f, 400f), Point(890f, 640f)),
        Arm(Point(1020f, 400f), Point(960f + across * 200f, if (raised) 250f else 640f)),
        Point(960f, 600f), 200f,
    )

    private fun run(ms: Long, pose: MotionPose?) {
        for (t in 0 until ms step 50L) check.advance(50L, pose)
    }

    @Test
    fun `a held hand picks the number above it`() {
        run(400L, person(0f))
        assertEquals(5, check.aimed)
        assertNull(check.score)
        run(500L, person(0f))
        assertEquals(5, check.score)
        assertTrue(check.done)
    }

    @Test
    fun `the whole scale is in reach, and Persian counts from the right`() {
        check.advance(50L, person(1.2f))
        assertEquals(10, check.aimed)
        check.advance(50L, person(-1.2f))
        assertEquals(0, check.aimed)
        AppLocale.set(AppLanguage.PERSIAN)
        check.advance(50L, person(1.2f))
        assertEquals(0, check.aimed)
        assertTrue(PainCheck.centre(0) > PainCheck.centre(10))
    }

    @Test
    fun `a moving or hanging hand answers nothing`() {
        repeat(20) { check.advance(100L, person(if (it % 2 == 0) -0.5f else 0.5f)) }
        assertNull(check.score)
        run(3_000L, person(0f, raised = false))
        assertNull(check.aimed)
        assertNull(check.score)
    }

    @Test
    fun `a tap answers, but only on a number`() {
        assertFalse(check.tap(PainCheck.centre(3), 100f))
        assertFalse(check.done)
        assertTrue(check.tap(PainCheck.centre(3), 560f))
        assertEquals(3, check.score)
    }

    @Test
    fun `it is asked aloud, and without an answer it gives up`() {
        val question = listOf<VoiceClip>(VoiceCue.PAIN_BEFORE, VoiceCue.PAIN_ANSWER)
        val talkMs = question.sumOf { it.durationMs(AppLanguage.ENGLISH) }
        run(talkMs + 5_000L, null)
        assertEquals(question, said)
        assertFalse("The time to answer starts after the question", check.done)
        run(7_000L, null)
        assertTrue(check.done)
        assertNull(check.score)
    }
}
