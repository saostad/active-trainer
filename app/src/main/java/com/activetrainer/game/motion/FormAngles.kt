package com.activetrainer.game.motion

import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.HandLandmarks
import com.activetrainer.pose.HandPoint3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Joint angles from the camera picture. Most are measured straight off the picture (2D), which shows the frontal
 * plane: side-to-side shapes such as Warrior II, Goddess, Triangle and arm raises. The knee-bend and thigh-raise
 * angles also account for movement toward the camera (squats, lunges, knee lifts): with the user's standing thigh
 * and shin lengths from [LegLengths], a segment that looks shorter than it is must point toward the camera, and by
 * how much follows from its length.
 *
 * Finger angles come from the hand model's 3D hand points, so they hold however the hand faces the camera. The
 * wrist bend is read from the picture.
 *
 * "Left" and "right" are the screen sides of [MotionPose]; [FormCheckResult.cue] turns them into the user's sides.
 */
internal enum class BodyAngle {
    LEFT_ELBOW, RIGHT_ELBOW,

    /** Arm raise: 0° arm hanging by the side, 90° straight out, 180° straight overhead. */
    LEFT_SHOULDER, RIGHT_SHOULDER,

    /** Knee angle in the picture (2D), 180° straight. */
    LEFT_KNEE, RIGHT_KNEE,

    /** Knee angle including the bend toward the camera, 180° straight. Needs [LegLengths]. */
    LEFT_KNEE_BEND, RIGHT_KNEE_BEND,

    /** Thigh raised from hanging straight down, forward or sideways: 0° standing, 90° level with the hip. Needs [LegLengths]. */
    LEFT_THIGH_RAISE, RIGHT_THIGH_RAISE,

    /** Angle at the hip between the trunk and the thigh in the picture, 180° in one line. For a body seen from the side. */
    LEFT_HIP, RIGHT_HIP,

    /** How far the knee falls inside the line from the hip to the ankle, as an angle over the shin; negative outside it. */
    LEFT_KNEE_IN, RIGHT_KNEE_IN,

    /** The hips hanging below the line from the shoulders to the knees, for a body face down; negative above it. */
    SAG,

    /** The trunk bent toward the camera, from how much shorter than standing it looks. Needs [LegLengths]. */
    TRUNK_FOLD,

    /** The neck sunk between raised shoulders or the head dropped, read the same way: 0° long. Needs [LegLengths]. */
    NECK,

    /** Side lean of the trunk from vertical. Negative leans to the screen's left, positive to its right. */
    TRUNK,

    /** Tilt of the shoulder line from horizontal, unsigned. */
    SHOULDER_LINE,

    /** How curled the fingers are: 0° a flat hand, about 200° or more a fist. Needs a tracked hand. */
    LEFT_FINGERS, RIGHT_FINGERS,

    /** Angle between the index and little fingers: about 10° held together, 40° or more spread wide. */
    LEFT_FINGER_SPREAD, RIGHT_FINGER_SPREAD,

    /** Wrist bent away from the line of the forearm, either way, in the picture: 0° straight. */
    LEFT_WRIST, RIGHT_WRIST;

    val handAngle: Boolean get() = when (this) {
        LEFT_FINGERS, RIGHT_FINGERS, LEFT_FINGER_SPREAD, RIGHT_FINGER_SPREAD, LEFT_WRIST, RIGHT_WRIST -> true
        else -> false
    }

    val screenLeft: Boolean? get() = when (this) {
        LEFT_ELBOW, LEFT_SHOULDER, LEFT_KNEE, LEFT_KNEE_BEND, LEFT_THIGH_RAISE, LEFT_HIP, LEFT_KNEE_IN,
        LEFT_FINGERS, LEFT_FINGER_SPREAD, LEFT_WRIST,
        -> true
        RIGHT_ELBOW, RIGHT_SHOULDER, RIGHT_KNEE, RIGHT_KNEE_BEND, RIGHT_THIGH_RAISE, RIGHT_HIP, RIGHT_KNEE_IN,
        RIGHT_FINGERS, RIGHT_FINGER_SPREAD, RIGHT_WRIST,
        -> false
        TRUNK, SHOULDER_LINE, SAG, TRUNK_FOLD, NECK -> null
    }

    /** The same angle on the other side of the body. */
    val mirror: BodyAngle get() = when (this) {
        LEFT_ELBOW -> RIGHT_ELBOW
        RIGHT_ELBOW -> LEFT_ELBOW
        LEFT_SHOULDER -> RIGHT_SHOULDER
        RIGHT_SHOULDER -> LEFT_SHOULDER
        LEFT_KNEE -> RIGHT_KNEE
        RIGHT_KNEE -> LEFT_KNEE
        LEFT_KNEE_BEND -> RIGHT_KNEE_BEND
        RIGHT_KNEE_BEND -> LEFT_KNEE_BEND
        LEFT_THIGH_RAISE -> RIGHT_THIGH_RAISE
        RIGHT_THIGH_RAISE -> LEFT_THIGH_RAISE
        LEFT_FINGERS -> RIGHT_FINGERS
        RIGHT_FINGERS -> LEFT_FINGERS
        LEFT_FINGER_SPREAD -> RIGHT_FINGER_SPREAD
        RIGHT_FINGER_SPREAD -> LEFT_FINGER_SPREAD
        LEFT_WRIST -> RIGHT_WRIST
        RIGHT_WRIST -> LEFT_WRIST
        LEFT_HIP -> RIGHT_HIP
        RIGHT_HIP -> LEFT_HIP
        LEFT_KNEE_IN -> RIGHT_KNEE_IN
        RIGHT_KNEE_IN -> LEFT_KNEE_IN
        TRUNK, SHOULDER_LINE, SAG, TRUNK_FOLD, NECK -> this
    }

    /** Angle in degrees, or null when a needed body point, or a needed standing leg length, is unknown. */
    fun measure(pose: MotionPose, legs: LegLengths? = null): Float? = when (this) {
        LEFT_ELBOW -> jointAngle(pose.left.shoulder, pose.left.elbow, pose.left.hand)
        RIGHT_ELBOW -> jointAngle(pose.right.shoulder, pose.right.elbow, pose.right.hand)
        LEFT_SHOULDER -> armRaise(pose.left.shoulder, pose.left.elbow, pose.leftLeg?.hip ?: pose.hipCenter)
        RIGHT_SHOULDER -> armRaise(pose.right.shoulder, pose.right.elbow, pose.rightLeg?.hip ?: pose.hipCenter)
        LEFT_KNEE -> pose.leftLeg?.let { jointAngle(it.hip, it.knee, it.ankle) }
        RIGHT_KNEE -> pose.rightLeg?.let { jointAngle(it.hip, it.knee, it.ankle) }
        LEFT_KNEE_BEND -> kneeBend(pose.leftLeg, legs?.thigh(true, pose), legs?.shin(true, pose))
        RIGHT_KNEE_BEND -> kneeBend(pose.rightLeg, legs?.thigh(false, pose), legs?.shin(false, pose))
        LEFT_THIGH_RAISE -> thighRaise(pose.leftLeg, legs?.thigh(true, pose))
        RIGHT_THIGH_RAISE -> thighRaise(pose.rightLeg, legs?.thigh(false, pose))
        LEFT_HIP -> pose.leftLeg?.let { jointAngle(pose.left.shoulder, it.hip, it.knee) }
        RIGHT_HIP -> pose.rightLeg?.let { jointAngle(pose.right.shoulder, it.hip, it.knee) }
        LEFT_KNEE_IN -> kneeIn(pose.leftLeg, inward = 1f)
        RIGHT_KNEE_IN -> kneeIn(pose.rightLeg, inward = -1f)
        SAG -> if (pose.measuredHip) sag(pose) else null
        TRUNK_FOLD -> if (pose.measuredHip) shortened(pose.torsoHeight, legs?.trunk(pose)) else null
        NECK -> shortened(pose.neck, legs?.neck(pose))
        TRUNK -> if (pose.measuredHip) trunkLean(pose.shoulderCenter, pose.hipCenter) else null
        SHOULDER_LINE -> lineTilt(pose.left.shoulder, pose.right.shoulder)
        LEFT_FINGERS -> fingerCurl(pose.left.fingers?.world)
        RIGHT_FINGERS -> fingerCurl(pose.right.fingers?.world)
        LEFT_FINGER_SPREAD -> fingerSpread(pose.left.fingers?.world)
        RIGHT_FINGER_SPREAD -> fingerSpread(pose.right.fingers?.world)
        LEFT_WRIST -> wristBend(pose.left.elbow, pose.left.fingers)
        RIGHT_WRIST -> wristBend(pose.right.elbow, pose.right.fingers)
    }

    /** The body point the angle is shown at, in canvas coordinates. */
    fun anchor(pose: MotionPose): Point? = when (this) {
        LEFT_ELBOW -> pose.left.elbow
        RIGHT_ELBOW -> pose.right.elbow
        LEFT_SHOULDER -> pose.left.shoulder
        RIGHT_SHOULDER -> pose.right.shoulder
        LEFT_KNEE, LEFT_KNEE_BEND -> pose.leftLeg?.knee
        RIGHT_KNEE, RIGHT_KNEE_BEND -> pose.rightLeg?.knee
        LEFT_KNEE_IN -> pose.leftLeg?.knee
        RIGHT_KNEE_IN -> pose.rightLeg?.knee
        LEFT_THIGH_RAISE, LEFT_HIP -> pose.leftLeg?.hip
        RIGHT_THIGH_RAISE, RIGHT_HIP -> pose.rightLeg?.hip
        TRUNK, TRUNK_FOLD -> Point((pose.shoulderCenter.x + pose.hipCenter.x) / 2f, (pose.shoulderCenter.y + pose.hipCenter.y) / 2f)
        SHOULDER_LINE, NECK -> pose.shoulderCenter
        SAG -> pose.hipCenter
        LEFT_FINGERS, LEFT_FINGER_SPREAD -> pose.left.fingers?.points?.getOrNull(HandLandmarks.MIDDLE_MCP)
        RIGHT_FINGERS, RIGHT_FINGER_SPREAD -> pose.right.fingers?.points?.getOrNull(HandLandmarks.MIDDLE_MCP)
        LEFT_WRIST -> pose.left.fingers?.points?.getOrNull(HandLandmarks.WRIST)
        RIGHT_WRIST -> pose.right.fingers?.points?.getOrNull(HandLandmarks.WRIST)
    }

    /** The two body points on either side of the joint, for drawing the angle arc. */
    fun arms(pose: MotionPose): Pair<Point, Point>? = when (this) {
        LEFT_ELBOW -> pair(pose.left.shoulder, pose.left.hand)
        RIGHT_ELBOW -> pair(pose.right.shoulder, pose.right.hand)
        LEFT_SHOULDER -> pair(pose.leftLeg?.hip ?: pose.hipCenter, pose.left.elbow)
        RIGHT_SHOULDER -> pair(pose.rightLeg?.hip ?: pose.hipCenter, pose.right.elbow)
        LEFT_HIP -> pose.leftLeg?.let { pair(pose.left.shoulder, it.knee) }
        RIGHT_HIP -> pose.rightLeg?.let { pair(pose.right.shoulder, it.knee) }
        LEFT_KNEE, LEFT_KNEE_BEND, LEFT_KNEE_IN -> pose.leftLeg?.let { pair(it.hip, it.ankle) }
        RIGHT_KNEE, RIGHT_KNEE_BEND, RIGHT_KNEE_IN -> pose.rightLeg?.let { pair(it.hip, it.ankle) }
        LEFT_THIGH_RAISE -> pose.leftLeg?.let { pair(Point(it.hip.x, it.hip.y + pose.torsoHeight), it.knee) }
        RIGHT_THIGH_RAISE -> pose.rightLeg?.let { pair(Point(it.hip.x, it.hip.y + pose.torsoHeight), it.knee) }
        LEFT_WRIST -> pair(pose.left.elbow, pose.left.fingers?.points?.getOrNull(HandLandmarks.MIDDLE_MCP))
        RIGHT_WRIST -> pair(pose.right.elbow, pose.right.fingers?.points?.getOrNull(HandLandmarks.MIDDLE_MCP))
        TRUNK, SHOULDER_LINE, SAG, TRUNK_FOLD, NECK, LEFT_FINGERS, RIGHT_FINGERS, LEFT_FINGER_SPREAD, RIGHT_FINGER_SPREAD -> null
    }

    /**
     * The same angle on the demo figure, so tests can check that the figure shows what we ask for. The figure is
     * drawn flat, so knee-bend and thigh-raise read its limbs as foreshortened against [legs].
     */
    fun measure(guide: PoseGuide, legs: LegLengths? = null): Float? = when (this) {
        TRUNK_FOLD -> guide.torsoPitch
        NECK -> 0f
        else -> measure(guide.asMotionPose(), legs)
    }

    companion object {
        private fun pair(a: Point?, b: Point?): Pair<Point, Point>? = if (a != null && b != null) a to b else null

        /** Angle at [b] between [a] and [c], 0..180°. */
        fun jointAngle(a: Point?, b: Point?, c: Point?): Float? {
            if (a == null || b == null || c == null) return null
            return between(a.x - b.x, a.y - b.y, 0f, c.x - b.x, c.y - b.y, 0f)
        }

        /** Angle between the trunk side (shoulder to hip) and the upper arm (shoulder to elbow). */
        fun armRaise(shoulder: Point?, elbow: Point?, hip: Point?): Float? {
            if (shoulder == null || elbow == null || hip == null) return null
            return between(hip.x - shoulder.x, hip.y - shoulder.y, 0f, elbow.x - shoulder.x, elbow.y - shoulder.y, 0f)
        }

        /**
         * Knee angle with the bend toward the camera. Knees bend forward, so the hip and the ankle are both further
         * from the camera than the knee; each segment's depth is what its standing length adds to its picture length.
         */
        fun kneeBend(leg: Leg?, thigh: Float?, shin: Float?): Float? {
            val hip = leg?.hip ?: return null
            val knee = leg.knee ?: return null
            val ankle = leg.ankle ?: return null
            if (thigh == null || shin == null) return null
            val ax = hip.x - knee.x
            val ay = hip.y - knee.y
            val bx = ankle.x - knee.x
            val by = ankle.y - knee.y
            return between(ax, ay, depth(thigh, hypot(ax, ay)), bx, by, depth(shin, hypot(bx, by)))
        }

        /** Thigh raised from hanging straight down, whether it swings forward toward the camera or out to the side. */
        fun thighRaise(leg: Leg?, thigh: Float?): Float? {
            val hip = leg?.hip ?: return null
            val knee = leg.knee ?: return null
            if (thigh == null) return null
            val dx = knee.x - hip.x
            val dy = knee.y - hip.y
            return between(0f, 1f, 0f, dx, dy, depth(thigh, hypot(dx, dy)))
        }

        /** [inward] is the way toward the body's middle in the picture, +1 or -1. */
        fun kneeIn(leg: Leg?, inward: Float): Float? {
            val hip = leg?.hip ?: return null
            val knee = leg.knee ?: return null
            val ankle = leg.ankle ?: return null
            val shin = knee.distanceTo(ankle)
            // A knee raised past the hip, or a foot off the floor, has no line to stay on.
            if (shin < 1e-3f || ankle.y - hip.y < shin * 0.5f) return null
            val along = ((knee.y - hip.y) / (ankle.y - hip.y)).coerceIn(0f, 1f)
            val line = hip.x + (ankle.x - hip.x) * along
            return Math.toDegrees(atan2((knee.x - line) * inward, shin).toDouble()).toFloat()
        }

        /** Read to the further knee, as near and far legs look alike from the side. Null while the trunk is not lying. */
        private fun sag(pose: MotionPose): Float? {
            val shoulders = pose.shoulderCenter
            val hips = pose.hipCenter
            val knee = listOfNotNull(pose.leftLeg?.knee, pose.rightLeg?.knee).maxByOrNull { it.distanceTo(shoulders) } ?: return null
            val along = hips.x - shoulders.x
            val whole = knee.x - shoulders.x
            if (abs(along) < abs(hips.y - shoulders.y) || along * (whole - along) <= 0f) return null
            val line = shoulders.y + (knee.y - shoulders.y) * along / whole
            return Math.toDegrees(atan2(hips.y - line, abs(along)).toDouble()).toFloat()
        }

        /** The angle by which a segment [full] long must point at the camera to look only [seen] long. */
        fun shortened(seen: Float?, full: Float?): Float? {
            if (seen == null || full == null || full < 1e-3f) return null
            return Math.toDegrees(acos((seen / full).coerceIn(0f, 1f)).toDouble()).toFloat()
        }

        fun trunkLean(shoulderCenter: Point, hipCenter: Point): Float? {
            val dx = shoulderCenter.x - hipCenter.x
            val dy = hipCenter.y - shoulderCenter.y
            if (hypot(dx, dy) < 1e-3f) return null
            return Math.toDegrees(atan2(dx, dy).toDouble()).toFloat()
        }

        fun lineTilt(a: Point, b: Point): Float? {
            val dx = abs(b.x - a.x)
            val dy = abs(b.y - a.y)
            if (hypot(dx, dy) < 1e-3f) return null
            return Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        }

        /** Mean bend of the four fingers: the bends at the knuckle, middle and end joints added up. */
        fun fingerCurl(world: List<HandPoint3>?): Float? {
            if (world == null || world.size < HandLandmarks.COUNT) return null
            var total = 0f
            for (finger in HandLandmarks.FINGERS) {
                for (j in 1..3) {
                    val angle = angle3(world[finger[j - 1]], world[finger[j]], world[finger[j + 1]]) ?: return null
                    total += 180f - angle
                }
            }
            return total / HandLandmarks.FINGERS.size
        }

        /** Mean bend of the four fingers at the knuckle alone: about 0° in a hook fist, 70° or more in a full fist. */
        fun knuckleBend(world: List<HandPoint3>?): Float? {
            if (world == null || world.size < HandLandmarks.COUNT) return null
            var total = 0f
            for (finger in HandLandmarks.FINGERS) {
                total += 180f - (angle3(world[finger[0]], world[finger[1]], world[finger[2]]) ?: return null)
            }
            return total / HandLandmarks.FINGERS.size
        }

        /** Angle between the index and little fingers, each from its knuckle to its tip. */
        fun fingerSpread(world: List<HandPoint3>?): Float? {
            if (world == null || world.size < HandLandmarks.COUNT) return null
            val i0 = world[HandLandmarks.INDEX_MCP]
            val i1 = world[HandLandmarks.INDEX_TIP]
            val p0 = world[HandLandmarks.PINKY_MCP]
            val p1 = world[HandLandmarks.PINKY_TIP]
            return between(i1.x - i0.x, i1.y - i0.y, i1.z - i0.z, p1.x - p0.x, p1.y - p0.y, p1.z - p0.z)
        }

        /** Angle between the forearm (elbow to wrist) and the hand (wrist to middle knuckle), in the picture. */
        fun wristBend(elbow: Point?, hand: HandShape?): Float? {
            val wrist = hand?.points?.getOrNull(HandLandmarks.WRIST) ?: return null
            val knuckle = hand.points.getOrNull(HandLandmarks.MIDDLE_MCP) ?: return null
            if (elbow == null) return null
            return between(wrist.x - elbow.x, wrist.y - elbow.y, 0f, knuckle.x - wrist.x, knuckle.y - wrist.y, 0f)
        }

        private fun angle3(a: HandPoint3, b: HandPoint3, c: HandPoint3): Float? =
            between(a.x - b.x, a.y - b.y, a.z - b.z, c.x - b.x, c.y - b.y, c.z - b.z)

        /** How far a segment of [length] reaches toward or away from the camera when the picture shows [seen] of it. */
        private fun depth(length: Float, seen: Float): Float = sqrt((length * length - seen * seen).coerceAtLeast(0f))

        private fun between(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Float? {
            val la = sqrt(ax * ax + ay * ay + az * az)
            val lb = sqrt(bx * bx + by * by + bz * bz)
            if (la < 1e-3f || lb < 1e-3f) return null
            val cos = ((ax * bx + ay * by + az * bz) / (la * lb)).coerceIn(-1f, 1f)
            return Math.toDegrees(acos(cos).toDouble()).toFloat()
        }
    }
}

/** Shoulders narrower than this share of the trunk height mean the body is turned away from the camera. */
private const val MIN_FRONTAL_RATIO = 0.45f

internal val MotionPose.facesCamera: Boolean get() = left.shoulder.distanceTo(right.shoulder) >= torsoHeight * MIN_FRONTAL_RATIO

/** Standing thigh and shin lengths, in the units of the pose they are asked for. */
internal interface LegLengths {
    fun thigh(screenLeft: Boolean, pose: MotionPose): Float?
    fun shin(screenLeft: Boolean, pose: MotionPose): Float?

    /** The upright trunk, and the long neck from the shoulders up to the ears. */
    fun trunk(pose: MotionPose): Float? = null
    fun neck(pose: MotionPose): Float? = null
}

/** Fixed lengths, for the demo figures. */
internal class FixedLegLengths(private val thigh: Float, private val shin: Float) : LegLengths {
    override fun thigh(screenLeft: Boolean, pose: MotionPose) = thigh
    override fun shin(screenLeft: Boolean, pose: MotionPose) = shin
}

/**
 * Learns one person's standing thigh and shin lengths from the camera, relative to their shoulder width so that
 * stepping closer or further away does not matter. A leg never looks longer than it is, so the longest recent
 * length is the standing one; it slowly forgets so one bad frame does not stick.
 */
internal class LegCalibration : LegLengths {
    private val ratios = FloatArray(4) // left thigh, left shin, right thigh, right shin

    /** Upright trunk and long neck, over the shoulder width. */
    private var trunk = 0f
    private var neck = 0f
    private var uprightMs = 0L

    fun reset() {
        ratios.fill(0f)
        trunk = 0f
        neck = 0f
        uprightMs = 0L
    }

    val ready: Boolean get() = ratios.all { it > 0f }

    /** [resting] people may wait bent over the start of a move, which says nothing about how tall they stand. */
    fun observe(pose: MotionPose, dtMs: Long, resting: Boolean = false) {
        val width = shoulderWidth(pose) ?: return
        // Turned sideways, every leg would look long against the narrow shoulders.
        if (!pose.facesCamera) return
        val keep = (1f - FORGET_PER_SECOND * dtMs / 1000f).coerceIn(0f, 1f)
        if (!resting) for (i in ratios.indices) ratios[i] *= keep
        fun learn(index: Int, a: Point?, b: Point?) {
            if (a == null || b == null) return
            ratios[index] = maxOf(ratios[index], a.distanceTo(b) / width)
        }
        pose.leftLeg?.let { learn(0, it.hip, it.knee); learn(1, it.knee, it.ankle) }
        pose.rightLeg?.let { learn(2, it.hip, it.knee); learn(3, it.knee, it.ankle) }
        if (standsUpright(pose)) {
            uprightMs += dtMs
            if (pose.measuredHip) trunk = follow(trunk, pose.torsoHeight / width, dtMs)
            pose.neck?.let { neck = follow(neck, it / width, dtMs) }
        }
    }

    /** Raised arms pull the shoulders in and up, so nothing is learned from them. */
    private fun standsUpright(pose: MotionPose): Boolean {
        fun straight(angle: BodyAngle) = angle.measure(pose).let { it != null && it >= STRAIGHT_LEG }
        fun low(angle: BodyAngle) = angle.measure(pose).let { it != null && it <= LOW_ARM }
        return straight(BodyAngle.LEFT_KNEE) && straight(BodyAngle.RIGHT_KNEE) && low(BodyAngle.LEFT_SHOULDER) && low(BodyAngle.RIGHT_SHOULDER)
    }

    /** Follows a taller reading soon and a shorter one slowly, so that slumping for a moment is not taken for the person's height. */
    private fun follow(from: Float, to: Float, dtMs: Long): Float =
        if (from == 0f) to else from + (to - from) * (1f - exp(-dtMs / if (to > from) TALLER_MS else SHORTER_MS))

    override fun trunk(pose: MotionPose): Float? = upright(trunk, pose)
    override fun neck(pose: MotionPose): Float? = upright(neck, pose)

    private fun upright(ratio: Float, pose: MotionPose): Float? =
        if (ratio <= 0f || uprightMs < LEARN_MS || !pose.facesCamera) null else shoulderWidth(pose)?.let { it * ratio }

    override fun thigh(screenLeft: Boolean, pose: MotionPose): Float? = length(if (screenLeft) 0 else 2, pose)
    override fun shin(screenLeft: Boolean, pose: MotionPose): Float? = length(if (screenLeft) 1 else 3, pose)

    private fun length(index: Int, pose: MotionPose): Float? {
        val ratio = ratios[index].takeIf { it > 0f } ?: return null
        return shoulderWidth(pose)?.let { it * ratio }
    }

    private fun shoulderWidth(pose: MotionPose): Float? =
        pose.left.shoulder.distanceTo(pose.right.shoulder).takeIf { it > 1e-3f }

    private companion object {
        /** Share of the learned lengths forgotten per second, so the standing length follows the latest stance. */
        const val FORGET_PER_SECOND = 0.01f

        const val STRAIGHT_LEG = 160f
        const val LOW_ARM = 70f
        const val TALLER_MS = 1_500f
        const val SHORTER_MS = 20_000f

        /** Standing seen for this long before the trunk and neck are judged by it. */
        const val LEARN_MS = 1_500L
    }
}

/** The demo figure as a pose at one unit per trunk height, hips at the origin. */
internal fun PoseGuide.asMotionPose(): MotionPose = MotionPose(
    Arm(leftArm.start, leftArm.end, leftArm.joint),
    Arm(rightArm.start, rightArm.end, rightArm.joint),
    Point((leftLeg.start.x + rightLeg.start.x) / 2f, (leftLeg.start.y + rightLeg.start.y) / 2f),
    ((leftLeg.start.y + rightLeg.start.y) - (leftArm.start.y + rightArm.start.y)) / 2f,
    Leg(leftLeg.start, leftLeg.joint, leftLeg.end),
    Leg(rightLeg.start, rightLeg.joint, rightLeg.end),
)

internal fun List<AngleTarget>.mirrored(): List<AngleTarget> = map { t ->
    t.copy(angle = t.angle.mirror, target = if (t.angle == BodyAngle.TRUNK) -t.target else t.target)
}

internal enum class AngleRule {
    /** Within tolerance of the target on either side. */
    NEAR,

    /** At least the target, less tolerance (straight knees and elbows, arms overhead). */
    AT_LEAST,

    /** At most the target, plus tolerance (deep bends, level shoulders). */
    AT_MOST,
}

/**
 * One form check: [angle] should be [target] degrees by [rule]. [toleranceScale] widens or narrows the user's
 * tolerance setting for joints that the camera measures less steadily. For [BodyAngle.TRUNK] the target is signed
 * and [AngleRule.AT_LEAST] means "at least this far toward the target's side".
 */
internal data class AngleTarget(
    val angle: BodyAngle,
    val target: Float,
    val rule: AngleRule = AngleRule.NEAR,
    val toleranceScale: Float = 1f,
    /** Only judged while the body faces the camera: seen from the side, a squat's natural forward lean looks like a side bend. */
    val facingOnly: Boolean = false,
    /** What the coach calls missing this one, where the joint alone does not say it, as with sagging hips. */
    val say: String? = null,
    /** Seen from the side, where the camera cannot say which of the two it is looking at. */
    val eitherSide: Boolean = false,
    /** Only drawn on the body when it is off, so that watching every joint does not cover the person in numbers. */
    val quiet: Boolean = false,
)

internal enum class AngleVerdict { OK, TOO_SMALL, TOO_LARGE }

internal data class FormCheckResult(
    val target: AngleTarget,
    val measured: Float,
    val verdict: AngleVerdict,
    /** 1 inside tolerance, falling to 0 at three tolerances away. */
    val score: Float,
    /** Degrees past the tolerance band, for picking the most important correction. */
    val excess: Float,
) {
    val ok: Boolean get() = verdict == AngleVerdict.OK

    /** Short, specific correction such as "Bend your left knee more · 128° (aim 100°)". */
    fun cue(mirrored: Boolean): String {
        val side = sideName(target.angle, mirrored)
        val action = when (target.angle) {
            BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Bend your ${side.en} knee more", "زانوی ${side.fa} را بیشتر خم کنید")
                else -> tr("Straighten your ${side.en} knee", "زانوی ${side.fa} را صاف‌تر کنید")
            }
            BodyAngle.LEFT_ELBOW, BodyAngle.RIGHT_ELBOW -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Bend your ${side.en} elbow more", "آرنج ${side.fa} را بیشتر خم کنید")
                else -> tr("Straighten your ${side.en} arm", "دست ${side.fa} را صاف‌تر کنید")
            }
            BodyAngle.LEFT_SHOULDER, BodyAngle.RIGHT_SHOULDER -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Lower your ${side.en} arm", "دست ${side.fa} را پایین‌تر بیاورید")
                else -> tr("Raise your ${side.en} arm", "دست ${side.fa} را بالاتر ببرید")
            }
            BodyAngle.LEFT_THIGH_RAISE, BodyAngle.RIGHT_THIGH_RAISE -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Lower your ${side.en} knee", "زانوی ${side.fa} را پایین‌تر بیاورید")
                else -> tr("Lift your ${side.en} knee higher", "زانوی ${side.fa} را بالاتر بیاورید")
            }
            BodyAngle.TRUNK -> trunkAction(mirrored)
            BodyAngle.LEFT_HIP, BodyAngle.RIGHT_HIP, BodyAngle.SAG -> hipAction()
            BodyAngle.LEFT_KNEE_IN, BodyAngle.RIGHT_KNEE_IN -> tr("Push your ${side.en} knee out", "زانوی ${side.fa} را به بیرون بدهید")
            BodyAngle.TRUNK_FOLD -> tr("Lift your chest", "سینه را بالا بیاورید")
            BodyAngle.NECK -> tr("Shoulders down, head up", "شانه‌ها پایین، سر بالا")
            BodyAngle.SHOULDER_LINE -> tr("Level your shoulders", "شانه‌ها را هم‌سطح کنید")
            BodyAngle.LEFT_FINGERS, BodyAngle.RIGHT_FINGERS -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Straighten your ${side.en} fingers", "انگشت‌های دست ${side.fa} را صاف کنید")
                else -> tr("Close your ${side.en} hand into a fist", "دست ${side.fa} را مشت کنید")
            }
            BodyAngle.LEFT_FINGER_SPREAD, BodyAngle.RIGHT_FINGER_SPREAD -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Bring your ${side.en} fingers together", "انگشت‌های دست ${side.fa} را کنار هم بیاورید")
                else -> tr("Spread your ${side.en} fingers wider", "انگشت‌های دست ${side.fa} را بیشتر باز کنید")
            }
            BodyAngle.LEFT_WRIST, BodyAngle.RIGHT_WRIST -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Ease your ${side.en} wrist bend", "خم مچ ${side.fa} را کمتر کنید")
                else -> tr("Bend your ${side.en} wrist back more", "مچ ${side.fa} را بیشتر به عقب خم کنید")
            }
        }
        return tr(
            "$action · ${degrees(measured)} (aim ${degrees(target.target)})",
            "$action · ${degrees(measured)} (هدف ${degrees(target.target)})",
        )
    }

    private fun hipAction() = when (target.say) {
        FormFault.HIPS_UP -> tr("Lift your hips higher", "باسن را بالاتر بیاورید")
        FormFault.CHEST_UP -> tr("Lift your chest higher", "سینه را بالاتر بیاورید")
        FormFault.CURL_UP -> tr("Lift your shoulders higher", "شانه‌ها را بالاتر بیاورید")
        else -> tr("Keep your body in one line", "بدن را در یک خط نگه دارید")
    }

    private fun trunkAction(mirrored: Boolean): String {
        if (target.target == 0f) return tr("Stand upright over your hips", "بالاتنه را صاف روی لگن نگه دارید")
        // A trunk target is "lean this far toward the target's side"; TOO_SMALL means not far enough.
        val toward = sideName(if (target.target < 0f) BodyAngle.LEFT_KNEE else BodyAngle.RIGHT_KNEE, mirrored)
        return when (verdict) {
            AngleVerdict.TOO_LARGE -> tr("Ease off the side bend", "خم شدن به پهلو را کمتر کنید")
            else -> tr("Lean further to your ${toward.en}", "بیشتر به سمت ${toward.fa} خم شوید")
        }
    }

    private class Side(val en: String, val fa: String)

    private fun sideName(angle: BodyAngle, mirrored: Boolean): Side {
        // In a mirrored picture the user's left is on the screen's left.
        val userLeft = angle.screenLeft == mirrored
        return if (userLeft) Side("left", "چپ") else Side("right", "راست")
    }

    companion object {
        fun degrees(value: Float): String {
            val n = abs(value).roundToInt()
            return tr("$n°", "${AppLocale.num(n)}°")
        }
    }
}

internal data class FormReport(val results: List<FormCheckResult>) {
    val measured: Boolean get() = results.isNotEmpty()
    val allOk: Boolean get() = results.all { it.ok }

    /** Mean score of the measured checks, or null when nothing could be measured. */
    val score: Float? get() = if (results.isEmpty()) null else results.sumOf { it.score.toDouble() }.toFloat() / results.size

    /** The check furthest outside its tolerance. */
    val worst: FormCheckResult? get() = results.filterNot { it.ok }.maxByOrNull { it.excess }

    companion object {
        val EMPTY = FormReport(emptyList())
    }
}

internal object FormChecker {
    /**
     * Measures every target the pose shows. Targets whose body points are hidden are left out, so a missing wrist
     * never fails a pose.
     */
    fun evaluate(targets: List<AngleTarget>, pose: MotionPose?, toleranceDegrees: Float, legs: LegLengths? = null): FormReport {
        if (pose == null || targets.isEmpty()) return FormReport.EMPTY
        return FormReport(targets.mapNotNull { evaluate(it, pose, toleranceDegrees, legs) })
    }

    fun evaluate(target: AngleTarget, pose: MotionPose, toleranceDegrees: Float, legs: LegLengths? = null): FormCheckResult? {
        if (target.facingOnly && !pose.facesCamera) return null
        val measured = target.angle.measure(pose, legs) ?: return null
        return judge(target, measured, toleranceDegrees)
    }

    fun judge(target: AngleTarget, measured: Float, toleranceDegrees: Float): FormCheckResult {
        val tol = (toleranceDegrees * target.toleranceScale).coerceAtLeast(1f)
        // Signed trunk targets are judged by how far the trunk leans toward the target's side.
        val flip = target.angle == BodyAngle.TRUNK && target.target < 0f
        val value = if (flip) -measured else measured
        val goal = if (flip) -target.target else target.target
        val below = goal - tol - value
        val above = value - goal - tol
        val (verdict, excess) = when (target.rule) {
            AngleRule.NEAR -> when {
                below > 0f -> AngleVerdict.TOO_SMALL to below
                above > 0f -> AngleVerdict.TOO_LARGE to above
                else -> AngleVerdict.OK to 0f
            }
            AngleRule.AT_LEAST -> if (below > 0f) AngleVerdict.TOO_SMALL to below else AngleVerdict.OK to 0f
            AngleRule.AT_MOST -> if (above > 0f) AngleVerdict.TOO_LARGE to above else AngleVerdict.OK to 0f
        }
        val score = (1f - excess / (2f * tol)).coerceIn(0f, 1f)
        return FormCheckResult(target, measured, verdict, score, excess)
    }
}

/** When during a rep a check is judged. */
internal enum class RepMoment {
    /** The best value reached during the rep: depth at the bottom of a squat, height at the top of a press. */
    PEAK,

    /** The worst value during the rep: what must hold all the way through, such as an upright trunk. */
    THROUGHOUT,
}

/**
 * A form check for a repeated movement. [side] is 0 for every rep, or -1 / +1 for the screen-left or screen-right
 * rep of an alternating movement (left punch, right knee lift).
 */
internal data class RepCheck(
    val target: AngleTarget,
    val moment: RepMoment = RepMoment.PEAK,
    val side: Int = 0,
    /** Reached on the way to the counted position, such as standing up fully between squats, so it may already belong to the next rep. */
    val before: Boolean = false,
)

/**
 * Follows one person's angles through each rep. Reps are counted as a movement crosses a threshold, often before
 * it peaks (arms still rising, knee still lifting), so a counted rep keeps collecting for a short settle time, or
 * until the next rep is counted, before it is judged.
 */
internal class RepFormTracker {
    private val kept = HashMap<RepCheck, FormCheckResult>()

    /** What was already reached for the rep after a counted one that is still settling. */
    private val ahead = HashMap<RepCheck, FormCheckResult>()
    private val wrongMs = HashMap<RepCheck, Long>()
    private var checks: List<RepCheck> = emptyList()
    private var pendingSide: Int? = null
    private var settleLeftMs = 0L

    /** A rep was judged as it was counted: its own peak is not taken for the next one's. */
    private var spentMs = 0L

    /** This frame's angles, for drawing on the body. */
    var live: FormReport = FormReport.EMPTY
        private set

    /** What must hold all through the rep and has been wrong for longer than a flicker, now. */
    val wrongNow: FormReport
        get() = FormReport(live.results.filter { r -> !r.ok && wrongMs.any { (check, ms) -> check.target == r.target && ms >= FLICKER_MS } })

    val pending: Boolean get() = pendingSide != null

    fun reset() {
        kept.clear()
        ahead.clear()
        wrongMs.clear()
        pendingSide = null
        spentMs = 0L
        live = FormReport.EMPTY
    }

    /** Adds one frame; returns the judged rep when a counted rep has finished settling. */
    fun observe(checks: List<RepCheck>, pose: MotionPose?, toleranceDegrees: Float, legs: LegLengths?, dtMs: Long): FormReport? {
        this.checks = checks
        spentMs = (spentMs - dtMs).coerceAtLeast(0L)
        if (pose == null) {
            live = FormReport.EMPTY
            wrongMs.clear()
        } else {
            val results = ArrayList<FormCheckResult>(checks.size)
            for (check in checks) {
                val result = FormChecker.evaluate(check.target, pose, toleranceDegrees, legs)
                if (result == null) {
                    wrongMs.remove(check)
                    continue
                }
                results += result
                if (check.moment == RepMoment.THROUGHOUT) {
                    val ms = if (result.ok) 0L else (wrongMs[check] ?: 0L) + dtMs
                    wrongMs[check] = ms
                    // One bad reading of the camera is not a mistake.
                    if (result.ok || ms >= FLICKER_MS) keep(kept, check, result)
                } else {
                    if (check.before || spentMs == 0L) keep(kept, check, result)
                    if (check.before && pendingSide != null) keep(ahead, check, result)
                }
            }
            live = FormReport(results.distinct())
        }
        if (pendingSide == null) return null
        settleLeftMs -= dtMs
        return if (settleLeftMs <= 0L) judge() else null
    }

    private fun keep(into: HashMap<RepCheck, FormCheckResult>, check: RepCheck, result: FormCheckResult) {
        val previous = into[check]
        val better = when {
            previous == null -> true
            check.moment == RepMoment.PEAK -> result.excess < previous.excess
            else -> result.excess > previous.excess
        }
        if (better) into[check] = result
    }

    /** A rep was counted on [side]; returns the previous rep if it had not been judged yet. */
    fun repCounted(side: Int, settleMs: Long): FormReport? {
        val earlier = if (pendingSide != null) judge() else null
        pendingSide = side
        settleLeftMs = settleMs
        return earlier
    }

    /** The counted rep if everything about it is already right, so that it need not wait to be judged. */
    fun rightAlready(): FormReport? {
        val side = pendingSide ?: return null
        val asked = checks.filter { it.side == 0 || it.side == side }
        if (asked.isEmpty() || asked.any { kept[it]?.ok != true }) return null
        val left = settleLeftMs
        return judge().also { spentMs = left }
    }

    /** The best of a rep that never counted, for what kept it from counting. */
    fun attempt(): FormReport {
        val report = FormReport(checks.mapNotNull { kept[it] })
        kept.clear()
        return report
    }

    /** Judges a counted rep that is still settling, at the end of the exercise. */
    fun finish(): FormReport? = if (pendingSide != null) judge() else null

    private fun judge(): FormReport {
        val side = pendingSide ?: 0
        val report = FormReport(checks.filter { it.side == 0 || it.side == side }.mapNotNull { kept[it] })
        kept.clear()
        kept.putAll(ahead)
        ahead.clear()
        pendingSide = null
        return report
    }

    private companion object {
        /** A wrong angle must last this long before it counts against a rep. */
        const val FLICKER_MS = 250L
    }
}

/** Targets shared by many exercises. */
internal object CommonTargets {
    const val STRAIGHT = 180f

    val straightKnees = listOf(
        AngleTarget(BodyAngle.LEFT_KNEE, STRAIGHT, AngleRule.AT_LEAST),
        AngleTarget(BodyAngle.RIGHT_KNEE, STRAIGHT, AngleRule.AT_LEAST),
    )
    val straightElbows = listOf(
        AngleTarget(BodyAngle.LEFT_ELBOW, STRAIGHT, AngleRule.AT_LEAST, toleranceScale = 1.6f),
        AngleTarget(BodyAngle.RIGHT_ELBOW, STRAIGHT, AngleRule.AT_LEAST, toleranceScale = 1.6f),
    )
    val armsOverhead = listOf(
        AngleTarget(BodyAngle.LEFT_SHOULDER, 170f, AngleRule.AT_LEAST),
        AngleTarget(BodyAngle.RIGHT_SHOULDER, 170f, AngleRule.AT_LEAST),
    )
    val armsOut = listOf(
        AngleTarget(BodyAngle.LEFT_SHOULDER, 95f),
        AngleTarget(BodyAngle.RIGHT_SHOULDER, 95f),
    )
    val armsDown = listOf(
        AngleTarget(BodyAngle.LEFT_SHOULDER, 15f, AngleRule.AT_MOST),
        AngleTarget(BodyAngle.RIGHT_SHOULDER, 15f, AngleRule.AT_MOST),
    )
    val cactusElbows = listOf(
        AngleTarget(BodyAngle.LEFT_ELBOW, 90f),
        AngleTarget(BodyAngle.RIGHT_ELBOW, 90f),
    )
    val upright = listOf(AngleTarget(BodyAngle.TRUNK, 0f, toleranceScale = 0.6f))
    val levelShoulders = listOf(AngleTarget(BodyAngle.SHOULDER_LINE, 0f, AngleRule.AT_MOST, toleranceScale = 0.4f))

    /** Squat depth: knees bent to about a right angle, counting the bend toward the camera. */
    val squatDepth = listOf(
        AngleTarget(BodyAngle.LEFT_KNEE_BEND, 100f, AngleRule.AT_MOST, toleranceScale = 1.2f),
        AngleTarget(BodyAngle.RIGHT_KNEE_BEND, 100f, AngleRule.AT_MOST, toleranceScale = 1.2f),
    )

    /** Flat, open hands: fingers close to straight. The hand model reads finger bends less steadily than limbs. */
    val openHands = listOf(
        AngleTarget(BodyAngle.LEFT_FINGERS, 30f, AngleRule.AT_MOST, toleranceScale = 1.5f),
        AngleTarget(BodyAngle.RIGHT_FINGERS, 30f, AngleRule.AT_MOST, toleranceScale = 1.5f),
    )
    val spreadFingers = listOf(
        AngleTarget(BodyAngle.LEFT_FINGER_SPREAD, 35f, AngleRule.AT_LEAST, toleranceScale = 0.6f),
        AngleTarget(BodyAngle.RIGHT_FINGER_SPREAD, 35f, AngleRule.AT_LEAST, toleranceScale = 0.6f),
    )

    /** Wrists bent back to about a right angle with the forearm, fingers pointing up. */
    val wristsBentBack = listOf(
        AngleTarget(BodyAngle.LEFT_WRIST, 80f, AngleRule.AT_LEAST, toleranceScale = 1.3f),
        AngleTarget(BodyAngle.RIGHT_WRIST, 80f, AngleRule.AT_LEAST, toleranceScale = 1.3f),
    )

    /** A closed fist on the screen-left hand. */
    val leftFist = AngleTarget(BodyAngle.LEFT_FINGERS, 180f, AngleRule.AT_LEAST, toleranceScale = 2f)
    val fists = listOf(leftFist, leftFist.copy(angle = BodyAngle.RIGHT_FINGERS))

    /** Elbows bent to bring the hands in front of the chest. */
    val bentElbows = listOf(
        AngleTarget(BodyAngle.LEFT_ELBOW, 100f, AngleRule.AT_MOST),
        AngleTarget(BodyAngle.RIGHT_ELBOW, 100f, AngleRule.AT_MOST),
    )

    /** Lean toward the screen's left for a left side bend; at least half the tolerance away from upright. */
    fun sideBendLeft(topArm: Float = 160f) = listOf(
        AngleTarget(BodyAngle.RIGHT_SHOULDER, topArm, AngleRule.AT_LEAST),
        AngleTarget(BodyAngle.TRUNK, -15f, AngleRule.AT_LEAST, toleranceScale = 0.5f),
    )
}

/** Marks the demo figure's limbs as off where an angle check failed, so the figure agrees with the cue. */
internal fun LimbMatchStatus.with(report: FormReport?): LimbMatchStatus {
    if (report == null) return this
    var status = this
    for (result in report.results) {
        if (result.ok) continue
        status = when (result.target.angle) {
            BodyAngle.LEFT_ELBOW, BodyAngle.LEFT_SHOULDER, BodyAngle.LEFT_FINGERS, BodyAngle.LEFT_FINGER_SPREAD, BodyAngle.LEFT_WRIST ->
                status.copy(leftArm = false)
            BodyAngle.RIGHT_ELBOW, BodyAngle.RIGHT_SHOULDER, BodyAngle.RIGHT_FINGERS, BodyAngle.RIGHT_FINGER_SPREAD, BodyAngle.RIGHT_WRIST ->
                status.copy(rightArm = false)
            BodyAngle.LEFT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.LEFT_THIGH_RAISE, BodyAngle.LEFT_KNEE_IN -> status.copy(leftLeg = false)
            BodyAngle.RIGHT_KNEE, BodyAngle.RIGHT_KNEE_BEND, BodyAngle.RIGHT_THIGH_RAISE, BodyAngle.RIGHT_KNEE_IN -> status.copy(rightLeg = false)
            BodyAngle.TRUNK, BodyAngle.SHOULDER_LINE, BodyAngle.TRUNK_FOLD, BodyAngle.NECK, BodyAngle.SAG, BodyAngle.LEFT_HIP, BodyAngle.RIGHT_HIP -> status.copy(torso = false)
        }
    }
    return status
}
