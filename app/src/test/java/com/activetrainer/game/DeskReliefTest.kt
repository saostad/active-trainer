package com.activetrainer.game

import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskExerciseDetector
import com.activetrainer.game.motion.DeskReliefEvent
import com.activetrainer.game.motion.DeskReliefLogic
import com.activetrainer.game.motion.DeskReliefPhase
import com.activetrainer.game.motion.DeskReliefPlanner
import com.activetrainer.game.motion.DeskReliefStage
import com.activetrainer.game.motion.DeskTrackingKind
import com.activetrainer.game.motion.ReliefProgram
import com.activetrainer.game.motion.toTestPose
import com.activetrainer.game.motion.withGuideHands
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.DeskReliefDuration
import com.activetrainer.settings.GameDifficulty
import com.activetrainer.settings.SettingSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskReliefTest {

    @Test
    fun plannerCoversAllFourReliefPhasesAndMatchesExactDurationAcrossAllPresets() {
        for (duration in DeskReliefDuration.entries) {
            val schedule = DeskReliefPlanner.buildSchedule(duration, workSeconds = 30, readySeconds = 5, breakSeconds = 15)
            assertTrue(schedule.isNotEmpty())
            assertEquals(0L, schedule.first().restMs)

            val totalMs = schedule.sumOf { it.totalMs }
            val targetMs = duration.minutes * 60_000L
            assertEquals("Duration mismatch for $duration", targetMs, totalMs)

            val phasesCovered = schedule.map { it.exercise.phase }.toSet()
            val deskPhases = DeskReliefPhase.entries.filter { it.program == ReliefProgram.DESK }.toSet()
            assertEquals("All 4 desk-relief phases must be covered in $duration", deskPhases, phasesCovered)
            assertEquals(DeskExercise.POSTURE_BREATH_RESET, schedule.last().exercise)
        }
    }

    @Test
    fun movesFlowBackToBackWithinABodyAreaAndTheBreathingBreakComesAfterIt() {
        for (duration in DeskReliefDuration.entries) {
            val schedule = DeskReliefPlanner.buildSchedule(duration, workSeconds = 30, readySeconds = 5, breakSeconds = 15)
            for ((before, step) in schedule.zipWithNext()) {
                if (step.breathingBreak) {
                    assertTrue("$duration: a breathing break only where the body area changes", before.exercise.phase != step.exercise.phase)
                } else {
                    assertTrue("$duration: ${step.exercise} gets a short get-ready, not a rest", step.restMs <= 5_000L)
                }
            }
            // A ten-minute or longer session keeps its breaks; the moves are trimmed first and stay long enough to settle in.
            // The five-minute quick break is one round with no breathing break.
            if (duration.minutes >= 10) {
                assertTrue("$duration has breathing breaks", schedule.count { it.breathingBreak } >= 3)
            } else {
                assertTrue("$duration runs straight through", schedule.none { it.breathingBreak })
            }
            assertTrue("$duration: every move lasts 20 s or more", schedule.all { it.workMs >= 20_000L })
            val workShare = schedule.sumOf { it.workMs }.toFloat() / schedule.sumOf { it.totalMs }
            assertTrue("$duration spends most of its time moving (${"%.2f".format(workShare)})", workShare >= 0.8f)
        }

        // In the ten-minute break each area runs straight through: hands, neck, back and hips, with three breaks between.
        val standard = DeskReliefPlanner.buildSchedule(DeskReliefDuration.MIN_10, workSeconds = 30, readySeconds = 5, breakSeconds = 15)
        assertEquals(3, standard.count { it.breathingBreak })
        assertTrue(standard.filter { it.breathingBreak }.all { it.restMs == 15_000L })

        // With the break off, every pause is a get-ready.
        val noBreaks = DeskReliefPlanner.buildSchedule(DeskReliefDuration.MIN_10, workSeconds = 30, readySeconds = 5, breakSeconds = 0)
        assertTrue(noBreaks.none { it.breathingBreak })
        assertTrue(noBreaks.drop(1).all { it.restMs == 5_000L })
    }

    @Test
    fun everyRepExerciseDetectorScoresCleanlyFromItsOwnGuides() {
        val repExercises = DeskExercise.entries.filter { !it.trackingKind.holds }
        assertTrue(repExercises.isNotEmpty())
        for (ex in repExercises) {
            val detector = DeskExerciseDetector(ex)
            val poseA = ex.guideA.toTestPose().withGuideHands(ex.guideA)
            val poseB = ex.guideB.toTestPose().withGuideHands(ex.guideB)
            var reps = 0
            repeat(3) {
                if (detector.update(350L, poseA, 0.30f).repAdded) reps++
                if (detector.update(350L, poseB, 0.30f).repAdded) reps++
            }
            assertTrue("Expected ${ex.name} (${ex.trackingKind}) to score >= 2 reps, got $reps", reps >= 2)
        }
    }

    @Test
    fun hookToFistCountsOnTheKnucklesAndNeedsTrackedFingers() {
        val ex = DeskExercise.HOOK_FIST_GLIDE
        val hook = ex.guideA.toTestPose().withGuideHands(ex.guideA)
        val fist = ex.guideB.toTestPose().withGuideHands(ex.guideB)

        // Hook, fist, hook, fist: two reps.
        val detector = DeskExerciseDetector(ex)
        val reps = listOf(hook, fist, hook, fist).count { detector.update(400L, it, 0.30f).repAdded }
        assertEquals(2, reps)

        // A fist held still never counts again.
        val held = DeskExerciseDetector(ex)
        assertEquals(0, List(4) { fist }.count { held.update(400L, it, 0.30f).repAdded })

        // The arms alone cannot tell a hook from a fist.
        val unseen = DeskExerciseDetector(ex)
        val noHands = listOf(ex.guideA.toTestPose(), ex.guideB.toTestPose(), ex.guideA.toTestPose(), ex.guideB.toTestPose())
        assertEquals(0, noHands.count { unseen.update(400L, it, 0.30f).repAdded })

        // With finger tracking off in Settings, the cue says so rather than asking for hands.
        val off = DeskExerciseDetector(ex).update(400L, hook, 0.30f, fingersTracked = false)
        assertFalse(off.repAdded)
        assertTrue(off.cue, off.cue.contains("Track fingers"))
    }

    @Test
    fun spreadAndClaspCountsWhenTheHandsMeet() {
        val ex = DeskExercise.SPREAD_AND_CLASP
        val spread = ex.guideA.toTestPose()
        val clasped = ex.guideB.toTestPose()
        val detector = DeskExerciseDetector(ex)
        assertEquals(2, listOf(spread, clasped, spread, clasped).count { detector.update(400L, it, 0.30f).repAdded })

        // Hands that never come together count nothing.
        val apart = DeskExerciseDetector(ex)
        assertEquals(0, List(4) { spread }.count { apart.update(400L, it, 0.30f).repAdded })
    }

    @Test
    fun everyHoldStretchAlignsToItsOwnGuideAndRejectsNeutralMismatch() {
        val holdExercises = DeskExercise.entries.filter { it.trackingKind == DeskTrackingKind.HOLD_RELEASE }
        assertTrue(holdExercises.isNotEmpty())
        for (ex in holdExercises) {
            val detector = DeskExerciseDetector(ex)
            val aligned = detector.update(500L, ex.guideA.toTestPose(), 0.30f)
            assertTrue("Expected ${ex.name} to align on its own guide", aligned.stretchAligned)
            assertFalse(aligned.repAdded)
        }
    }

    @Test
    fun fullSessionAdvancesThroughAllStagesAndCompletesCleanly() {
        val schedule = DeskReliefPlanner.buildSchedule(DeskReliefDuration.MIN_5, workSeconds = 20, readySeconds = 5, breakSeconds = 15)
        val logic = DeskReliefLogic(schedule, tolerance = 0.30f, playerCount = 1)
        assertEquals(DeskReliefStage.WORK, logic.stage)

        val events = mutableListOf<DeskReliefEvent>()
        var toggle = false
        var safety = 0
        while (!logic.isComplete && safety++ < 2000) {
            val ex = logic.currentStep.exercise
            val pose = if (ex.trackingKind == DeskTrackingKind.HOLD_RELEASE) {
                ex.guideA.toTestPose()
            } else {
                toggle = !toggle
                if (toggle) ex.guideA.toTestPose() else ex.guideB.toTestPose()
            }
            logic.advance(400L, mapOf(0 to pose))
            events += logic.consumeEvents()
        }

        assertTrue("Session should complete", logic.isComplete)
        assertTrue("Should score mobility reps", logic.totalReps[0] > 0)
        assertTrue("Should accumulate hold stretch seconds", logic.holdSeconds[0] > 0)
        assertTrue(events.any { it is DeskReliefEvent.REP_SCORED })
        assertTrue(events.any { it == DeskReliefEvent.ENTER_REST })
        assertTrue(events.any { it == DeskReliefEvent.ENTER_WORK })
        assertTrue(events.any { it == DeskReliefEvent.SESSION_COMPLETE })
    }

    @Test
    fun settingsAndDifficultyTuningValidateCleanlyForDeskRelief() {
        assertTrue(GameKind.entries.contains(GameKind.DESK_RELIEF))
        val defaults = AppSettings()
        assertEquals(DeskReliefDuration.MIN_10, defaults.deskReliefDuration)
        assertEquals(30, defaults.deskReliefWorkSeconds)
        assertEquals(5, defaults.deskReliefReadySeconds)
        assertEquals(15, defaults.deskReliefBreakSeconds)

        val workSpec = SettingSpecs.all.first { it.key == "deskReliefWorkSeconds" }
        assertNull(workSpec.validate(15f))
        assertNull(workSpec.validate(60f))
        assertNotNull(workSpec.validate(65f))

        val readySpec = SettingSpecs.all.first { it.key == "deskReliefReadySeconds" }
        assertNull(readySpec.validate(3f))
        assertNull(readySpec.validate(15f))
        assertNotNull(readySpec.validate(2f))
        assertNotNull(readySpec.validate(20f))

        val breakSpec = SettingSpecs.all.first { it.key == "deskReliefBreakSeconds" }
        assertNull(breakSpec.validate(0f))
        assertNull(breakSpec.validate(30f))
        assertNotNull(breakSpec.validate(35f))

        val easy = defaults.withDifficulty(GameKind.DESK_RELIEF, GameDifficulty.EASY).effectiveFor(GameKind.DESK_RELIEF)
        val hard = defaults.withDifficulty(GameKind.DESK_RELIEF, GameDifficulty.HARD).effectiveFor(GameKind.DESK_RELIEF)
        assertTrue(easy.deskReliefWorkSeconds < defaults.deskReliefWorkSeconds)
        assertTrue(hard.deskReliefWorkSeconds > defaults.deskReliefWorkSeconds)
        assertTrue(easy.deskReliefReadySeconds > defaults.deskReliefReadySeconds)
        assertTrue(hard.deskReliefReadySeconds < defaults.deskReliefReadySeconds)
        assertTrue(easy.deskReliefBreakSeconds > defaults.deskReliefBreakSeconds)
        assertTrue(hard.deskReliefBreakSeconds < defaults.deskReliefBreakSeconds)
        assertTrue(easy.poseTolerancePercent > defaults.poseTolerancePercent)
        assertTrue(hard.poseTolerancePercent < defaults.poseTolerancePercent)
    }
}
