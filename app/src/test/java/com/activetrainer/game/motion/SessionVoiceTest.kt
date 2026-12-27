package com.activetrainer.game.motion

import com.activetrainer.audio.MoveLine
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the coach says over a session, and when. */
class SessionVoiceTest {
    private class Said(val atMs: Long, val clip: VoiceClip)

    private class Recorder : CoachOutput {
        var nowMs = 0L
        val said = mutableListOf<Said>()
        override fun speak(clip: VoiceClip) {
            said += Said(nowMs, clip)
        }

        override fun play(sfx: SoundFx.Sfx) = Unit
    }

    private val config = SpokenCoachConfig.from(AppSettings(coachFullExplanations = 2))
    private val memory = CoachMemory.Session()
    private val out = Recorder()
    private val quad = SpokenStep("desk:QUAD_SET", 8_000L, 40_000L)
    private val raise = SpokenStep("desk:STRAIGHT_LEG_RAISE_LEFT", 8_000L, 40_000L)

    private fun abouts(script: StepScript) = script.pause.mapNotNull { it.about }

    /** Runs the whole session with nobody making mistakes; returns the voice. */
    private fun play(steps: List<SpokenStep>, style: CoachStyle, language: AppLanguage = AppLanguage.ENGLISH, config: SpokenCoachConfig = this.config): SessionVoice {
        val voice = SessionVoice(steps, style, config, memory, out, countdownSeconds = 3) { language }
        fun tick(run: () -> Unit) {
            out.nowMs += STEP_MS
            run()
        }
        while (!voice.started) tick { voice.countIn(STEP_MS, personInView = true) }
        steps.forEachIndexed { i, step ->
            for ((working, length) in listOf(false to voice.scripts[i].pauseMs, true to step.workMs)) {
                for (ms in 0 until length step STEP_MS) tick { voice.frame(STEP_MS, VoiceFrame(i, working, ms, length - ms)) }
            }
        }
        return voice
    }

    @Test
    fun `a new move is explained in full, a known one only named`() {
        val scripts = SessionScript.write(listOf(quad, raise, quad), CoachStyle.KNEE, config, memory)
        val everything = listOf(MoveLine.WHY, MoveLine.START, MoveLine.DO, MoveLine.WRONG)
        assertEquals(everything, abouts(scripts[0]))
        assertEquals(everything, abouts(scripts[1]))
        assertEquals("Once per session", listOf(MoveLine.BRIEF), abouts(scripts[2]))
        assertEquals("What to do about pain comes during the move", listOf(MoveLine.PAIN), scripts[0].later.map { it.second.about })

        repeat(2) { memory.markExplained("quad_set") }
        val later = SessionScript.write(listOf(quad, raise), CoachStyle.KNEE, config, memory)
        assertEquals(listOf(MoveLine.BRIEF), abouts(later[0]))
        assertEquals("Another move is still new", everything, abouts(later[1]))
    }

    @Test
    fun `hearing how a move goes counts as an explanation, once a session`() {
        play(listOf(quad, quad), CoachStyle.KNEE)
        assertEquals(1, memory.timesExplained("quad_set"))
        play(listOf(quad), CoachStyle.KNEE)
        play(listOf(quad), CoachStyle.KNEE)
        assertEquals("Known by the third session", 2, memory.timesExplained("quad_set"))
    }

    @Test
    fun `the pause grows to fit the words and shrinks back`() {
        val full = SessionScript.write(listOf(quad), CoachStyle.KNEE, config, memory).single()
        val words = AppLanguage.entries.maxOf { l -> full.pause.sumOf { it.clip.durationMs(l) } }
        assertTrue("${full.pauseMs} ms for $words ms of words", full.pauseMs >= words + SessionVoice.COUNT_ROOM_MS)
        val muted = SessionScript.write(listOf(quad), CoachStyle.KNEE, config.copy(enabled = false), memory).single()
        assertEquals("No waiting for a voice nobody hears", quad.restMs, muted.pauseMs)
        assertTrue(muted.pause.isEmpty())
    }

    @Test
    fun `the coach never talks over itself, and says all it planned, in both languages`() {
        for (language in AppLanguage.entries) for (style in listOf(CoachStyle.KNEE, CoachStyle.BACK, CoachStyle.DESK, CoachStyle.WORKOUT)) {
            out.said.clear()
            val voice = play(listOf(quad, raise), style, language, config.copy(fullExplanations = 100))
            for ((a, b) in out.said.zipWithNext()) {
                assertTrue("$language $style: ${b.clip.clipId} cuts off ${a.clip.clipId}", b.atMs >= a.atMs + a.clip.durationMs(language))
            }
            val planned = voice.scripts.flatMap { it.pause + it.later.map { l -> l.second } }.map { it.clip.clipId }
            assertEquals("$language $style", emptyList<String>(), planned - out.said.map { it.clip.clipId }.toSet())
        }
    }

    @Test
    fun `the clock waits for a mistake to be put right, but not for ever and not in the final seconds`() {
        val wrong = PersonForm(0, FormReport(listOf(FormChecker.judge(AngleTarget(BodyAngle.LEFT_KNEE, 180f, AngleRule.AT_LEAST), 120f, 15f))), held = true)
        val right = PersonForm(0, FormReport(listOf(FormChecker.judge(AngleTarget(BodyAngle.LEFT_KNEE, 180f, AngleRule.AT_LEAST), 178f, 15f))), held = true, good = true)

        /** How long a move of [workMs] takes with a person who is [form] at each moment. */
        fun lasts(config: SpokenCoachConfig, workMs: Long = 20_000L, form: (Long) -> PersonForm): Long {
            val voice = SessionVoice(listOf(SpokenStep("desk:QUAD_SET", 0L, workMs)), CoachStyle.DESK, config.copy(fullExplanations = 0), memory, out, 0) { AppLanguage.ENGLISH }
            voice.begin()
            var real = 0L
            var left = workMs
            while (left > 0L) {
                if (left <= 3_000L) assertFalse("Stopped in the countdown", voice.holdsClock)
                if (!voice.holdsClock) left -= STEP_MS
                real += STEP_MS
                voice.frame(STEP_MS, VoiceFrame(0, true, workMs - left, left, people = listOf(form(real))))
                assertTrue("Never ends", real < 120_000L)
            }
            return real
        }
        val strict = config.copy(fixWaitMs = 10_000L)
        assertEquals(20_000L, lasts(strict) { right })
        assertEquals(30_000L, lasts(strict) { wrong })
        val fixed = lasts(strict) { if (it < 8_000L) wrong else right }
        assertTrue("$fixed", fixed in 21_000L..29_000L)
        assertEquals("A lenient coach never stops it", 20_000L, lasts(config.copy(fixWaitMs = 0L)) { wrong })
    }

    @Test
    fun `someone doing well is told so once and not corrected`() {
        val voice = SessionVoice(listOf(quad), CoachStyle.KNEE, config, memory, out, 0) { AppLanguage.ENGLISH }
        voice.begin()
        val good = listOf(PersonForm(0, null, held = true, good = true))
        for (ms in 0 until 40_000L step STEP_MS) voice.frame(STEP_MS, VoiceFrame(0, true, ms, 40_000L - ms, people = good))
        val said = out.said.map { it.clip }
        assertEquals(1, said.count { it == VoiceCue.NICE_FORM })
        assertFalse(said.any { it.clipId.startsWith("fix_") })
    }

    @Test
    fun `an interrupted sentence is said again from the top`() {
        val voice = SessionVoice(listOf(quad), CoachStyle.KNEE, config, memory, out, 0) { AppLanguage.ENGLISH }
        voice.begin()
        val pause = voice.scripts[0].pauseMs
        var ms = 0L
        fun run(forMs: Long) = repeat((forMs / STEP_MS).toInt()) {
            voice.frame(STEP_MS, VoiceFrame(0, false, ms, pause - ms))
            ms += STEP_MS
        }
        run(1_000L)
        val cut = out.said.single().clip
        voice.resumed(VoiceCue.STEP_BACK)
        run(VoiceCue.STEP_BACK.durationMs(AppLanguage.ENGLISH) + 1_000L)
        assertEquals(listOf(cut, cut), out.said.map { it.clip })
    }

    @Test
    fun `with nobody in view the coach says how to be seen, and again after a while`() {
        val voice = SessionVoice(listOf(quad), CoachStyle.KNEE, config, memory, out, 3) { AppLanguage.ENGLISH }
        repeat(((config.waitRepeatMs + 3_000L) / STEP_MS).toInt()) { voice.countIn(STEP_MS, personInView = false) }
        assertEquals(listOf<VoiceClip>(VoiceCue.WAIT_KNEE, VoiceCue.WAIT_KNEE), out.said.map { it.clip })
        assertTrue(voice.waiting)
    }

    private companion object {
        const val STEP_MS = 50L
    }

    @Test
    fun `a long line is captioned a few sentences at a time, in order and without losing a word`() {
        val long = VoiceCue.WELCOME_HEART_CARE.text(AppLanguage.PERSIAN)
        val pages = CaptionPages.split(long)
        assertTrue(pages.size > 1)
        assertEquals(long, pages.joinToString(" "))
        assertEquals(pages, (0..100).map { CaptionPages.at(long, it / 100f) }.distinct())
        assertEquals("Short lines stay whole", listOf("One. Two."), CaptionPages.split("One. Two."))
    }

    @Test
    fun `group correction addresses the right person, exposes attention, and plays who then fix`() {
        val voice = SessionVoice(listOf(SpokenStep("desk:QUAD_SET", 0L, 30_000L)), CoachStyle.DESK, config.copy(fullExplanations = 0), memory, out, 0) { AppLanguage.ENGLISH }
        voice.begin()
        val wrong = FormReport(listOf(FormChecker.judge(AngleTarget(BodyAngle.LEFT_KNEE, 180f, AngleRule.AT_LEAST), 120f, 15f)))
        val right = FormReport(listOf(FormChecker.judge(AngleTarget(BodyAngle.LEFT_KNEE, 180f, AngleRule.AT_LEAST), 178f, 15f)))
        val people = listOf(
            PersonForm(0, right, held = true, good = true, x = 400f),
            PersonForm(1, wrong, held = true, good = false, x = 1_400f),
        )
        var ms = 0L
        repeat(160) {
            voice.frame(STEP_MS, VoiceFrame(0, true, ms, 30_000L - ms, people = people))
            ms += STEP_MS
            out.nowMs = ms
        }
        val clips = out.said.map { it.clip.clipId }
        val whoIdx = clips.indexOf("who_right")
        assertTrue("Expected who_right in $clips", whoIdx >= 0)
        assertEquals("fix_knee_straighten_left", clips.getOrNull(whoIdx + 1))
        val att = voice.attention
        assertEquals(1, att?.slot)
        assertEquals(GroupPlace.RIGHT, att?.place)
    }
}
