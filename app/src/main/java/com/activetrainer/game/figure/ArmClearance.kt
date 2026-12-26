package com.activetrainer.game.figure

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Keeps the hands and forearms of a pose out of the head, the trunk and the thighs, clothes included. A pose says where the
 * wrists go for a slim body; a hand that ends up inside this one is moved out to its surface, turned as it was, and the arm
 * follows. A forearm that cuts through the body swings out with its elbow.
 */
internal class ArmClearance(private val skeleton: FigureSkeleton) {
    private val asset = skeleton.asset

    /**
     * One rigid part of the body as it stands at rest: slices across it from [low] up, each with its middle and how far
     * the surface reaches from there each way round.
     */
    private class Part(val bone: Int, val low: Float, val centres: List<Vec3>, val reach: List<FloatArray>) {
        /** How deep [p], a place at rest, is under the surface, and the way out; null outside the part. */
        fun depth(p: Vec3): Pair<Float, Vec3>? {
            val at = (p.y - low) / SLICE - 0.5f
            if (at < -0.5f || at > centres.size - 0.5f) return null
            val i = floor(at).toInt().coerceIn(0, max(0, centres.size - 2))
            val j = min(i + 1, centres.size - 1)
            val t = (at - i).coerceIn(0f, 1f)
            val centre = centres[i] + (centres[j] - centres[i]) * t
            val x = p.x - centre.x
            val z = p.z - centre.z
            val far = hypot(x, z)
            val surface = around(reach[i], x, z) * (1f - t) + around(reach[j], x, z) * t
            return surface - far to (if (far < 1e-4f) Vec3(0f, 0f, 1f) else Vec3(x / far, 0f, z / far))
        }

        private fun around(reach: FloatArray, x: Float, z: Float): Float {
            val at = turn(x, z)
            val i = floor(at).toInt()
            return reach[i % SECTORS] * (1f - (at - i)) + reach[(i + 1) % SECTORS] * (at - i)
        }
    }

    private val parts: List<Part> = run {
        val main = IntArray(asset.vertexCount) { v ->
            var best = 0
            for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
            asset.joints[v * 4 + best]
        }
        fun on(bones: Collection<Int>) = asset.solid.filter { main[it] in bones }
        val trunk = listOf(skeleton.pelvis, *skeleton.spine.toTypedArray())
        val trunkSkin = on(trunk)
        trunk.map { slice(it, on(listOf(it)), trunkSkin) } +
            listOf(skeleton.neck, skeleton.head).map { bone -> on(listOf(bone)).let { slice(bone, it, it) } } +
            skeleton.thigh.map { thigh ->
                val suffix = asset.bones[thigh].name.removePrefix("thigh")
                val skin = on(asset.bones.indices.filter { asset.bones[it].name.run { startsWith("thigh") && endsWith(suffix) } })
                slice(thigh, skin, skin)
            }
    }

    private fun place(v: Int) = Vec3(asset.positions[v * 3], asset.positions[v * 3 + 1], asset.positions[v * 3 + 2])

    /** The part that [bone] moves, as high as [own] reaches, cut from [skin]. */
    private fun slice(bone: Int, own: List<Int>, skin: List<Int>): Part {
        val heights = own.map { asset.positions[it * 3 + 1] }
        val low = heights.min()
        val count = ceil((heights.max() - low) / SLICE).toInt().coerceAtLeast(1)
        val centres = ArrayList<Vec3>(count)
        val reach = ArrayList<FloatArray>(count)
        for (i in 0 until count) {
            // The mesh is coarse, so a slice takes in the rings just above and below it.
            val y = low + (i + 0.5f) * SLICE
            val ring = skin.map(::place).filter { abs(it.y - y) < SLICE }
            if (ring.isEmpty()) {
                centres += centres.last()
                reach += reach.last()
                continue
            }
            val centre = Vec3((ring.minOf { it.x } + ring.maxOf { it.x }) / 2f, y, (ring.minOf { it.z } + ring.maxOf { it.z }) / 2f)
            val out = FloatArray(SECTORS)
            for (p in ring) {
                val s = Math.round(turn(p.x - centre.x, p.z - centre.z)) % SECTORS
                out[s] = max(out[s], hypot(p.x - centre.x, p.z - centre.z))
            }
            // A direction no vertex lies in takes the nearest one that has some.
            reach += FloatArray(SECTORS) { s ->
                (0..SECTORS / 2).firstNotNullOf { d -> max(out[(s + d) % SECTORS], out[(s - d + SECTORS) % SECTORS]).takeIf { it > 0f } }
            }
            centres += centre
        }
        return Part(bone, low, centres, reach)
    }

    /** The joints of each hand that are kept out of the body, and how thick the flesh round each is, in metres. */
    private val feelers: List<List<Pair<Int, Float>>> = List(2) { side ->
        val fingers = skeleton.fingers[side]
        listOf(skeleton.hand[side] to WRIST) + fingers.take(4).flatMap { listOf(it[0] to KNUCKLE, it[1] to FINGER, it[2] to FINGERTIP) }
    }

    /** The joints of each hand that can meet the other hand's: those above, and the tips of the fingers. */
    private val touching: List<List<Int>> = List(2) { side -> feelers[side].map { it.first } + skeleton.fingers[side].map { it.last() } }

    private val globals = FloatArray(skeleton.boneCount * 16)
    private var posed = FigurePose(skeleton.boneCount)

    /** How far something inside the body has to go to leave the part on the bone [from], and where along the forearm it is: 0 at the elbow, 1 for the hand. */
    private class Push(way: Vec3, val along: Float, val from: Int) {
        val hand = way * along
        val elbow = way * (1f - along)
    }

    /** Moves each hand and forearm of [pose] that is inside the body out to its surface. */
    fun apply(pose: FigurePose) {
        posed = pose
        var apart = false
        for (round in 0 until ROUNDS) {
            skeleton.globals(pose, globals)
            val (left, right) = List(2) { deepest(it) }
            if (left == null && right == null) break
            // Hands that hold each other go the same way, out between their own ways. Hands behind the head or on the two
            // sides of a knee are as near each other, but each has only its own way out.
            val pushes = listOf(left, right)
            apart = apart || pushes.any { it?.from == skeleton.head } || left != null && right != null && left.hand.dot(right.hand) < 0f && left.along == 1f && right.along == 1f
            val together = if (apart) 0f else togetherness()
            val hands = pushes.map { it?.hand ?: Vec3.ZERO }
            val shared = (hands[0] + hands[1]).let { sum -> if (sum.length < 1e-5f) sum else sum.normalized() * max(hands[0].length, hands[1].length) }
            pushes.forEachIndexed { side, own ->
                val hand = hands[side] * (1f - together) + shared * together
                val elbow = own?.elbow ?: Vec3.ZERO
                if (hand.length + elbow.length > 1e-5f) moveArm(pose, side, hand, elbow, if (own?.along == 1f) 1f else together)
            }
        }
    }

    /** From 1, the hands touch or nearly so, to 0, they are apart. */
    private fun togetherness(): Float {
        var gap = HANDS_APART
        for (a in touching[0]) for (b in touching[1]) {
            gap = min(gap, (Mat4.translation(globals, a * 16) - Mat4.translation(globals, b * 16)).length)
        }
        return ((HANDS_APART - gap) / (HANDS_APART - HANDS_TOUCH)).coerceIn(0f, 1f)
    }

    /** The way out for what is deepest inside the body on [side], or null when the arm is clear. */
    private fun deepest(side: Int): Push? {
        var most = SKIN_DEEP
        var push: Push? = null
        fun feel(p: Vec3, flesh: Float, along: Float) {
            for (part in parts) {
                val rest = skeleton.restRotation[part.bone]
                val (depth, out) = part.depth(rest.rotate(toBone(part.bone, p)) + skeleton.restPosition[part.bone]) ?: continue
                if (depth + flesh > most) {
                    most = depth + flesh
                    push = Push(fromBone(part.bone, rest.conjugate().rotate(out)) * most, along, part.bone)
                }
            }
        }
        for ((joint, flesh) in feelers[side]) feel(Mat4.translation(globals, joint * 16), flesh, 1f)
        val elbow = Mat4.translation(globals, skeleton.lowerArm[side] * 16)
        val wrist = Mat4.translation(globals, skeleton.hand[side] * 16)
        for (along in FOREARM_AT) feel(elbow + (wrist - elbow) * along, FOREARM, along)
        return push
    }

    /** [p], a place in the figure's space, as seen from [bone]. */
    private fun toBone(bone: Int, p: Vec3): Vec3 {
        val o = bone * 16
        val d = p - Mat4.translation(globals, o)
        fun along(c: Int) = globals[o + c] * d.x + globals[o + c + 1] * d.y + globals[o + c + 2] * d.z
        return Vec3(along(0), along(4), along(8))
    }

    /** [v], a direction as seen from [bone], in the figure's space. */
    private fun fromBone(bone: Int, v: Vec3): Vec3 {
        val o = bone * 16
        fun row(r: Int) = globals[o + r] * v.x + globals[o + 4 + r] * v.y + globals[o + 8 + r] * v.z
        return Vec3(row(0), row(1), row(2))
    }

    /** The bone's turn in the figure's space. */
    private fun rotation(bone: Int): Quat {
        var q = posed.rotations[bone]
        var b = asset.bones[bone].parent
        while (b >= 0) {
            q = posed.rotations[b] * q
            b = asset.bones[b].parent
        }
        return q.normalized()
    }

    /**
     * Takes the wrist on [side] by [byHand] and swings the elbow toward [byElbow]; without that it stays on its side of the arm.
     * [keep] says how much the hand stays turned as it was, from 0, when it goes with the forearm, to 1.
     */
    private fun moveArm(pose: FigurePose, side: Int, byHand: Vec3, byElbow: Vec3, keep: Float) {
        fun at(bone: Int) = Mat4.translation(globals, bone * 16)
        val upper = skeleton.upperArm[side]
        val lower = skeleton.lowerArm[side]
        val hand = skeleton.hand[side]
        val shoulder = at(upper)
        val elbow = at(lower)
        val wrist = at(hand)
        val a = (elbow - shoulder).length
        val b = (wrist - elbow).length
        val way = wrist + byHand - shoulder
        val d = way.length.coerceIn(abs(a - b) + 0.02f, (a + b) * 0.998f)
        val axis = way.normalized()
        val elbowWay = elbow - shoulder + byElbow
        val bent = elbowWay - axis * elbowWay.dot(axis)
        // A straight arm bends its elbow back and down.
        val aside = if (bent.length > 0.01f) bent.normalized() else Vec3(0f, -0.3f, -1f).let { it - axis * it.dot(axis) }.normalized()
        val along = (a * a + d * d - b * b) / (2f * d)
        val newElbow = shoulder + axis * along + aside * sqrt((a * a - along * along).coerceAtLeast(0f))
        val newWrist = shoulder + axis * d
        // Both bones roll with the plane the arm bends in, so the elbow stays a hinge.
        val hinge = (elbow - shoulder).cross(wrist - elbow)
        val newHinge = (newElbow - shoulder).cross(newWrist - newElbow)
        val upperTurn = turnOf(elbow - shoulder, hinge, newElbow - shoulder, newHinge)
        val lowerTurn = turnOf(wrist - elbow, hinge, newWrist - newElbow, newHinge)
        val upperWas = rotation(upper)
        val lowerWas = rotation(lower)
        val lowerOn = rotation(asset.bones[lower].parent)
        val handWas = rotation(hand)
        val handOn = rotation(asset.bones[hand].parent)
        val upperOn = rotation(asset.bones[upper].parent)
        pose.rotations[upper] = (upperOn.conjugate() * upperTurn * upperWas).normalized()
        pose.rotations[lower] = ((upperTurn * lowerOn).conjugate() * lowerTurn * lowerWas).normalized()
        if (keep > 0f) pose.rotations[hand] = Quat.slerp(pose.rotations[hand], ((lowerTurn * handOn).conjugate() * handWas).normalized(), keep)
    }

    /** The turn that takes [from] to [to] and, as far as the arm is bent enough to tell, the hinge [axis] to [newAxis]. */
    private fun turnOf(from: Vec3, axis: Vec3, to: Vec3, newAxis: Vec3): Quat {
        val turn = Quat.fromTo(from, to)
        if (axis.length < STRAIGHT || newAxis.length < STRAIGHT) return turn
        return (Quat.fromTo(turn.rotate(axis), newAxis) * turn).normalized()
    }

    private companion object {
        const val SLICE = 0.02f
        const val SECTORS = 32

        /** Each push clears one joint; the next may bring out another. */
        const val ROUNDS = 10

        /** Metres of overlap that pass for flesh pressed together. */
        const val SKIN_DEEP = 0.003f
        const val WRIST = 0.02f
        const val KNUCKLE = 0.014f
        const val FINGER = 0.008f
        const val FINGERTIP = 0.005f

        /** Where along the forearm it is kept out of the body, and how much of its flesh; the rest presses in. */
        val FOREARM_AT = floatArrayOf(0.25f, 0.5f, 0.75f)
        const val FOREARM = 0.02f

        /** Metres between the nearest joints of two hands that touch, and of two that have nothing to do with each other. */
        const val HANDS_TOUCH = 0.05f
        const val HANDS_APART = 0.12f

        /** An arm this near to straight has no plane it bends in (the cross product of its bones, in square metres). */
        const val STRAIGHT = 0.004f

        /** Where ([x], [z]) lies round the middle, 0 until [SECTORS]. */
        fun turn(x: Float, z: Float): Float = ((atan2(z, x) / (2 * PI) + 1.0) % 1.0 * SECTORS).toFloat().coerceAtMost(SECTORS - 1e-3f)
    }
}
