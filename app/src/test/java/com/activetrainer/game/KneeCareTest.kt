package com.activetrainer.game

import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskExerciseDetector
import com.activetrainer.game.motion.DeskReliefPhase
import com.activetrainer.game.motion.DeskReliefPlanner
import com.activetrainer.game.motion.GuideLimb
import com.activetrainer.game.motion.GuideView
import com.activetrainer.game.motion.KneeCareGuides
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.ReliefProgram
import com.activetrainer.game.motion.floorMotionPose
import com.activetrainer.game.motion.motionPose
import com.activetrainer.game.motion.toTestPose
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.Landmark
import com.activetrainer.pose.PoseLandmarks
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.GameDifficulty
import com.activetrainer.settings.KneeCareDuration
import com.activetrainer.settings.SettingSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KneeCareTest {
    private val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, mirror = false)

    /** The camera's view of someone holding [guide], side-on, as the pose tracker reports it. */
    private fun trackedAs(guide: PoseGuide): TrackedPlayer {
        val landmarks = MutableList(33) { Landmark(0f, 0f, 0f) }
        fun put(index: Int, p: Point) {
            landmarks[index] = Landmark((900f + p.x * 200f) / 1920f, (600f + p.y * 200f) / 1080f, 0.9f)
        }
        fun arm(limb: GuideLimb, shoulder: Int, elbow: Int, wrist: Int) {
            put(shoulder, limb.start); put(elbow, limb.joint); put(wrist, limb.end)
        }
        fun leg(limb: GuideLimb, hip: Int, knee: Int, ankle: Int, foot: Int) {
            put(hip, limb.start); put(knee, limb.joint); put(ankle, limb.end); put(foot, limb.end)
        }
        arm(guide.leftArm, PoseLandmarks.LEFT_SHOULDER, PoseLandmarks.LEFT_ELBOW, PoseLandmarks.LEFT_WRIST)
        arm(guide.rightArm, PoseLandmarks.RIGHT_SHOULDER, PoseLandmarks.RIGHT_ELBOW, PoseLandmarks.RIGHT_WRIST)
        leg(guide.leftLeg, PoseLandmarks.LEFT_HIP, PoseLandmarks.LEFT_KNEE, PoseLandmarks.LEFT_ANKLE, PoseLandmarks.LEFT_FOOT_INDEX)
        leg(guide.rightLeg, PoseLandmarks.RIGHT_HIP, PoseLandmarks.RIGHT_KNEE, PoseLandmarks.RIGHT_ANKLE, PoseLandmarks.RIGHT_FOOT_INDEX)
        return TrackedPlayer(0, landmarks)
    }

    private fun reps(exercise: DeskExercise, poses: List<MotionPose?>): Int {
        val detector = DeskExerciseDetector(exercise)
        return poses.count { detector.update(400L, it, 0.30f).repAdded }
    }

    @Test
    fun kneeSessionsFillEachLengthWithFloorMovesInLyingOrder() {
        for (duration in KneeCareDuration.entries) {
            val schedule = DeskReliefPlanner.buildSchedule(duration, workSeconds = 40, restSeconds = 15)
            assertEquals("Duration mismatch for $duration", duration.minutes * 60_000L, schedule.sumOf { it.totalMs })
            assertEquals(0L, schedule.first().restMs)
            assertTrue(schedule.all { it.exercise.phase.program == ReliefProgram.KNEE })
            assertEquals(setOf(DeskReliefPhase.KNEE_QUADS, DeskReliefPhase.KNEE_HIPS), schedule.map { it.exercise.phase }.toSet())

            // The first set moves from sitting to lying on the back to lying on each side.
            val first = schedule.map { it.exercise }
            assertEquals(DeskExercise.QUAD_SET, first.first())
            val order = listOf(
                DeskExercise.STRAIGHT_LEG_RAISE_RIGHT, DeskExercise.SHORT_ARC_QUAD_RIGHT,
                DeskExercise.BRIDGE, DeskExercise.SIDE_LYING_ABDUCTION_RIGHT, DeskExercise.SIDE_LYING_ABDUCTION_LEFT,
            ).map(first::indexOf)
            assertEquals(order.sorted(), order)

            val singleLeg = DeskExercise.SINGLE_LEG_BRIDGE_RIGHT in first
            assertEquals("single-leg bridges only in longer sessions ($duration)", duration.minutes > 10, singleLeg)
        }
        // The desk break never picks up a knee move.
        val desk = DeskReliefPlanner.buildSchedule(20 * 60, workSeconds = 30, restSeconds = 10)
        assertTrue(desk.none { it.exercise.phase.program == ReliefProgram.KNEE })
    }

    @Test
    fun aBodyLyingOnTheFloorIsReadAndItsBridgesCount() {
        val down = trackedAs(KneeCareGuides.BRIDGE_DOWN)
        val up = trackedAs(KneeCareGuides.BRIDGE_UP)
        // Lying down, the shoulders are not above the hips, so the standing reader sees no one.
        assertNull(down.motionPose(transform, 0.5f))
        assertNull(up.motionPose(transform, 0.5f))

        val lying = down.floorMotionPose(transform, 0.5f)
        assertNotNull(lying)
        assertEquals(200f, lying!!.torsoHeight, 1f)
        val lifted = up.floorMotionPose(transform, 0.5f)
        assertEquals(2, reps(DeskExercise.BRIDGE, listOf(lying, lifted, lying, lifted)))
    }

    @Test
    fun theFarSideHiddenSideOnStillGivesAPose() {
        val player = trackedAs(KneeCareGuides.LEG_RAISE_DOWN)
        val hidden = player.copy(
            landmarks = player.landmarks.mapIndexed { i, l ->
                if (i == PoseLandmarks.RIGHT_SHOULDER || i == PoseLandmarks.RIGHT_HIP) l.copy(visibility = 0.1f) else l
            },
        )
        val pose = hidden.floorMotionPose(transform, 0.5f)
        assertNotNull(pose)
        assertEquals(pose!!.left.shoulder, pose.right.shoulder)
    }

    @Test
    fun legRaisesCountOnlyWithAStraightKnee() {
        val ex = DeskExercise.STRAIGHT_LEG_RAISE_RIGHT
        val down = ex.guideA.toTestPose()
        val up = ex.guideB.toTestPose()
        assertEquals(2, reps(ex, listOf(down, up, down, up)))

        // The foot as high, but reached by bending the knee to about 110 degrees.
        val bentLift = ex.guideB.copy(leftLeg = GuideLimb(Point(0f, 0f), Point(0.35f, -0.85f), Point(1.147f, -0.803f))).toTestPose()
        val detector = DeskExerciseDetector(ex)
        val updates = listOf(down, bentLift, down, bentLift).map { detector.update(400L, it, 0.30f) }
        assertEquals(0, updates.count { it.repAdded })
        assertTrue(updates[1].cue, updates[1].cue.contains("knee straight"))
    }

    @Test
    fun movesCountWhicheverLegTheTrackerCallsLeft() {
        for (ex in listOf(DeskExercise.SHORT_ARC_QUAD_RIGHT, DeskExercise.STRAIGHT_LEG_RAISE_LEFT, DeskExercise.SIDE_LYING_ABDUCTION_RIGHT)) {
            fun MotionPose.swapped() = copy(leftLeg = rightLeg, rightLeg = leftLeg)
            val a = ex.guideA.toTestPose().swapped()
            val b = ex.guideB.toTestPose().swapped()
            assertEquals(ex.name, 2, reps(ex, listOf(a, b, a, b)))
        }
    }

    @Test
    fun theQuadSetHoldsOnlyWithBothLegsLongOnTheFloor() {
        val ex = DeskExercise.QUAD_SET
        assertTrue(ex.trackingKind.holds)
        val detector = DeskExerciseDetector(ex)
        assertTrue(detector.update(400L, KneeCareGuides.LONG_SIT.toTestPose(), 0.30f).stretchAligned)
        assertTrue(detector.update(400L, KneeCareGuides.QUAD_SET_PRESSED.toTestPose(), 0.30f).stretchAligned)
        assertFalse("a knee bent over a roll", detector.update(400L, KneeCareGuides.SHORT_ARC_BENT.toTestPose(), 0.30f).stretchAligned)
        assertFalse("a leg lifted", detector.update(400L, KneeCareGuides.LEG_RAISE_UP.toTestPose(), 0.30f).stretchAligned)
        assertFalse(detector.update(400L, null, 0.30f).stretchAligned)
    }

    @Test
    fun leftLegMovesAreTheMirrorImagesSeenFromTheOtherSide() {
        assertEquals(GuideView.FACING_RIGHT, DeskExercise.STRAIGHT_LEG_RAISE_RIGHT.guideA.view)
        assertEquals(GuideView.FACING_LEFT, DeskExercise.STRAIGHT_LEG_RAISE_LEFT.guideA.view)
        assertEquals(GuideView.FRONT, DeskExercise.SIDE_LYING_ABDUCTION_LEFT.guideA.view)
        assertEquals(-DeskExercise.BRIDGE.guideA.centreShift, DeskExercise.BRIDGE.guideA.mirrored().centreShift, 1e-6f)
    }

    @Test
    fun settingsAndDifficultyTuningValidateCleanlyForKneeCare() {
        val defaults = AppSettings()
        assertEquals(KneeCareDuration.MIN_10, defaults.kneeCareDuration)
        assertEquals(40, defaults.kneeCareWorkSeconds)
        assertEquals(15, defaults.kneeCareRestSeconds)

        val workSpec = SettingSpecs.all.first { it.key == "kneeCareWorkSeconds" }
        assertNull(workSpec.validate(15f))
        assertNull(workSpec.validate(60f))
        assertNotNull(workSpec.validate(65f))
        val restSpec = SettingSpecs.all.first { it.key == "kneeCareRestSeconds" }
        assertNull(restSpec.validate(5f))
        assertNotNull(restSpec.validate(30f))

        val easy = defaults.withDifficulty(GameKind.KNEE_CARE, GameDifficulty.EASY).effectiveFor(GameKind.KNEE_CARE)
        val hard = defaults.withDifficulty(GameKind.KNEE_CARE, GameDifficulty.HARD).effectiveFor(GameKind.KNEE_CARE)
        assertTrue(easy.kneeCareWorkSeconds < defaults.kneeCareWorkSeconds)
        assertTrue(hard.kneeCareWorkSeconds > defaults.kneeCareWorkSeconds)
        assertTrue(easy.kneeCareRestSeconds > defaults.kneeCareRestSeconds)
        assertTrue(hard.kneeCareRestSeconds < defaults.kneeCareRestSeconds)
    }
}
