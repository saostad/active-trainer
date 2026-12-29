package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.ColorUtils
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.FigureRenderer
import com.activetrainer.game.figure.HandCloseUp
import com.activetrainer.game.figure.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal data class LimbMatchStatus(
    val leftArm: Boolean,
    val rightArm: Boolean,
    val leftLeg: Boolean,
    val rightLeg: Boolean,
    val torso: Boolean,
) {
    val matchedCount: Int
        get() = (if (leftArm) 1 else 0) + (if (rightArm) 1 else 0) +
            (if (leftLeg) 1 else 0) + (if (rightLeg) 1 else 0) + (if (torso) 1 else 0)
    val ratio: Float get() = matchedCount / 5f
    val allMatched: Boolean get() = leftArm && rightArm && leftLeg && rightLeg && torso
}

/** A part of the body a hand can rest on or reach for, seen from the arm it belongs to. */
internal enum class Hold { HEAD, SAME_KNEE, OTHER_KNEE, SAME_ANKLE, OTHER_FOOT, HIPS }

/**
 * Where an arm really goes when its flat drawing cannot say, as (out from the body's middle, up, ahead), so it reads the
 * same for either arm. Demonstrations only; the form checks look at the drawing.
 */
internal sealed interface ArmAim {
    /** The upper arm and the forearm point these ways. */
    data class Along(val upper: Vec3, val lower: Vec3) : ArmAim

    /** The wrist rests [offset] metres from [on] (from the head as it is turned), the elbow pointing [elbow] from the chest. */
    data class Holding(val on: Hold, val offset: Vec3, val elbow: Vec3) : ArmAim
}

/**
 * One arm or leg of a demo pose: shoulder or hip, elbow or knee, wrist or ankle. Seen from the front, a segment drawn
 * shorter than its full length points toward the viewer, unless [upperBack] or [lowerBack] sends it away: a thigh
 * reaching back in a reverse lunge, hands behind the head, a heel kicked up behind.
 */
internal data class GuideLimb(
    val start: Point,
    val joint: Point,
    val end: Point,
    val upperBack: Boolean = false,
    val lowerBack: Boolean = false,
    val lowerForward: Boolean = false,
    val aim: ArmAim? = null,
) {
    /** Translate the entire limb when the torso moves its shoulder. */
    fun movedTo(p: Point) = copy(
        start = p,
        joint = Point(joint.x + p.x - start.x, joint.y + p.y - start.y),
        end = Point(end.x + p.x - start.x, end.y + p.y - start.y),
    )

    fun mirrored() = GuideLimb(start.mirrored(), joint.mirrored(), end.mirrored(), upperBack, lowerBack, lowerForward, aim)

    fun lerp(to: GuideLimb, t: Float): GuideLimb {
        val near = if (t < 0.5f) this else to
        return GuideLimb(start.lerp(to.start, t), joint.lerp(to.joint, t), end.lerp(to.end, t), near.upperBack, near.lowerBack, near.lowerForward, near.aim)
    }

    fun matches(start: Point, joint: Point?, end: Point?, tolerance: Float): Boolean {
        if (joint == null || end == null) return false
        return direction(this.start, this.joint, start, joint, tolerance) &&
            direction(this.joint, this.end, joint, end, tolerance)
    }

    /**
     * Forgiving stretch limb check: matches both anatomical segments when straight, or accepts
     * overall [start]->[end] direction with a gentle elbow/knee bend, and can tolerate an
     * out-of-frame wrist/ankle when [allowMissingEnd] is true.
     */
    internal fun matchesStretch(
        start: Point,
        joint: Point?,
        end: Point?,
        tolerance: Float,
        allowMissingEnd: Boolean = false,
    ): Boolean {
        if (joint == null) return false
        val upperOk = direction(this.start, this.joint, start, joint, tolerance)
        if (end == null) return allowMissingEnd && upperOk
        if (upperOk && direction(this.joint, this.end, joint, end, tolerance)) return true
        val overallOk = direction(this.start, this.end, start, end, tolerance * 0.92f)
        val relaxed = (tolerance * 1.35f).coerceAtMost(1.15f)
        return overallOk && (
            direction(this.start, this.joint, start, joint, relaxed) ||
                direction(this.joint, this.end, joint, end, relaxed)
            )
    }

    private fun direction(a: Point, b: Point, actualA: Point, actualB: Point, tolerance: Float): Boolean {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val ax = actualB.x - actualA.x
        val ay = actualB.y - actualA.y
        val expectedLength = hypot(dx, dy)
        val actualLength = hypot(ax, ay)
        return expectedLength > 1e-4f &&
            actualLength > 1e-4f &&
            hypot(dx / expectedLength - ax / actualLength, dy / expectedLength - ay / actualLength) <= tolerance
    }
}

/** Which way the camera looks at a demo pose. */
internal enum class GuideView {
    /** The figure faces the viewer. */
    FRONT,

    /** The figure is seen side-on, its front toward the screen's right; its right side is nearest the viewer. */
    FACING_RIGHT,

    /** Side-on with its front toward the screen's left; its left side is nearest the viewer. */
    FACING_LEFT;

    val mirrored: GuideView
        get() = when (this) {
            FRONT -> FRONT
            FACING_RIGHT -> FACING_LEFT
            FACING_LEFT -> FACING_RIGHT
        }
}

/**
 * A demo pose: where each limb is drawn, in body units around the hip centre (y down). [leftHand] and [rightHand],
 * on the screen-left and screen-right arms, shape the 3D figure's hands; null leaves a hand as the arm carries it.
 *
 * In a side [view] the limbs are drawn in profile: the screen-left limbs are the figure's right side, nearest the
 * viewer when it faces right. [centreShift] moves the drawing that many body units toward the screen's left, so a
 * figure lying or sitting with its legs out is centred on its stage rather than on its hips.
 */
internal data class PoseGuide(
    val leftArm: GuideLimb,
    val rightArm: GuideLimb,
    val leftLeg: GuideLimb,
    val rightLeg: GuideLimb,
    val leftHand: GuideHand? = null,
    val rightHand: GuideHand? = null,
    val view: GuideView = GuideView.FRONT,
    val centreShift: Float = 0f,
    /**
     * Optional pelvis pitch in degrees forward from upright (+90 prone, -90 supine, +105 deep forward fold).
     * When set, the pelvis holds this angle (keeping hips & feet grounded in crunches and back extensions)
     * while the spine curves smoothly toward the shoulders.
     */
    val pelvisPitch: Float? = null,
    /** Spine twist in degrees around the trunk axis (positive turns chest toward screen-right). */
    val torsoYaw: Float = 0f,
    /** Degrees the pelvis turns around the trunk under shoulders that stay where they are, the same way as [torsoYaw]. */
    val hipTurn: Float = 0f,
    /** Forward hip-hinge pitch in degrees for front-view squats, chair, and lunges (visible in 3/4 perspective). */
    val torsoPitch: Float = 0f,
    /** Side-to-side head tilt in degrees (positive tilts ear toward screen-right shoulder). */
    val headTilt: Float = 0f,
    /** Head turn in degrees (positive looks toward screen-right). */
    val headYaw: Float = 0f,
    /** Head nod in degrees (positive tucks chin toward chest, negative lifts chin). */
    val headPitch: Float = 0f,
    /** Clavicle elevation in degrees (positive shrugs shoulders up, negative presses them down). */
    val shoulderLift: Float = 0f,
    val leftFoot: FootPose = FootPose.AUTO,
    val rightFoot: FootPose = FootPose.AUTO,
    val motion: BodyMotion? = null,
    /**
     * The pose whose feet this one stands on: they stay on the floor there, and a foot moves only when this pose steps
     * or lifts it. Demonstrations only; the form checks never look at it.
     */
    val stance: PoseGuide? = null,
    /** What the figure leans on, drawn with it. */
    val prop: StageProp? = null,
    /** Degrees the spine bends sideways over still hips, positive toward the screen-right arm. For poses drawn side-on. */
    val sideBend: Float = 0f,
    /** Degrees the camera looks down from higher up, for arms and legs that move along the floor. */
    val above: Float = 0f,
    /** Seen from the side but upright, so it needs a standing body's room. */
    val upright: Boolean = false,
) {
    fun mirrored() = PoseGuide(
        rightArm.mirrored(), leftArm.mirrored(), rightLeg.mirrored(), leftLeg.mirrored(),
        rightHand?.mirrored(), leftHand?.mirrored(), view.mirrored, -centreShift,
        pelvisPitch = pelvisPitch,
        torsoYaw = -torsoYaw,
        hipTurn = -hipTurn,
        torsoPitch = torsoPitch,
        headTilt = -headTilt,
        headYaw = -headYaw,
        headPitch = headPitch,
        shoulderLift = shoulderLift,
        leftFoot = rightFoot,
        rightFoot = leftFoot,
        motion = motion?.mirrored(),
        prop = prop?.mirrored(),
        sideBend = -sideBend,
        above = above,
        upright = upright,
    )

    fun lerp(to: PoseGuide, t: Float): PoseGuide = PoseGuide(
        leftArm.lerp(to.leftArm, t),
        rightArm.lerp(to.rightArm, t),
        leftLeg.lerp(to.leftLeg, t),
        rightLeg.lerp(to.rightLeg, t),
        lerpHand(leftHand, to.leftHand, t),
        lerpHand(rightHand, to.rightHand, t),
        if (t < 0.5f) view else to.view,
        centreShift + (to.centreShift - centreShift) * t,
        pelvisPitch = lerpNullable(pelvisPitch, to.pelvisPitch, t),
        torsoYaw = torsoYaw + (to.torsoYaw - torsoYaw) * t,
        hipTurn = hipTurn + (to.hipTurn - hipTurn) * t,
        torsoPitch = torsoPitch + (to.torsoPitch - torsoPitch) * t,
        headTilt = headTilt + (to.headTilt - headTilt) * t,
        headYaw = headYaw + (to.headYaw - headYaw) * t,
        headPitch = headPitch + (to.headPitch - headPitch) * t,
        shoulderLift = shoulderLift + (to.shoulderLift - shoulderLift) * t,
        leftFoot = if (t < 0.5f) leftFoot else to.leftFoot,
        rightFoot = if (t < 0.5f) rightFoot else to.rightFoot,
        prop = prop ?: to.prop,
        sideBend = sideBend + (to.sideBend - sideBend) * t,
        above = above + (to.above - above) * t,
        upright = upright || to.upright,
    )

    /**
     * The whole body turned [degrees] around the hip centre, clockwise on screen: 90 lays a standing pose on its
     * side with the head to the screen's right.
     */
    fun rotated(degrees: Float): PoseGuide {
        val cx = (leftLeg.start.x + rightLeg.start.x) / 2f
        val cy = (leftLeg.start.y + rightLeg.start.y) / 2f
        val rad = Math.toRadians(degrees.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        fun Point.turn() = Point(cx + (x - cx) * cos - (y - cy) * sin, cy + (x - cx) * sin + (y - cy) * cos)
        fun GuideLimb.turn() = copy(start = start.turn(), joint = joint.turn(), end = end.turn())
        return copy(
            leftArm = leftArm.turn(),
            rightArm = rightArm.turn(),
            leftLeg = leftLeg.turn(),
            rightLeg = rightLeg.turn(),
            leftHand = leftHand?.leaning(degrees),
            rightHand = rightHand?.leaning(degrees),
        )
    }

    /** The same pose with both hands held as [hand], the screen-right one mirrored. */
    fun withHands(hand: GuideHand) = copy(leftHand = hand, rightHand = hand.mirrored())

    /** The same pose with both hands held identically (useful in side views where both palms face the same front/back direction). */
    fun withSameHands(hand: GuideHand) = copy(leftHand = hand, rightHand = hand)

    /** The same pose with both feet set to [foot]. */
    fun withFeet(foot: FootPose) = copy(leftFoot = foot, rightFoot = foot)

    private fun lerpHand(from: GuideHand?, to: GuideHand?, t: Float): GuideHand? = when {
        from != null && to != null -> from.lerp(to, t)
        t < 0.5f -> from
        else -> to
    }

    private fun lerpNullable(from: Float?, to: Float?, t: Float): Float? = when {
        from != null && to != null -> from + (to - from) * t
        t < 0.5f -> from
        else -> to
    }

    /**
     * Tilts the upper body (shoulders and arms) sideways around the hip centre by [degrees]; negative leans toward the
     * screen's left. Used for side bends and Triangle, where the trunk itself leans.
     */
    fun leaning(degrees: Float): PoseGuide {
        val cx = (leftLeg.start.x + rightLeg.start.x) / 2f
        val cy = (leftLeg.start.y + rightLeg.start.y) / 2f
        val rad = Math.toRadians(degrees.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        // Rotating (0, -1) by +degrees moves it toward +x, so a positive lean goes to the screen's right.
        fun Point.turn() = Point(cx + (x - cx) * cos - (y - cy) * sin, cy + (x - cx) * sin + (y - cy) * cos)
        fun GuideLimb.turn() = copy(start = start.turn(), joint = joint.turn(), end = end.turn())
        return copy(
            leftArm = leftArm.turn(),
            rightArm = rightArm.turn(),
            leftHand = leftHand?.leaning(degrees),
            rightHand = rightHand?.leaning(degrees),
        )
    }

    fun evaluateLimbs(pose: MotionPose, tolerance: Float): LimbMatchStatus {
        val left = pose.leftLeg
        val right = pose.rightLeg
        val guideLean = (leftArm.start.x + rightArm.start.x - leftLeg.start.x - rightLeg.start.x) / 2f
        val torsoOk = abs(guideLean - pose.lean) <= tolerance
        return LimbMatchStatus(
            leftArm = leftArm.matches(pose.left.shoulder, pose.left.elbow, pose.left.hand, tolerance),
            rightArm = rightArm.matches(pose.right.shoulder, pose.right.elbow, pose.right.hand, tolerance),
            leftLeg = left != null && leftLeg.matches(left.hip, left.knee, left.ankle, tolerance),
            rightLeg = right != null && rightLeg.matches(right.hip, right.knee, right.ankle, tolerance),
            torso = torsoOk,
        )
    }

    /**
     * Evaluates a calm hold-stretch with relaxed angular leeway so overhead arms, natural elbow bends,
     * and seated ground postures reliably turn all body segments green.
     */
    fun evaluateStretch(pose: MotionPose, tolerance: Float, seated: Boolean = false): LimbMatchStatus {
        val armTol = maxOf(tolerance * 2.15f, 0.66f).coerceAtMost(0.95f)
        val legTol = maxOf(tolerance * 2.25f, 0.72f).coerceAtMost(1.05f)
        val torsoTol = maxOf(tolerance * 2.0f, 0.55f).coerceAtMost(0.85f)
        val left = pose.leftLeg
        val right = pose.rightLeg
        val guideLean = (leftArm.start.x + rightArm.start.x - leftLeg.start.x - rightLeg.start.x) / 2f
        val torsoOk = abs(guideLean - pose.lean) <= torsoTol
        val leftOverhead = leftArm.end.y < leftArm.start.y - 0.35f
        val rightOverhead = rightArm.end.y < rightArm.start.y - 0.35f
        return LimbMatchStatus(
            leftArm = leftArm.matchesStretch(pose.left.shoulder, pose.left.elbow, pose.left.hand, armTol, allowMissingEnd = leftOverhead),
            rightArm = rightArm.matchesStretch(pose.right.shoulder, pose.right.elbow, pose.right.hand, armTol, allowMissingEnd = rightOverhead),
            leftLeg = left != null && if (seated) isSeatedLeg(left, pose.torsoHeight) else leftLeg.matchesStretch(left.hip, left.knee, left.ankle, legTol, allowMissingEnd = true),
            rightLeg = right != null && if (seated) isSeatedLeg(right, pose.torsoHeight) else rightLeg.matchesStretch(right.hip, right.knee, right.ankle, legTol, allowMissingEnd = true),
            torso = torsoOk,
        )
    }

    private fun isSeatedLeg(leg: Leg, torsoHeight: Float): Boolean {
        val knee = leg.knee ?: return false
        if (torsoHeight <= 1f) return false
        val kneeDrop = (knee.y - leg.hip.y) / torsoHeight
        val kneeSpread = abs(knee.x - leg.hip.x) / torsoHeight
        val ankle = leg.ankle ?: return kneeDrop <= 0.62f || kneeSpread >= 0.30f
        val ankleDrop = (ankle.y - leg.hip.y) / torsoHeight
        val ankleSpread = abs(ankle.x - leg.hip.x) / torsoHeight
        return kneeDrop <= 0.62f ||
            ankleDrop <= 1.18f ||
            (kneeSpread >= 0.28f && ankleDrop <= 1.38f) ||
            (ankleSpread >= 0.55f && ankleDrop <= 1.38f)
    }

    fun matches(pose: MotionPose, tolerance: Float): Boolean {
        if (pose.leftLeg == null || pose.rightLeg == null) return false
        return evaluateLimbs(pose, tolerance).allMatched
    }

    /**
     * Draws the demonstration figure centred on ([x], [y]) with [scale] pixels per body unit: the 3D mannequin
     * posed like this guide (or playing [clip], [clipCycles] loops in), or the flat figure when 3D is off or
     * could not load. With a [status], matched body parts turn green and the parts still to fix gently pulse amber.
     */
    @Suppress("UNUSED_PARAMETER")
    fun draw(
        canvas: Canvas,
        shapes: PartyCanvas,
        x: Float,
        y: Float,
        scale: Float,
        color: Int,
        status: LimbMatchStatus? = null,
        pulsePhase: Float = 0f,
        clip: String? = null,
        clipCycles: Float = 0f,
        muscles: ExerciseMuscles? = null,
        yawOverrideDegrees: Float? = null,
    ) {
        val size = zoomed(scale)
        val musclePulse = 0.5f + 0.5f * sin(pulsePhase)
        GuideFigure.draw(canvas, this, x - centreShift * size, y + FLOOR * (scale - size), size, color, status, pulsePhase, clip, clipCycles, muscles, musclePulse, yawOverrideDegrees)
    }

    /**
     * Smoothly animates between this guide and [to] at [blend] (0..1) using true 3D quaternion SLERP
     * on the 3D athlete (falling back to 2D lerp when 3D is off).
     */
    fun drawBlend(
        canvas: Canvas,
        shapes: PartyCanvas,
        to: PoseGuide,
        blend: Float,
        x: Float,
        y: Float,
        scale: Float,
        color: Int,
        status: LimbMatchStatus? = null,
        pulsePhase: Float = 0f,
        clip: String? = null,
        clipCycles: Float = 0f,
        muscles: ExerciseMuscles? = null,
        yawOverrideDegrees: Float? = null,
        /** Points out where the move goes next. */
        arrows: Boolean = false,
    ) {
        val t = blend.coerceIn(0f, 1f)
        val size = zoomed(scale, to)
        val shift = centreShift + (to.centreShift - centreShift) * t
        val musclePulse = 0.5f + 0.5f * sin(pulsePhase)
        GuideFigure.drawBlend(
            canvas, this, to, t, x - shift * size, y + FLOOR * (scale - size), size, color,
            status, pulsePhase, clip, clipCycles, muscles, musclePulse, yawOverrideDegrees,
        )
        if (arrows && clip == null && this !== to) drawArrows(canvas, to, t, x, y, scale, yawOverrideDegrees)
    }

    /** Points out where the figure of [drawBlend] goes next, [done] of the way to [to]. */
    fun drawArrows(canvas: Canvas, to: PoseGuide, done: Float, x: Float, y: Float, scale: Float, yaw: Float?) {
        val size = zoomed(scale, to)
        val shift = centreShift + (to.centreShift - centreShift) * done
        DemoFigure.drawArrows(canvas, this, to, done, x - shift * size, y + FLOOR * (scale - size), size, yaw)
    }

    /** A pose on the floor is long and low, so it is drawn larger, still resting on the same floor line. */
    private fun zoomed(scale: Float, to: PoseGuide = this) =
        if ((onFloor || to.onFloor) && !(upright || to.upright)) scale * FLOOR_ZOOM else scale

    /** Seated stretches, side views and poses with the trunk closer to level than upright. */
    val onFloor: Boolean
        get() {
            val dx = (leftArm.start.x + rightArm.start.x - leftLeg.start.x - rightLeg.start.x) / 2f
            val dy = (leftArm.start.y + rightArm.start.y - leftLeg.start.y - rightLeg.start.y) / 2f
            return view != GuideView.FRONT || abs(dx) > abs(dy) || (leftLeg.lowerForward && rightLeg.lowerForward)
        }

    /**
     * Draws a close view of this pose's hands, as [focus] frames them [blend] of the way from the exercise's first
     * pose to its second, into the box; tinted like [draw].
     */
    fun drawHands(
        canvas: Canvas,
        focus: HandCloseUp,
        blend: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: Int,
        status: LimbMatchStatus? = null,
        pulsePhase: Float = 0f,
        muscles: ExerciseMuscles? = null,
    ) = DemoFigure.drawHands(
        canvas, this, focus, focus.yawAt(blend), left, top, right, bottom,
        GuideFigure.tones(color, status, pulsePhase), muscles, 0.5f + 0.5f * sin(pulsePhase), status != null,
    )

    /** How far the 3D figure of [draw] reaches left and right of its x at [scale], or null without a 3D figure. */
    fun reachAt(scale: Float): ClosedFloatingPointRange<Float>? {
        val extent = DemoFigure.extentOf(this, null) ?: return null
        val size = zoomed(scale)
        return (extent.left * FigureRenderer.FIT - centreShift) * size..(extent.right * FigureRenderer.FIT - centreShift) * size
    }

    companion object {
        /** How far below the hips the figure's floor sits, in body units; the stages draw their floor line there. */
        const val FLOOR = 1.83f

        /** How much larger a floor pose is drawn than a standing one. */
        private const val FLOOR_ZOOM = 1.3f

        private val shoulder = Point(-0.38f, -1f)
        private val hip = Point(-0.22f, 0f)
        private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.7f))
        private val wings = GuideLimb(shoulder, Point(-0.81f, -1f), Point(-1.23f, -1f))
        private val raised = GuideLimb(shoulder, Point(-0.57f, -1.43f), Point(-0.63f, -1.9f))
        private val resting = GuideLimb(shoulder, Point(-0.50f, -0.52f), Point(-0.55f, -0.04f))
        private val cactus = GuideLimb(shoulder, Point(-0.87f, -1f), Point(-0.90f, -1.48f))
        private val squat = GuideLimb(hip, Point(-0.92f, 0.24f), Point(-0.94f, 1.08f))

        /** Solved Anjali Mudra (palms pressed together in front of heart center, fingers pointing up). */
        val PRAYER_LEFT_ARM = GuideLimb(shoulder, Point(-0.566f, -0.857f), Point(-0.171f, -0.784f))
        val PRAYER_RIGHT_ARM = GuideLimb(shoulder.mirrored(), Point(0.572f, -0.847f), Point(0.171f, -0.784f))
        val PRAYER_LEFT_HAND = GuideHand(bend = 100.2f, palm = Vec3(-0.184f, -0.983f, 0f), tilt = -0.6f, thumb = -0.3f)
        val PRAYER_RIGHT_HAND = GuideHand(bend = 98.5f, palm = Vec3(0.155f, -0.988f, 0f), tilt = -4.9f, thumb = -0.3f)

        val HIGH = PoseGuide(raised, raised.mirrored(), stand, stand.mirrored())
            .withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT))
        val WINGS = PoseGuide(wings, wings.mirrored(), stand, stand.mirrored())
            .withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
        val REST = PoseGuide(resting, resting.mirrored(), stand, stand.mirrored())
            .withHands(GuideHand.RELAXED_IN)
        val WARRIOR = PoseGuide(
            wings, wings.mirrored(), GuideLimb(hip, Point(-1.04f, 0.28f), Point(-1.07f, 1.20f)),
            GuideLimb(hip.mirrored(), Point(0.74f, 0.60f), Point(1.28f, 1.20f)),
            headYaw = -48f,
            leftFoot = FootPose.TURNED_OUT,
            rightFoot = FootPose.TURNED_OUT,
        ).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
        val TREE = PoseGuide(
            PRAYER_LEFT_ARM, PRAYER_RIGHT_ARM,
            GuideLimb(hip, Point(-0.66f, 0.63f), Point(-0.14f, 1.04f)), stand.mirrored(),
            leftHand = PRAYER_LEFT_HAND, rightHand = PRAYER_RIGHT_HAND,
            leftFoot = FootPose.POINTED,
        )
        val GODDESS = PoseGuide(cactus, cactus.mirrored(), squat, squat.mirrored(), torsoPitch = 10f)
            .withHands(GuideHand.OPEN.copy(spread = 0.25f, palm = GuideHand.FRONT))
            .withFeet(FootPose.TURNED_OUT)

        /** Straight wide legs, arms in one line with the shoulders, trunk tipped 40° over the left leg. */
        val TRIANGLE = PoseGuide(
            wings,
            wings.mirrored(),
            GuideLimb(hip, Point(-0.58f, 0.68f), Point(-0.92f, 1.38f)),
            GuideLimb(hip.mirrored(), Point(0.58f, 0.68f), Point(0.92f, 1.38f)),
            headYaw = 24f,
            headPitch = -12f,
            leftFoot = FootPose.TURNED_OUT,
        ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT)).leaning(-40f)

        val CHAIR = PoseGuide(
            GuideLimb(shoulder, Point(-0.62f, -1.42f), Point(-0.72f, -1.86f)),
            GuideLimb(shoulder.mirrored(), Point(0.62f, -1.42f), Point(0.72f, -1.86f)),
            GuideLimb(hip, Point(-0.50f, 0.56f), Point(-0.34f, 1.32f)),
            GuideLimb(hip.mirrored(), Point(0.50f, 0.56f), Point(0.34f, 1.32f)),
            torsoPitch = 20f,
        ).withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT))

        val CRESCENT = PoseGuide(
            raised,
            raised.mirrored(),
            GuideLimb(hip, Point(-0.96f, 0.30f), Point(-0.98f, 1.22f)),
            GuideLimb(hip.mirrored(), Point(0.68f, 0.66f), Point(1.24f, 1.24f)),
            headPitch = -8f,
            rightFoot = FootPose.TURNED_OUT,
        ).withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT))

        val VICTORY_STAR = PoseGuide(
            GuideLimb(shoulder, Point(-0.80f, -1.32f), Point(-1.18f, -1.66f)),
            GuideLimb(shoulder.mirrored(), Point(0.80f, -1.32f), Point(1.18f, -1.66f)),
            GuideLimb(hip, Point(-0.52f, 0.72f), Point(-0.82f, 1.44f)),
            GuideLimb(hip.mirrored(), Point(0.52f, 0.72f), Point(0.82f, 1.44f)),
        ).withHands(GuideHand.OPEN.copy(spread = 0.25f, palm = GuideHand.FRONT))
    }
}

private fun Point.mirrored() = copy(x = -x)
private fun Point.lerp(to: Point, t: Float) = Point(x + (to.x - x) * t, y + (to.y - y) * t)

/** Shared paints for [PoseGuide.draw]. */
private object GuideFigure {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val torso = Path()
    private val tones = IntArray(FigureRenderer.GROUPS)
    private const val EDGE = 0xB30B0D10.toInt()

    fun draw(
        canvas: Canvas,
        guide: PoseGuide,
        x: Float,
        y: Float,
        scale: Float,
        color: Int,
        status: LimbMatchStatus?,
        pulsePhase: Float,
        clip: String?,
        clipCycles: Float,
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        yawOverrideDegrees: Float? = null,
    ) {
        fun px(p: Point) = x + p.x * scale
        fun py(p: Point) = y + p.y * scale
        fun tone(ok: Boolean?): Int = tone(ok, color, pulsePhase)
        tones(color, status, pulsePhase)
        val motion = clip?.let(DemoFigure::clip)
        if (motion != null && yawOverrideDegrees == null && DemoFigure.drawClip(canvas, motion, clipCycles * motion.durationMs, x, y, scale, tones, muscles, musclePulse, status != null)) return
        if (DemoFigure.drawGuide(canvas, guide, x, y, scale, tones, muscles, musclePulse, status != null, yawOverrideDegrees, vitalityPhase = pulsePhase)) return

        val ls = guide.leftArm.start
        val rs = guide.rightArm.start
        val lh = guide.leftLeg.start
        val rh = guide.rightLeg.start
        val torsoColor = tone(status?.torso)

        // Torso: a rounded quad from the shoulders to the hips, then the neck and head above it.
        torso.rewind()
        torso.moveTo(px(ls), py(ls))
        torso.lineTo(px(rs), py(rs))
        torso.lineTo(px(rh), py(rh))
        torso.lineTo(px(lh), py(lh))
        torso.close()
        fill.color = torsoColor
        canvas.drawPath(torso, fill)
        line.color = torsoColor
        line.strokeWidth = scale * 0.16f
        canvas.drawPath(torso, line)

        val neckX = (ls.x + rs.x) / 2f
        val neckY = (ls.y + rs.y) / 2f
        // The head continues the line from the hips through the neck, so it follows a leaning trunk.
        val spineX = neckX - (lh.x + rh.x) / 2f
        val spineY = neckY - (lh.y + rh.y) / 2f
        val spineLength = hypot(spineX, spineY).coerceAtLeast(1e-3f)
        val headCx = x + (neckX + spineX / spineLength * 0.42f) * scale
        val headCy = y + (neckY + spineY / spineLength * 0.42f) * scale
        line.strokeWidth = scale * 0.13f
        canvas.drawLine(
            x + neckX * scale, y + neckY * scale,
            headCx - spineX / spineLength * scale * 0.12f, headCy - spineY / spineLength * scale * 0.12f, line,
        )
        fill.color = torsoColor
        canvas.drawCircle(headCx, headCy, scale * 0.2f, fill)

        limb(canvas, guide.leftLeg, tone(status?.leftLeg), scale, ::px, ::py, foot = true)
        limb(canvas, guide.rightLeg, tone(status?.rightLeg), scale, ::px, ::py, foot = true)
        limb(canvas, guide.leftArm, tone(status?.leftArm), scale, ::px, ::py, foot = false)
        limb(canvas, guide.rightArm, tone(status?.rightArm), scale, ::px, ::py, foot = false)
    }

    fun drawBlend(
        canvas: Canvas,
        from: PoseGuide,
        to: PoseGuide,
        blend: Float,
        x: Float,
        y: Float,
        scale: Float,
        color: Int,
        status: LimbMatchStatus?,
        pulsePhase: Float,
        clip: String?,
        clipCycles: Float,
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        yawOverrideDegrees: Float? = null,
    ) {
        tones(color, status, pulsePhase)
        val motion = clip?.let(DemoFigure::clip)
        if (motion != null && yawOverrideDegrees == null && DemoFigure.drawClip(canvas, motion, clipCycles * motion.durationMs, x, y, scale, tones, muscles, musclePulse, status != null)) return
        if (DemoFigure.drawBlend(canvas, from, to, blend, x, y, scale, tones, muscles, musclePulse, status != null, yawOverrideDegrees, vitalityPhase = pulsePhase)) return
        draw(canvas, from.lerp(to, blend), x, y, scale, color, status, pulsePhase, clip, clipCycles, muscles, musclePulse, yawOverrideDegrees)
    }

    /** A body part's colour: green when it matches, a pulsing amber while it still needs fixing. */
    private fun tone(ok: Boolean?, color: Int, pulsePhase: Float): Int = when (ok) {
        true -> Studio.GOOD
        false -> ColorUtils.blendARGB(color, Studio.WARN, 0.55f + 0.45f * (0.5f + 0.5f * sin(pulsePhase)))
        null -> color
    }

    /** Fills and returns the shared per-part colours for the 3D figure. */
    fun tones(color: Int, status: LimbMatchStatus?, pulsePhase: Float): IntArray {
        tones[FigureRenderer.TORSO] = tone(status?.torso, color, pulsePhase)
        tones[FigureRenderer.LEFT_ARM] = tone(status?.leftArm, color, pulsePhase)
        tones[FigureRenderer.RIGHT_ARM] = tone(status?.rightArm, color, pulsePhase)
        tones[FigureRenderer.LEFT_LEG] = tone(status?.leftLeg, color, pulsePhase)
        tones[FigureRenderer.RIGHT_LEG] = tone(status?.rightLeg, color, pulsePhase)
        return tones
    }

    private fun limb(
        canvas: Canvas,
        limb: GuideLimb,
        color: Int,
        scale: Float,
        px: (Point) -> Float,
        py: (Point) -> Float,
        foot: Boolean,
    ) {
        if (!foot) {
            // A dark edge keeps an arm readable where it crosses the torso.
            line.color = EDGE
            line.strokeWidth = scale * 0.2f
            canvas.drawLine(px(limb.joint), py(limb.joint), px(limb.end), py(limb.end), line)
            line.strokeWidth = scale * 0.22f
            canvas.drawLine(px(limb.start), py(limb.start), px(limb.joint), py(limb.joint), line)
        }
        line.color = color
        line.strokeWidth = scale * (if (foot) 0.17f else 0.14f)
        canvas.drawLine(px(limb.start), py(limb.start), px(limb.joint), py(limb.joint), line)
        line.strokeWidth = scale * (if (foot) 0.14f else 0.11f)
        canvas.drawLine(px(limb.joint), py(limb.joint), px(limb.end), py(limb.end), line)
        if (foot) {
            // The foot points away from the body's centre line.
            val outward = if (limb.end.x < 0f) -1f else 1f
            line.strokeWidth = scale * 0.1f
            canvas.drawLine(px(limb.end), py(limb.end), px(limb.end) + outward * scale * 0.17f, py(limb.end) + scale * 0.02f, line)
        } else {
            fill.color = color
            canvas.drawCircle(px(limb.end), py(limb.end), scale * 0.075f, fill)
        }
    }
}

/** Wrists this close to each other, in trunk lengths, could look crossed to the camera. */
private const val HANDS_NEAR = 0.30f

/** Whether this pose has the hands together in front of the chest, as in a boxer's guard or with the palms together. */
internal val PoseGuide.handsMeet: Boolean
    get() {
        val shoulders = (leftArm.start.y + rightArm.start.y) / 2f
        val chest = shoulders - 0.40f..shoulders + 0.90f
        return leftArm.end.y in chest && rightArm.end.y in chest && abs(leftArm.end.x - rightArm.end.x) < HANDS_NEAR
    }
