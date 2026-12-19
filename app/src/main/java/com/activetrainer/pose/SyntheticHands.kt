package com.activetrainer.pose

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Builds a believable hand from a few numbers, for tests and the debug simulator: how far the fingers curl, how wide
 * they spread, and how far the wrist bends from the line of the forearm. Points follow MediaPipe's 21-point layout,
 * with the palm facing the camera, so the finger angles read back as they were set.
 */
internal object SyntheticHands {
    /**
     * [curl] is the bend of each finger summed over its three joints; [spread] is the index-to-little-finger angle.
     * [knuckles], when given, is the part of [curl] taken at the knuckle, the rest shared by the other two joints;
     * otherwise the three joints bend alike.
     */
    data class Shape(val curl: Float = 10f, val spread: Float = 10f, val wristBend: Float = 0f, val knuckles: Float? = null)

    private const val FOREARM_M = 0.26f

    /** Knuckle positions across the palm (along the hand, across it), in metres from the wrist. */
    private val KNUCKLES = listOf(0.085f to 0.025f, 0.085f to 0.008f, 0.08f to -0.008f, 0.075f to -0.022f)

    /** Finger bone lengths, base to tip. */
    private val BONES = listOf(
        floatArrayOf(0.045f, 0.025f, 0.02f),
        floatArrayOf(0.05f, 0.03f, 0.022f),
        floatArrayOf(0.045f, 0.028f, 0.02f),
        floatArrayOf(0.035f, 0.02f, 0.018f),
    )

    /** Share of the spread that each finger leans away from the middle of the hand. */
    private val SPLAY = floatArrayOf(0.5f, 1f / 6f, -1f / 6f, -0.5f)

    private val THUMB = listOf(0.02f to 0.03f, 0.04f to 0.05f, 0.06f to 0.065f, 0.075f to 0.08f)

    /**
     * A hand at the wrist ([wristX], [wristY], upright pixels) on a forearm pointing along ([dirX], [dirY]) and
     * [forearmPx] long, in a frame of [frameWidth]×[frameHeight]. The wrist bends whichever way lifts the fingers.
     */
    fun hand(
        wristX: Float, wristY: Float, dirX: Float, dirY: Float, forearmPx: Float,
        frameWidth: Float, frameHeight: Float, shape: Shape,
    ): HandObservation {
        val world = worldPoints(shape)
        val length = hypot(dirX, dirY).coerceAtLeast(1e-6f)
        val fx = dirX / length
        val fy = dirY / length
        val bend = Math.toRadians(shape.wristBend.toDouble())
        fun rotated(sign: Int): Pair<Float, Float> {
            val a = bend * sign
            return (fx * cos(a) - fy * sin(a)).toFloat() to (fx * sin(a) + fy * cos(a)).toFloat()
        }
        val (ux, uy) = listOf(rotated(1), rotated(-1)).minBy { it.second }
        val vx = -uy
        val vy = ux
        val scale = forearmPx / FOREARM_M
        val points = world.map { p ->
            val x = wristX + (p.x * ux + p.y * vx) * scale
            val y = wristY + (p.x * uy + p.y * vy) * scale
            Landmark(x / frameWidth, y / frameHeight, 0.95f)
        }
        return HandObservation(points, world, 0.95f)
    }

    /** The hand in metres: x along the hand from the wrist, y across the palm, z toward the camera. */
    fun worldPoints(shape: Shape): List<HandPoint3> {
        val out = MutableList(HandLandmarks.COUNT) { HandPoint3(0f, 0f, 0f) }
        THUMB.forEachIndexed { i, (u, v) -> out[1 + i] = HandPoint3(u, v, 0f) }
        val knuckle = shape.knuckles ?: (shape.curl / 3f)
        val rest = (shape.curl - knuckle) / 2f
        // How far each joint's bone has turned from the hand's line: the bends add up along the finger.
        val turns = doubleArrayOf(knuckle.toDouble(), (knuckle + rest).toDouble(), (knuckle + 2f * rest).toDouble()).map(Math::toRadians)
        for (f in 0 until 4) {
            val (ku, kv) = KNUCKLES[f]
            val a = Math.toRadians((shape.spread * SPLAY[f]).toDouble())
            val du = cos(a).toFloat()
            val dv = sin(a).toFloat()
            var x = ku
            var y = kv
            var z = 0f
            val base = HandLandmarks.FINGERS[f][1]
            out[base] = HandPoint3(x, y, z)
            for (j in 0 until 3) {
                val t = turns[j]
                val along = cos(t).toFloat()
                val toward = sin(t).toFloat()
                val bone = BONES[f][j]
                x += du * along * bone
                y += dv * along * bone
                z += toward * bone
                out[base + j + 1] = HandPoint3(x, y, z)
            }
        }
        return out
    }
}
