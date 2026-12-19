package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.activetrainer.game.GameSpace
import com.activetrainer.game.Studio
import com.activetrainer.i18n.AppLocale
import java.util.Locale

/** A number with its caption, as shown in the header and on the summary screen. */
internal data class HudMetric(val value: String, val label: String, val color: Int = Studio.TEXT)

/** What the coach panel shows for the current exercise. */
internal data class CoachCard(
    /** The stage chip, e.g. "Work", "Rest" or "Hold". */
    val stage: String,
    val stageColor: Int,
    /** The value inside the stage ring, e.g. seconds left. */
    val ringValue: String,
    /** How full the stage ring is, 0..1. */
    val ringFraction: Float,
    val title: String,
    val subtitle: String?,
    /** A short movement hint shown on the demonstration stage. */
    val hint: String?,
    /** The live coaching cue. */
    val cue: String,
    val cueColor: Int,
    val nextLabel: String,
    val next: String?,
    /** An optional tag on the demonstration stage, e.g. "Seated". */
    val badge: String? = null,
)

/** A participant's live line when more than one person is training. */
internal data class PlayerLine(val label: String, val value: String, val color: Int)

/**
 * The shared training-session layout for the camera-based sessions: a header with the step, clock and key
 * metrics over a phase-segmented progress bar; a coach panel with the exercise, an animated demonstration and the
 * live cue; and matching waiting, countdown and summary screens. Persian mirrors the layout.
 */
internal class SessionHud {
    private val titleText = Studio.Paragraph(44f, Studio.Weight.SEMIBOLD, 1.08f)
    private val cueText = Studio.Paragraph(31f, Studio.Weight.MEDIUM, 1.2f)
    private val noteText = Studio.Paragraph(28f, Studio.Weight.REGULAR, 1.25f)
    private val waitingNote = Studio.Paragraph(30f, Studio.Weight.MEDIUM, 1.2f)

    /** Where the header's first metric (usually reps) was last drawn, for a pulse when it changes. */
    var primaryMetricX = GameSpace.WIDTH - EDGE
        private set
    val primaryMetricY = 94f

    private val rtl get() = AppLocale.isPersian
    private val start get() = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
    private val end get() = if (rtl) Paint.Align.LEFT else Paint.Align.RIGHT

    /** Mirrors an x coordinate laid out left-to-right when the language reads right-to-left. */
    private fun mx(x: Float) = if (rtl) GameSpace.WIDTH - x else x

    private val closeUpClip = Path()

    // ---- Header ---------------------------------------------------------------------------------------------------

    fun drawHeader(
        canvas: Canvas,
        session: String,
        step: String,
        clock: String,
        clockLabel: String,
        metrics: List<HudMetric>,
        segments: List<Float>,
        progress: Float,
    ) {
        Studio.topScrim(canvas, 300f)
        Studio.eyebrow(canvas, session, mx(EDGE), 70f, align = start, maxWidth = 600f)
        Studio.text(canvas, step, mx(EDGE), 116f, 36f, Studio.TEXT, Studio.Weight.SEMIBOLD, start, maxWidth = 640f)

        val cx = GameSpace.WIDTH / 2f
        Studio.text(canvas, clock, cx, 112f, 80f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER, tabular = true)
        Studio.eyebrow(canvas, clockLabel, cx, 146f, size = 18f, align = Paint.Align.CENTER)

        var x = GameSpace.WIDTH - EDGE
        // Laid out from the far edge inwards, so the first metric reads first.
        for (metric in metrics.asReversed()) {
            val width = maxOf(
                Studio.measure(metric.value, 52f, Studio.Weight.DISPLAY, tabular = true),
                Studio.measure(if (rtl) metric.label else metric.label.uppercase(), 18f, Studio.Weight.SEMIBOLD, tracking = 0.12f),
            )
            Studio.text(canvas, metric.value, mx(x), 112f, 52f, metric.color, Studio.Weight.DISPLAY, end, tabular = true)
            if (metric === metrics.first()) {
                val valueWidth = Studio.measure(metric.value, 52f, Studio.Weight.DISPLAY, tabular = true)
                primaryMetricX = mx(x - valueWidth / 2f)
            }
            Studio.eyebrow(canvas, metric.label, mx(x), 146f, size = 18f, align = end)
            x -= width + 56f
        }

        drawSegments(canvas, EDGE, 178f, GameSpace.WIDTH - EDGE, segments, progress)
    }

    /** A progress bar split into the session's phases; each gap marks a phase change. */
    private fun drawSegments(canvas: Canvas, left: Float, top: Float, right: Float, segments: List<Float>, progress: Float) {
        val weights = segments.ifEmpty { listOf(1f) }
        val total = weights.sum().coerceAtLeast(1e-3f)
        val gap = 10f
        val usable = right - left - gap * (weights.size - 1)
        var cursor = left
        var consumed = 0f
        for (w in weights) {
            val width = usable * w / total
            val segStart = consumed / total
            val segEnd = (consumed + w) / total
            val fill = ((progress - segStart) / (segEnd - segStart)).coerceIn(0f, 1f)
            val l = if (rtl) GameSpace.WIDTH - (cursor + width) else cursor
            val r = l + width
            Studio.roundRect(canvas, l, top, r, top + 6f, 3f, Studio.TRACK)
            if (fill > 0f) {
                if (rtl) Studio.roundRect(canvas, r - width * fill, top, r, top + 6f, 3f, Studio.ACCENT)
                else Studio.roundRect(canvas, l, top, l + width * fill, top + 6f, 3f, Studio.ACCENT)
            }
            cursor += width + gap
            consumed += w
        }
    }

    /** One line per participant, under the header on the far side from the coach panel. */
    fun drawPlayers(canvas: Canvas, players: List<PlayerLine>) {
        if (players.size < 2) return
        var y = 218f
        for (p in players) {
            Studio.chip(canvas, "${p.label}  ${p.value}", mx(GameSpace.WIDTH - EDGE), y, Studio.TEXT, 0xB3121418.toInt(), 24f, 48f, p.color, alignEnd = !rtl)
            y += 60f
        }
    }

    // ---- Coach panel ----------------------------------------------------------------------------------------------

    /**
     * Draws the coach panel. [drawFigure] draws the demonstration at a centre and scale; with [closeUp], the stage
     * splits and [closeUp] fills a box beside the figure (left, top, right, bottom) with a close view of the hands.
     */
    fun drawCoach(
        canvas: Canvas,
        card: CoachCard,
        closeUp: ((Canvas, Float, Float, Float, Float) -> Unit)? = null,
        drawFigure: (Canvas, Float, Float, Float) -> Unit,
    ) {
        val left = EDGE - 16f
        val right = left + PANEL_WIDTH
        val top = 222f
        val bottom = GameSpace.HEIGHT - 44f
        Studio.panel(canvas, mx(if (rtl) right else left), top, mx(if (rtl) left else right), bottom)

        val inL = left + 36f
        val inR = right - 36f
        val inW = (inR - inL).toInt()

        // Stage chip and ring.
        Studio.chip(canvas, card.stage, mx(inL), top + 30f, card.stageColor, ColorUtils.setAlphaComponent(card.stageColor, 0x2E), 22f, 44f, card.stageColor, alignEnd = rtl)
        val ringCx = mx(inR - 46f)
        val ringCy = top + 76f
        Studio.ring(canvas, ringCx, ringCy, 44f, 7f, card.ringFraction, card.stageColor)
        Studio.text(canvas, card.ringValue, ringCx, ringCy + 12f, 34f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER, tabular = true)

        // Title (one line when it fits at a readable size, otherwise two) and subtitle.
        var y = top + 138f
        val oneLine = Studio.fit(card.title, inW.toFloat(), 44f, 34f) >= 36f
        if (oneLine) {
            val size = Studio.fit(card.title, inW.toFloat(), 44f, 36f)
            Studio.text(canvas, card.title, mx(inL), y + size * 0.82f, size, Studio.TEXT, Studio.Weight.SEMIBOLD, start)
            y += size * 1.08f
        } else {
            y = titleText.draw(canvas, card.title, if (rtl) mx(inR) else inL, y, inW, Studio.TEXT, maxLines = 2, alignment = alignment())
        }
        if (card.subtitle != null) {
            Studio.text(canvas, card.subtitle, mx(inL), y + 38f, 26f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, start, maxWidth = inW.toFloat())
            y += 50f
        }

        // The live cue sits under the demonstration and keeps up to three lines; the stage takes the rest.
        val footerTop = bottom - 100f
        val cueLines = cueText.layout(card.cue, inW, maxLines = 3, alignment = alignment()).lineCount
        val cueHeight = cueLines * 31f * 1.2f
        val stageTop = y + 24f
        val hintSpace = if (card.hint != null) HINT_SPACE else 0f
        val stageHeight = (footerTop - 24f - cueHeight - 22f - hintSpace - stageTop).coerceIn(MIN_STAGE_HEIGHT, STAGE_HEIGHT)
        val stageBottom = stageTop + stageHeight
        Studio.roundRect(canvas, mx(if (rtl) inR else inL), stageTop, mx(if (rtl) inL else inR), stageBottom, 20f, 0x0FFFFFFF)
        val figureScale = stageHeight / 4.5f
        // With a close-up, the figure keeps the start side of the stage and the hands take the end side.
        val figureCx = mx(if (closeUp != null) inL + inW * CLOSE_UP_FIGURE_CENTRE else (inL + inR) / 2f)
        val figureCy = stageTop + stageHeight * 0.5f
        val floorHalf = inW * if (closeUp != null) 0.2f else 0.3f
        Studio.roundRect(canvas, figureCx - floorHalf, figureCy + 1.83f * figureScale, figureCx + floorHalf, figureCy + 1.83f * figureScale + 3f, 1.5f, Studio.HAIRLINE)
        drawFigure(canvas, figureCx, figureCy, figureScale)
        if (closeUp != null) {
            val a = mx(inL + inW * CLOSE_UP_START)
            val b = mx(inR - CLOSE_UP_INSET)
            val boxL = minOf(a, b)
            val boxR = maxOf(a, b)
            val boxT = stageTop + CLOSE_UP_INSET
            val boxB = stageBottom - CLOSE_UP_INSET
            Studio.roundRect(canvas, boxL, boxT, boxR, boxB, 16f, CLOSE_UP_FILL)
            closeUpClip.rewind()
            closeUpClip.addRoundRect(boxL, boxT, boxR, boxB, 16f, 16f, Path.Direction.CW)
            canvas.withClip(closeUpClip) { closeUp(this, boxL, boxT, boxR, boxB) }
        }
        card.badge?.let { Studio.chip(canvas, it, mx(inR - 16f), stageBottom - 56f, Studio.TEXT, 0x33FFFFFF, 20f, 40f, alignEnd = !rtl) }

        // The movement hint sits right under the demonstration, so it never covers raised hands.
        card.hint?.let { Studio.eyebrow(canvas, it, mx(inL), stageBottom + 40f, Studio.TEXT_MUTED, 18f, start, maxWidth = inW.toFloat()) }
        cueText.draw(canvas, card.cue, if (rtl) mx(inR) else inL, stageBottom + 22f + hintSpace, inW, card.cueColor, maxLines = 3, alignment = alignment())

        Studio.roundRect(canvas, mx(if (rtl) inR else inL), footerTop, mx(if (rtl) inL else inR), footerTop + 1.5f, 0f, Studio.HAIRLINE)
        if (card.next != null) {
            Studio.eyebrow(canvas, card.nextLabel, mx(inL), footerTop + 40f, Studio.TEXT_FAINT, 18f, start)
            Studio.text(canvas, card.next, mx(inL), footerTop + 78f, 28f, Studio.TEXT, Studio.Weight.SEMIBOLD, start, maxWidth = inW.toFloat())
        } else {
            Studio.eyebrow(canvas, card.nextLabel, mx(inL), footerTop + 58f, Studio.TEXT_FAINT, 18f, start)
        }
    }

    private fun alignment() = android.text.Layout.Alignment.ALIGN_NORMAL

    // ---- Before and after -----------------------------------------------------------------------------------------

    fun drawWaiting(canvas: Canvas, eyebrow: String, title: String, facts: String, sections: List<Pair<String, Int>>, instruction: String) {
        val left = 440f
        val right = GameSpace.WIDTH - 440f
        val top = 230f
        val height = 330f + sections.size * 50f + 110f
        Studio.panel(canvas, left, top, right, top + height, color = 0xF0121418.toInt())
        val inL = left + 64f
        val inR = right - 64f
        Studio.eyebrow(canvas, eyebrow, mx(inL), top + 82f, Studio.ACCENT, 22f, start)
        val size = Studio.fit(title, inR - inL, 72f, weight = Studio.Weight.DISPLAY)
        Studio.text(canvas, title, mx(inL), top + 168f, size, Studio.TEXT, Studio.Weight.DISPLAY, start)
        Studio.text(canvas, facts, mx(inL), top + 224f, 30f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, start, maxWidth = inR - inL)
        Studio.roundRect(canvas, inL, top + 266f, inR, top + 267.5f, 0f, Studio.HAIRLINE)
        var y = top + 322f
        for ((label, color) in sections) {
            Studio.dot(canvas, mx(inL + 8f), y - 10f, 8f, color)
            Studio.text(canvas, label, mx(inL + 34f), y, 30f, Studio.TEXT, Studio.Weight.MEDIUM, start)
            y += 50f
        }
        val boxTop = top + height - 104f
        Studio.roundRect(canvas, inL, boxTop, inR, boxTop + 72f, 18f, ColorUtils.setAlphaComponent(Studio.ACCENT, 0x24))
        Studio.dot(canvas, mx(inL + 34f), boxTop + 36f, 9f, Studio.ACCENT)
        waitingNote.draw(
            canvas, instruction, if (rtl) inL + 24f else inL + 60f, boxTop + 18f,
            (inR - inL - 84f).toInt(), Studio.TEXT, maxLines = 1,
        )
    }

    /** The countdown sits where the coach panel will be, so it never covers the person getting ready. */
    fun drawCountdown(canvas: Canvas, number: Int, fraction: Float, title: String, subtitle: String?) {
        Studio.topScrim(canvas, 300f)
        val left = EDGE - 16f
        val right = left + PANEL_WIDTH
        val top = 222f
        val bottom = GameSpace.HEIGHT - 44f
        Studio.panel(canvas, mx(if (rtl) right else left), top, mx(if (rtl) left else right), bottom)
        val cx = mx((left + right) / 2f)
        val cy = top + 330f
        Studio.eyebrow(canvas, title, cx, top + 80f, Studio.ACCENT, 22f, Paint.Align.CENTER)
        Studio.ring(canvas, cx, cy, 150f, 10f, fraction, Studio.ACCENT)
        Studio.text(canvas, number.toString(), cx, cy + 66f, 190f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER, tabular = true)
        subtitle?.let {
            Studio.eyebrow(canvas, nextFirstLabel(), cx, cy + 250f, Studio.TEXT_FAINT, 18f, Paint.Align.CENTER)
            Studio.text(canvas, it, cx, cy + 300f, Studio.fit(it, PANEL_WIDTH - 80f, 40f, 28f), Studio.TEXT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER)
        }
    }

    private fun nextFirstLabel() = com.activetrainer.i18n.tr("First up", "اولین حرکت")

    /** The end-of-session summary; it ends above the menu's status line and controls, which draw beneath it. */
    fun drawSummary(canvas: Canvas, eyebrow: String, title: String, stats: List<HudMetric>, note: String?, players: List<PlayerLine>) {
        canvas.drawColor(ColorUtils.setAlphaComponent(Studio.BACKDROP, 0xEB))
        val left = 300f
        val right = GameSpace.WIDTH - 300f
        val inL = left + 64f
        val inR = right - 64f
        val top = 56f
        val tileTop = top + 200f
        val listTop = tileTop + 230f + if (players.size > 1) 0f else -30f
        val listHeight = if (players.size > 1) players.take(4).size * 44f + 4f else 0f
        val noteLines = note?.let { ((SUMMARY_BOTTOM - 28f - listTop - listHeight) / (28f * 1.25f)).toInt().coerceIn(1, 3) } ?: 0
        val noteHeight = note?.let { noteText.layout(it, (inR - inL).toInt(), noteLines, alignment()).height.toFloat() } ?: 0f
        val bottom = (listTop + listHeight + noteHeight + 52f).coerceAtMost(SUMMARY_BOTTOM)
        Studio.panel(canvas, left, top, right, bottom, color = Studio.SURFACE_SOLID)
        Studio.eyebrow(canvas, eyebrow, mx(inL), top + 76f, Studio.ACCENT, 22f, start)
        Studio.text(canvas, title, mx(inL), top + 152f, Studio.fit(title, inR - inL, 64f, weight = Studio.Weight.DISPLAY), Studio.TEXT, Studio.Weight.DISPLAY, start)

        val tiles = stats.take(4)
        if (tiles.isNotEmpty()) {
            val gap = 20f
            val tileW = (inR - inL - gap * (tiles.size - 1)) / tiles.size
            tiles.forEachIndexed { i, metric ->
                val l = inL + i * (tileW + gap)
                val tl = if (rtl) GameSpace.WIDTH - (l + tileW) else l
                Studio.roundRect(canvas, tl, tileTop, tl + tileW, tileTop + 168f, 22f, Studio.SURFACE_RAISED)
                val size = Studio.fit(metric.value, tileW - 52f, 64f, 36f, Studio.Weight.DISPLAY)
                Studio.text(canvas, metric.value, mx(l + 30f), tileTop + 92f, size, metric.color, Studio.Weight.DISPLAY, start, tabular = true, maxWidth = tileW - 44f)
                Studio.eyebrow(canvas, metric.label, mx(l + 30f), tileTop + 138f, Studio.TEXT_MUTED, 19f, start, maxWidth = tileW - 44f)
            }
        }

        var y = listTop
        if (players.size > 1) {
            for (p in players.take(4)) {
                Studio.dot(canvas, mx(inL + 8f), y - 10f, 8f, p.color)
                Studio.text(canvas, p.label, mx(inL + 34f), y, 28f, Studio.TEXT, Studio.Weight.SEMIBOLD, start)
                Studio.text(canvas, p.value, mx(inR), y, 28f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, end)
                y += 44f
            }
            y += 4f
        }
        note?.let { noteText.draw(canvas, it, inL, y, (inR - inL).toInt(), Studio.TEXT_MUTED, maxLines = noteLines, alignment = alignment()) }
    }

    companion object {
        const val EDGE = 64f
        const val PANEL_WIDTH = 600f

        /** Where the figure stands across the stage, and where the hand close-up starts, when there is one. */
        const val CLOSE_UP_FIGURE_CENTRE = 0.27f
        const val CLOSE_UP_START = 0.52f
        const val CLOSE_UP_INSET = 12f
        const val CLOSE_UP_FILL = 0x14FFFFFF
        const val STAGE_HEIGHT = 380f
        const val HINT_SPACE = 34f
        /** Keeps the summary clear of the menu's status line (y 828) and controls below it. */
        const val SUMMARY_BOTTOM = 790f
        const val MIN_STAGE_HEIGHT = 220f

        fun clock(seconds: Int): String = "%d:%02d".format(Locale.US, seconds.coerceAtLeast(0) / 60, seconds.coerceAtLeast(0) % 60)
    }
}
