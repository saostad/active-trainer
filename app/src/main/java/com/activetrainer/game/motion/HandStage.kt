package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.figure.HandAnchors
import kotlin.math.PI
import kotlin.math.sin

/** Draws one moment of a hand demonstration into a box: the hands, and arrows for the way they push or pull. */
internal class HandStage {
    private val shapes = PartyCanvas()
    private val clip = Path()
    private val arrow = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** [phase] is the session's slow pulse, in radians; the arrows breathe with it while the hands press. */
    fun draw(
        canvas: Canvas, demo: HandDemo, frame: HandFrame, left: Float, top: Float, right: Float, bottom: Float,
        phase: Float, radius: Float = 20f,
    ) {
        clip.rewind()
        clip.addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW)
        canvas.withClip(clip) {
            val hands = DemoFigure.drawHandDemo(this, demo, frame.guide, left, top, right, bottom)
            if (hands == null) {
                // Without the 3D figure the whole body stands in; its notice is already on screen.
                val scale = (bottom - top) / FLAT_FIGURE_HEIGHT
                frame.guide.draw(this, shapes, (left + right) / 2f, (top + bottom) / 2f, scale, Studio.FIGURE, pulsePhase = phase)
            } else if (frame.force != null && frame.effort > 0f) {
                drawForce(this, hands, frame.force, frame.effort, phase)
            }
        }
    }

    private fun drawForce(canvas: Canvas, hands: HandAnchors, force: HandForce, effort: Float, phase: Float) {
        val length = ARROW_LENGTH * hands.scale * (0.7f + 0.3f * effort)
        val push = ARROW_TRAVEL * hands.scale * (0.5f + 0.5f * sin(phase * ARROW_PULSES)) * effort
        val middle = (hands.x[0] + hands.x[1]) / 2f
        for (side in 0..1) {
            val x = hands.x[side]
            val y = hands.y[side]
            when (force) {
                HandForce.APART -> {
                    val out = if (x < middle) -1f else 1f
                    val tailX = x + out * (APART_OUT * hands.scale + push)
                    drawArrow(canvas, tailX, y - APART_UP * hands.scale, tailX + out * length, y - APART_UP * hands.scale, effort)
                }
                HandForce.DOWN -> {
                    val tip = y - DOWN_CLEAR * hands.scale + push
                    drawArrow(canvas, x, tip - length, x, tip, effort)
                }
            }
        }
    }

    /** A solid arrow along one axis, from its tail to its tip. */
    private fun drawArrow(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, effort: Float) {
        val dx = x1 - x0
        val dy = y1 - y0
        val length = kotlin.math.hypot(dx, dy)
        val ux = dx / length
        val uy = dy / length
        val head = length * 0.48f
        val halfHead = length * 0.30f
        val halfShaft = length * 0.11f
        val nx = x1 - ux * head
        val ny = y1 - uy * head
        arrow.rewind()
        arrow.moveTo(x0 - uy * halfShaft, y0 + ux * halfShaft)
        arrow.lineTo(nx - uy * halfShaft, ny + ux * halfShaft)
        arrow.lineTo(nx - uy * halfHead, ny + ux * halfHead)
        arrow.lineTo(x1, y1)
        arrow.lineTo(nx + uy * halfHead, ny - ux * halfHead)
        arrow.lineTo(nx + uy * halfShaft, ny - ux * halfShaft)
        arrow.lineTo(x0 + uy * halfShaft, y0 - ux * halfShaft)
        arrow.close()
        paint.color = ColorUtils.setAlphaComponent(Studio.ACCENT, (effort * 255).toInt().coerceIn(0, 255))
        canvas.drawPath(arrow, paint)
    }

    private companion object {
        const val FLAT_FIGURE_HEIGHT = 4.5f

        /** The arrows, in metres at the hands. */
        const val ARROW_LENGTH = 0.055f
        const val ARROW_TRAVEL = 0.010f
        const val APART_OUT = 0.075f
        const val APART_UP = 0f
        const val DOWN_CLEAR = 0.035f

        /** Whole pulses of the arrows in one of the session's slow pulses. */
        const val ARROW_PULSES = 2f
    }
}
