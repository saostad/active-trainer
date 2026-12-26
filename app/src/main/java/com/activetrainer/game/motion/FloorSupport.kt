package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Something the figure leans on, [z] metres ahead of the hips' resting point and [top] metres high: a [Kind.WALL] with its face
 * there, a [Kind.BENCH] from there on, or a [Kind.ROLL] lying [across] under the body: a towel under the screen-left knee, or a
 * foam roller under the back. [Kind.BLOCKS] is anything else, built of [blocks] from the farthest to the nearest.
 */
internal data class StageProp(
    val kind: Kind,
    val z: Float,
    val top: Float,
    /** How far a roll reaches from the body's middle, away from the viewer and toward them. */
    val across: Pair<Float, Float> = 0.02f to 0.25f,
    val blocks: List<StageBlock> = emptyList(),
) {
    enum class Kind { WALL, BENCH, ROLL, BLOCKS }

    /** The same prop on the other side of a figure facing the viewer. */
    fun mirrored() = copy(blocks = blocks.map { it.copy(left = -it.right, right = -it.left) })
}

/** A plain block in metres: [left] to [right] of the body's middle on the screen, over the floor, and ahead of the hips' resting point. */
internal data class StageBlock(
    val left: Float, val right: Float, val bottom: Float, val top: Float, val back: Float, val front: Float,
    /** A pillow or a mattress, lighter than wood and walls. */
    val soft: Boolean = false,
)

// Moves carried on the hands, worked out in metres on the figure's own limb lengths, side-on: z ahead, y up. Whatever
// holds the body, hands, toes or knees, stays exactly where it is while the rest moves over it.

internal const val TRUNK = 0.4748f
private const val LEG = 0.446f + 0.466f
private const val THIGH = 0.446f
private const val UPPER_ARM = 0.2535f
private const val FOREARM = 0.2656f

/** The wrist's height over a flat palm. */
internal const val WRIST = 0.045f

/** The shoulders' height over straight arms, the slope of a plank down to the toes, and how far behind the hands these are. */
private const val ON_HANDS = 0.560f
private const val PLANK_SLOPE = 16.8f
private const val PLANK_REACH = 1.305f

/** The knee joint's height when it rests on the mat. */
private const val KNEE = 0.062f

internal class At(val z: Float, val y: Float) {
    operator fun plus(o: At) = At(z + o.z, y + o.y)
    operator fun minus(o: At) = At(z - o.z, y - o.y)
    val length get() = hypot(z, y)
}

internal fun toward(degrees: Float, length: Float): At {
    val r = degrees * PI.toFloat() / 180f
    return At(length * cos(r), length * sin(r))
}

private fun degrees(radians: Float) = radians * 180f / PI.toFloat()

/** The ankle above and behind the toes it stands on, with the heel raised [pitch] degrees. */
internal fun ankleOver(toes: At, pitch: Float) = toes + toward(180f - 25.2f - pitch, 0.1485f)

/** A body on its hands: the guide's arms and trunk, and the leg directions, from where its joints are. */
internal fun PoseGuide.carried(hips: At, shoulder: At, hand: At, legs: BodyMotion, fingers: Float, elbowBack: Boolean): PoseGuide {
    fun Float.units() = this / TRUNK
    fun point(p: At) = Point((p.z - hips.z).units(), -(p.y - hips.y).units())
    val reach = hand - shoulder
    val d = reach.length.coerceIn(0.05f, (UPPER_ARM + FOREARM) * 0.998f)
    val axis = atan2(reach.y, reach.z)
    val turn = acos(((UPPER_ARM * UPPER_ARM + d * d - FOREARM * FOREARM) / (2 * UPPER_ARM * d)).coerceIn(-1f, 1f))
    // Of the two ways an elbow can bend, the one toward the feet, or toward the floor.
    val elbow = listOf(axis + turn, axis - turn).map { shoulder + toward(degrees(it), UPPER_ARM) }.minBy { if (elbowBack) it.z else it.y }
    val arm = GuideLimb(point(shoulder), point(elbow), point(hand))
    // The hand keeps facing what it presses on whichever way the forearm comes in.
    val forearm = degrees(atan2(hand.z - elbow.z, elbow.y - hand.y))
    val palm = leftHand?.copy(bend = fingers - forearm)
    val trunk = degrees(atan2(shoulder.z - hips.z, shoulder.y - hips.y))
    return copy(leftArm = arm, rightArm = arm, leftHand = palm, rightHand = palm, pelvisPitch = trunk, motion = legs)
}

/** What a push-up turns over and presses on. */
internal enum class PushUp { FLOOR, KNEES, BENCH, WALL }

/** A push-up [down] of the way to its bottom: one straight line from the shoulders to the feet, the hands never moving. */
internal fun PushUp.pose(base: PoseGuide, down: Float): PoseGuide {
    class Frame(val pivot: At, val angle: Float, val heel: Float)
    val legs = if (this == PushUp.KNEES) THIGH else LEG
    val body = legs + TRUNK
    fun frame(t: Float): Frame = when (this) {
        PushUp.FLOOR -> {
            val heel = 50f + 24f * t
            val ankle = ankleOver(At(0f, 0.0135f), heel)
            val height = ON_HANDS - 0.320f * t
            Frame(ankle, degrees(asin((height - ankle.y) / body)), heel)
        }
        PushUp.KNEES -> {
            // Lower down, the front of the thighs over the knees takes the weight.
            val knee = KNEE - 0.012f + 0.042f * t
            Frame(At(0f, knee), degrees(asin((ON_HANDS - 0.310f * t - knee) / body)), 0f)
        }
        PushUp.BENCH -> {
            val heel = 34f + 10f * t
            Frame(ankleOver(At(0f, 0.0135f), heel), 42f - 11f * t, heel)
        }
        PushUp.WALL -> Frame(At(0f, 0.0765f), 78f - 10f * t, 0f)
    }
    fun hips(f: Frame) = f.pivot + toward(f.angle, legs)
    fun shoulder(f: Frame) = f.pivot + toward(f.angle, body)
    val top = frame(0f)
    val high = shoulder(top)
    val hand = when (this) {
        PushUp.FLOOR, PushUp.KNEES -> At(high.z - 0.03f, WRIST)
        PushUp.BENCH -> At(high.z + 0.22f, BENCH_TOP + WRIST)
        PushUp.WALL -> At(high.z + 0.505f, 1.36f)
    }
    val now = frame(down)
    val centre = hips(top).z
    fun At.centred() = At(z - centre, y)
    // Down the legs, as an angle from vertical, positive forward.
    val leg = -(90f - now.angle)
    val limb = if (this == PushUp.KNEES) LegMotion.stride(leg, -128f, 100f) else LegMotion.stride(leg, leg, now.heel)
    val prop = when (this) {
        PushUp.BENCH -> StageProp(StageProp.Kind.BENCH, hand.z - centre - 0.10f, BENCH_TOP)
        PushUp.WALL -> StageProp(StageProp.Kind.WALL, hand.z - centre + WRIST, WALL_TOP)
        else -> null
    }
    val held = base.carried(
        hips(now).centred(), shoulder(now).centred(), hand.centred(), BodyMotion(limb, limb, depth = hips(now).z - centre),
        fingers = if (this == PushUp.WALL) 176f else 86f, elbowBack = this != PushUp.WALL,
    )
    return held.copy(prop = prop)
}

private const val BENCH_TOP = 0.50f
private const val WALL_TOP = 1.95f

/** From a high plank the feet walk in one after the other, the knees bending over the mat and the hips rising, the hands and shoulders still. */
internal fun plankWalkIn(base: PoseGuide, t: Float): PoseGuide {
    val shoulder = At(0f, ON_HANDS)
    val hand = At(0f, WRIST)
    val toesOut = -PLANK_REACH
    val step = 0.50f
    fun toes(foot: Float): At {
        val u = smooth(foot)
        return At(toesOut + step * u, 0.0135f + 0.07f * 4f * u * (1f - u))
    }
    // The hips rise ahead of the knees, so these fold over the mat without touching it.
    fun hipsAt(u: Float) = shoulder + toward(180f + PLANK_SLOPE - 36f * smooth(u / 0.6f), TRUNK)
    val hips = hipsAt(t)
    val centre = hipsAt(0f).z
    fun leg(foot: Float): LegMotion {
        val ankle = ankleOver(toes(foot), 56f) - hips
        return LegMotion.reach(ankle.z, -ankle.y, 56f)
    }
    val legs = BodyMotion(leg(t / 0.58f), leg((t - 0.42f) / 0.58f), depth = hips.z - centre)
    fun At.centred() = At(z - centre, y)
    return base.carried(hips.centred(), shoulder.centred(), hand.centred(), legs, fingers = 86f, elbowBack = true)
}

/** The two directions of a limb of lengths [upper] and [lower] reaching along [way], bending toward [bend]. */
internal fun bent(way: Vec3, upper: Float, lower: Float, bend: Vec3): Pair<Vec3, Vec3> {
    val d = way.length.coerceAtMost((upper + lower) * 0.998f)
    val axis = way.normalized()
    val aside = (bend - axis * bend.dot(axis)).normalized()
    val along = (upper * upper + d * d - lower * lower) / (2f * d)
    val first = (axis * along + aside * sqrt((upper * upper - along * along).coerceAtLeast(0f))).normalized()
    return first to (axis * d - first * upper).normalized()
}

/**
 * A high plank walked sideways, [t] of the way: the hand and foot nearest the viewer step out, the body follows over
 * them, and the other hand and foot close in. Backwards it is the walk back.
 */
internal fun plankWalkAside(base: PoseGuide, t: Float): PoseGuide {
    val step = 0.24f
    val shoulder = At(0f, ON_HANDS)
    val hips = shoulder + toward(180f + PLANK_SLOPE, TRUNK)
    val body = -step * smooth(t)
    fun gone(side: Int) = smooth(if (side == 0) t / 0.55f else (t - 0.45f) / 0.55f)
    fun lift(side: Int) = 4f * gone(side) * (1f - gone(side))
    fun out(side: Int) = if (side == 0) -1f else 1f
    fun arm(side: Int): ArmAim {
        val aside = -step * gone(side) - body
        val (upper, lower) = bent(Vec3(aside, WRIST + 0.07f * lift(side) - shoulder.y, 0f), UPPER_ARM, FOREARM, Vec3(0f, 0f, -1f))
        return ArmAim.Along(upper.copy(x = upper.x * out(side)), lower.copy(x = lower.x * out(side)))
    }
    fun leg(side: Int): LegMotion {
        val ankle = ankleOver(At(-PLANK_REACH, 0.0135f + 0.06f * lift(side)), 56f) - hips
        val (thigh, shin) = bent(Vec3(-step * gone(side) - body, ankle.y, ankle.z), THIGH, LEG - THIGH, Vec3(0f, -1f, 0.2f))
        return LegMotion(thigh, shin, 56f)
    }
    val held = base.carried(At(0f, hips.y), At(-hips.z, shoulder.y), At(-hips.z, WRIST), BodyMotion(leg(0), leg(1), shift = body), fingers = 86f, elbowBack = true)
    return held.copy(leftArm = held.leftArm.copy(aim = arm(0)), rightArm = held.rightArm.copy(aim = arm(1)))
}

/**
 * A bridge lifted [up] of the way from lying to one line from the shoulders to the knees, [slope] degrees at the top.
 * The shoulders, hands and feet stay where they are; on the [heels] the legs are nearly straight. A leg the pose
 * holds up stays in line with the other thigh.
 */
internal fun bridge(base: PoseGuide, up: Float, slope: Float, heels: Boolean = false): PoseGuide {
    if (base.view == GuideView.FACING_LEFT) return bridge(base.mirrored(), up, slope, heels).mirrored()
    val shoulder = At(-TRUNK, 0.12f)
    val tilt = slope * up
    val hips = shoulder + toward(tilt, TRUNK)
    val foot = (if (heels) At(0.89f, 0.085f) else At(0.50f, 0.0765f)) - hips
    val planted = LegMotion.reach(foot.z, -foot.y, if (heels) -76f else 0f)
    val raised = LegMotion(planted.thigh, planted.thigh, -50f - degrees(asin(planted.thigh.y)))
    fun leg(guide: GuideLimb) = if (guide.end.y < -0.5f) raised else planted
    return base.copy(
        leftArm = base.leftArm.copy(start = Point(-cos(tilt * PI.toFloat() / 180f), sin(tilt * PI.toFloat() / 180f))),
        rightArm = base.rightArm.copy(start = Point(-cos(tilt * PI.toFloat() / 180f), sin(tilt * PI.toFloat() / 180f))),
        pelvisPitch = -90f - tilt, headPitch = tilt * 1.4f,
        motion = BodyMotion(leg(base.leftLeg), leg(base.rightLeg), depth = hips.z),
    )
}

/** Face down with the chest up, the arms drawn [pulled] of the way from reaching ahead to the elbows at the ribs, clear of the mat. */
internal fun pronePull(from: PoseGuide, to: PoseGuide, pulled: Float): PoseGuide {
    val wide = sin(PI.toFloat() * pulled)
    fun mix(a: Float, b: Float) = a + (b - a) * pulled
    val aim = ArmAim.Holding(
        Hold.HEAD,
        Vec3(mix(0.20f, 0.27f) + 0.10f * wide, mix(0.27f, -0.23f), mix(0.02f, 0.02f)),
        Vec3(1f, mix(0f, -1.6f), -0.35f),
    )
    val pose = from.lerp(to, pulled)
    return pose.copy(leftArm = pose.leftArm.copy(aim = aim), rightArm = pose.rightArm.copy(aim = aim))
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun mix(a: At, b: At, t: Float) = At(mix(a.z, b.z, t), mix(a.y, b.y, t))
private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** Where a body side-on has its joints, both sides alike but for the legs. */
private class Stance(val hips: At, val shoulder: At, val hand: At, val ankle: At)

/** [down] of the way from standing tall over the feet of [low] to it, the arms hanging until the hands reach the floor. */
private fun PoseGuide.lowered(low: Stance, down: Float): PoseGuide {
    val tall = At(low.ankle.z, low.ankle.y + LEG * 0.998f)
    val hips = mix(tall, low.hips, down)
    val upright = degrees(atan2(low.shoulder.y - low.hips.y, low.shoulder.z - low.hips.z))
    val shoulder = hips + toward(mix(90f, upright, down), TRUNK)
    val reach = low.hand - low.shoulder
    val hand = shoulder + mix(At(0.03f, -0.517f), reach, down)
    val ankle = low.ankle - hips
    val leg = LegMotion.reach(ankle.z, -ankle.y, 0f)
    val planted = carried(hips, shoulder, hand, BodyMotion(leg, leg, depth = hips.z), fingers = 86f * smooth(down * 2f - 1f), elbowBack = true)
    // Standing, the hands hang loose with the palms to the thighs.
    val turned = smooth(down * 2f)
    return planted.copy(
        leftHand = planted.leftHand?.let { GuideHand.RELAXED_IN.lerp(it, turned) },
        rightHand = planted.rightHand?.let { GuideHand.RELAXED_IN.mirrored().lerp(it, turned) },
    )
}

/**
 * A burpee. Squatting down and standing up the feet stay under the body; between the crouch and the plank the hands
 * carry it and stay where they are, the hips rising to let the knees pass while each foot jumps or steps back.
 */
internal fun MoveDemo.burpee(): MoveDemo {
    val hand = At(0.46f, WRIST)
    val crouchFoot = At(0.25f, 0.0765f)
    val plankFoot = ankleOver(At(hand.z - PLANK_REACH, 0.0135f), 56f)
    val crouched = At(0.43f, 0.55f)
    val crouch = Stance(crouched + toward(200f, TRUNK), crouched, hand, crouchFoot)
    /** Up on the hands, the hips [raised] for a passing knee, the [near] and [far] foot that share of the way back. */
    fun onHands(raised: Float, near: Float, far: Float): PoseGuide {
        val shoulder = mix(crouched, At(hand.z, ON_HANDS), far)
        val hips = shoulder + toward(mix(200f, 180f + PLANK_SLOPE, far) - 24f * raised, TRUNK)
        fun leg(back: Float): LegMotion {
            val ankle = mix(crouchFoot, plankFoot, back) + At(0f, 0.16f * 4f * back * (1f - back)) - hips
            return LegMotion.reach(ankle.z, -ankle.y, 56f * back)
        }
        return CircuitPoses.PLANK.carried(hips, shoulder, hand, BodyMotion(leg(near), leg(far), depth = hips.z), fingers = 86f, elbowBack = true)
    }
    fun PoseGuide.back(near: Boolean) = if (this === CircuitPoses.PLANK || near && this === CircuitPoses.CROUCH_STEP_BACK) 1f else 0f
    fun PoseGuide.down() = if (this === CircuitPoses.SIDE_STAND) 0f else 1f
    val (first, last) = from to to
    if (first.down() + last.down() < 2f) {
        return posed(first.down(), last.down()) { CircuitPoses.CROUCH.lowered(crouch, it) }
    }
    return posed(0f, if (first === last) 0f else 1f) { t ->
        fun back(near: Boolean) = mix(first.back(near), last.back(near), t)
        onHands(4f * t * (1f - t), back(true), back(false))
    }
}

/** Folded over, the rounded back carries the shoulders this much higher (metres) than a straight one would. */
private const val ROUNDED_RISE = 0.045f

/** How far out each hand is after each of its steps when they walk from the feet to a plank, taking turns, the near one first. */
private val HAND_STEPS = arrayOf(floatArrayOf(0f, 0.2f, 0.6f, 1f), floatArrayOf(0f, 0.4f, 0.8f, 1f))

/**
 * Folding down to the floor and walking the hands out to a plank and back, over toes that never move. The planted hand
 * stays put while the other one steps, and the hips follow wherever straight legs and a straight back let them.
 */
internal fun MoveDemo.armWalk(): MoveDemo {
    val toes = At(-0.30f, 0.0135f)
    val near = toes.z + 0.24f
    val far = toes.z + PLANK_REACH
    fun hands(t: Float): List<At> = HAND_STEPS.mapIndexed { side, steps ->
        // Six steps in all: the near hand takes the even ones, the far hand the odd ones.
        val done = ((t * 6f - side) / 2f).coerceIn(0f, 3f)
        val step = done.toInt().coerceAtMost(2)
        val u = smooth((done - step) * 2f)
        At(mix(near, far, mix(steps[step], steps[step + 1], u)), WRIST - ROUNDED_RISE * (1f - t).pow(0.6f) + 0.09f * 4f * u * (1f - u))
    }
    fun stance(t: Float): Stance {
        val out = hands(t)
        val shoulder = At((out[0].z + out[1].z) / 2f - 0.02f, ON_HANDS - 0.085f * (1f - t))
        val ankle = ankleOver(toes, 56f * smooth(t * 1.2f - 0.2f))
        val line = shoulder - ankle
        val leg = LEG * 0.985f
        val d = line.length.coerceAtMost((leg + TRUNK) * 0.9995f)
        val turn = degrees(acos(((leg * leg + d * d - TRUNK * TRUNK) / (2f * leg * d)).coerceIn(-1f, 1f)))
        return Stance(ankle + toward(degrees(atan2(line.y, line.z)) + turn, leg), shoulder, out[0], ankle)
    }
    /** Folded over, the pelvis tips less than the shoulders and the back rounds between them. */
    fun PoseGuide.rounded() = copy(pelvisPitch = pelvisPitch!!.let { it - 0.35f * (it - 90f).coerceAtLeast(0f) })
    fun walked(t: Float): PoseGuide {
        val at = stance(t)
        val ankle = at.ankle - at.hips
        val leg = LegMotion.reach(ankle.z, -ankle.y, 56f * smooth(t * 1.2f - 0.2f))
        val legs = BodyMotion(leg, leg, depth = at.hips.z)
        val arms = hands(t).map { CircuitPoses.FOLD.carried(at.hips, at.shoulder, it, legs, fingers = 86f, elbowBack = true) }
        return arms[0].copy(rightArm = arms[1].rightArm, rightHand = arms[1].rightHand).withFeet(FootPose.TUCKED_TOES).rounded()
    }
    val (first, last) = from to to
    fun PoseGuide.out() = if (this === CircuitPoses.PLANK) 1f else 0f
    fun PoseGuide.down() = if (this === CircuitPoses.SIDE_STAND) 0f else 1f
    return if (first.down() + last.down() < 2f) {
        posed(first.down(), last.down()) { CircuitPoses.FOLD.lowered(stance(0f), it).rounded() }
    } else posed(first.out(), last.out(), ::walked)
}
