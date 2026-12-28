package com.activetrainer.game.motion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * What the camera reads of a care move. Each works whichever way the person faces and whichever limb the tracker calls
 * left, and is read off the demonstration's poses the same way as off the body.
 */
internal enum class CareCheck(
    /** What it reads when the person is not doing the move: a hold has to come most of the way from here to the shown pose. */
    private val idle: Float = 0f,
) {
    /** An arm out to the side: the angle at the shoulder between the trunk and the hand. */
    ARM_OUT(20f),

    /** The same angle on both arms, as they sweep over the head. */
    ARMS_OVERHEAD,

    /** The hips over the feet while lying on the back, in trunk lengths. */
    HIPS_UP(0.09f),

    /** How steep the trunk is: level on a bed or on the mat. */
    TRUNK_LEVEL(90f),
    LYING(90f),

    /** Hands low and elbows straight, carrying the body, whose knees hang loose. */
    ON_HANDS(90f),

    /** Both hands over the head, in line with the trunk. */
    HANGING(90f),

    /** The hips to one side of the line from the shoulders to the feet, in trunk lengths. */
    HIPS_ASIDE,

    /** How far the shoulders rise over the hips, face down. */
    CHEST_UP,
    CHEST_LIFTS,

    /** One leg held up in front, from hanging down to level. */
    LEG_OUT(-90f),
    KNEES_TAKE_TURNS,
    LEGS_TAKE_TURNS,

    /** How far the whole body rises, in trunk lengths; read over time by a [HeelMeter]. */
    HEELS_RISE,

    /** The bend of the knees with the trunk upright. */
    SITTING_ON_AIR(180f),
    LEGS_UP,

    /** On the back, the angle between the trunk and the thigh drawn in the furthest. */
    THIGH_UP(180f),

    /** On the back, the line from the hip to the ankle of the higher leg. */
    LEG_HIGH,

    /** Upright, the angle between a thigh in front and one behind, as in a lunge. */
    THIGHS_APART,

    /** How far the trunk leans over a leg stretched out in front. */
    HINGED(90f),

    /** Face down, how far the knees fold as the hips sit back on the heels. */
    KNEES_FOLDED(180f),

    /** Sitting tall, how high one knee stands over the hips, in trunk lengths. */
    KNEE_UP_SITTING,

    /** The angle between the trunk and the thighs, from folded forward to open. */
    CHEST_OPENS,

    /** How high over the shoulders a hand at the head is, in trunk lengths. */
    HAND_OVER_HEAD,

    /** How the trunk pitches on hands and knees or between plank and downward dog, positive shoulders over hips. */
    SPINE_ARCH;

    /** What it reads on [pose], or null when what it needs is not in view. */
    fun of(pose: MotionPose): Float? {
        val hips = pose.hipCenter
        val trunk = hypot(pose.shoulderCenter.x - hips.x, pose.shoulderCenter.y - hips.y)
        if (trunk < 1e-3f) return null
        val arms = listOf(pose.left, pose.right)
        val legs = listOfNotNull(pose.leftLeg, pose.rightLeg)
        fun reaches() = arms.mapNotNull { BodyAngle.jointAngle(hips, it.shoulder, it.hand) }
        fun knees() = legs.mapNotNull { BodyAngle.jointAngle(it.hip, it.knee, it.ankle) }
        fun thighs() = legs.mapNotNull { BodyAngle.jointAngle(pose.shoulderCenter, it.hip, it.knee) }
        fun apart() = legs.mapNotNull { leg -> leg.knee?.let { Point(it.x - leg.hip.x, it.y - leg.hip.y) } }.takeIf { it.size == 2 }
            ?.let { (a, b) -> BodyAngle.jointAngle(a, Point(0f, 0f), b) }
        val rise = degrees(hips.y - pose.shoulderCenter.y, abs(pose.shoulderCenter.x - hips.x))
        return when (this) {
            ARM_OUT -> reaches().maxOrNull()
            ARMS_OVERHEAD -> reaches().average(1)
            HANGING -> reaches().minOrNull()
            HIPS_UP -> legs.mapNotNull { it.ankle?.y }.average(1)?.let { if (rise > SLOPED) idle else (it - hips.y) / trunk }
            TRUNK_LEVEL, LYING -> abs(rise)
            ON_HANDS -> if (!hangsLoose(legs, knees().average(1), trunk)) idle else arms.mapNotNull { arm ->
                arm.hand?.let { if (it.y - arm.shoulder.y < trunk * LOW_HAND) idle else BodyAngle.jointAngle(arm.shoulder, arm.elbow, it) }
            }.minOrNull()
            HIPS_ASIDE -> legs.mapNotNull { it.ankle?.x }.average(2)?.let { (hips.x - (pose.shoulderCenter.x + it) / 2f) / trunk }
            CHEST_UP, CHEST_LIFTS -> legs.mapNotNull { it.ankle?.y }.average(1)?.let { if (it - hips.y > trunk * LEGS_DOWN) idle else rise }
            LEG_OUT, LEGS_UP -> KneeMeasures.legLift(pose)
            KNEES_TAKE_TURNS -> legs.mapNotNull { it.knee?.y }.takeIf { it.size == 2 }?.let { (it[0] - it[1]) / trunk }
            LEGS_TAKE_TURNS -> knees().takeIf { it.size == 2 }?.let { it[0] - it[1] }
            HEELS_RISE -> null
            SITTING_ON_AIR -> knees().average(1)?.let { if (rise < SLOPED) idle else it }
            THIGH_UP -> thighs().minOrNull()?.let { if (abs(rise) > SLOPED) idle else it }
            LEG_HIGH -> KneeMeasures.legLift(pose)?.let { if (abs(rise) > SLOPED) idle else it }
            THIGHS_APART -> apart()?.let { if (rise < TALL) idle else it }
            HINGED -> apart()?.let { if (it < STRIDE) idle else rise }
            KNEES_FOLDED -> knees().average(1)?.let { if (abs(rise) > SLOPED) idle else it }
            KNEE_UP_SITTING -> legs.mapNotNull { leg -> leg.knee?.let { (hips.y - it.y) / trunk } }.maxOrNull()?.let { if (rise < SLOPED) idle else it }
            CHEST_OPENS -> thighs().average(1)
            HAND_OVER_HEAD -> arms.mapNotNull { arm -> arm.hand?.let { if (abs(it.x - pose.shoulderCenter.x) > trunk * BESIDE_HEAD) idle else (pose.shoulderCenter.y - it.y) / trunk } }.maxOrNull()
            SPINE_ARCH -> rise
        }
    }

    /** What it reads on a pose of the demonstration. */
    fun shown(guide: PoseGuide): Float = when (this) {
        HEELS_RISE -> guide.motion?.let { heelRise(it.left.ankle) } ?: 0f
        else -> of(guide.asMotionPose()) ?: idle
    }

    /** Whether [value] is within [band] of the way to the [shown] pose, coming from not doing the move at all. */
    fun holds(value: Float, shown: Float, band: Float): Boolean = (value - idle) / (shown - idle) >= 1f - band

    private companion object {
        /** A trunk steeper than this is upright rather than lying. */
        const val SLOPED = 45f

        /** Feet further under the hips than this, in trunk lengths, belong to someone who is up, not lying on the mat. */
        const val LEGS_DOWN = 0.6f

        /** A trunk at least this steep is upright rather than leaning over the front leg. */
        const val TALL = 65f

        /** Thighs further apart than this are in a stride or a half kneel. */
        const val STRIDE = 30f

        /** A hand at the head is at most this far to the side of the shoulders' middle, in trunk lengths. */
        const val BESIDE_HEAD = 0.6f

        /** Knees straighter than this still stand. */
        const val LOOSE_KNEE = 160f

        /** How far under the hips the knees of a hanging body are, in trunk lengths. */
        const val LOW_KNEE = 0.5f

        /** Hands carrying the body are at least this far under the shoulders, in trunk lengths. */
        const val LOW_HAND = 0.6f

        /** The knees soft and well under the hips, so neither standing nor sitting. */
        fun hangsLoose(legs: List<Leg>, knee: Float?, trunk: Float): Boolean =
            knee != null && knee <= LOOSE_KNEE && legs.mapNotNull { leg -> leg.knee?.let { it.y - leg.hip.y } }.average(1).let { it != null && it > trunk * LOW_KNEE }

        fun degrees(up: Float, along: Float) = Math.toDegrees(atan2(up, along).toDouble()).toFloat()

        fun List<Float>.average(atLeast: Int): Float? = if (size < atLeast) null else average().toFloat()

        /** How much higher, in trunk lengths, the ankles stand with the heels raised [pitch] degrees. */
        fun heelRise(pitch: Float): Float {
            fun height(degrees: Float) = sin(Math.toRadians(degrees.toDouble())).toFloat() * FOOT
            return (height(ANKLE_OVER_BALL + pitch) - height(ANKLE_OVER_BALL)) / TRUNK
        }

        /** From the ball of the foot to the ankle: metres, and degrees over the floor with the foot flat. */
        const val FOOT = 0.1485f
        const val ANKLE_OVER_BALL = 25.2f
    }
}

/**
 * How far the shoulders are over where they stand with the heels down, in trunk lengths. The flat height is learned from
 * the lowest the person stands, and slowly follows someone who shifts about.
 */
internal class HeelMeter {
    private var flat: Float? = null

    fun reset() {
        flat = null
    }

    fun update(dtMs: Long, pose: MotionPose): Float? {
        val shoulders = pose.shoulderCenter.y
        val trunk = hypot(pose.shoulderCenter.x - pose.hipCenter.x, shoulders - pose.hipCenter.y)
        if (trunk < 1e-3f) return null
        val from = flat ?: shoulders
        // The picture's y points down, so standing lower reads higher.
        val pace = if (shoulders > from) SETTLE_MS else FOLLOW_MS
        val now = from + (shoulders - from) * (1f - exp(-dtMs / pace))
        flat = now
        return (now - shoulders) / trunk
    }

    private companion object {
        const val SETTLE_MS = 150f
        const val FOLLOW_MS = 8_000f
    }
}
