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

class FormAnglesTest {
    private val tolerance = 15f
    private val mirrored = FormCheckConfig(tolerance, mirrored = true)

    @Before
    fun english() = AppLocale.set(AppLanguage.ENGLISH)

    @After
    fun restore() = AppLocale.set(AppLanguage.ENGLISH)

    @Test
    fun measuresJointAnglesArmRaiseAndLean() {
        assertEquals(90f, BodyAngle.jointAngle(Point(0f, -1f), Point(0f, 0f), Point(1f, 0f))!!, 0.01f)
        assertEquals(180f, BodyAngle.jointAngle(Point(0f, -1f), Point(0f, 0f), Point(0f, 1f))!!, 0.01f)
        assertNull(BodyAngle.jointAngle(Point(0f, 0f), null, Point(1f, 1f)))

        val shoulder = Point(0f, 0f)
        val hip = Point(0f, 100f)
        assertEquals(0f, BodyAngle.armRaise(shoulder, Point(0f, 50f), hip)!!, 0.01f)
        assertEquals(90f, BodyAngle.armRaise(shoulder, Point(-50f, 0f), hip)!!, 0.01f)
        assertEquals(180f, BodyAngle.armRaise(shoulder, Point(0f, -50f), hip)!!, 0.01f)

        // Shoulders over to the screen's left of the hips read as a negative lean.
        assertTrue(BodyAngle.trunkLean(Point(-20f, 0f), Point(0f, 100f))!! < 0f)
        assertEquals(0f, BodyAngle.trunkLean(Point(0f, 0f), Point(0f, 100f))!!, 0.01f)
    }

    @Test
    fun judgesEachRuleAgainstTheTolerance() {
        val near = AngleTarget(BodyAngle.LEFT_KNEE, 100f)
        assertTrue(FormChecker.judge(near, 112f, tolerance).ok)
        assertEquals(AngleVerdict.TOO_LARGE, FormChecker.judge(near, 130f, tolerance).verdict)
        assertEquals(AngleVerdict.TOO_SMALL, FormChecker.judge(near, 70f, tolerance).verdict)

        val straight = AngleTarget(BodyAngle.LEFT_KNEE, 180f, AngleRule.AT_LEAST)
        assertTrue(FormChecker.judge(straight, 170f, tolerance).ok)
        assertEquals(AngleVerdict.TOO_SMALL, FormChecker.judge(straight, 150f, tolerance).verdict)

        val deep = AngleTarget(BodyAngle.LEFT_KNEE, 90f, AngleRule.AT_MOST)
        assertTrue(FormChecker.judge(deep, 40f, tolerance).ok)
        assertFalse(FormChecker.judge(deep, 120f, tolerance).ok)

        // A lean to the screen's left is judged by how far it goes that way, whichever sign it has.
        val leanLeft = AngleTarget(BodyAngle.TRUNK, -30f, AngleRule.AT_LEAST, toleranceScale = 0.5f)
        assertTrue(FormChecker.judge(leanLeft, -35f, tolerance).ok)
        assertEquals(AngleVerdict.TOO_SMALL, FormChecker.judge(leanLeft, -10f, tolerance).verdict)
        assertFalse(FormChecker.judge(leanLeft, 30f, tolerance).ok)
    }

    @Test
    fun scoreFallsFromOneToZeroOutsideTheTolerance() {
        val target = AngleTarget(BodyAngle.LEFT_KNEE, 100f)
        assertEquals(1f, FormChecker.judge(target, 110f, tolerance).score, 0.001f)
        assertEquals(0.5f, FormChecker.judge(target, 130f, tolerance).score, 0.001f)
        assertEquals(0f, FormChecker.judge(target, 160f, tolerance).score, 0.001f)
    }

    @Test
    fun everyDemoFigureShowsTheFormItAsksFor() {
        for (pose in YogaPose.entries) {
            val targets = YogaFormTargets.forPose(pose)
            assertTrue("${pose.name} has angle targets", targets.isNotEmpty())
            for (target in targets) {
                val shown = target.angle.measure(pose.guide)!!
                assertTrue(
                    "${pose.name} figure shows ${target.angle} at $shown°, target ${target.target}° ${target.rule}",
                    FormChecker.judge(target, shown, tolerance).ok,
                )
            }
            val report = FormChecker.evaluate(targets, pose.guide.toTestPose(), tolerance)
            assertEquals(pose.name, targets.size, report.results.size)
            assertTrue(pose.name, report.allOk)
        }
    }

    @Test
    fun rightSidePosesMirrorTheLeftTargets() {
        val left = YogaFormTargets.forPose(YogaPose.TRIANGLE_LEFT)
        val right = YogaFormTargets.forPose(YogaPose.TRIANGLE_RIGHT)
        assertEquals(left.size, right.size)
        assertEquals(-40f, left.single { it.angle == BodyAngle.TRUNK }.target)
        assertEquals(40f, right.single { it.angle == BodyAngle.TRUNK }.target)
        assertEquals(
            YogaFormTargets.forPose(YogaPose.TREE_LEFT).first { it.rule == AngleRule.AT_MOST }.angle,
            BodyAngle.LEFT_KNEE,
        )
        assertEquals(
            YogaFormTargets.forPose(YogaPose.TREE_RIGHT).first { it.rule == AngleRule.AT_MOST }.angle,
            BodyAngle.RIGHT_KNEE,
        )
    }

    @Test
    fun straightFrontKneeInWarriorTwoGetsAKneeCueWithTheAngle() {
        val pose = YogaPose.WARRIOR_TWO_LEFT
        val good = pose.guide.toTestPose()
        val goodFeedback = YogaFormCoach.coach(pose, good, 0.3f, mirrored)
        assertTrue(goodFeedback.aligned)

        // Straighten the front knee: the thigh keeps its direction, the shin swings out in line with it.
        val leg = good.leftLeg!!
        val knee = leg.knee!!
        val straightAnkle = Point(knee.x + (knee.x - leg.hip.x) * 0.9f, knee.y + (knee.y - leg.hip.y) * 0.9f)
        val straight = good.copy(leftLeg = leg.copy(ankle = straightAnkle, foot = straightAnkle))
        val feedback = YogaFormCoach.coach(pose, straight, 0.3f, mirrored)

        assertFalse(feedback.aligned)
        val worst = feedback.form.worst
        assertNotNull(worst)
        assertEquals(BodyAngle.LEFT_KNEE, worst!!.target.angle)
        assertEquals(AngleVerdict.TOO_LARGE, worst.verdict)
        assertTrue(feedback.coachingCue, feedback.coachingCue.startsWith("Bend your left knee more · 180°"))
        assertTrue(feedback.coachingCue, feedback.coachingCue.endsWith("(aim 100°)"))
        // Without mirroring, the screen's left side is the user's right.
        assertTrue(worst.cue(mirrored = false).startsWith("Bend your right knee more"))
    }

    @Test
    fun hiddenJointsAreLeftOutInsteadOfFailing() {
        val pose = YogaPose.WARRIOR_TWO_LEFT
        val good = pose.guide.toTestPose()
        val hiddenAnkle = good.copy(leftLeg = good.leftLeg!!.copy(ankle = null, foot = null))
        val report = FormChecker.evaluate(YogaFormTargets.forPose(pose), hiddenAnkle, tolerance)
        assertTrue(report.results.none { it.target.angle == BodyAngle.LEFT_KNEE })
        assertTrue(report.allOk)
        assertEquals(FormReport.EMPTY, FormChecker.evaluate(YogaFormTargets.forPose(pose), null, tolerance))
    }

    @Test
    fun cuesSpeakPersian() {
        AppLocale.set(AppLanguage.PERSIAN)
        val result = FormChecker.judge(AngleTarget(BodyAngle.LEFT_KNEE, 100f), 140f, tolerance)
        val cue = result.cue(mirrored = true)
        assertTrue(cue, cue.startsWith("زانوی چپ را بیشتر خم کنید"))
        assertTrue(cue, cue.contains("هدف ۱۰۰°"))
    }
}
