package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.figure.FigureRenderer
import com.activetrainer.i18n.AppLocale
import kotlin.math.sin

/**
 * Shows what the coach is talking about: the starting position, the move, or its common mistake beside the right way;
 * between those, the session's own demonstration, with a closer look at a move too small to follow on the whole figure.
 */
internal class CoachStage(private val hud: SessionHud, private val shapes: PartyCanvas) {
    private val compare = CompareStage()

    /**
     * Draws the coach panel. [moving] is the session's own demonstration at this moment if it shows the move, and [own]
     * draws it; [closeUp] and [hands] are the session's own closer views, as in [SessionHud.drawCoach].
     */
    fun draw(
        canvas: Canvas,
        card: CoachCard,
        voice: SessionVoice,
        moveKey: String,
        phase: Float,
        demoHoldMs: Long = DemoCycle.POSE_HOLD_MS,
        moving: MoveDemo? = null,
        closeUp: BoxDrawing? = null,
        hands: BoxDrawing? = null,
        own: (Canvas, Float, Float, Float) -> Unit,
    ) {
        val demo = CoachDemos.of(moveKey)
        val att = voice.attention
        val worded = voice.caption?.let { text ->
            val tagged = if (att != null && att.slot != null && att.place != null && text != att.place.clip()?.text(AppLocale.current)) {
                "${GroupCoaching.tagWithPlace(att.slot, att.place)}: $text"
            } else {
                text
            }
            card.copy(cue = tagged, cueColor = if (att?.fixed == true) Studio.GOOD else Studio.TEXT)
        } ?: card
        val showing = if (demo == null) Showing.OWN else voice.showing
        val mistake = demo?.mistake
        if (showing == Showing.COMPARE && mistake != null && DemoFigure.showsComparison) {
            return hud.drawCoach(canvas, worded.copy(muscles = demo.muscles, step = null, hint = null), hands = { c, l, t, r, b ->
                compare.draw(c, mistake, voice.showingMs, l, t, r, b)
            }, drawFigure = own)
        }
        val shown = when (showing) {
            Showing.OWN -> moving
            Showing.START -> demo?.opening
            Showing.MOVE, Showing.COMPARE -> if (showing == Showing.COMPARE && moving != null) moving else demo?.at(voice.showingMs, demoHoldMs)
        }
        val region = demo?.closeUp?.takeIf { closeUp == null && hands == null && shown != null && DemoFigure.showsCloseUps }
        val near: BoxDrawing? = if (region == null || shown == null) closeUp else { c, l, t, r, b ->
            DemoFigure.drawRegion(c, shown.from, shown.to, shown.blend, region, demo.closeUpYaw, l, t, r, b, neutral, shown.muscles, 0.5f + 0.5f * sin(phase))
        }
        // The session's own drawing also carries live form colours, so it stays in charge of its own moments.
        if (showing == Showing.OWN || shown == null || (showing == Showing.COMPARE && moving != null)) {
            hud.drawCoach(canvas, worded, near, hands, own)
        } else {
            hud.drawCoach(canvas, worded.copy(muscles = shown.muscles, hint = null), near) { c, cx, cy, scale ->
                shown.draw(c, shapes, cx, cy, scale, phase)
            }
        }
    }

    private companion object {
        val neutral = IntArray(FigureRenderer.GROUPS) { Studio.FIGURE }
    }
}

/** Fills a box: canvas, left, top, right, bottom. */
internal typealias BoxDrawing = (Canvas, Float, Float, Float, Float) -> Unit

/** The common mistake, marked with a cross, beside the right way, marked with a tick. */
internal class CompareStage {
    private val wrongTones = IntArray(FigureRenderer.GROUPS)
    private val rightTones = IntArray(FigureRenderer.GROUPS)
    private val clip = Path()
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Studio.SURFACE_SOLID
    }
    private val tick = Path()

    fun draw(canvas: Canvas, demo: MistakeDemo, ms: Long, left: Float, top: Float, right: Float, bottom: Float) {
        val extent = DemoFigure.extentOf(demo.right, demo.yaw)?.let { a -> DemoFigure.extentOf(demo.wrong, demo.yaw)?.with(a) } ?: return
        for (i in wrongTones.indices) {
            wrongTones[i] = if (i in demo.parts) ColorUtils.blendARGB(Studio.FIGURE, Studio.ALERT, 0.85f) else Studio.FIGURE
            rightTones[i] = if (i in demo.parts) ColorUtils.blendARGB(Studio.FIGURE, Studio.GOOD, 0.75f) else Studio.FIGURE
        }
        // Long poses lie one above the other; tall ones stand side by side, the mistake first in reading order.
        val stacked = demo.region == null && extent.width > extent.height * LONG
        val w = (right - left - if (stacked) 0f else GAP) / if (stacked) 1f else 2f
        val h = (bottom - top - if (stacked) GAP else 0f) / if (stacked) 2f else 1f
        val start = if (AppLocale.isPersian && !stacked) right - w else left
        val end = if (stacked) left else if (AppLocale.isPersian) left else right - w
        half(canvas, demo, extent, slip(ms), wrongTones, Studio.ALERT, start, top, w, h, stacked, ok = false)
        half(canvas, demo, extent, 0f, rightTones, Studio.GOOD, end, if (stacked) bottom - h else top, w, h, stacked, ok = true)
    }

    /** From the right way into the mistake, a while there, and back: the eye catches what changes. */
    private fun slip(ms: Long): Float {
        val t = ms.mod(SLIP_MS + STAY_MS + SLIP_MS + BACK_MS)
        val x = when {
            t < SLIP_MS -> t / SLIP_MS.toFloat()
            t < SLIP_MS + STAY_MS -> 1f
            t < SLIP_MS + STAY_MS + SLIP_MS -> 1f - (t - SLIP_MS - STAY_MS) / SLIP_MS.toFloat()
            else -> 0f
        }
        return x * x * (3f - 2f * x)
    }

    private fun half(
        canvas: Canvas, demo: MistakeDemo, extent: FigureRenderer.Extent, blend: Float, tones: IntArray, color: Int,
        l: Float, t: Float, w: Float, h: Float, lying: Boolean, ok: Boolean,
    ) {
        Studio.roundRect(canvas, l, t, l + w, t + h, RADIUS, ColorUtils.setAlphaComponent(color, 0x1C))
        clip.rewind()
        clip.addRoundRect(l, t, l + w, t + h, RADIUS, RADIUS, Path.Direction.CW)
        canvas.withClip(clip) {
            if (demo.region != null) {
                DemoFigure.drawRegion(this, demo.right, demo.wrong, blend, demo.region, demo.yaw, l, t, l + w, t + h, tones)
            } else {
                // A standing body keeps clear of the mark over its head.
                val above = if (lying) 0f else MARK * 2f + 14f
                val room = h - above
                val k = minOf(w * FILL / extent.width, room * FILL / extent.height)
                val x = l + w / 2f - (extent.left + extent.right) / 2f * k
                val y = t + above + room / 2f + (extent.bottom + extent.top) / 2f * k
                DemoFigure.drawFitted(this, demo.right, demo.wrong, blend, x, y, k, tones, demo.yaw)
            }
        }
        Studio.outline(canvas, l, t, l + w, t + h, RADIUS, color, 4f)
        val r = MARK
        // Out of the way of the head of someone lying down.
        val headLeft = demo.right.leftArm.start.x + demo.right.rightArm.start.x < demo.right.leftLeg.start.x + demo.right.rightLeg.start.x
        val atRight = if (demo.right.view != GuideView.FRONT) headLeft else AppLocale.isPersian
        val mx = if (atRight) l + w - r - 14f else l + r + 14f
        val my = t + r + 14f
        Studio.dot(canvas, mx, my, r, color)
        mark.strokeWidth = r * 0.26f
        tick.rewind()
        if (ok) {
            tick.moveTo(mx - r * 0.42f, my + r * 0.04f)
            tick.lineTo(mx - r * 0.10f, my + r * 0.36f)
            tick.lineTo(mx + r * 0.44f, my - r * 0.32f)
        } else {
            tick.moveTo(mx - r * 0.34f, my - r * 0.34f)
            tick.lineTo(mx + r * 0.34f, my + r * 0.34f)
            tick.moveTo(mx + r * 0.34f, my - r * 0.34f)
            tick.lineTo(mx - r * 0.34f, my + r * 0.34f)
        }
        canvas.drawPath(tick, mark)
    }

    private companion object {
        const val GAP = 10f
        const val RADIUS = 18f
        const val MARK = 28f
        const val FILL = 0.88f

        /** Wider than tall by this much, a pose is long. */
        const val LONG = 1.25f
        const val SLIP_MS = 700L
        const val STAY_MS = 1_600L
        const val BACK_MS = 400L
    }
}
