package com.activetrainer.game.motion

import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.VoiceCue
import com.activetrainer.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The coach mentions one mistake at a time: the most important, once it lasts, and not over and over. */
class SpokenCorrectionsTest {
    private val config = SpokenCoachConfig.from(
        AppSettings(correctionGapSeconds = 10, correctionRepeats = 2, correctionReps = 2, correctionHoldSeconds = 2f),
    )
    private val corrections = SpokenCorrections(config).apply { startStep(seated = false) }

    private fun fault(angle: BodyAngle, excess: Float, verdict: AngleVerdict = AngleVerdict.TOO_LARGE) =
        FormCheckResult(AngleTarget(angle, 90f), 90f + excess, verdict, 0f, excess)

    private val fine = FormReport(listOf(FormCheckResult(AngleTarget(BodyAngle.LEFT_KNEE, 90f), 90f, AngleVerdict.OK, 1f, 0f)))
    private val knees = FormReport(listOf(fault(BodyAngle.LEFT_KNEE, 20f), fault(BodyAngle.RIGHT_KNEE, 20f)))
    private val elbow = FormReport(listOf(fault(BodyAngle.LEFT_ELBOW, 21f)))

    private fun holding(slot: Int, report: FormReport) = PersonForm(slot, report, held = true, good = report.allOk)

    private fun hold(ms: Long, vararg people: PersonForm) {
        for (t in 0 until ms step 100L) corrections.observe(100L, people.toList())
    }

    private fun next() = corrections.next(null)

    @Test
    fun `a passing slip is not mentioned, a lasting one is`() {
        hold(1_500L, holding(0, knees))
        assertNull(next())
        hold(600L, holding(0, knees))
        assertEquals("fix_knee_bend_both", next()?.clip?.clipId)
    }

    @Test
    fun `the mistake that matters more is mentioned first`() {
        hold(3_000L, holding(0, FormReport(elbow.results + fault(BodyAngle.LEFT_KNEE, 20f))))
        assertEquals("knee_bend", next()?.kind)
    }

    @Test
    fun `the person's own side is named`() {
        hold(3_000L, holding(0, FormReport(listOf(fault(BodyAngle.LEFT_KNEE, 20f)))))
        // A mirrored picture shows the person's left on its left.
        assertEquals("fix_knee_bend_left", next()?.clip?.clipId)
        val turned = SpokenCorrections(config.copy(mirrored = false)).apply { startStep(false) }
        repeat(30) { turned.observe(100L, listOf(holding(0, FormReport(listOf(fault(BodyAngle.LEFT_KNEE, 20f)))))) }
        assertEquals("fix_knee_bend_right", turned.next(null)?.clip?.clipId)
    }

    @Test
    fun `corrections keep their distance, and one mistake is only repeated so often`() {
        hold(3_000L, holding(0, knees))
        corrections.spoken(requireNotNull(next()))
        hold(9_000L, holding(0, knees))
        assertNull("Too soon", next())
        hold(1_500L, holding(0, knees))
        corrections.spoken(requireNotNull(next()))
        hold(60_000L, holding(0, knees))
        assertNull("Said twice already", next())
        corrections.startStep(false)
        hold(3_000L, holding(0, knees))
        assertEquals("A new move starts afresh", "knee_bend", next()?.kind)
    }

    @Test
    fun `putting it right is noticed at once`() {
        hold(3_000L, holding(0, knees))
        corrections.spoken(requireNotNull(next()))
        hold(500L, holding(0, fine))
        assertNull(next())
        hold(600L, holding(0, fine))
        val praise = requireNotNull(next())
        assertSame(VoiceCue.FIXED, praise.clip)
        corrections.spoken(praise)
        assertNull("Praised once", next())
    }

    @Test
    fun `what everyone in a group gets wrong comes first, and one person's own mistake says whose it is`() {
        fun at(slot: Int, x: Float, report: FormReport) = PersonForm(slot, report, held = true, good = report.allOk, x = x)
        // Slot 0 stands on the right of the picture.
        hold(3_000L, at(0, 900f, knees), at(1, 200f, fine), at(2, 500f, fine))
        val own = requireNotNull(next())
        assertEquals("knee_bend", own.kind)
        assertEquals("who_right", own.who?.clipId)
        hold(3_000L, at(0, 900f, elbow), at(1, 200f, elbow), at(2, 500f, FormReport(elbow.results + knees.results)))
        val shared = requireNotNull(next())
        assertEquals("elbow_bend", shared.kind)
        assertNull("Everyone's", shared.who)
    }

    @Test
    fun `a mistake that keeps coming back is met by explaining the move, and holds until it is put right`() {
        val endless = SpokenCorrections(config.copy(correctionRepeats = 0, correctionGapMs = 0L)).apply { startStep(false) }
        val how = CoachLines.get("squat_do")
        val said = (1..6).map {
            repeat(30) { endless.observe(100L, listOf(holding(0, knees))) }
            requireNotNull(endless.next(null, how)).also(endless::spoken).clip.clipId
        }
        assertEquals(listOf("fix_knee_bend_both", "fix_knee_bend_both", "squat_do").let { it + it }, said)
        assertTrue(endless.waiting)
        repeat(11) { endless.observe(100L, listOf(holding(0, fine))) }
        assertFalse(endless.waiting)
    }

    @Test
    fun `what is wrong in the middle of a rep is not kept until the rep is over`() {
        repeat(30) { corrections.observe(100L, listOf(PersonForm(0, null, now = elbow))) }
        assertEquals("elbow_bend", next()?.kind)
    }

    @Test
    fun `counted moves are corrected after wrong reps in a row`() {
        fun rep(n: Int, report: FormReport) = corrections.observe(100L, listOf(PersonForm(0, report, judgedReps = n, countedReps = n)))
        rep(1, knees)
        rep(2, fine)
        rep(3, knees)
        assertNull("Not in a row", next())
        rep(4, knees)
        val said = requireNotNull(next())
        assertEquals("knee_bend", said.kind)
        corrections.spoken(said)
        rep(5, fine)
        assertSame(VoiceCue.FIXED, next()?.clip)
    }

    @Test
    fun `the move's own mistake uses the move's own sentence, and nothing is said when switched off`() {
        val wrong = CoachLines.get("squat_wrong")
        val own = PersonForm(0, null, held = true, extra = SpokenFault(SpokenCorrections.MOVE_MISTAKE))
        hold(3_000L, own)
        assertSame(wrong, corrections.next(wrong)?.clip)
        corrections.configure(config.copy(corrections = false))
        assertNull(corrections.next(wrong))
    }
}
