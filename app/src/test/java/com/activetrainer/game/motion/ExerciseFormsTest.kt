package com.activetrainer.game.motion

import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExerciseFormsTest {
    private val tolerance = 15f

    /** The demo figures' standing thigh and shin, one trunk height = 1. */
    private val figureLegs = FixedLegLengths(0.85f, 0.85f)

    @Before
    fun english() = AppLocale.set(AppLanguage.ENGLISH)

    @After
    fun restore() = AppLocale.set(AppLanguage.ENGLISH)

    private fun shows(guide: PoseGuide, target: AngleTarget): Boolean {
        val value = target.angle.measure(guide, figureLegs) ?: return false
        return FormChecker.judge(target, value, tolerance).ok
    }

    /** The demo figures have no fingers yet, so only body angles are compared with them. */
    private fun assertFiguresShowTheirForm(name: String, fullForm: ExerciseForm, guideA: PoseGuide, guideB: PoseGuide) {
        val form = ExerciseForm(fullForm.hold.filterNot { it.angle.handAngle }, fullForm.reps.filterNot { it.target.angle.handAngle })
        for (target in form.hold) {
            assertTrue("$name hold figure misses $target", shows(guideA, target))
        }
        for (check in form.reps) {
            val ok = when {
                check.moment == RepMoment.THROUGHOUT -> shows(guideA, check.target) && shows(guideB, check.target)
                check.side < 0 -> shows(guideA, check.target)
                check.side > 0 -> shows(guideB, check.target)
                else -> shows(guideA, check.target) || shows(guideB, check.target)
            }
            assertTrue("$name figures miss $check", ok)
        }
    }

    @Test
    fun everyWorkoutFigureShowsTheFormItAsksFor() {
        for (exercise in MorningExercise.entries) {
            assertFiguresShowTheirForm(exercise.name, WorkoutForms.forExercise(exercise), exercise.guideA, exercise.guideB)
        }
    }

    @Test
    fun everyDeskFigureShowsTheFormItAsksFor() {
        for (exercise in DeskExercise.entries) {
            assertFiguresShowTheirForm(exercise.name, DeskForms.forExercise(exercise), exercise.guideA, exercise.guideB)
        }
    }

    @Test
    fun holdsAndRepsAreCheckedWhereTheCameraCanSeeThem() {
        val unchecked = MorningExercise.entries.filter { WorkoutForms.forExercise(it) == ExerciseForm.NONE }
        assertEquals(listOf(MorningExercise.CORE_WOODCHOPS), unchecked)
        // The knee, neck, back and leg care moves are seen side-on or lying down, the working hands' arms point at the camera, and a table hides the
        // wrists, so their own counters check them.
        val deskUnchecked = DeskExercise.entries.filter { DeskForms.forExercise(it) == ExerciseForm.NONE }
        assertEquals(DeskExercise.entries.filter { it.phase.program in listOf(ReliefProgram.KNEE, ReliefProgram.BARBER, ReliefProgram.NECK, ReliefProgram.DISC, ReliefProgram.VEINS, ReliefProgram.STRETCH, ReliefProgram.ADVANCED_YOGA) || it == DeskExercise.TABLE_HOOK_PRESS }, deskUnchecked)
        for (exercise in MorningExercise.entries) {
            val form = WorkoutForms.forExercise(exercise)
            val held = exercise.trackingKind == ExerciseTrackingKind.HOLD_STRETCH
            assertTrue(exercise.name, if (held) form.reps.isEmpty() else form.hold.isEmpty())
        }
    }

    @Test
    fun kneeBendCountsTheBendTowardTheCamera() {
        // The thigh points straight at the camera (it looks like a dot) and the shin hangs straight down.
        val leg = Leg(Point(0f, 0f), Point(0f, 0f), Point(0f, 1f))
        assertEquals(90f, BodyAngle.kneeBend(leg, thigh = 1f, shin = 1f)!!, 0.5f)
        // Standing: both segments at full length.
        val standing = Leg(Point(0f, 0f), Point(0f, 1f), Point(0f, 2f))
        assertEquals(180f, BodyAngle.kneeBend(standing, 1f, 1f)!!, 0.5f)
        assertNull(BodyAngle.kneeBend(standing, null, 1f))
    }

    @Test
    fun thighRaiseReadsForwardAndSidewaysLifts() {
        val hip = Point(0f, 0f)
        assertEquals(0f, BodyAngle.thighRaise(Leg(hip, Point(0f, 1f), null), 1f)!!, 0.5f)
        assertEquals(90f, BodyAngle.thighRaise(Leg(hip, Point(0f, 0f), null), 1f)!!, 0.5f)
        assertEquals(90f, BodyAngle.thighRaise(Leg(hip, Point(1f, 0f), null), 1f)!!, 0.5f)
        assertEquals(60f, BodyAngle.thighRaise(Leg(hip, Point(0f, 0.5f), null), 1f)!!, 0.5f)
    }

    @Test
    fun legCalibrationLearnsStandingLengthsAndIgnoresATurnedBody() {
        val calibration = LegCalibration()
        val standing = PoseGuide.REST.toTestPose(200f)
        assertNull(calibration.thigh(true, standing))
        calibration.observe(standing, 33L)
        calibration.observe(WorkoutGuides.SQUAT_DOWN.toTestPose(200f), 33L)
        assertTrue(calibration.ready)
        // The squat's shorter-looking thigh does not replace the standing length.
        assertEquals(0.85f * 200f, calibration.thigh(true, standing)!!, 2f)
        // The same person further away: lengths follow their shoulder width.
        assertEquals(0.85f * 100f, calibration.thigh(true, PoseGuide.REST.toTestPose(100f))!!, 1f)

        // Turned sideways the shoulders look narrow and every leg looks long; such frames are not learned from.
        val turned = LegCalibration()
        val side = standing.copy(right = standing.right.copy(shoulder = Point(standing.left.shoulder.x + 20f, standing.left.shoulder.y)))
        turned.observe(side, 33L)
        assertFalse(turned.ready)
    }

    @Test
    fun repTrackerKeepsThePeakAndTheWorstAndWaitsForTheRepToSettle() {
        val depth = RepCheck(AngleTarget(BodyAngle.LEFT_KNEE, 100f, AngleRule.AT_MOST))
        val trunk = RepCheck(AngleTarget(BodyAngle.TRUNK, 0f), RepMoment.THROUGHOUT)
        val checks = listOf(depth, trunk)
        val tracker = RepFormTracker()
        val stand = PoseGuide.REST.toTestPose()
        val deep = PoseGuide.GODDESS.toTestPose()

        assertNull(tracker.observe(checks, stand, tolerance, null, 100L))
        assertNull(tracker.observe(checks, deep, tolerance, null, 100L))
        // Counted on the way back up; judged once the settle time has passed.
        assertNull(tracker.repCounted(side = 0, settleMs = 300L))
        assertNull(tracker.observe(checks, stand, tolerance, null, 200L))
        val report = tracker.observe(checks, stand, tolerance, null, 200L)
        assertNotNull(report)
        assertTrue(report!!.allOk)

        // A shallow rep with a leaning trunk fails both, each judged at its own moment.
        val leaning = PoseGuide.REST.leaning(-25f).toTestPose()
        tracker.observe(checks, stand, tolerance, null, 100L)
        // One bad reading of the camera is not a lean.
        tracker.observe(checks, leaning, tolerance, null, 100L)
        assertTrue(tracker.wrongNow.allOk)
        repeat(2) { tracker.observe(checks, leaning, tolerance, null, 100L) }
        assertEquals(trunk.target, tracker.wrongNow.worst!!.target)
        tracker.repCounted(0, 0L)
        val shallow = tracker.observe(checks, stand, tolerance, null, 100L)!!
        assertFalse(shallow.allOk)
        assertEquals(AngleVerdict.TOO_LARGE, shallow.results.single { it.target == depth.target }.verdict)
        assertFalse(shallow.results.single { it.target == trunk.target }.ok)
    }

    @Test
    fun alternatingRepsOnlyJudgeTheirOwnSide() {
        val checks = WorkoutForms.forExercise(MorningExercise.SHADOW_BOXING).reps
        val tracker = RepFormTracker()
        val punchLeft = WorkoutGuides.PUNCH_LEFT.toTestPose()
        tracker.observe(checks, punchLeft, tolerance, null, 100L)
        tracker.repCounted(side = -1, settleMs = 0L)
        val report = tracker.observe(checks, punchLeft, tolerance, null, 100L)!!
        assertTrue(report.results.all { it.target.angle.screenLeft == true })
        assertTrue(report.allOk)
    }

    @Test
    fun shallowSquatsDoNotCountAndTheCueSaysWhy() {
        val schedule = listOf(ScheduledWorkoutStep(0, MorningExercise.SQUATS, workMs = 60_000L, restMs = 0L))
        val logic = MorningWorkoutLogic(schedule, tolerance = 0.30f, playerCount = 1, form = FormCheckConfig(15f, mirrored = true))
        val stand = PoseGuide.REST.toGroundedPose(220f)
        // Knees only a little forward: low enough for the rep counter, far from a right angle.
        val shallowGuide = PoseGuide.REST.copy(
            leftLeg = GuideLimb(Point(-0.22f, 0f), Point(-0.25f, 0.60f), Point(-0.28f, 1.45f)),
            rightLeg = GuideLimb(Point(0.22f, 0f), Point(0.25f, 0.60f), Point(0.28f, 1.45f)),
        )
        val shallow = shallowGuide.toGroundedPose(220f)
        val deep = WorkoutGuides.SQUAT_DOWN.toGroundedPose(220f)

        fun rep(low: MotionPose) {
            repeat(3) { logic.advance(300L, mapOf(0 to stand)) }
            repeat(2) { logic.advance(300L, mapOf(0 to low)) }
            repeat(4) { logic.advance(300L, mapOf(0 to stand)) }
        }

        repeat(3) { rep(shallow) }
        assertEquals(0, logic.totalReps[0])
        assertEquals(3, logic.formCoach.judgedReps[0])
        assertEquals(0, logic.formCoach.goodReps[0])
        val cue = logic.lastUpdates[0]!!.cue
        assertTrue(cue, cue.startsWith("Not counted · Bend your"))
        assertTrue(cue, cue.endsWith("(aim 100°)"))

        repeat(2) { rep(deep) }
        assertEquals(2, logic.totalReps[0])
        assertEquals(5, logic.formCoach.judgedReps[0])
        assertEquals(2, logic.formCoach.goodReps[0])
        assertEquals(0.4f, logic.formCoach.goodFormShare!!, 0.001f)
    }

    @Test
    fun aHeldStretchOnlyCountsWithTheRightAngles() {
        val schedule = listOf(ScheduledWorkoutStep(0, MorningExercise.STRETCH_LEFT, workMs = 30_000L, restMs = 0L))
        val logic = MorningWorkoutLogic(schedule, tolerance = 0.30f, playerCount = 1, form = FormCheckConfig(15f, mirrored = true))
        logic.advance(1000L, mapOf(0 to MorningExercise.STRETCH_LEFT.guideA.toTestPose(220f)))
        assertTrue(logic.lastUpdates[0]!!.stretchAligned)

        // Standing upright with the arm overhead: the shape is close, but there is no side bend.
        val noLean = MorningExercise.STRETCH_LEFT.guideA.leaning(10f).toTestPose(220f)
        logic.advance(1000L, mapOf(0 to noLean))
        val update = logic.lastUpdates[0]!!
        assertFalse(update.stretchAligned)
        assertTrue(update.cue, update.cue.startsWith("Lean further to your left"))
    }

    @Test
    fun failedAnglesMarkTheMatchingLimbOnTheFigure() {
        val allGood = LimbMatchStatus(leftArm = true, rightArm = true, leftLeg = true, rightLeg = true, torso = true)
        val bentKnee = FormChecker.judge(AngleTarget(BodyAngle.LEFT_KNEE, 180f, AngleRule.AT_LEAST), 140f, tolerance)
        val goodElbow = FormChecker.judge(AngleTarget(BodyAngle.RIGHT_ELBOW, 180f, AngleRule.AT_LEAST), 175f, tolerance)
        val marked = allGood.with(FormReport(listOf(bentKnee, goodElbow)))
        assertFalse(marked.leftLeg)
        assertTrue(marked.rightArm && marked.leftArm && marked.rightLeg && marked.torso)
        assertEquals(allGood, allGood.with(null))
    }
}
