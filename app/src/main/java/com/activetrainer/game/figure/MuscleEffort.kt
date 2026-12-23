package com.activetrainer.game.figure

import com.activetrainer.game.motion.MoveDemo
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.poseOn
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * How hard each muscle of a move works at one moment of its cycle, on each side of the body, so the figure reddens the
 * muscles under load now: the lifting leg of a march, the thighs at the bottom of a squat.
 *
 * It is read off the figure's own joints: a muscle works harder the further its joint has travelled from the position
 * it rests in, compared with the most it travels in that move. A muscle whose joint keeps still holds the body
 * steady throughout, so it stays fully lit.
 */
internal class MuscleEffort(private val skeleton: FigureSkeleton) {
    private val from = FigurePose(skeleton.boneCount)
    private val to = FigurePose(skeleton.boneCount)
    private val pose = FigurePose(skeleton.boneCount)
    private val rest = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val restAnkle = FloatArray(2)
    private var restHips = 0f
    private val now = FloatArray(MuscleGroup.entries.size * 2)

    /** How much of the body each hand holds up over the floor, 0..1. */
    private val carried = FloatArray(2)

    /** How much of the standing body each leg holds up on its own, how far it is off the ground, raised in front, and with a bent knee, 0..1. */
    private val alone = FloatArray(2)
    private val aloft = FloatArray(2)
    private val ahead = FloatArray(2)
    private val folded = FloatArray(2)

    /** Whether the move stretches the side of the waist it bends away from, instead of working the one it bends to. */
    private var stretched = false

    /** The most each muscle's joint travels over a move, per muscle and side, and last how far it goes onto one leg. */
    private val peaks = HashMap<Any, FloatArray>()

    /** How far the spine bends forward or back (x), twists (y) and bends toward the figure's right (z) over its hips, from rest, in radians. */
    private fun trunkTurn(): Vec3 {
        fun over(p: FigurePose) = skeleton.spine.fold(Quat.IDENTITY) { q, bone -> (q * p.rotations[bone]).normalized() }
        val q = (over(pose) * over(rest).conjugate()).normalized().let { if (it.w < 0f) Quat(-it.x, -it.y, -it.z, -it.w) else it }
        val angle = 2f * acos(min(1f, q.w))
        val axis = Vec3(q.x, q.y, q.z).let { if (it.length < 1e-5f) Vec3.ZERO else it.normalized() }
        return skeleton.restRotation[skeleton.pelvis].rotate(axis) * angle
    }

    /** [demo]'s muscles, each as hard at work as it is in this frame. [cycle] samples the whole move by share 0..1. */
    fun lit(demo: MoveDemo, key: Any, restGuide: PoseGuide, stretch: Boolean, cycle: (Float) -> MoveDemo): ExerciseMuscles {
        stretched = stretch
        FigurePoser.fromGuide(skeleton, restGuide, rest)
        skeleton.globals(rest, globals)
        for (side in 0..1) restAnkle[side] = ankle(side)
        restHips = hipsUp()
        val peak = peaks.getOrPut(key) {
            FloatArray(now.size + 1).also { most ->
                for (i in 0 until SAMPLES) {
                    measure(cycle(i / SAMPLES.toFloat()))
                    for (k in now.indices) most[k] = max(most[k], now[k])
                    most[now.size] = max(most[now.size], max(alone[0], alone[1]))
                }
            }
        }
        val changesFeet = peak[now.size] > 0.5f
        measure(demo)
        fun share(target: MuscleTarget): List<MuscleTarget> {
            val g = target.group.ordinal * 2
            val sides = if (target.side == MuscleSide.BOTH) SIDES else listOf(target.side)
            val most = sides.maxOf { peak[g + index(it)] }
            if (most < STEADY) {
                // Calves that hardly bend still carry the weight from foot to foot.
                if (target.group != MuscleGroup.CALVES || !changesFeet) return listOf(target)
                return sides.map { MuscleTarget(target.group, it, loaded(target.group, index(it)) * (STANCE_LEG + (1f - STANCE_LEG) * alone[index(it)])) }
            }
            return sides.map { MuscleTarget(target.group, it, effort(target.group, index(it), most)) }
        }
        return ExerciseMuscles(demo.muscles.primary.flatMap(::share), demo.muscles.secondary.flatMap(::share))
    }

    private fun effort(group: MuscleGroup, side: Int, most: Float) =
        max(ease(now[group.ordinal * 2 + side] / most) * loaded(group, side), holding(group, side))

    /** How much of its travel a leg muscle works for: a leg in the air has no body to push, one on the ground no thigh to lift. */
    private fun loaded(group: MuscleGroup, side: Int): Float {
        val spared = when (group) {
            MuscleGroup.CALVES -> aloft[side]
            MuscleGroup.GLUTES -> aloft[side] * ahead[side]
            // The front of the thigh straightens the knee and only helps to lift a bent one.
            MuscleGroup.QUADS, MuscleGroup.HAMSTRINGS -> aloft[side] * ahead[side] * folded[side]
            else -> 0f
        }
        return 1f - (1f - ASSIST) * spared
    }

    /** What a muscle does to hold the body up on the hands or on one leg, however still its joint is. */
    private fun holding(group: MuscleGroup, side: Int): Float = when (group) {
        MuscleGroup.OUTER_HIPS -> alone[side] * STANCE_HIP
        MuscleGroup.QUADS, MuscleGroup.CALVES, MuscleGroup.GLUTES -> alone[side] * STANCE_LEG
        MuscleGroup.HAMSTRINGS -> alone[side] * ASSIST
        MuscleGroup.ABS -> max(carried[0], carried[1]) * PLANK_CORE
        MuscleGroup.SHOULDERS, MuscleGroup.CHEST, MuscleGroup.TRICEPS -> carried[side] * PLANK_ARMS
        else -> 0f
    }

    private fun ease(share: Float): Float {
        val t = share.coerceIn(0f, 1f)
        return IDLE + (1f - IDLE) * t * t * (3f - 2f * t)
    }

    /** Screen-left, index 0 in the skeleton's pairs, is the figure's right. */
    private fun index(side: MuscleSide) = if (side == MuscleSide.LEFT) 1 else 0

    private fun travel(bone: Int): Float = 2f * acos(min(1f, abs(pose.rotations[bone].dot(rest.rotations[bone]))))

    private fun at(bone: Int) = Mat4.translation(globals, bone * 16)

    /** The angle at the ankle, in radians: wider with the toes pointed. */
    private fun ankle(side: Int): Float {
        val shin = (at(skeleton.calf[side]) - at(skeleton.foot[side])).normalized()
        val toes = (at(skeleton.ball[side]) - at(skeleton.foot[side])).normalized()
        return acos(shin.dot(toes).coerceIn(-1f, 1f))
    }

    private fun measure(demo: MoveDemo) {
        demo.poseOn(skeleton, from, to, pose)
        skeleton.globals(pose, globals)
        val trunk = skeleton.spine.sumOf { travel(it).toDouble() }.toFloat() + travel(skeleton.pelvis)
        val turn = trunkTurn()
        val upright = (at(skeleton.neck) - at(skeleton.pelvis)).normalized().y > UPRIGHT
        val floor = min(at(skeleton.ball[0]).y, at(skeleton.ball[1]).y)
        val prone = ramp(-forward().y, 0.35f, 0.75f)
        for (s in 0..1) {
            val hand = at(skeleton.hand[s])
            val toes = at(skeleton.ball[s])
            // A hand under a fold stands close to the feet; one far ahead of them, on the floor, has the body to carry.
            carried[s] = if (hand.y - floor > ON_FLOOR) 0f else prone * ramp(hypot(hand.x - toes.x, hand.z - toes.z), 0.55f, 0.95f) *
                ramp(at(skeleton.upperArm[s]).y - hand.y, 0.05f, 0.15f)
        }
        for (s in 0..1) {
            val ball = at(skeleton.ball[s])
            val standing = ramp(at(skeleton.pelvis).y - floor, 0.55f, 0.75f) * (1f - max(carried[0], carried[1]))
            aloft[s] = standing * ramp(ball.y - floor, 0.03f, 0.12f)
            alone[s] = standing * ramp(at(skeleton.ball[1 - s]).y - floor, 0.03f, 0.12f)
            ahead[s] = ramp(at(skeleton.calf[s]).minus(at(skeleton.thigh[s])).normalized().dot(forward()), AHEAD - 0.1f, AHEAD + 0.1f)
            folded[s] = ramp(travel(skeleton.calf[s]), 0.4f, 1.2f)
        }
        for (s in 0..1) {
            val shoulder = travel(skeleton.upperArm[s])
            val clavicle = travel(skeleton.clavicle[s])
            val hip = travel(skeleton.thigh[s])
            val knee = travel(skeleton.calf[s])
            val toes = ankle(s) - restAnkle[s]
            val fingers = skeleton.fingers[s].maxOf { finger -> finger.maxOf(::travel) }
            val hand = max(travel(skeleton.hand[s]), fingers)
            // A leg in the air is held up by the front of the hip.
            val raised = upright && at(skeleton.ball[s]).y - floor > LIFTED
            val lift = if (upright && !raised) hip * ASSIST else hip
            for (group in MuscleGroup.entries) {
                now[group.ordinal * 2 + s] = when (group) {
                    MuscleGroup.NECK_TRAPS -> max(clavicle, travel(skeleton.neck) + travel(skeleton.head))
                    MuscleGroup.SHOULDERS, MuscleGroup.CHEST, MuscleGroup.LATS, MuscleGroup.TRICEPS -> shoulder
                    MuscleGroup.UPPER_BACK -> max(shoulder, clavicle)
                    MuscleGroup.BICEPS -> travel(skeleton.lowerArm[s])
                    MuscleGroup.FOREARMS, MuscleGroup.HANDS_WRISTS -> hand
                    MuscleGroup.LOWER_BACK, MuscleGroup.ABS -> trunk
                    MuscleGroup.OBLIQUES -> {
                        // The waist works on the side it bends to; both sides turn and curl the ribs.
                        val bend = (if ((s == 0) != stretched) turn.z else -turn.z).coerceAtLeast(0f)
                        val turned = bend * BENDS + abs(turn.y) + abs(turn.x) * CURLS
                        // Lying on one side, it is the waist that lifts the hips off the floor.
                        if (abs(across().y) > ON_ONE_SIDE) max(turned, abs(hipsUp() - restHips) * LIFTS_HIPS) else turned
                    }
                    MuscleGroup.HIP_FLEXORS -> lift
                    MuscleGroup.GLUTES, MuscleGroup.OUTER_HIPS, MuscleGroup.INNER_THIGHS -> hip
                    MuscleGroup.QUADS, MuscleGroup.HAMSTRINGS -> max(hip, knee)
                    MuscleGroup.CALVES -> if (toes > 0f) toes else -toes * ASSIST
                }
            }
        }
    }

    private fun ramp(x: Float, from: Float, to: Float) = ((x - from) / (to - from)).coerceIn(0f, 1f)

    /** The way the hips face. */
    private fun forward(): Vec3 {
        val up = (at(skeleton.neck) - at(skeleton.pelvis)).normalized()
        return across().cross(up).normalized()
    }

    /** From the right hip to the left one. */
    private fun across(): Vec3 = (at(skeleton.thigh[1]) - at(skeleton.thigh[0])).normalized()

    /** The hips' height over the lower knee. */
    private fun hipsUp(): Float = at(skeleton.pelvis).y - min(at(skeleton.calf[0]).y, at(skeleton.calf[1]).y)

    private companion object {
        val SIDES = listOf(MuscleSide.RIGHT, MuscleSide.LEFT)

        /** Moments of a cycle looked at to find each muscle's hardest. */
        const val SAMPLES = 24

        /** How steep the line across the hips is for a body lying on one side, and what a metre of lift asks of the waist, in radians of a bend. */
        const val ON_ONE_SIDE = 0.6f
        const val LIFTS_HIPS = 6f

        /** A joint that travels less than this (radians) is being held steady. */
        const val STEADY = 0.14f

        /** How much of its colour a muscle keeps while it rests between efforts. */
        const val IDLE = 0.12f

        /** What a sideways bend and a forward curl ask of the waist, next to a turn. */
        const val BENDS = 2f
        const val CURLS = 0.35f

        /** The share of the load a muscle takes when another one does the lifting. */
        const val ASSIST = 0.35f

        /** How hard holding a plank is for the middle and for the arms, next to the hardest moment of the move. */
        const val PLANK_CORE = 0.85f
        const val PLANK_ARMS = 0.6f

        /** How hard standing on one leg is for the side of its hip and for the leg itself. */
        const val STANCE_HIP = 0.85f
        const val STANCE_LEG = 0.8f

        /** A wrist this close (metres) to the height of the toes has its hand on the floor. */
        const val ON_FLOOR = 0.16f

        /** The trunk's upward lean from which the figure counts as standing. */
        const val UPRIGHT = 0.5f

        /** A foot this much higher (metres) than the other is off the ground. */
        const val LIFTED = 0.06f

        /** How far forward a thigh points before its leg counts as raised in front. */
        const val AHEAD = 0.25f
    }
}
