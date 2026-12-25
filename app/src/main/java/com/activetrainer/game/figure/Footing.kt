package com.activetrainer.game.figure

import com.activetrainer.game.motion.FootPose
import com.activetrainer.game.motion.PoseGuide
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Stands a pose on its feet. A guide only says how the limbs lie around the hips, so on its own a squat would slide
 * its feet under a still pelvis and a lifted knee would leave the body leaning on nothing. For a guide with a
 * [PoseGuide.stance] the feet of that stance stay where they are on the floor, a foot moves only when the pose steps,
 * and the body shifts until its weight is over whatever it stands on. The legs are then solved to reach.
 */
internal object Footing {
    /** A pose standing in place: where the ball of each foot is, and which feet carry it. */
    class Stand(bones: Int) {
        val pose = FigurePose(bones)
        val balls = Array(2) { Vec3.ZERO }
        val feet = Array(2) { Quat.IDENTITY }
        val knees = Array(2) { Vec3.ZERO }
        val down = BooleanArray(2)
    }

    private const val CACHED = 48
    private val stands = object : LinkedHashMap<Pair<FigureSkeleton, PoseGuide>, Stand>(CACHED, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<FigureSkeleton, PoseGuide>, Stand>) = size > CACHED
    }

    /** [guide] standing on its [PoseGuide.stance]. */
    fun stand(skeleton: FigureSkeleton, guide: PoseGuide): Stand = synchronized(stands) {
        stands.getOrPut(skeleton to guide) { Solver(skeleton).stand(guide) }
    }

    /**
     * Sets the legs and hips of [out], already turned [t] of the way from [a] to [b], so that planted feet stay put,
     * a stepping foot clears the floor, and a foot lifts only once the weight has moved off it.
     */
    fun between(skeleton: FigureSkeleton, a: Stand, b: Stand, t: Float, out: FigurePose) = Solver(skeleton).between(a, b, t, out)

    /** Two feet closer than this (metres) to where they stood have not stepped. */
    private const val STEP = 0.15f

    /** A foot whose ankle is this much higher than the other's is off the floor. */
    private const val LIFTED = 0.16f

    /** How high a stepping foot passes over the floor. */
    private const val STEP_HEIGHT = 0.07f

    /** Legs stay this much short of locked straight. */
    private const val REACH = 0.9985f

    /** A relaxed stance turns the toes out a little, a wide one more. */
    private const val TOES_OUT = 9f
    private const val TOES_APART = 22f
    private const val TOES_WIDE = 28f

    /** Metres between feet that stand under the hips, and that stand well apart. */
    private const val FEET_CLOSE = 0.30f
    private const val FEET_APART = 0.75f

    /** The share of a move by which the weight has shifted, and when the unloaded foot leaves the floor. */
    private const val SHIFTED_BY = 0.5f
    private const val LIFTS_AT = 0.3f

    /** How far the body leans over the standing leg as the other foot steps. */
    private const val STEP_LEAN = 0.85f

    private const val TIPTOE = 40f

    /** How far back a foot has to be before its heel comes up. */
    private const val HEEL_UP_BEHIND = 0.22f
    private const val HEEL_UP = 46f

    private class Solver(private val sk: FigureSkeleton) {
        private val rest = sk.restPosition
        private val g = FloatArray(sk.boneCount * 16)
        private val floor = (rest[sk.ball[0]].y + rest[sk.ball[1]].y) / 2f
        private val toBall = Array(2) { s -> sk.restRotation[sk.foot[s]].conjugate().rotate(rest[sk.ball[s]] - rest[sk.foot[s]]) }
        private val upper = (rest[sk.calf[0]] - rest[sk.thigh[0]]).length
        private val lower = (rest[sk.foot[0]] - rest[sk.calf[0]]).length

        private fun at(bone: Int) = Mat4.translation(g, bone * 16)

        fun stand(guide: PoseGuide): Stand {
            val home = guide.stance?.takeIf { it != guide.copy(stance = null) }?.let { stand(if (it.stance == null) it.copy(stance = it) else it) }
            val out = Stand(sk.boneCount)
            val pose = out.pose
            FigurePoser.solve(sk, guide.copy(stance = null), pose)
            sk.globals(pose, g)
            val ankle = Array(2) { at(sk.foot[it]) }
            val low = minOf(ankle[0].y, ankle[1].y)
            val modes = arrayOf(guide.leftFoot, guide.rightFoot)
            for (s in 0..1) out.down[s] = ankle[s].y - low < LIFTED
            // Feet that stay on the spots of their stance keep its turnout too.
            val wide = abs(ankle[1].x - ankle[0].x)
            val stood = home?.let { abs(it.balls[1].x - it.balls[0].x) }?.takeIf { abs(it - wide) < STEP * 1.4f } ?: wide
            for (s in 0..1) {
                // Only a foot standing behind the other one: the leg that carries a kick keeps its heel down.
                val behind = out.down[1 - s] && ankle[s].z - ankle[1 - s].z < -HEEL_UP_BEHIND
                out.feet[s] = if (out.down[s]) planted(s, modes[s], behind, stood) else global(pose, sk.foot[s])
                out.knees[s] = bend(s)
                out.balls[s] = if (out.down[s]) ankle[s] + out.feet[s].rotate(toBall[s]) else at(sk.ball[s])
            }
            // Where the feet go on the floor, and with them the hips.
            val natural = out.balls.copyOf()
            val both = out.down[0] && out.down[1]
            val spots = home?.balls ?: natural
            val shift: Vec3
            if (!both) {
                val s = if (out.down[0]) 0 else 1
                shift = spots[s] - natural[s]
                out.balls[s] = spots[s]
            } else {
                val moved = Array(2) { natural[it] - spots[it] }
                val apart = moved[1] - moved[0]
                if (home == null) {
                    shift = Vec3(-(natural[0].x + natural[1].x) / 2f, 0f, 0f)
                    for (s in 0..1) out.balls[s] = natural[s] + shift
                } else if (hypot(apart.x, apart.z) < STEP) {
                    shift = (moved[0] + moved[1]) * -0.5f
                    for (s in 0..1) out.balls[s] = spots[s]
                } else {
                    // The foot that is nearer to where it stood stays, the other one steps.
                    val d = FloatArray(2) { hypot(moved[it].x, moved[it].z) }
                    if (abs(d[0] - d[1]) < 0.02f) {
                        shift = (moved[0] + moved[1]) * -0.5f
                        for (s in 0..1) out.balls[s] = natural[s] + shift
                    } else {
                        val stays = if (d[0] < d[1]) 0 else 1
                        shift = moved[stays] * -1f
                        out.balls[stays] = spots[stays]
                        out.balls[1 - stays] = natural[1 - stays] + shift
                    }
                }
            }
            val lowestBall = (0..1).filter { out.down[it] }.minOf { natural[it].y }
            pose.pelvis += Vec3(shift.x, floor - lowestBall, shift.z)
            for (s in 0..1) if (out.down[s]) out.balls[s] = out.balls[s].copy(y = floor)
            // Move the hips until the weight is over the feet. The knees follow them, so settle in a few rounds.
            repeat(BALANCE_ROUNDS) {
                plant(out)
                pose.pelvis += toBalance(out)
            }
            plant(out)
            for (s in 0..1) if (!out.down[s]) {
                out.balls[s] = at(sk.ball[s])
                out.feet[s] = global(pose, sk.foot[s])
            }
            FigurePoser.holdArms(sk, guide, pose)
            return out
        }

        /** The planted feet and legs of [out] under its hips, which sink when a foot is out of reach. */
        private fun plant(out: Stand) {
            sink(out.pose, out.balls, out.feet, out.down)
            sk.globals(out.pose, g)
            for (s in 0..1) if (out.down[s]) reach(out.pose, s, out.balls[s], out.feet[s], out.knees[s])
            sk.globals(out.pose, g)
        }

        fun between(a: Stand, b: Stand, t: Float, out: FigurePose) {
            val ends = arrayOf(a, b)
            fun lifts(s: Int) = a.down[s] != b.down[s]
            val oneLeg = lifts(0) != lifts(1)
            // Going up onto one leg the weight shifts first; coming down it stays until the foot is back.
            val rising = oneLeg && (0..1).any { a.down[it] && !b.down[it] }
            val up = if (rising) t else 1f - t
            fun apart(s: Stand) = (s.balls[1] - s.balls[0]).let { hypot(it.x, it.z) }
            val wider = apart(b) - apart(a)
            val shifted = when {
                oneLeg -> smooth(up / SHIFTED_BY).let { if (rising) it else 1f - it }
                // Stepping out, the weight follows the foot; stepping in, it goes first.
                wider > STEP -> smooth((t - 0.3f) / 0.7f)
                wider < -STEP -> smooth(t / 0.7f)
                else -> t
            }
            val from = a.pose.pelvis
            val to = b.pose.pelvis
            out.pelvis = Vec3(from.x + (to.x - from.x) * shifted, from.y + (to.y - from.y) * t, from.z + (to.z - from.z) * shifted)
            sk.globals(out, g)
            if (!oneLeg && abs(wider) > STEP && a.down[0] && a.down[1]) {
                // The other leg carries the body while one foot steps.
                val stays = if ((b.balls[0] - a.balls[0]).length < (b.balls[1] - a.balls[1]).length) 0 else 1
                val lean = a.balls[stays] - weightOf(sk, g)
                val share = STEP_LEAN * 4f * t * (1f - t)
                out.pelvis += Vec3(lean.x * share, 0f, lean.z * share)
                sk.globals(out, g)
            }
            val balls = Array(2) { Vec3.ZERO }
            val feet = Array(2) { Quat.IDENTITY }
            val knees = Array(2) { bend(it) }
            val held = BooleanArray(2)
            for (s in 0..1) {
                held[s] = a.down[s] || b.down[s]
                if (a.down[s] == b.down[s]) {
                    val step = b.balls[s] - a.balls[s]
                    val far = hypot(step.x, step.z)
                    val u = if (far > 0.02f) smooth((t - 0.12f) / 0.76f) else t
                    val arc = if (far > 0.02f) minOf(STEP_HEIGHT, far * 0.35f) * 4f * u * (1f - u) else 0f
                    balls[s] = a.balls[s] + step * u + Vec3(0f, arc, 0f)
                    feet[s] = Quat.slerp(a.feet[s], b.feet[s], u)
                } else {
                    val lifted = if (a.down[s]) t else 1f - t
                    val ground = ends[if (a.down[s]) 0 else 1]
                    val air = ends[if (a.down[s]) 1 else 0]
                    val u = ((lifted - LIFTS_AT) / (1f - LIFTS_AT)).coerceIn(0f, 1f)
                    balls[s] = ground.balls[s] + (air.balls[s] - ground.balls[s]) * u
                    feet[s] = Quat.slerp(ground.feet[s], air.feet[s], u)
                }
            }
            sink(out, balls, feet, BooleanArray(2) { a.down[it] && b.down[it] || oneLeg && held[it] && !lifts(it) })
            sk.globals(out, g)
            for (s in 0..1) if (held[s]) reach(out, s, balls[s], feet[s], knees[s])
        }

        private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

        /** The way a planted foot faces, level with the floor unless it stands on its toes. */
        private fun planted(s: Int, mode: FootPose, behind: Boolean, apart: Float): Quat {
            val relaxed = TOES_OUT + (TOES_APART - TOES_OUT) * smooth((apart - FEET_CLOSE) / (FEET_APART - FEET_CLOSE))
            val out = (if (mode == FootPose.TURNED_OUT) TOES_WIDE else relaxed) * (if (s == 0) -1f else 1f)
            val pitch = when {
                mode == FootPose.TIPTOE -> TIPTOE
                mode == FootPose.TUCKED_TOES || behind -> HEEL_UP
                else -> 0f
            }
            val turn = Quat.axisAngle(Vec3(0f, 1f, 0f), radians(if (behind) 0f else out))
            return (turn * Quat.axisAngle(Vec3(1f, 0f, 0f), radians(pitch)) * sk.restRotation[sk.foot[s]]).normalized()
        }

        /** The way the knee of side [s] points out of the line from hip to ankle, or forward for a straight leg. */
        private fun bend(s: Int): Vec3 {
            val hip = at(sk.thigh[s])
            val line = (at(sk.foot[s]) - hip).normalized()
            val out = (at(sk.calf[s]) - hip).let { it - line * it.dot(line) }
            val toes = Vec3(if (s == 0) -0.16f else 0.16f, 0f, 1f)
            return (out + toes * 0.03f).normalized()
        }

        private fun ankle(s: Int, ball: Vec3, foot: Quat) = ball - foot.rotate(toBall[s])

        /** Lowers the hips of [pose] until every foot in [down] is within a leg's length. */
        private fun sink(pose: FigurePose, balls: Array<Vec3>, feet: Array<Quat>, down: BooleanArray) {
            sk.globals(pose, g)
            val full = (upper + lower) * REACH
            var drop = 0f
            for (s in 0..1) if (down[s]) {
                val hip = at(sk.thigh[s])
                val to = ankle(s, balls[s], feet[s])
                val flat = hypot(to.x - hip.x, to.z - hip.z).coerceAtMost(full * 0.98f)
                drop = maxOf(drop, hip.y - to.y - sqrt(full * full - flat * flat))
            }
            if (drop > 0f) pose.pelvis += Vec3(0f, -drop, 0f)
        }

        /** Turns the leg of side [s] so its ball lands on [ball] with the foot facing [foot]. Needs [g] up to date. */
        private fun reach(pose: FigurePose, s: Int, ball: Vec3, foot: Quat, knee: Vec3) {
            val hip = at(sk.thigh[s])
            val line = ankle(s, ball, foot) - hip
            val d = line.length.coerceIn(abs(upper - lower) + 0.02f, (upper + lower) * REACH)
            val axis = line.normalized()
            val out = (knee - axis * knee.dot(axis)).let { if (it.length < 1e-3f) Vec3(0f, 0f, 1f) else it.normalized() }
            val along = (upper * upper + d * d - lower * lower) / (2f * d)
            val aside = sqrt((upper * upper - along * along).coerceAtLeast(0f))
            val thighWay = (axis * along + out * aside).normalized()
            val shinWay = (axis * d - thighWay * upper).normalized()
            val parent = global(pose, sk.asset.bones[sk.thigh[s]].parent)
            val thigh = FigurePoser.hinged(aim(parent, sk.thigh[s], sk.calf[s], thighWay), FigurePoser.KNEE_HINGE, thighWay, shinWay, FigurePoser.THIGH_ROLL)
            val calf = aim(thigh, sk.calf[s], sk.foot[s], shinWay)
            pose.rotations[sk.thigh[s]] = (parent.conjugate() * thigh).normalized()
            for (i in 1 until sk.thighChain[s].size) pose.rotations[sk.thighChain[s][i]] = Quat.IDENTITY
            sk.shareTwist(pose, sk.thighChain[s])
            pose.rotations[sk.calf[s]] = (thigh.conjugate() * calf).normalized()
            pose.rotations[sk.foot[s]] = (calf.conjugate() * foot).normalized()
            // The toes stay level on the floor under a raised heel; in the air they follow the foot.
            val level = (ball.y - floor).let { 1f - (it / 0.10f).coerceIn(0f, 1f) }
            val toes = sk.asset.bones[sk.ball[s]].restRotation
            val pitched = (foot * sk.restRotation[sk.foot[s]].conjugate()).normalized()
            val ahead = pitched.rotate(Vec3(0f, 0f, 1f))
            val yaw = Quat.axisAngle(Vec3(0f, 1f, 0f), kotlin.math.atan2(ahead.x, ahead.z))
            val flat = (foot.conjugate() * yaw * sk.restRotation[sk.ball[s]]).normalized()
            pose.rotations[sk.ball[s]] = Quat.slerp(toes, flat, level)
        }

        /** The global turn of [bone], hung from [parent], that swings it from its rest straight to [way]. */
        private fun aim(parent: Quat, bone: Int, child: Int, way: Vec3): Quat {
            val base = (parent * sk.asset.bones[bone].restRotation).normalized()
            return (Quat.fromTo(base.rotate(sk.asset.bones[child].restTranslation), way) * base).normalized()
        }

        private fun global(pose: FigurePose, bone: Int): Quat {
            var b = bone
            var q = Quat.IDENTITY
            while (b >= 0) {
                q = (pose.rotations[b] * q).normalized()
                b = sk.asset.bones[b].parent
            }
            return q
        }

        /** How far the hips have to move for the weight of [out] to be over the feet it stands on. */
        private fun toBalance(out: Stand): Vec3 {
            val weight = weightOf(sk, g)
            var x0 = Float.MAX_VALUE
            var x1 = -Float.MAX_VALUE
            var z0 = Float.MAX_VALUE
            var z1 = -Float.MAX_VALUE
            for (s in 0..1) if (out.down[s]) {
                val ball = at(sk.ball[s])
                val heel = at(sk.foot[s])
                val raised = heel.y - ball.y > 0.10f
                x0 = minOf(x0, ball.x, heel.x)
                x1 = maxOf(x1, ball.x, heel.x)
                z0 = minOf(z0, if (raised) ball.z - 0.02f else heel.z)
                z1 = maxOf(z1, ball.z)
            }
            fun into(v: Float, from: Float, to: Float) = v.coerceIn(minOf(from, to), maxOf(from, to)) - v
            return Vec3(into(weight.x, x0, x1), 0f, into(weight.z, z0, z1))
        }

        private companion object {
            const val BALANCE_ROUNDS = 8
        }
    }

    /** The body's centre of mass, from each part's usual share of a person's weight. */
    fun weightOf(sk: FigureSkeleton, globals: FloatArray): Vec3 {
        fun at(bone: Int) = Mat4.translation(globals, bone * 16)
        fun Vec3.toward(o: Vec3, share: Float) = this + (o - this) * share
        val hips = at(sk.thigh[0]).toward(at(sk.thigh[1]), 0.5f)
        var sum = hips.toward(at(sk.neck), 0.45f) * 0.497f + at(sk.head) * 0.081f
        for (s in 0..1) {
            sum += at(sk.upperArm[s]).toward(at(sk.lowerArm[s]), 0.44f) * 0.028f
            sum += at(sk.lowerArm[s]).toward(at(sk.hand[s]), 0.68f) * 0.022f
            sum += at(sk.thigh[s]).toward(at(sk.calf[s]), 0.43f) * 0.100f
            sum += at(sk.calf[s]).toward(at(sk.foot[s]), 0.43f) * 0.0465f
            sum += at(sk.foot[s]).toward(at(sk.ball[s]), 0.5f) * 0.0145f
        }
        return sum
    }

    private fun radians(degrees: Float) = degrees * PI.toFloat() / 180f
}
