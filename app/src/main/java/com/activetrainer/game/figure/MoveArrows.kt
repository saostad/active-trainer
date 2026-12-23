package com.activetrainer.game.figure

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.activetrainer.game.Studio
import kotlin.math.hypot

/** Where one joint goes over a move: its place at evenly spaced moments, from the hips' resting point, y up, in body units. */
internal class JointTrail(val x: FloatArray, val y: FloatArray) {
    val dx: Float get() = x.last() - x.first()
    val dy: Float get() = y.last() - y.first()
    val travel: Float get() = hypot(dx, dy)

    /** How far it goes by itself: beyond what [body] carries it along, and nothing for a planted foot the body moves over. */
    fun ownTravel(body: JointTrail) = minOf(travel, hypot(dx - body.dx, dy - body.dy))

    /** The two run side by side, like the feet of legs lifted together. */
    fun runsWith(o: JointTrail) = hypot(x.first() - o.x.first(), y.first() - o.y.first()) < TOGETHER && hypot(x.last() - o.x.last(), y.last() - o.y.last()) < TOGETHER

    private companion object {
        const val TOGETHER = 0.3f
    }
}

/** The trails worth an arrow: the hips when the whole body moves, and the hands, feet or knees that lead the move. */
internal object MoveTrails {
    /** Less than this, in trunk lengths, is too small for an arrow. */
    private const val LEAST = 0.16f

    /** A joint leads the move when it goes at least this share of the furthest. */
    private const val LEADS = 0.55f
    private const val MOST = 3

    class Joints(
        val hips: JointTrail, val hands: List<JointTrail>, val feet: List<JointTrail>, val knees: List<JointTrail>, val head: JointTrail,
    )

    fun pick(j: Joints): List<JointTrail> {
        val limbs = j.hands + j.feet + j.knees
        val furthest = maxOf(j.hips.travel, limbs.maxOf { it.ownTravel(j.hips) }, j.head.ownTravel(j.hips))
        if (furthest < LEAST) return emptyList()
        fun leads(t: JointTrail) = t.ownTravel(j.hips) >= maxOf(LEAST, furthest * LEADS)
        val out = mutableListOf<JointTrail>()
        if (j.hips.travel >= maxOf(LEAST, furthest * LEADS)) out += j.hips
        out += j.hands.filter(::leads)
        // One arrow a leg: its foot, or its knee when the foot hardly moves.
        for (side in 0..1) if (leads(j.feet[side])) out += j.feet[side] else if (leads(j.knees[side])) out += j.knees[side]
        if (out.isEmpty() && leads(j.head)) out += j.head
        val apart = mutableListOf<JointTrail>()
        for (t in out.sortedByDescending { it.travel }) if (apart.none(t::runsWith)) apart += t
        return apart.take(MOST)
    }
}

/** Draws what is left of a movement as an arrow that shortens as the figure follows it. */
internal class ArrowPainter {
    private val path = Path()
    private val head = Path()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    /** [k] is pixels per body unit; the hips' resting point is at ([ox], [oy]). */
    fun draw(canvas: Canvas, trail: JointTrail, done: Float, ox: Float, oy: Float, k: Float) {
        val last = trail.x.lastIndex
        val from = done.coerceIn(0f, 1f) * last
        fun px(t: Float): Float = ox + at(trail.x, t) * k
        fun py(t: Float): Float = oy - at(trail.y, t) * k
        val tipX = px(last.toFloat())
        val tipY = py(last.toFloat())
        val size = k * HEAD
        if (hypot(tipX - px(from), tipY - py(from)) < size * 1.2f) return
        // The shaft stops where the head begins.
        var end = last.toFloat()
        while (end > from && hypot(tipX - px(end), tipY - py(end)) < size * 0.8f) end -= 0.05f
        path.rewind()
        path.moveTo(px(from), py(from))
        var t = from
        while (t < end) {
            t = minOf(t + 0.25f, end)
            path.lineTo(px(t), py(t))
        }
        val bx = px(end)
        val by = py(end)
        val length = hypot(tipX - bx, tipY - by).coerceAtLeast(1e-3f)
        val ux = (tipX - bx) / length
        val uy = (tipY - by) / length
        fun triangle(grow: Float) {
            val s = size + grow
            head.rewind()
            head.moveTo(tipX + ux * grow * 1.4f, tipY + uy * grow * 1.4f)
            head.lineTo(tipX - ux * s - uy * s * 0.62f, tipY - uy * s + ux * s * 0.62f)
            head.lineTo(tipX - ux * s + uy * s * 0.62f, tipY - uy * s - ux * s * 0.62f)
            head.close()
        }
        // A dark edge keeps it readable over the pale figure.
        line.color = EDGE
        line.strokeWidth = k * (SHAFT + EDGE_WIDTH * 2f)
        canvas.drawPath(path, line)
        fill.color = EDGE
        triangle(k * EDGE_WIDTH * 1.5f)
        canvas.drawPath(head, fill)
        line.color = Studio.ACCENT
        line.strokeWidth = k * SHAFT
        canvas.drawPath(path, line)
        fill.color = Studio.ACCENT
        triangle(0f)
        canvas.drawPath(head, fill)
    }

    private fun at(values: FloatArray, t: Float): Float {
        val i = t.toInt().coerceIn(0, values.lastIndex)
        val next = minOf(i + 1, values.lastIndex)
        return values[i] + (values[next] - values[i]) * (t - i)
    }

    private companion object {
        /** Sizes in trunk lengths. */
        const val HEAD = 0.26f
        const val SHAFT = 0.085f
        const val EDGE_WIDTH = 0.022f
        const val EDGE = 0xE60B0D10.toInt()
    }
}
