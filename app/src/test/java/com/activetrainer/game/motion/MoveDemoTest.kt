package com.activetrainer.game.motion

import com.activetrainer.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveDemoTest {
    @Test
    fun theNextMoveIsNeverTheOneOnTheCardAlready() {
        val workout = MorningWorkoutLogic(
            listOf(
                ScheduledWorkoutStep(0, MorningExercise.SQUATS, 2000, 0),
                ScheduledWorkoutStep(1, MorningExercise.JUMPING_JACKS, 4000, 1000),
            ), 0.3f, 1,
        )
        val desk = DeskReliefLogic(
            listOf(
                ScheduledDeskStep(0, DeskExercise.MEDIAN_NERVE_GLIDE, 2000, 0),
                ScheduledDeskStep(1, DeskExercise.HOOK_FIST_GLIDE, 4000, 1000, breathingBreak = true),
            ), 0.3f, 1,
        )
        val steps = CircuitPlanner.build(CircuitProgram.FULL_BODY_BURN, AppSettings()).take(2)
        val circuit = CircuitLogic(steps, 0.3f, 1)
        fun checkNext() {
            assertSame(MorningExercise.JUMPING_JACKS, workout.nextStep?.exercise)
            assertSame(DeskExercise.HOOK_FIST_GLIDE, desk.nextStep?.exercise)
            assertSame(steps[1], circuit.nextStep)
        }
        checkNext()
        // The rest before a move already shows that move on the card, so what follows it is the one after.
        workout.advance(2000, emptyMap())
        desk.advance(2000, emptyMap())
        circuit.advance(steps[0].workMs, emptyMap())
        assertSame(WorkoutStage.REST, workout.stage)
        assertSame(MorningExercise.JUMPING_JACKS, workout.currentStep.exercise)
        assertNull(workout.nextStep)
        assertNull(desk.nextStep)
        assertNull(circuit.nextStep)
    }

    @Test
    fun previewsFollowTheNamedMovesTimingDirectionAndHandFocus() {
        val squat = MorningExercise.SQUATS
        val hold = AppSettings().workoutDemoHoldMs.toLong()
        val out = squat.demoAt(hold + squat.tempoMs / 2, hold)
        val back = squat.demoAt(2 * hold + squat.tempoMs * 3 / 2, hold)
        assertEquals(squat.title, out.title)
        assertEquals(squat.guideA, out.from.drawn())
        assertEquals(squat.guideB, back.from.drawn())
        assertEquals(0.5f, out.blend, 0.001f)
        assertEquals(0.5f, back.blend, 0.001f)
        val fingers = DeskExercise.HOOK_FIST_GLIDE
        // A hand move plays its close-up loop, so its next-up preview shows the same hands as the lesson.
        val loop = requireNotNull(HandDemos.of(fingers, 1_000L))
        val demo = fingers.demoAt(loop.moveStart(1) + loop.stop(1).moveMs + 10L, 1_000L)
        assertSame(loop, demo.handDemo)
        assertEquals(HandGuides.FIST_HANDS, demo.from)
        val jumping = MorningExercise.JUMPING_JACKS
        assertEquals("jumping-jacks", jumping.demoAt(0, hold).clip)
        assertEquals(0.5f, jumping.demoAt(jumping.tempoMs, hold).clipCycles, 0f)
        for (pose in YogaPose.entries) assertEquals(pose.guide, pose.demo().from.drawn())
    }

    /** The pose alone, without the footing the figure stands it on. */
    private fun PoseGuide.drawn() = copy(stance = null)

    @Test
    fun multiKeyPreviewsReachEachKeyAndLoop() {
        val move = CircuitMove.SQUAT_KNEE_TO_ELBOW
        var time = 0L
        for ((index, key) in move.keys.withIndex()) {
            assertEquals(key.guide.asShown(), move.demoAt(time).from.drawn())
            val sample = move.demoAt(time + move.holdMsAt(index) + move.moveMs / 2)
            assertTrue(sample.blend in 0.49f..0.51f)
            assertEquals(move.keys[(index + 1) % move.keys.size].guide.asShown(), sample.to.drawn())
            time += move.holdMsAt(index) + move.moveMs
        }
        assertEquals(move.keys.first().guide.asShown(), move.demoAt(time).from.drawn())
    }
}
