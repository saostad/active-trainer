package com.activetrainer.game.motion

import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.pose.HandCrop
import com.activetrainer.pose.HandFrame
import com.activetrainer.pose.HandLandmarks
import com.activetrainer.pose.HandMatcher
import com.activetrainer.pose.Landmark
import com.activetrainer.pose.PoseLandmarks
import com.activetrainer.pose.SyntheticHands
import com.activetrainer.pose.TrackedPlayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** A hand of [shape] at each wrist of this pose, as the hand tracker would attach it. */
internal fun MotionPose.withHands(shape: SyntheticHands.Shape): MotionPose {
    fun Arm.withHand(): Arm {
        val wrist = hand ?: return this
        val elbow = elbow ?: return this
        val dx = wrist.x - elbow.x
        val dy = wrist.y - elbow.y
        val found = SyntheticHands.hand(wrist.x, wrist.y, dx, dy, hypot(dx, dy), 1f, 1f, shape)
        return copy(fingers = HandShape(found.points.map { Point(it.x, it.y) }, found.world))
    }
    return copy(left = left.withHand(), right = right.withHand())
}

/** This pose with hands at its wrists shaped like [guide]'s, as the hand tracker would report them. */
internal fun MotionPose.withGuideHands(guide: PoseGuide): MotionPose {
    fun Arm.withHand(hand: GuideHand?): Arm {
        hand ?: return this
        val wrist = this.hand ?: return this
        val elbow = elbow ?: return this
        val dx = wrist.x - elbow.x
        val dy = wrist.y - elbow.y
        val shape = SyntheticHands.Shape(
            curl = hand.knuckleDegrees + hand.joints * GuideHand.JOINT_DEGREES.sum(),
            // The figure's index and little fingers sit 16° apart and fan out 32° more when spread.
            spread = 16f + 32f * hand.spread,
            wristBend = abs(hand.bend),
            knuckles = hand.knuckleDegrees,
        )
        val found = SyntheticHands.hand(wrist.x, wrist.y, dx, dy, hypot(dx, dy), 1f, 1f, shape)
        return copy(fingers = HandShape(found.points.map { Point(it.x, it.y) }, found.world))
    }
    return copy(left = left.withHand(guide.leftHand), right = right.withHand(guide.rightHand))
}

class FingerTrackingTest {
    private val open = SyntheticHands.Shape(curl = 0f, spread = 10f, wristBend = 85f)
    private val curled = SyntheticHands.Shape(curl = 150f, spread = 10f, wristBend = 85f)

    @Before
    fun english() = AppLocale.set(AppLanguage.ENGLISH)

    @After
    fun restore() = AppLocale.set(AppLanguage.ENGLISH)

    private fun armOutPose(shape: SyntheticHands.Shape) =
        MotionPose(
            Arm(Point(0f, 0f), hand = Point(-200f, 0f), elbow = Point(-100f, 0f)),
            Arm(Point(80f, 0f), hand = Point(280f, 0f), elbow = Point(180f, 0f)),
            Point(40f, 200f), 200f,
        ).withHands(shape)

    @Test
    fun fingerCurlTellsAFlatHandFromAFist() {
        val flat = BodyAngle.fingerCurl(SyntheticHands.worldPoints(SyntheticHands.Shape(curl = 0f)))!!
        val half = BodyAngle.fingerCurl(SyntheticHands.worldPoints(SyntheticHands.Shape(curl = 120f)))!!
        val fist = BodyAngle.fingerCurl(SyntheticHands.worldPoints(SyntheticHands.Shape(curl = 240f)))!!
        assertTrue("flat $flat", flat < 25f)
        assertEquals(120f, half, 15f)
        assertTrue("fist $fist", fist > 220f)
        assertNull(BodyAngle.fingerCurl(null))
    }

    @Test
    fun fingerSpreadReadsTheIndexToLittleFingerAngle() {
        assertEquals(10f, BodyAngle.fingerSpread(SyntheticHands.worldPoints(SyntheticHands.Shape(spread = 10f)))!!, 2f)
        assertEquals(50f, BodyAngle.fingerSpread(SyntheticHands.worldPoints(SyntheticHands.Shape(spread = 50f)))!!, 2f)
    }

    @Test
    fun wristBendIsMeasuredAgainstTheForearmEitherWay() {
        val pose = armOutPose(open)
        // Fingers point up from both arms, whichever way each wrist had to bend.
        assertEquals(85f, BodyAngle.LEFT_WRIST.measure(pose)!!, 8f)
        assertEquals(85f, BodyAngle.RIGHT_WRIST.measure(pose)!!, 8f)
        val straight = armOutPose(SyntheticHands.Shape(wristBend = 0f))
        assertTrue(BodyAngle.LEFT_WRIST.measure(straight)!! < 8f)
        assertNull("no hand, no reading", BodyAngle.LEFT_WRIST.measure(armOutPose(open).copy(left = pose.left.copy(fingers = null))))
    }

    @Test
    fun fingerCuesNameTheHandAndWhatToDo() {
        val pose = armOutPose(curled)
        val report = FormChecker.evaluate(CommonTargets.openHands + CommonTargets.wristsBentBack, pose, 15f)
        assertEquals(4, report.results.size)
        val worst = report.worst!!
        assertTrue(worst.target.angle == BodyAngle.LEFT_FINGERS || worst.target.angle == BodyAngle.RIGHT_FINGERS)
        val cue = worst.cue(mirrored = true)
        assertTrue(cue, cue.startsWith("Straighten your") && cue.contains("fingers"))

        val fist = FormChecker.judge(CommonTargets.leftFist, 60f, 15f)
        assertTrue(fist.cue(mirrored = true).startsWith("Close your left hand into a fist"))
        val together = FormChecker.judge(CommonTargets.spreadFingers.first(), 8f, 15f)
        assertTrue(together.cue(mirrored = true).startsWith("Spread your left fingers wider"))
        assertTrue(FormChecker.evaluate(CommonTargets.openHands, armOutPose(open), 15f).allOk)
    }

    @Test
    fun aPrayerHoldNeedsStraightFingersOnlyWhenTheHandsAreSeen() {
        val schedule = listOf(ScheduledDeskStep(0, DeskExercise.WRIST_PRAYER_PRESS, workMs = 30_000L, restMs = 0L))
        val logic = DeskReliefLogic(schedule, tolerance = 0.30f, playerCount = 1, form = FormCheckConfig(15f, mirrored = true))
        assertTrue(logic.formCoach.usesHands)
        val body = DeskExercise.WRIST_PRAYER_PRESS.guideA.toTestPose(220f)

        logic.advance(1000L, mapOf(0 to body))
        assertTrue("hands unseen: the body checks still count", logic.lastUpdates[0]!!.stretchAligned)

        logic.advance(1000L, mapOf(0 to body.withHands(curled)))
        val update = logic.lastUpdates[0]!!
        assertFalse(update.stretchAligned)
        assertTrue(update.cue, update.cue.startsWith("Straighten your") && update.cue.contains("fingers"))

        logic.advance(1000L, mapOf(0 to body.withHands(open)))
        assertTrue(logic.lastUpdates[0]!!.stretchAligned)
    }

    @Test
    fun onlyTheHandExercisesAskForFingers() {
        val handDesk = DeskExercise.entries.filter { DeskForms.forExercise(it).usesHands }
        assertEquals(
            listOf(
                DeskExercise.MEDIAN_NERVE_GLIDE, DeskExercise.WRIST_PRAYER_PRESS, DeskExercise.OVERHEAD_FINGER_DECOMPRESS,
                DeskExercise.HOOK_FIST_GLIDE, DeskExercise.SPREAD_AND_CLASP, DeskExercise.SPIDER_FINGER_PRESS,
            ),
            handDesk,
        )
        assertEquals(listOf(MorningExercise.SHADOW_BOXING), MorningExercise.entries.filter { WorkoutForms.forExercise(it).usesHands })
    }

    private fun body(wristX: Float, elbowX: Float, y: Float = 0.5f, visible: Boolean = true): List<Landmark> =
        MutableList(33) { Landmark(0.5f, 0.5f, 0f) }.apply {
            val v = if (visible) 0.99f else 0.1f
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(0.45f, 0.3f, 0.99f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(0.55f, 0.3f, 0.99f))
            set(PoseLandmarks.LEFT_WRIST, Landmark(wristX, y, v))
            set(PoseLandmarks.LEFT_ELBOW, Landmark(elbowX, y, 0.99f))
            set(PoseLandmarks.RIGHT_WRIST, Landmark(1f - wristX, y, v))
            set(PoseLandmarks.RIGHT_ELBOW, Landmark(1f - elbowX, y, 0.99f))
        }

    @Test
    fun cropsSitPastTheWristAndScaleWithTheForearm() {
        val crop = HandCrop.around(body(0.5f, 0.4f), PoseLandmarks.LEFT_WRIST, PoseLandmarks.LEFT_ELBOW, 1000, 500, 2.4f, 0.5f)!!
        // Forearm 100 px; the crop is 240 px, centred 35 px past the wrist.
        assertEquals(240f, crop.side, 0.01f)
        assertEquals(415f, crop.left, 0.01f)
        assertEquals(130f, crop.top, 0.01f)
        val (x, y) = crop.toFrame(0.5f, 0.5f, 1000, 500)
        assertEquals(0.535f, x, 1e-4f)
        assertEquals(0.5f, y, 1e-4f)

        assertNull("hidden wrist", HandCrop.around(body(0.5f, 0.4f, visible = false), PoseLandmarks.LEFT_WRIST, PoseLandmarks.LEFT_ELBOW, 1000, 500, 2.4f, 0.5f))
        val noElbow = body(0.5f, 0.4f).toMutableList().apply { set(PoseLandmarks.LEFT_ELBOW, Landmark(0.4f, 0.5f, 0.1f)) }
        val fromShoulders = HandCrop.around(noElbow, PoseLandmarks.LEFT_WRIST, PoseLandmarks.LEFT_ELBOW, 1000, 500, 2.4f, 0.5f)!!
        assertEquals(100f * 0.8f * 2.4f, fromShoulders.side, 0.5f) // shoulders 100 px apart
    }

    @Test
    fun handsGoToTheNearestWristOnceAndStrayHandsAreDropped() {
        val a = TrackedPlayer(0, body(0.30f, 0.35f))
        val b = TrackedPlayer(1, body(0.20f, 0.25f, y = 0.8f))
        fun handAt(x: Float, y: Float) = SyntheticHands.hand(x, y, -1f, 0f, 0.05f, 1f, 1f, open)
        val nearA = handAt(0.305f, 0.5f)
        val nearAAgain = handAt(0.31f, 0.5f)
        val nearB = handAt(0.80f, 0.8f) // b's right wrist sits at x = 0.8
        val stray = handAt(0.6f, 0.1f)

        val out = HandMatcher.attach(listOf(a, b), listOf(stray, nearAAgain, nearB, nearA), aspectRatio = 1f)
        assertSame(nearA, out[0].hands[PoseLandmarks.LEFT_WRIST])
        assertNull("the second hand near a's wrist is not given to it too", out[0].hands[PoseLandmarks.RIGHT_WRIST])
        assertSame(nearB, out[1].hands[PoseLandmarks.RIGHT_WRIST])
        assertEquals(1, out[1].hands.size)

        val cleared = HandMatcher.attach(out, emptyList(), 1f)
        assertTrue(cleared.all { it.hands.isEmpty() })
        assertNotNull(HandFrame(0L, listOf(nearA)).hands.first().points.getOrNull(HandLandmarks.PINKY_TIP))
    }
}
