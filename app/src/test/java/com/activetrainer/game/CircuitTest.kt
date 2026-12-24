package com.activetrainer.game

import com.activetrainer.audio.MusicMood
import com.activetrainer.game.motion.Arm
import com.activetrainer.game.motion.BodyShape
import com.activetrainer.game.motion.CircuitCount
import com.activetrainer.game.motion.CircuitDetector
import com.activetrainer.game.motion.CircuitEvent
import com.activetrainer.game.motion.CircuitLogic
import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.game.motion.CircuitPlanner
import com.activetrainer.game.motion.CircuitPoses
import com.activetrainer.game.motion.CircuitProgram
import com.activetrainer.game.motion.CircuitRest
import com.activetrainer.game.motion.CircuitStage
import com.activetrainer.game.motion.KeyCycle
import com.activetrainer.game.motion.Leg
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.SettingSpecs
import com.activetrainer.settings.validationErrors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CircuitTest {
    @After
    fun restoreEnglish() {
        AppLocale.set(AppLanguage.ENGLISH)
    }

    private val tolerance = 0.30f
    private val frameMs = 33L

    /**
     * The camera's view of someone in [guide], 200 px to a trunk, as the pose readers report it: with [swapLabels] the
     * tracker has the arms and legs the other way round, as a side-on camera often does; [jitter] shakes each joint
     * by up to that many trunk lengths. The feet stay on the floor, where a guide keeps the hips still.
     */
    private fun seen(guide: PoseGuide, swapLabels: Boolean = false, jitter: Float = 0f, random: Random = Random(7)): MotionPose {
        val feet = (guide.leftLeg.end.y + guide.rightLeg.end.y) / 2f
        fun p(q: Point) = Point(
            900f + (q.x + (random.nextFloat() * 2f - 1f) * jitter) * 200f,
            900f + (q.y - feet + (random.nextFloat() * 2f - 1f) * jitter) * 200f,
        )
        val leftArm = Arm(p(guide.leftArm.start), p(guide.leftArm.end), p(guide.leftArm.joint))
        val rightArm = Arm(p(guide.rightArm.start), p(guide.rightArm.end), p(guide.rightArm.joint))
        val leftLeg = Leg(p(guide.leftLeg.start), p(guide.leftLeg.joint), p(guide.leftLeg.end))
        val rightLeg = Leg(p(guide.rightLeg.start), p(guide.rightLeg.joint), p(guide.rightLeg.end))
        val hips = Point((leftLeg.hip.x + rightLeg.hip.x) / 2f, (leftLeg.hip.y + rightLeg.hip.y) / 2f)
        return if (swapLabels) MotionPose(rightArm, leftArm, hips, 200f, rightLeg, leftLeg) else MotionPose(leftArm, rightArm, hips, 200f, leftLeg, rightLeg)
    }

    /** Follows the demonstration of [demo] for [cycles] passes through its keys, as [move]'s detector would see it. */
    private fun follow(
        move: CircuitMove,
        demo: CircuitMove = move,
        cycles: Int = 5,
        mirror: Boolean = false,
        swapLabels: Boolean = false,
        jitter: Float = 0f,
    ): Pair<Int, Long> {
        val detector = CircuitDetector(move)
        val random = Random(11)
        var reps = 0
        var activeMs = 0L
        var t = 0L
        while (t < demo.cycleMs * cycles) {
            val guide = KeyCycle.guide(demo, KeyCycle.at(demo, t)).let { if (mirror) it.mirrored() else it }
            val update = detector.update(frameMs, seen(guide, swapLabels, jitter, random), tolerance)
            if (update.repAdded) reps++
            if (update.stretchAligned) activeMs += frameMs
            t += frameMs
        }
        return reps to activeMs
    }

    private fun hold(move: CircuitMove, guide: PoseGuide, seconds: Int = 40, jitter: Float = 0.04f): Pair<Int, Long> {
        val detector = CircuitDetector(move)
        val random = Random(5)
        var reps = 0
        var activeMs = 0L
        repeat((seconds * 1000L / frameMs).toInt()) {
            val update = detector.update(frameMs, seen(guide, jitter = jitter, random = random), tolerance)
            if (update.repAdded) reps++
            if (update.stretchAligned) activeMs += frameMs
        }
        return reps to activeMs
    }

    private val counted = CircuitMove.entries.filter { it.count == CircuitCount.REPS }

    @Test
    fun countedMovesHaveKeysTheCameraCanTellApart() {
        for (move in counted) {
            val shapes = move.keys.map { BodyShape.of(it.guide) }
            for (i in shapes.indices) {
                val a = shapes[i]
                val b = shapes[(i + 1) % shapes.size]
                // On the floor the near and far limbs may read either way round, so the nearest reading counts.
                val gap = CircuitDetector.keyGap(a, b, move.onFloor)
                assertTrue("$move keys $i and ${(i + 1) % shapes.size} are only $gap apart", gap >= 0.7f)
            }
        }
    }

    @Test
    fun followingEachDemonstrationCountsEveryRep() {
        for (move in counted) {
            val expected = move.repKeys.size * 5
            assertEquals("$move", expected, follow(move).first)
            assertEquals("$move mirrored", expected, follow(move, mirror = true).first)
        }
    }

    @Test
    fun repsStillCountThroughCameraJitter() {
        for (move in counted) {
            val expected = move.repKeys.size * 5
            val reps = follow(move, jitter = 0.04f).first
            assertTrue("$move counted $reps of $expected with jitter", reps in expected - move.repKeys.size..expected)
        }
    }

    @Test
    fun floorMovesCountWhicheverWayTheTrackerLabelsTheLimbs() {
        for (move in counted.filter { it.onFloor }) {
            assertEquals("$move", move.repKeys.size * 5, follow(move, swapLabels = true).first)
        }
    }

    @Test
    fun holdingStillAtAnyKeyCountsNothing() {
        for (move in counted) {
            for (key in move.keys.distinctBy { it.guide }) {
                assertEquals("$move held at a key", 0, hold(move, key.guide, seconds = 20).first)
            }
        }
    }

    @Test
    fun aDifferentMoveCountsNothing() {
        val pairs = listOf(
            CircuitMove.JUMPING_JACK to CircuitMove.SQUAT_CALF_RAISE,
            CircuitMove.SQUAT_CALF_RAISE to CircuitMove.JUMPING_JACK,
            CircuitMove.HIP_BRIDGE to CircuitMove.BIRD_DOG,
            CircuitMove.BURPEE to CircuitMove.JUMPING_JACK,
            CircuitMove.STRAIGHT_PUNCHES to CircuitMove.MARCH,
            CircuitMove.MARCH to CircuitMove.STRAIGHT_PUNCHES,
            CircuitMove.SWIMMER to CircuitMove.BACK_EXTENSION_PULL,
            CircuitMove.REVERSE_CRUNCH to CircuitMove.HIP_BRIDGE,
        )
        for ((move, other) in pairs) {
            assertEquals("$move while doing $other", 0, follow(move, demo = other).first)
        }
    }

    @Test
    fun holdsTimeOnlyTheHeldPosition() {
        for (move in CircuitMove.entries.filter { it.count == CircuitCount.HOLD }) {
            val (_, inPlace) = hold(move, move.keys.first().guide, seconds = 10)
            assertTrue("$move held: ${inPlace}ms", inPlace >= 9_000L)
            val (_, standing) = hold(move, if (move.onFloor) CircuitPoses.STAND else CircuitPoses.SQUAT_CHEST, seconds = 10)
            assertEquals("$move not held", 0L, standing)
        }
    }

    @Test
    fun timedMovesRunOnlyWhileMoving() {
        for (move in CircuitMove.entries.filter { it.count == CircuitCount.TIMED }) {
            val (_, moving) = follow(move, cycles = 20)
            assertTrue("$move moving: ${moving}ms of ${move.cycleMs * 20}", moving >= move.cycleMs * 20 * 0.8f)
            val (_, lying) = hold(move, CircuitPoses.SUPINE_FLAT.takeIf { !move.onFloor } ?: CircuitPoses.STAR, seconds = 10)
            assertEquals("$move in another position", 0L, lying)
        }
        // A jog stopped still stops the clock once the last step is a few seconds old.
        val (_, still) = hold(CircuitMove.JOG, CircuitMove.JOG.keys.first().guide, seconds = 10)
        assertTrue("standing on one leg is not jogging: ${still}ms", still <= 2_000L)
    }

    @Test
    fun fullBodyBurnRunsFiveRoundsOfFortyOnTwentyOff() {
        val schedule = CircuitPlanner.build(CircuitProgram.FULL_BODY_BURN, AppSettings())
        assertEquals(25, schedule.size)
        assertEquals(0L, schedule.first().restMs)
        assertTrue(schedule.drop(1).all { it.rest == CircuitRest.GET_READY && it.restMs == 20_000L })
        assertTrue(schedule.all { it.workMs == 40_000L })
        assertEquals(1_480_000L, schedule.sumOf { it.totalMs })
        assertEquals(CircuitMove.JUMPING_JACK, schedule.first().move)
        assertEquals(CircuitMove.HEEL_BRIDGE, schedule.last().move)
        assertEquals(5, schedule.map { it.section }.distinct().size)

        val two = CircuitPlanner.fullBodyBurn(rounds = 2, workSeconds = 30, restSeconds = 15)
        assertEquals(10, two.size)
        assertEquals(10 * 30_000L + 9 * 15_000L, two.sumOf { it.totalMs })
    }

    @Test
    fun lowImpactCardioWarmsUpMarchesBetweenMovesAndCoolsDown() {
        val schedule = CircuitPlanner.build(CircuitProgram.LOW_IMPACT_CARDIO, AppSettings())
        val minutes = schedule.sumOf { it.totalMs } / 60_000.0
        assertTrue("about 26 minutes, was $minutes", minutes in 24.0..28.0)
        assertTrue(schedule.take(5).all { it.rest == CircuitRest.NONE && it.workMs == 30_000L && it.section.mood == MusicMood.ENERGY })
        assertEquals(1, schedule.count { it.rest == CircuitRest.WATER_BREAK })
        // The water break opens the fourth of five circuits.
        val water = schedule.single { it.rest == CircuitRest.WATER_BREAK }
        assertEquals(CircuitMove.HOOK_KNEE_LEFT, water.move)
        assertEquals(40_000L, water.restMs)
        val circuitSteps = schedule.filter { it.section.circuit }
        assertEquals(18, circuitSteps.size)
        assertTrue(circuitSteps.all { it.rest == CircuitRest.MARCH || it.rest == CircuitRest.WATER_BREAK })
        assertTrue(schedule.takeLast(6).all { it.section.mood == MusicMood.CALM && it.rest == CircuitRest.NONE })
        assertEquals(CircuitMove.FORWARD_FOLD, schedule.last().move)
        // The burnout's short moves run at half the work time.
        assertEquals(7, schedule.count { it.workMs == 20_000L })

        val short = CircuitPlanner.lowImpactCardio(circuits = 2, workSeconds = 40, marchSeconds = 20, breakSeconds = 40)
        assertEquals(0, short.count { it.rest == CircuitRest.WATER_BREAK })
        val noBreak = CircuitPlanner.lowImpactCardio(circuits = 5, workSeconds = 40, marchSeconds = 20, breakSeconds = 0)
        assertEquals(0, noBreak.count { it.rest == CircuitRest.WATER_BREAK })
    }

    @Test
    fun backCoreRunsTheTenMovesWithRestsBetween() {
        val schedule = CircuitPlanner.build(CircuitProgram.BACK_CORE, AppSettings())
        assertEquals(CircuitPlanner.backCoreMoves, schedule.map { it.move })
        assertEquals(580_000L, schedule.sumOf { it.totalMs })
        assertTrue(schedule.all { it.move.onFloor })
        val three = CircuitPlanner.build(CircuitProgram.BACK_CORE, AppSettings(backCoreRounds = 3))
        assertEquals(30, three.size)
        assertEquals(10, CircuitPlanner.minutes(CircuitProgram.BACK_CORE, AppSettings()))
        assertEquals(25, CircuitPlanner.minutes(CircuitProgram.FULL_BODY_BURN, AppSettings()))
    }

    @Test
    fun heartHealthMarchesBetweenItsTenMovesAndCoolsDown() {
        val schedule = CircuitPlanner.build(CircuitProgram.HEART_HEALTH, AppSettings())
        assertEquals(CircuitPlanner.heartMoves + CircuitPlanner.heartCoolDown, schedule.map { it.move })
        assertEquals(10, CircuitPlanner.heartMoves.distinct().size)
        // Ten minutes of moves, nine marches of ten seconds and a minute's cool-down.
        assertEquals(750_000L, schedule.sumOf { it.totalMs })
        assertEquals(9, schedule.count { it.rest == CircuitRest.MARCH })
        assertTrue(schedule.none { it.move.onFloor || it.move.sideOn })
        assertTrue(schedule.takeLast(2).all { it.section.mood == MusicMood.CALM && it.rest == CircuitRest.NONE })
        val quick = AppSettings(heartHealthWorkSeconds = 30, heartHealthMarchSeconds = 20)
        assertEquals(10 * 30_000L + 9 * 20_000L + 2 * 15_000L, CircuitPlanner.build(CircuitProgram.HEART_HEALTH, quick).sumOf { it.totalMs })
        assertEquals(9, CircuitPlanner.minutes(CircuitProgram.HEART_HEALTH, quick))
    }

    @Test
    fun logicScoresRepsOnlyWhileWorkingAndEndsTheSession() {
        val schedule = CircuitPlanner.fullBodyBurn(rounds = 1, workSeconds = 20, restSeconds = 10)
        val logic = CircuitLogic(schedule, tolerance, playerCount = 1)
        assertEquals(CircuitStage.WORK, logic.stage)
        var t = 0L
        val events = mutableListOf<CircuitEvent>()
        while (!logic.isComplete && t < 10 * 60_000L) {
            val step = logic.currentStep
            val guide = if (logic.stage == CircuitStage.WORK) KeyCycle.guide(step.move, KeyCycle.at(step.move, logic.stageElapsedMs)) else step.move.keys.first().guide
            logic.advance(frameMs, mapOf(0 to seen(guide)))
            events += logic.consumeEvents()
            t += frameMs
        }
        assertTrue(logic.isComplete)
        assertEquals(schedule.sumOf { it.totalMs }, logic.elapsedMs)
        assertEquals(4, events.count { it is CircuitEvent.ENTER_REST })
        assertTrue("reps were counted: ${logic.totalReps[0]}", logic.totalReps[0] >= 20)
        assertEquals(logic.totalReps[0], events.count { it is CircuitEvent.REP_SCORED })
        assertEquals(1, events.count { it == CircuitEvent.SESSION_COMPLETE })
    }

    @Test
    fun settingsHaveValidDefaultsAndRejectOutOfRangeValues() {
        assertTrue(AppSettings().validationErrors().isEmpty())
        val specs = SettingSpecs.fullBodyBurn + SettingSpecs.lowImpactCardio + SettingSpecs.backCore
        assertEquals(10, specs.size)
        for (spec in specs) {
            assertTrue(spec.key, spec in SettingSpecs.all)
            assertEquals(null, spec.validate(spec.read(AppSettings())))
            assertNotEquals(null, spec.validate(spec.max + spec.step))
        }
        assertTrue(AppSettings(backCoreRounds = 4).validationErrors().isNotEmpty())
    }

    @Test
    fun everyMoveIsTranslated() {
        AppLocale.set(AppLanguage.PERSIAN)
        fun persian(text: String) = text.any { it in '؀'..'ۿ' }
        for (move in CircuitMove.entries) {
            assertTrue("$move title", persian(move.title))
            assertTrue("$move cue", persian(move.cue))
            for (i in 0 until move.stepCount) assertTrue("$move step $i", persian(move.caption(i)))
            assertTrue("$move captions cover its keys", move.keys.all { it.caption in 0 until move.stepCount })
        }
    }
}
