package com.activetrainer.game.figure

import kotlin.math.max
import kotlin.math.sqrt

/**
 * The figure's hands, and the body parts they can reach, as capsules: a segment between two joints with the
 * thickness of the flesh around it, measured on the mesh itself (the median distance of the vertices the bone
 * carries). Two capsules overlapping means one part of the figure passes through another.
 */
internal class HandCapsules(private val skeleton: FigureSkeleton) {
    /**
     * A piece of the segment from joint [from] to joint [to], between fractions [t0] and [t1] of its length; [side] is
     * the hand it belongs to (0 screen-left, 1 screen-right) or -1 for the body, and [arm] the arm it is part of. A
     * [flat] piece ends [radius] short of [t1] so its rounded end stops at the joint: a fingertip or the crown of the head,
     * whose tip joint sits at the end of the flesh, and the palm, whose flesh hands over to the fingers at the knuckles.
     */
    class Capsule(
        val name: String,
        val from: Int,
        val to: Int,
        val radius: Float,
        val side: Int,
        val arm: Int = side,
        val flat: Boolean = false,
        val t0: Float = 0f,
        val t1: Float = 1f,
    )

    /** Where two capsules overlap most, and by how much. */
    data class Overlap(val a: String, val b: String, val depth: Float, val share: Float)

    private val asset = skeleton.asset

    /** Each vertex's main bone. */
    private val mainBone = IntArray(asset.vertexCount) { v ->
        var best = 0
        for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
        // A capsule spans all three roll bones of its limb.
        val joint = asset.joints[v * 4 + best]
        (skeleton.forearmChain + skeleton.upperArmChain).firstOrNull { joint in it }?.first() ?: joint
    }

    private fun rest(bone: Int) = skeleton.restPosition[bone]

    private fun vertex(v: Int) = Vec3(asset.positions[v * 3], asset.positions[v * 3 + 1], asset.positions[v * 3 + 2])

    /** The median distance from the vertices [bone] carries to the nearest of [segments], in the rest pose. */
    private fun thickness(bone: Int, segments: List<Pair<Int, Int>>): Float {
        val d = (0 until asset.vertexCount).filter { mainBone[it] == bone && asset.material[it] == FigureAsset.SKIN && asset.twin[it] == it }.map { v ->
            segments.minOf { (a, b) -> pointToSegment(vertex(v), rest(a), rest(b)) }
        }.sorted()
        return d[d.size / 2]
    }

    /** The median distance from the vertices [bone] carries between fractions [t0] and [t1] of segment [a]-[b] to that piece. */
    private fun thickness(bone: Int, a: Int, b: Int, t0: Float, t1: Float): Float {
        val start = rest(a)
        val along = rest(b) - start
        val lengthSq = along.dot(along)
        val d = (0 until asset.vertexCount).filter { mainBone[it] == bone && asset.material[it] == FigureAsset.SKIN && asset.twin[it] == it }.mapNotNull { v ->
            val t = (vertex(v) - start).dot(along) / lengthSq
            if (t < t0 || t > t1) null else pointToSegment(vertex(v), start + along * t0, start + along * t1)
        }.sorted()
        return d[d.size / 2]
    }

    /** A long bone in [PIECES] capsules, each as thick as the flesh around it: a forearm narrows toward the wrist. */
    private fun MutableList<Capsule>.limb(name: String, a: Int, b: Int, arm: Int) {
        for (i in 0 until PIECES) {
            val t0 = i.toFloat() / PIECES
            val t1 = (i + 1).toFloat() / PIECES
            add(Capsule("$name$i", a, b, thickness(a, a, b, t0, t1), -1, arm, t0 = t0, t1 = t1))
        }
    }

    val capsules: List<Capsule> = buildList {
        val names = FigureSkeleton.FINGER_NAMES
        for (side in 0..1) {
            val palm = listOf(FigureSkeleton.INDEX, FigureSkeleton.MIDDLE, 2, FigureSkeleton.PINKY)
                .map { skeleton.hand[side] to skeleton.fingers[side][it][0] }
            val palmRadius = thickness(skeleton.hand[side], palm)
            palm.forEachIndexed { i, (a, b) -> add(Capsule("palm$i/$side", a, b, palmRadius, side, flat = true)) }
            for (finger in 0 until 5) for (segment in 0 until 3) {
                val a = skeleton.fingers[side][finger][segment]
                val b = skeleton.fingers[side][finger][segment + 1]
                add(Capsule("${names[finger]}$segment/$side", a, b, thickness(a, listOf(a to b)), side, flat = segment == 2))
            }
            limb("forearm/$side.", skeleton.lowerArm[side], skeleton.hand[side], side)
            // A hand can reach its own shoulder, so the upper arm counts as body even for its own hand.
            limb("upperarm/$side.", skeleton.upperArm[side], skeleton.lowerArm[side], -1)
        }
        val spine3 = skeleton.spine[2]
        val chest = spine3 to skeleton.neck
        add(Capsule("chest", chest.first, chest.second, thickness(spine3, listOf(chest)), -1, -1))
        val head = asset.bone("head")
        val headTip = asset.bone("head_leaf")
        add(Capsule("neck", skeleton.neck, head, thickness(skeleton.neck, listOf(skeleton.neck to head)), -1, -1))
        add(Capsule("head", head, headTip, thickness(head, listOf(head to headTip)), -1, -1, flat = true))
    }

    /**
     * The deepest overlap in the posed figure whose bone matrices are [globals]: between the two hands, or between a
     * hand and the body, its own arm aside.
     */
    fun deepest(globals: FloatArray): Overlap? = overlaps(globals).maxByOrNull { it.share }

    /** Every overlap in the posed figure whose bone matrices are [globals], between the hands or a hand and the body. */
    fun overlaps(globals: FloatArray): List<Overlap> = pairs().mapNotNull { (a, b) ->
        val depth = -gap(globals, a, b)
        if (depth > 0f) Overlap(a.name, b.name, depth, depth / (a.radius + b.radius)) else null
    }

    /** The two hands' closest pieces and the space between their surfaces (negative when they overlap). */
    fun closestHands(globals: FloatArray): Pair<String, Float> = capsules.filter { it.side == 0 }
        .flatMap { a -> capsules.filter { it.side == 1 }.map { b -> "${a.name} x ${b.name}" to gap(globals, a, b) } }
        .minBy { it.second }

    /** Pairs that must not overlap: the two hands, and a hand with the body other than its own forearm. */
    private fun pairs(): List<Pair<Capsule, Capsule>> = buildList {
        for (i in capsules.indices) for (j in i + 1 until capsules.size) {
            val a = capsules[i]
            val b = capsules[j]
            val handPair = a.side >= 0 && b.side >= 0 && a.side != b.side
            val handBody = (a.side >= 0 && b.side < 0 && b.arm != a.side) || (b.side >= 0 && a.side < 0 && a.arm != b.side)
            if (handPair || handBody) add(a to b)
        }
    }

    private fun gap(globals: FloatArray, a: Capsule, b: Capsule): Float {
        fun at(bone: Int) = Mat4.translation(globals, bone * 16)
        fun Capsule.start(): Vec3 = at(from) + (at(to) - at(from)) * t0
        fun Capsule.end(): Vec3 {
            val start = at(from)
            val along = at(to) - start
            val end = start + along * t1
            return if (flat) end - along * (radius / along.length).coerceAtMost(t1 - t0) else end
        }
        return segmentToSegment(a.start(), a.end(), b.start(), b.end()) - a.radius - b.radius
    }

    companion object {
        /** Capsules along each forearm and upper arm. */
        const val PIECES = 3

        fun pointToSegment(p: Vec3, a: Vec3, b: Vec3): Float {
            val ab = b - a
            val t = ((p - a).dot(ab) / max(ab.dot(ab), 1e-12f)).coerceIn(0f, 1f)
            return (p - (a + ab * t)).length
        }

        /** The closest distance between segments p1-q1 and p2-q2. */
        fun segmentToSegment(p1: Vec3, q1: Vec3, p2: Vec3, q2: Vec3): Float {
            val d1 = q1 - p1
            val d2 = q2 - p2
            val r = p1 - p2
            val a = d1.dot(d1)
            val e = d2.dot(d2)
            val f = d2.dot(r)
            var s: Float
            var t: Float
            if (a <= 1e-12f && e <= 1e-12f) return r.length
            if (a <= 1e-12f) {
                s = 0f
                t = (f / e).coerceIn(0f, 1f)
            } else {
                val c = d1.dot(r)
                if (e <= 1e-12f) {
                    t = 0f
                    s = (-c / a).coerceIn(0f, 1f)
                } else {
                    val b = d1.dot(d2)
                    val denom = a * e - b * b
                    s = if (denom > 1e-12f) ((b * f - c * e) / denom).coerceIn(0f, 1f) else 0f
                    t = (b * s + f) / e
                    if (t < 0f) {
                        t = 0f
                        s = (-c / a).coerceIn(0f, 1f)
                    } else if (t > 1f) {
                        t = 1f
                        s = ((b - c) / a).coerceIn(0f, 1f)
                    }
                }
            }
            val c1 = p1 + d1 * s
            val c2 = p2 + d2 * t
            return sqrt((c1 - c2).dot(c1 - c2))
        }
    }
}
