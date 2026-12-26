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
internal data class LegMotion(
    val thigh: Vec3,
    val shin: Vec3,
    val ankle: Float,
    /** Degrees the toes swing sideways around the shin, toward the screen's right. */
    val swing: Float = 0f,
    /** The foot rests in line with a shin that points across the body, where [ankle] cannot turn it. */
    val loose: Boolean = false,
) {
    /** The leg as a side view draws it, from the hips, facing the screen's right. */
    fun profile(): GuideLimb {
        fun way(v: Vec3) = Vec3(0f, v.y, v.z).normalized()
        val knee = Point(way(thigh).z * 0.86f, -way(thigh).y * 0.86f)
        return GuideLimb(Point(0f, 0f), knee, Point(knee.x + way(shin).z * 0.86f, knee.y - way(shin).y * 0.86f))
    }

    fun project(hip: Point): GuideLimb {
        val knee = Point(hip.x + thigh.x * 0.86f, hip.y - thigh.y * 0.86f)
        return GuideLimb(hip, knee, Point(knee.x + shin.x * 0.86f, knee.y - shin.y * 0.86f))
    }

    fun mirrored() = LegMotion(thigh.copy(x = -thigh.x), shin.copy(x = -shin.x), ankle, -swing, loose)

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
) {
    fun mirrored() = copy(left = right.mirrored(), right = left.mirrored(), shift = -shift)
}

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
        val shift = (if (flight == 0f) 0.10f else 0.042f) * swing
        val airborne = ((abs(passing) - 0.78f) / 0.22f).coerceAtLeast(0f)
        fun leg(drive: Float, recovery: Float): LegMotion {
            val lift = drive.coerceAtLeast(0f)
            val fold = lift * (1f + 0.8f * recovery)
            val load = if (flight == 0f) 5f else 14f
            val bend = load * (1f - lift)
            return LegMotion.stride(
                bend + knee * lift, -bend - heel * fold,
                (if (flight == 0f) 6f else 20f) * fold + (if (flight > 0f) 10f * airborne else 0f),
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

/** Alternate heel curls through a brief double support without freezing at the top. */
internal fun MoveDemo.heelCurl(phase: Float, punches: Boolean): MoveDemo {
    val swing = cos(phase * 2f * PI.toFloat())
    val shift = 0.10f * swing
    fun leg(drive: Float): LegMotion {
        val curl = drive.coerceAtLeast(0f)
        // The toes come up as the foot leaves the floor, so they clear it.
        return LegMotion.stride(6f + 8f * sin(PI.toFloat() * curl) - 11f * curl, -6f - 108f * curl, 108f * curl - 30f * sin(PI.toFloat() * curl), -shift / 0.91f)
    }
    val rest = if (punches) CircuitPoses.GUARD else CircuitPoses.ARMS_FORWARD.withHands(GuideHand.FIST_IN)
    val peak = if (punches) CircuitPoses.HAMSTRING_PUNCH else CircuitPoses.HEEL_UP
    val motion = BodyMotion(leg(swing), leg(-swing), shift)
    val lifted = if (swing > 0) peak else peak.mirrored()
    return copy(from = rest.withSupport(motion), to = lifted.withSupport(motion), blend = swing * swing)
}
