package com.activetrainer.game.motion

import com.activetrainer.audio.HandCoachLine
import com.activetrainer.audio.oggMs
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.settings.AppSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** The hand coach's words, recordings and demonstration stay together. */
class HandCoachTest {
    /** Someone who has not had any move explained yet. */
    private val newcomer = CoachMemory.Session()
    private val settings = listOf(
        AppSettings(),
        AppSettings(handCareWorkSeconds = 20, handCoachHoldSeconds = 5f, handCoachTipGapSeconds = 20),
        AppSettings(handCareWorkSeconds = 90, handCoachHoldSeconds = 1f, handCoachTipGapSeconds = 2),
        AppSettings(coachFullExplanations = 0),
    )

    private val handMoves = HandRoutine.entries.flatMap { it.moves }

    private fun everyPlan(check: (String, HandCoachPlan) -> Unit) {
        for (language in AppLanguage.entries) for (s in settings) {
            for (routine in HandRoutine.entries) HandCareSession.plans(routine, s, newcomer, language).forEachIndexed { i, plan ->
                check("$language ${routine.moves[i]} $s", plan)
            }
            for (exercise in handMoves) for (work in listOf(15_000L, 30_000L, 45_000L)) {
                check("$language $exercise in a $work ms desk move", requireNotNull(HandCareSession.deskPlan(exercise, work, s, newcomer, language)))
            }
        }
    }

    @Test
    fun `every line has a recording in both languages, as long as the coach expects`() {
        for (line in HandCoachLine.entries) for (language in AppLanguage.entries) {
            val file = File("src/main/assets/${line.assetPath(language)}")
            assertTrue("$file is missing", file.exists())
            assertEquals("$file", oggMs(file).toDouble(), line.spoken(language).durationMs.toDouble(), 5.0)
        }
    }

    @Test
    fun `the words lead the hands through the stops in order in both languages`() {
        for (exercise in handMoves) {
            val demo = requireNotNull(HandDemos.of(exercise, 2_000L))
            val script = requireNotNull(HandCoachScripts.of(exercise))
            val first = if (demo.entry == null) 1 else 0
            for (language in AppLanguage.entries) {
                val stops = script.explain.flatMap { line -> line.spoken(language).cues.map { it.first } }
                assertEquals("$exercise $language", (first until first + stops.size).toList(), stops)
                assertTrue("$exercise $language shows every stop", stops.last() >= demo.stops.size - 1 || stops.last() >= demo.steps.size - 1)
            }
            assertTrue("$exercise has a word for each beat of its move", script.beats.keys.all { it in demo.stops.indices } && script.beats.size >= 2)
        }
    }

    @Test
    fun `the coach never talks over itself or past the end, and says each tip once`() = everyPlan { name, plan ->
        for ((a, b) in plan.lines.zipWithNext()) assertTrue("$name: ${b.line} starts during ${a.line}", b.atMs >= a.endMs)
        assertTrue(name, plan.lines.all { it.atMs >= 0L && it.endMs <= plan.totalMs })
        val sentences = plan.lines.filter { !it.beat }.map { it.line }
        assertEquals(name, sentences.distinct(), sentences)
    }

    @Test
    fun `the routine coaches from the first word to the last`() {
        for (routine in HandRoutine.entries) for (language in AppLanguage.entries) {
            val plans = HandCareSession.plans(routine, AppSettings(), newcomer, language)
            assertEquals(5, plans.size)
            plans.forEachIndexed { i, plan ->
                val script = requireNotNull(HandCoachScripts.of(routine.moves[i]))
                val said = plan.lines.map { it.line }
                val opening = when (i) {
                    0 -> routine.opening.first()
                    4 -> HandCoachLine.HAND_RELAX_LAST
                    else -> HandCoachLine.HAND_RELAX
                }
                assertEquals(opening, said.first())
                val start = if (i == 0) HandCoachLine.HAND_FIRST else HandCoachLine.HAND_READY
                assertTrue(said.containsAll(script.explain + script.beats.values + start + HandCoachLine.HAND_HALFWAY + HandCoachLine.HAND_SOON))
                assertTrue("$language move $i gives at least two tips", script.tips.count { it in said } >= 2)
                assertEquals(60_000L, plan.totalMs - plan.introMs)
            }
        }
    }

    @Test
    fun `someone who only listens is never left waiting for a word`() {
        for (routine in HandRoutine.entries) for (language in AppLanguage.entries) for ((i, plan) in HandCareSession.plans(routine, AppSettings(), newcomer, language).withIndex()) {
            for ((a, b) in plan.lines.zipWithNext()) {
                val quiet = b.atMs - a.endMs
                // The tip gap from settings, and at most two rounds of the move to come back in on the beat.
                val most = AppSettings().handCoachTipGapSeconds * 1000L + 2 * plan.demo.cycleMs
                assertTrue("$routine $language move $i: $quiet ms of silence after ${a.line}", quiet <= minOf(most, 14_000L))
            }
        }
    }

    @Test
    fun `the coach always says when to change arms`() {
        for (language in AppLanguage.entries) {
            val plan = HandCareSession.plans(HandRoutine.BARBER, AppSettings(), newcomer, language).last()
            val said = plan.lines.filter { it.line == HandCoachLine.REACH_CHANGE }.map { it.atMs }
            val soon = plan.lines.last { it.line == HandCoachLine.HAND_SOON }.atMs
            // The picture trades arms each time the reaching arm's side changes.
            var arm: Boolean? = null
            for (ms in plan.introMs until soon step STEP_MS) {
                val guide = plan.frameAt(ms).guide
                if (guide != HandGuides.GLIDE_OUT && guide != HandGuides.GLIDE_OUT_OTHER) continue
                val now = guide == HandGuides.GLIDE_OUT
                if (arm != null && arm != now) assertTrue("$language: no word before the change shown by $ms ms", said.any { it in ms - 2_000L..ms })
                arm = now
            }
            assertTrue("$language: arms change", said.size >= 5)
            for ((a, b) in plan.lines.zipWithNext()) assertTrue("$language: ${a.line} runs into ${b.line}", a.endMs <= b.atMs)
        }
    }

    @Test
    fun `without explanations the coach only names the move`() {
        val full = HandCareSession.plans(HandRoutine.CARE, AppSettings(), newcomer, AppLanguage.ENGLISH)
        val short = HandCareSession.plans(HandRoutine.CARE, AppSettings(coachFullExplanations = 0), newcomer, AppLanguage.ENGLISH)
        short.forEachIndexed { i, plan ->
            val script = requireNotNull(HandCoachScripts.of(DeskReliefPlanner.handSet[i]))
            assertEquals(listOf(script.explain.first()), plan.lines.map { it.line }.filter { it in script.explain })
            assertTrue(plan.introMs < full[i].introMs)
        }
    }

    @Test
    fun `the hands move without a jump from the first word to the end`() = everyPlan { name, plan ->
        var last = plan.frameAt(0L)
        var ms = STEP_MS
        while (ms < plan.totalMs) {
            val now = plan.frameAt(ms)
            val moved = distance(last.guide, now.guide)
            assertTrue("$name: the hands jump $moved at $ms ms", moved < MAX_STEP)
            last = now
            ms += STEP_MS
        }
    }

    @Test
    fun `a word that starts a movement is heard as the hands start it`() {
        val plan = HandCareSession.plans(HandRoutine.CARE, AppSettings(), newcomer, AppLanguage.ENGLISH)[1]
        val line = plan.lines.single { it.line == HandCoachLine.GLIDE_MOVE }
        val (stop, at) = line.line.spoken(AppLanguage.ENGLISH).cues.first()
        assertEquals(1, stop)
        val start = line.atMs + (line.durationMs * at).toLong()
        assertEquals(HandGuides.HOOK_HANDS, plan.frameAt(start - 20L).guide)
        assertEquals(HandGuides.FIST_HANDS, plan.frameAt(start + plan.demo.stop(1).moveMs + 20L).guide)
    }

    @Test
    fun `counting words keep time with the hands and stay out of the captions`() = everyPlan { name, plan ->
        for (beat in plan.lines.filter { it.beat }) {
            assertTrue("$name: ${beat.line} sounds after the hands set off", distance(plan.frameAt(beat.atMs).guide, plan.frameAt(beat.atMs - 40L).guide) < 1e-3f)
            assertTrue("$name: the hands stay still after ${beat.line}", distance(plan.frameAt(beat.atMs).guide, plan.frameAt(beat.atMs + 700L).guide) > 1e-3f)
            assertTrue(plan.captionAt(beat.atMs + 1L) != beat.line)
        }
    }

    @Test
    fun `a caption stays while its sentence is spoken and clears after`() {
        val plan = HandCareSession.plans(HandRoutine.CARE, AppSettings(), newcomer, AppLanguage.PERSIAN).first()
        val soon = plan.lines.single { it.line == HandCoachLine.HAND_SOON }
        assertEquals(HandCoachLine.HAND_SOON, plan.captionAt(soon.atMs))
        assertEquals(HandCoachLine.HAND_SOON, plan.captionAt(soon.endMs))
        assertNull(plan.captionAt(plan.totalMs))
    }

    @Test
    fun `a desk move leaves time to do it, and other moves have no hand coach`() {
        for (exercise in handMoves) for (language in AppLanguage.entries) {
            val plan = requireNotNull(HandCareSession.deskPlan(exercise, 25_000L, AppSettings(), newcomer, language))
            assertTrue("$exercise explains for ${plan.introMs} ms", plan.introMs <= 25_000L * 0.55f + 1)
            assertNotNull("$exercise $language says how to do it", plan.lines.firstOrNull { !it.beat && it.line != HandCoachLine.HAND_SOON })
        }
        assertNull(HandCareSession.deskPlan(DeskExercise.SCAPULAR_ROWS, 25_000L, AppSettings(), newcomer))
    }

    @Test
    fun `the session explains, then works, through all five moves, and can be laid out again midway`() {
        fun schedule(language: AppLanguage) = HandCareSession.plans(HandRoutine.CARE, AppSettings(), newcomer, language)
            .let { plans -> DeskReliefPlanner.handSchedule(HandRoutine.CARE.moves, 60) { i, _ -> plans[i].introMs } }
        val english = schedule(AppLanguage.ENGLISH)
        val persian = schedule(AppLanguage.PERSIAN)
        val logic = DeskReliefLogic(english, tolerance = 0.3f, playerCount = 1)
        assertEquals(DeskReliefStage.REST, logic.stage)
        logic.advance(english[0].restMs, emptyMap())
        assertEquals(DeskReliefStage.WORK, logic.stage)
        logic.advance(60_000L + english[1].restMs + 5_000L, emptyMap())
        assertEquals(1, logic.stepIndex)
        // Switching language explains the current move again, with the new recordings' timing.
        logic.replan(persian)
        assertEquals(1, logic.stepIndex)
        assertEquals(DeskReliefStage.REST, logic.stage)
        assertEquals(persian[0].totalMs, logic.elapsedMs)
        logic.advance(persian.drop(1).sumOf { it.totalMs } - 1L, emptyMap())
        assertEquals(4, logic.stepIndex)
        logic.advance(1L, emptyMap())
        assertTrue(logic.isComplete)
    }

    private fun distance(a: PoseGuide, b: PoseGuide): Float {
        fun arm(x: GuideLimb, y: GuideLimb) = hypot(y.end.x - x.end.x, y.end.y - x.end.y) + hypot(y.joint.x - x.joint.x, y.joint.y - x.joint.y)
        fun hand(x: GuideHand?, y: GuideHand?) =
            if (x == null || y == null) 0f else (abs(x.bend - y.bend) + abs(x.tilt - y.tilt)) / 60f + abs(x.knuckles - y.knuckles) + abs(x.joints - y.joints)
        return arm(a.leftArm, b.leftArm) + arm(a.rightArm, b.rightArm) + hand(a.leftHand, b.leftHand) + hand(a.rightHand, b.rightHand)
    }

    private companion object {
        const val STEP_MS = 16L

        /** The most the hands may move in one frame, in body widths and full finger curls. */
        const val MAX_STEP = 0.14f
    }
}
