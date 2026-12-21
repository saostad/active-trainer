package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** World directions and ankle pitch for a leg whose depth cannot be inferred from a front view. */
internal data class LegMotion(val thigh: Vec3, val shin: Vec3, val ankle: Float) {
    fun project(hip: Point): GuideLimb {
        val knee = Point(hip.x + thigh.x * 0.86f, hip.y - thigh.y * 0.86f)
        return GuideLimb(hip, knee, Point(knee.x + shin.x * 0.86f, knee.y - shin.y * 0.86f))
    }

    companion object {
        /** Two-link inverse kinematics in the sagittal plane. Lengths are the athlete's bind offsets in metres. */
        fun reach(forward: Float, down: Float, ankle: Float): LegMotion {
            val upper = 0.446f
            val lower = 0.466f
            val d = hypot(forward, down).coerceIn(lower - upper, upper + lower)
            val axis = atan2(forward, down)
            fun angle(a: Float, b: Float) = acos(((a * a + d * d - b * b) / (2 * a * d)).coerceIn(-1f, 1f))
            return stride(
                (axis + angle(upper, lower)) * 180f / PI.toFloat(),
                (axis - angle(lower, upper)) * 180f / PI.toFloat(), ankle,
            )
        }

        /** Angles from vertical, positive forward. The ankle angle is measured down from horizontal. */
        fun stride(thigh: Float, shin: Float, ankle: Float, lateral: Float = 0f): LegMotion {
            fun direction(angle: Float): Vec3 {
                val rad = angle * PI.toFloat() / 180f
                return Vec3(lateral, -cos(rad), sin(rad)).normalized()
            }
            return LegMotion(direction(thigh), direction(shin), ankle)
        }
    }
}

/** A sampled support pose in metres. Clearance is measured from the lowest point of the skinned body. */
internal data class BodyMotion(
    val left: LegMotion,
    val right: LegMotion,
    val shift: Float = 0f,
    val depth: Float = 0f,
    val clearance: Float = 0f,
)

/** One full left/right cycle. The arms swing opposite the knee and the heel folds before the knee rises. */
internal enum class Stride(private val knee: Float, private val heel: Float, private val flight: Float) {
    MARCH(94f, 18f, 0f),
    HIGH_KNEES(101f, 32f, 0.026f),
    SKIP(96f, 33f, 0.06f),
    JOG(48f, 52f, 0.022f),
    RUN(66f, 72f, 0.045f);

    fun pose(base: PoseGuide, phase: Float): PoseGuide {
        val angle = phase * 2f * PI.toFloat()
        val swing = cos(angle)
        val passing = sin(angle)
        val shift = (if (flight == 0f) 0.075f else 0.042f) * swing
        val airborne = ((abs(passing) - 0.78f) / 0.22f).coerceAtLeast(0f)
        fun leg(drive: Float, recovery: Float): LegMotion {
            val lift = drive.coerceAtLeast(0f)
            val fold = lift * (1f + 0.8f * recovery)
            val load = if (flight == 0f) 5f else 14f
            val bend = load * (1f - lift)
            return LegMotion.stride(
                bend + knee * lift, -bend - heel * fold,
                20f * fold + (if (flight > 0f) 10f * airborne else 0f),
                -shift / 0.91f,
            )
        }
        // Project a bent arm onto the guide plane, preserving its depth sign behind the shoulder.
        fun arm(drive: Float): GuideLimb {
            val shoulder = Point(-0.38f, -1f)
            val upper = (-5f - 37f * drive) * PI.toFloat() / 180f
            val lower = upper + PI.toFloat() / 2f
            val elbow = Point(-0.49f, shoulder.y + 0.41f * cos(upper))
            return GuideLimb(shoulder, elbow, Point(-0.43f, elbow.y + 0.40f * cos(lower)), upperBack = upper < 0)
        }
        return base.copy(
            leftArm = arm(swing), rightArm = arm(-swing).mirrored(),
            torsoYaw = -8f * swing, torsoPitch = if (flight > 0f) 7f else 2f,
            headYaw = 6f * swing, headPitch = if (flight > 0f) -5f else 0f,
            motion = BodyMotion(leg(swing, -passing), leg(-swing, passing), shift, clearance = flight * airborne),
        )
    }
}

/** The wrists circle the handles once per jump. Knees compress at contact and ankles extend at takeoff. */
internal fun ropePose(phase: Float): PoseGuide {
    val angle = phase * 2f * PI.toFloat()
    val height = (1f - cos(angle)) / 2f
    val compression = (1f - 2f * height).coerceAtLeast(0f)
    val flight = (2f * height - 1f).coerceAtLeast(0f)
    val bend = 6f + 15f * compression
    val leg = LegMotion.stride(bend, -bend, 15f * (1f - compression))
    val arm = GuideLimb(Point(-0.38f, -1f), Point(-0.49f, -0.61f),
        Point(-0.65f - 0.055f * sin(angle), -0.46f + 0.10f * cos(angle)), upperBack = true)
    return CircuitPoses.ROPE_DOWN.copy(
        leftArm = arm, rightArm = arm.mirrored(), torsoPitch = 3f + 5f * compression,
        motion = BodyMotion(leg, leg, clearance = 0.065f * flight),
    ).withHands(GuideHand.FIST_IN.copy(bend = 18f * sin(angle), tilt = 12f * cos(angle)))
}

/** During a burpee the hands carry the body while the feet travel under it. Interpolating knee
 * rotations alone would sweep both feet through the floor and lift the hands off the mat. */
internal fun MoveDemo.burpee(): MoveDemo {
    fun PoseGuide.extension(near: Boolean) = when (this) {
        CircuitPoses.PLANK -> 1f
        CircuitPoses.CROUCH_STEP_BACK -> if (near) 1f else 0f
        else -> 0f
    }
    // Raise the hips as the knees pass beneath them, leaving the wrists under the shoulders.
    val moving = from !== to && from !== CircuitPoses.SIDE_STAND && to !== CircuitPoses.SIDE_STAND
    val rise = if (moving) 0.16f * 4f * blend * (1f - blend) else 0f
    fun leg(near: Boolean): LegMotion {
        val start = from.extension(near)
        val end = to.extension(near)
        val reach = start + (end - start) * blend
        val step = 4f * reach * (1f - reach)
        val plank = from.extension(false) + (to.extension(false) - from.extension(false)) * blend
        return LegMotion.reach(0.25f - 1.11f * reach, 0.29f + rise + 0.05f * plank - 0.09f * reach - 0.075f * step, 60f * reach)
    }
    val support = BodyMotion(leg(true), leg(false))
    fun GuideLimb.planted(): GuideLimb {
        fun Point.lower() = copy(y = y + rise / 0.47f)
        return copy(start = start.lower(), joint = joint.lower(), end = end.lower())
    }
    fun PoseGuide.supported() = if (this === CircuitPoses.SIDE_STAND) this else
        copy(leftArm = leftArm.planted(), rightArm = rightArm.planted(), motion = support)
    return copy(from = from.supported(), to = to.supported())
}

/** Both feet stay in a staggered stance throughout a split squat. The back heel stays raised. */
internal fun splitSquat(bend: Float): BodyMotion {
    val drop = 0.79f - 0.28f * bend
    val advance = 0.05f * bend
    return BodyMotion(
        LegMotion.reach(0.39f - advance, drop, 0f),
        LegMotion.reach(-0.43f - advance, drop - 0.10f, 54f),
        depth = advance,
    )
}

/** Walk the hands out one at a time. Set the hip height from the planted arm and solve
 * the legs underneath the trunk, keeping the toes in contact through the fold. */
internal fun MoveDemo.armWalk(): MoveDemo {
    // Anchor both ankles on the back half of the mat. Move the hips forward as
    // the legs extend instead of sliding both feet behind a stationary pelvis.
    val anchor = -0.43f
    if (from === CircuitPoses.SIDE_STAND || to === CircuitPoses.SIDE_STAND) {
        fun PoseGuide.anchored(): PoseGuide {
            val standing = this === CircuitPoses.SIDE_STAND
            val leg = if (standing) LegMotion.stride(1f, -1f, 0f) else LegMotion.stride(20f, -22f, 0f)
            return copy(motion = BodyMotion(leg, leg, depth = if (standing) anchor else anchor + 0.03f))
        }
        return copy(from = from.anchored(), to = to.anchored())
    }
    val t = if (from === CircuitPoses.FOLD) blend else 1f - blend
    val angle = (32f + 72f * t) * PI.toFloat() / 180f
    val shoulder = Point(sin(angle), cos(angle))
    val swing = sin(2f * PI.toFloat() * t)
    fun arm(lift: Float): GuideLimb {
        val flex = lift.coerceAtLeast(0f).let { it * it }
        return GuideLimb(shoulder, Point(shoulder.x - 0.25f * flex, shoulder.y + 0.48f),
            Point(shoulder.x + 0.14f * flex, shoulder.y + 0.97f - 0.24f * flex))
    }
    // Counter-rotate the lifted wrist so the palm keeps facing the mat.
    fun palm(arm: GuideLimb): GuideHand {
        val pitch = atan2(arm.end.x - arm.joint.x, arm.end.y - arm.joint.y)
        return GuideHand.FLOOR_PALM.copy(bend = GuideHand.FLOOR_PALM.bend - pitch * 180f / PI.toFloat())
    }
    val left = arm(swing)
    val right = arm(-swing)
    val drop = 0.46f + 0.43f * cos(angle) - 0.09f * t - 0.04f * sin(PI.toFloat() * t)
    val length = 0.825f + 0.08f * t
    val reach = sqrt(length * length - drop * drop)
    val leg = LegMotion.reach(-reach, drop, 60f * t)
    val pose = CircuitPoses.FOLD.lerp(CircuitPoses.PLANK, t).copy(
        leftArm = left, rightArm = right, leftHand = palm(left), rightHand = palm(right),
        pelvisPitch = 104f - 55f * t,
        motion = BodyMotion(leg, leg, depth = anchor + reach),
    )
    return copy(from = pose, to = pose, blend = 0f)
}

/** Alternate heel curls through a brief double support without freezing at the top. */
internal fun MoveDemo.heelCurl(phase: Float, punches: Boolean): MoveDemo {
    val swing = cos(phase * 2f * PI.toFloat())
    val shift = 0.075f * swing
    fun leg(drive: Float): LegMotion {
        val curl = drive.coerceAtLeast(0f)
        return LegMotion.stride(6f - 11f * curl, -6f - 108f * curl, 108f * curl, -shift / 0.91f)
    }
    val rest = if (punches) CircuitPoses.GUARD else CircuitPoses.ARMS_FORWARD.withHands(GuideHand.FIST_IN)
    val peak = if (punches) CircuitPoses.HAMSTRING_PUNCH else CircuitPoses.HEEL_UP
    val motion = BodyMotion(leg(swing), leg(-swing), shift)
    val lifted = if (swing > 0) peak else peak.mirrored()
    return copy(from = rest.withSupport(motion), to = lifted.withSupport(motion), blend = swing * swing)
}
