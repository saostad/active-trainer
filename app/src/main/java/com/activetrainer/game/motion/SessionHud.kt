package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.activetrainer.game.GameSpace
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.MuscleDiagram
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import java.util.Locale

/** A number with its caption, as shown in the header and on the summary screen. */
internal data class HudMetric(val value: String, val label: String, val color: Int = Studio.TEXT)

/** Step [number] of [count] of a move, in a few words, shown under the demonstration. */
internal data class CoachStep(val number: Int, val count: Int, val text: String)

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
    val next: MoveDemo?,
    val previewPhase: Float,
    /** An optional short tag beside the stage chip, e.g. "Seated". */
    val badge: String? = null,
    /** The step the demonstration shows; it takes the hint's place under the stage. */
    val step: CoachStep? = null,
    /** Active primary and secondary muscles for the 3D figure, body map and muscle legend. */
    val muscles: ExerciseMuscles? = null,
    /** 0..1 gentle pulse synced to the exercise animation for primary muscle highlights. */
    val musclePulse: Float = 0.5f,
)

/** What the wide panel of the hand routine shows: the hands, large, with the coach's words under them. */
internal data class HandCard(
    val stage: String,
    val stageColor: Int,
    val ringValue: String,
    val ringFraction: Float,
    val title: String,
    /** The names of the move's steps, and the one the hands are in. */
    val steps: List<String>,
    val step: Int,
    /** What the coach is saying, or the move's cue between sentences; null leaves the words to the voice. */
    val caption: String?,
    val nextLabel: String,
    val next: String?,
    /** Live feedback on the person's own hands, shown beside their picture. */
    val live: String?,
    val liveColor: Int,
)

/** A participant's live line when more than one person is training. */
internal data class PlayerLine(val label: String, val value: String, val color: Int, val highlighted: Boolean = false)

/**
 * The shared training-session layout for the camera-based sessions: a header with the step, clock and key
 * metrics over a phase-segmented progress bar; a coach panel with the exercise, an animated demonstration and the
 * live cue; and matching waiting, countdown and summary screens. Persian mirrors the layout.
 */
internal class SessionHud {
    /** A title too long for one line, on two smaller lines that fit the title's slot. */
    private val titleTwoLines = Studio.Paragraph(34f, Studio.Weight.SEMIBOLD, 1.0f)
    private val cueText = Studio.Paragraph(31f, Studio.Weight.MEDIUM, CUE_SPACING, CUE_SPACING_FA)
    /** Measures the cue's three-line slot; kept apart from [cueText] so neither re-lays out every frame. */
    private val cueMeasure = Studio.Paragraph(31f, Studio.Weight.MEDIUM, CUE_SPACING, CUE_SPACING_FA)
    private val noteText = Studio.Paragraph(28f, Studio.Weight.REGULAR, 1.25f)
    private val captionText = Studio.Paragraph(HAND_CAPTION_SIZE, Studio.Weight.MEDIUM, 1.14f, 0.92f)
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

    private val panelBounds = RectF()

    /** The side panel last drawn; see [com.activetrainer.game.Game.panel]. */
    val panel: RectF? get() = panelBounds.takeUnless { it.isEmpty }

    private fun sidePanel(canvas: Canvas, left: Float, top: Float, right: Float, color: Int) {
        panelBounds.set(mx(if (rtl) right else left), top, mx(if (rtl) left else right), PANEL_BOTTOM)
        Studio.panel(canvas, panelBounds.left, top, panelBounds.right, PANEL_BOTTOM, color = color)
    }

    private val previewShapes = PartyCanvas()
    private val closeUpClip = Path()
    private var previewBitmap: android.graphics.Bitmap? = null
    private var previewCanvas: Canvas? = null
    private var previewCacheKey: List<Any?>? = null
    private var previewLastDrawMs = 0L
    private val previewBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val sidePaint = Paint()
    private var sideShift = 0f

    /** Fades the edge of a camera picture that has moved [shift] aside into the backdrop behind the panel. */
    fun drawPictureEdge(canvas: Canvas, shift: Float) {
        if (shift == 0f) return
        if (shift != sideShift) {
            sideShift = shift
            val edge = if (shift > 0f) shift else GameSpace.WIDTH + shift
            sidePaint.shader = LinearGradient(
                edge, 0f, edge + if (shift > 0f) PICTURE_FADE else -PICTURE_FADE, 0f,
                Studio.BACKDROP, ColorUtils.setAlphaComponent(Studio.BACKDROP, 0), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, sidePaint)
    }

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
        // Laid out from the far edge inwards, so the first metric reads first. Every count has room for two digits, so
        // the tenth rep does not push the others along.
        for (metric in metrics.asReversed()) {
            val width = maxOf(
                Studio.measure(metric.value.replace(LONE_DIGIT, "00"), 52f, Studio.Weight.DISPLAY, tabular = true),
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
            val text = "${p.label}  ${p.value}"
            val x = mx(GameSpace.WIDTH - EDGE)
            val alignEnd = !rtl
            val bg = if (p.highlighted) 0xEC1B2230.toInt() else 0xB3121418.toInt()
            val edge = Studio.chip(canvas, text, x, y, Studio.TEXT, bg, 24f, 48f, p.color, alignEnd = alignEnd)
            if (p.highlighted) {
                val left = minOf(edge, x)
                val right = maxOf(edge, x)
                Studio.outline(canvas, left, y, right, y + 48f, 24f, Studio.WARN, 3f)
            }
            y += 60f
        }
    }

    // ---- Coach panel ----------------------------------------------------------------------------------------------

    /**
     * Draws the coach panel. [drawFigure] draws the demonstration at a centre and scale; with [closeUp], the stage
     * splits and [closeUp] fills a box beside the figure (left, top, right, bottom) with a close view of the hands.
     * [hands] takes the whole stage instead of the figure, for a move the fingers alone do.
     */
    fun drawCoach(
        canvas: Canvas,
        card: CoachCard,
        closeUp: ((Canvas, Float, Float, Float, Float) -> Unit)? = null,
        hands: ((Canvas, Float, Float, Float, Float) -> Unit)? = null,
        drawFigure: (Canvas, Float, Float, Float) -> Unit,
    ) {
        val left = EDGE - 16f
        val right = left + PANEL_WIDTH
        val top = 222f
        val bottom = PANEL_BOTTOM
        sidePanel(canvas, left, top, right, Studio.SURFACE)

        val inL = left + 36f
        val inR = right - 36f
        val inW = (inR - inL).toInt()

        // Stage chip, with the badge beside it where nothing the figure does can meet it, and ring.
        val chipEnd = Studio.chip(canvas, card.stage, mx(inL), top + 30f, card.stageColor, ColorUtils.setAlphaComponent(card.stageColor, 0x2E), 22f, 44f, card.stageColor, alignEnd = rtl)
        card.badge?.let { Studio.chip(canvas, it, chipEnd + if (rtl) -12f else 12f, top + 30f, Studio.TEXT, 0x1FFFFFFF, 22f, 44f, alignEnd = rtl) }
        val ringCx = mx(inR - 46f)
        val ringCy = top + 76f
        Studio.ring(canvas, ringCx, ringCy, 44f, 7f, card.ringFraction, card.stageColor)
        Studio.text(canvas, card.ringValue, ringCx, ringCy + 12f, 34f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER, tabular = true)

        // Every block below has a fixed slot, so the demonstration keeps one size however many lines the title,
        // subtitle or cue take: the title shrinks to one line where it can, and a long one takes the subtitle's line.
        val titleTop = top + TITLE_TOP
        val titleSize = Studio.fit(card.title, inW.toFloat(), TITLE_SIZE, 0f)
        val muscles = card.muscles?.takeIf { DemoFigure.showMuscles }
        if (titleSize >= TITLE_MIN_ONE_LINE) {
            Studio.text(canvas, card.title, mx(inL), titleTop + TITLE_SIZE * 0.82f, titleSize, Studio.TEXT, Studio.Weight.SEMIBOLD, start)
            val subY = titleTop + TITLE_SIZE * 1.08f + 38f
            if (muscles != null) {
                drawMuscleLegend(canvas, muscles, card.subtitle, inL, subY, inW.toFloat())
            } else {
                card.subtitle?.let {
                    Studio.text(canvas, it, mx(inL), subY, 26f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, start, maxWidth = inW.toFloat())
                }
            }
        } else {
            val lines = if (titleTwoLines.layout(card.title, inW, 2, alignment()).height <= TITLE_SLOT) 2 else 1
            titleTwoLines.draw(canvas, card.title, if (rtl) mx(inR) else inL, titleTop, inW, Studio.TEXT, maxLines = lines, alignment = alignment())
        }

        val layout = CoachLayout.of(top, bottom, cueSlot())
        val stageTop = layout.stageTop
        val stageBottom = layout.stageBottom
        val stageHeight = stageBottom - stageTop
        Studio.roundRect(canvas, mx(if (rtl) inR else inL), stageTop, mx(if (rtl) inL else inR), stageBottom, 20f, 0x0FFFFFFF)
        // The 3D figure stands on a floor near the stage's bottom, small enough that arms raised overhead still fit.
        val floorDrop = DemoFigure.floorDrop
        val standingHeight = DemoFigure.standingHeight
        val floorY = stageBottom - stageHeight * STAGE_FLOOR_INSET
        val figureScale = if (floorDrop != null && standingHeight != null) {
            (floorY - stageTop - stageHeight * STAGE_TOP_INSET) / (standingHeight * OVERHEAD_REACH)
        } else {
            stageHeight / 4.5f
        }
        val showMiniMap = muscles != null && closeUp == null && hands == null
        // With a close-up, the figure takes the start side; with the compact muscle map, nudge slightly to balance the stage.
        val figureFrac = when {
            closeUp != null -> CLOSE_UP_FIGURE_CENTRE
            showMiniMap -> MUSCLE_MAP_FIGURE_CENTRE
            else -> 0.5f
        }
        val figureCx = mx(inL + inW * figureFrac)
        val figureCy = if (floorDrop != null) floorY - floorDrop * figureScale else stageTop + stageHeight * 0.5f
        val floorHalf = inW * if (closeUp != null) 0.2f else if (showMiniMap) 0.26f else 0.3f
        // The 3D figure grounds itself with its shadow and mat; the flat one stands on a line.
        if (floorDrop == null && hands == null) {
            val lineY = figureCy + 1.83f * figureScale
            Studio.roundRect(canvas, figureCx - floorHalf, lineY, figureCx + floorHalf, lineY + 3f, 1.5f, Studio.HAIRLINE)
        }
        // A floor pose's mat is wider than the stage.
        if (hands == null) canvas.withClip(minOf(mx(inL), mx(inR)), stageTop, maxOf(mx(inL), mx(inR)), stageBottom) {
            drawFigure(this, figureCx, figureCy, figureScale)
        }
        if (hands != null) {
            hands(canvas, minOf(mx(inL), mx(inR)), stageTop, maxOf(mx(inL), mx(inR)), stageBottom)
        } else if (closeUp != null) {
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
        } else if (showMiniMap) {
            val a = mx(inR - MUSCLE_MAP_WIDTH - MUSCLE_MAP_INSET)
            val b = mx(inR - MUSCLE_MAP_INSET)
            val boxL = minOf(a, b)
            val boxR = maxOf(a, b)
            val boxT = stageTop + MUSCLE_MAP_INSET
            val boxB = (boxT + MUSCLE_MAP_HEIGHT).coerceAtMost(stageBottom - MUSCLE_MAP_INSET)
            MuscleDiagram.draw(canvas, muscles, boxL, boxT, boxR, boxB, card.musclePulse)
        }

        // The step, or else the movement hint, sits right under the demonstration, so it never covers raised hands.
        if (card.step != null) {
            drawStep(canvas, card.step, inL, stageBottom, inW.toFloat())
        } else {
            card.hint?.let { Studio.eyebrow(canvas, it, mx(inL), stageBottom + 40f, Studio.TEXT_MUTED, 18f, start, maxWidth = inW.toFloat()) }
        }
        cueText.draw(canvas, card.cue, if (rtl) mx(inR) else inL, layout.cueTop, inW, card.cueColor, maxLines = CUE_LINES, alignment = alignment())

        val footerTop = layout.footerTop
        Studio.roundRect(canvas, mx(if (rtl) inR else inL), footerTop, mx(if (rtl) inL else inR), footerTop + 1.5f, 0f, Studio.HAIRLINE)
        val next = card.next
        if (next == null) {
            Studio.eyebrow(canvas, card.nextLabel, mx(inL), footerTop + FOOTER_BASELINE, Studio.TEXT_FAINT, 18f, start)
        } else {
            val room = inW - PREVIEW_WIDTH - 12f
            Studio.eyebrow(canvas, card.nextLabel, mx(inL), footerTop + 40f, Studio.TEXT_MUTED, 18f, start)
            val size = Studio.fit(next.title, room, 30f)
            Studio.text(canvas, next.title, mx(inL), footerTop + 78f, size, Studio.TEXT, Studio.Weight.SEMIBOLD, start, maxWidth = room)
            val cx = mx(inR - PREVIEW_WIDTH / 2f)
            val previewTop = footerTop + 6f
            val height = FOOTER_HEIGHT - 12f
            val l = cx - PREVIEW_WIDTH / 2f
            val r = cx + PREVIEW_WIDTH / 2f
            Studio.roundRect(canvas, l, previewTop, r, previewTop + height, 16f, CLOSE_UP_FILL)
            closeUpClip.rewind()
            closeUpClip.addRoundRect(l, previewTop, r, previewTop + height, 16f, 16f, Path.Direction.CW)
            val pw = PREVIEW_WIDTH.toInt().coerceAtLeast(1)
            val ph = height.toInt().coerceAtLeast(1)
            val staticPreview = next.from === next.to && next.clip == null && next.handDemo == null
            val key = listOf(
                next.title, next.from, next.to, next.hands, next.handDemo, next.clip,
                DemoFigure.enabled, DemoFigure.shoes, DemoFigure.anatomyStyle, DemoFigure.showMuscles,
                DemoFigure.isReady, DemoFigure.activeCoach,
            )
            val nowMs = android.os.SystemClock.uptimeMillis()
            val existing = previewBitmap
            val needsAlloc = existing == null || existing.isRecycled || existing.width != pw || existing.height != ph
            val needsRedraw = needsAlloc || key != previewCacheKey || (!staticPreview && nowMs - previewLastDrawMs >= NEXT_PREVIEW_REFRESH_MS)
            val activeBmp = if (needsAlloc) {
                android.graphics.Bitmap.createBitmap(pw, ph, android.graphics.Bitmap.Config.ARGB_8888).also {
                    previewBitmap = it
                    previewCanvas = Canvas(it)
                }
            } else {
                existing
            }
            if (needsRedraw) {
                val pc = previewCanvas ?: Canvas(activeBmp).also { previewCanvas = it }
                activeBmp.eraseColor(android.graphics.Color.TRANSPARENT)
                // Preview thumbnail runs outside the main stage replay slot so TV/Phone reuse stays aligned.
                DemoFigure.withUncachedPreview {
                    next.preview(pc, previewShapes, pw / 2f, 0f, pw.toFloat(), ph.toFloat(), card.previewPhase)
                }
                previewCacheKey = key
                previewLastDrawMs = nowMs
            }
            canvas.withClip(closeUpClip) {
                drawBitmap(activeBmp, l, previewTop, previewBitmapPaint)
            }
        }
    }

    /**
     * Draws the hand routine's wide panel; [drawHands] fills a box (left, top, right, bottom) with the demonstration.
     * Every block has a fixed slot, so nothing moves as the words change. Without a caption the coach's voice carries
     * everything, and the hands take the whole panel.
     */
    fun drawHandCoach(canvas: Canvas, card: HandCard, drawHands: (Canvas, Float, Float, Float, Float) -> Unit) {
        val left = EDGE - 16f
        val right = left + HAND_PANEL_WIDTH
        val top = 222f
        sidePanel(canvas, left, top, right, Studio.SURFACE_SOLID)
        val inL = left + 36f
        val inR = right - 36f
        val inW = inR - inL

        val ringCx = mx(inR - 40f)
        val ringCy = top + 64f
        Studio.ring(canvas, ringCx, ringCy, 40f, 7f, card.ringFraction, card.stageColor)
        Studio.text(canvas, card.ringValue, ringCx, ringCy + 11f, 32f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER, tabular = true)
        val titleRoom = inW - 110f
        Studio.eyebrow(canvas, card.stage, mx(inL), top + 46f, card.stageColor, 20f, start, maxWidth = titleRoom)
        Studio.text(canvas, card.title, mx(inL), top + 94f, Studio.fit(card.title, titleRoom, 46f, 32f), Studio.TEXT, Studio.Weight.SEMIBOLD, start, maxWidth = titleRoom)

        val stageTop = top + 122f
        val stageBottom = PANEL_BOTTOM - if (card.caption != null) HAND_BELOW_STAGE else 36f
        val a = mx(inL)
        val b = mx(inR)
        val boxL = minOf(a, b)
        val boxR = maxOf(a, b)
        Studio.roundRect(canvas, boxL, stageTop, boxR, stageBottom, 20f, 0x0FFFFFFF)
        drawHands(canvas, boxL, stageTop, boxR, stageBottom)

        if (card.caption != null) drawHandWords(canvas, card, card.caption, inL, inR, stageBottom)

        card.live?.let { live ->
            val room = GameSpace.WIDTH - EDGE - right - 40f
            val size = Studio.fit(live, room - 80f, 28f, 20f)
            val width = Studio.measure(live, size, Studio.Weight.SEMIBOLD) + 56f * 0.9f + size * 0.9f
            val cx = mx((right + GameSpace.WIDTH) / 2f)
            Studio.chip(canvas, live, cx - width / 2f, PANEL_BOTTOM - 76f, Studio.TEXT, 0xD9121418.toInt(), size, 56f, card.liveColor)
        }
    }

    /** The move's steps, the caption and what comes next, under the hands. */
    private fun drawHandWords(canvas: Canvas, card: HandCard, caption: String, inL: Float, inR: Float, stageBottom: Float) {
        val inW = inR - inL
        // The steps share the row evenly, the current one lit.
        val gap = 12f
        val pillW = (inW - gap * (card.steps.size - 1)) / card.steps.size
        val pillTop = stageBottom + 14f
        card.steps.forEachIndexed { i, name ->
            val l = inL + i * (pillW + gap)
            val pl = if (rtl) GameSpace.WIDTH - (l + pillW) else l
            val current = i == card.step
            Studio.roundRect(canvas, pl, pillTop, pl + pillW, pillTop + HAND_PILL_HEIGHT, HAND_PILL_HEIGHT / 2f, if (current) Studio.ACCENT else Studio.TRACK)
            Studio.text(
                canvas, name, pl + pillW / 2f, pillTop + HAND_PILL_HEIGHT / 2f + 10f, 28f,
                if (current) Studio.ON_ACCENT else Studio.TEXT_MUTED, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, maxWidth = pillW - 24f, shadow = false,
            )
        }
        captionText.draw(
            canvas, caption, if (rtl) mx(inR) else inL, pillTop + HAND_PILL_HEIGHT + 18f, inW.toInt(), Studio.TEXT,
            maxLines = CUE_LINES, alignment = alignment(),
        )

        val nextY = PANEL_BOTTOM - 24f
        Studio.eyebrow(canvas, card.nextLabel, mx(inL), nextY, Studio.TEXT_MUTED, 18f, start)
        card.next?.let {
            val x = inL + Studio.measure(if (rtl) card.nextLabel else card.nextLabel.uppercase(), 18f, Studio.Weight.SEMIBOLD, tracking = 0.12f) + 18f
            Studio.text(canvas, it, mx(x), nextY, 24f, Studio.TEXT, Studio.Weight.SEMIBOLD, start, maxWidth = inR - x)
        }
    }

    /** The height of three cue lines in the current language's font: the cue's slot, whatever the cue says. */
    private fun cueSlot(): Float =
        cueMeasure.layout(tr(CUE_REFERENCE_EN, CUE_REFERENCE_FA), 400, maxLines = CUE_LINES).height.toFloat()

    private fun alignment() = android.text.Layout.Alignment.ALIGN_NORMAL

    /**
     * Draws a compact one-line muscle legend in the subtitle slot: coral dot + primary muscles,
     * followed by amber dot + secondary muscles where space allows (with optional [prefix] such as a Sanskrit name).
     */
    private fun drawMuscleLegend(
        canvas: Canvas,
        muscles: ExerciseMuscles,
        prefix: String?,
        inL: Float,
        baseline: Float,
        maxWidth: Float,
    ) {
        val priText = muscles.primaryNames()
        val secText = muscles.secondaryNames()
        val pText = if (!prefix.isNullOrBlank()) "$prefix · " else ""
        // Pick a font size (22 -> 18) that fits both primary and secondary cleanly on one line when possible.
        val totalAt22 = Studio.measure(pText, 22f, Studio.Weight.MEDIUM) +
            (if (priText.isNotEmpty()) Studio.measure(priText, 22f, Studio.Weight.SEMIBOLD) + 22f else 0f) +
            (if (secText.isNotEmpty()) Studio.measure(secText, 22f, Studio.Weight.MEDIUM) + 34f else 0f)
        val textSize = when {
            totalAt22 <= maxWidth -> 22f
            totalAt22 * (20f / 22f) <= maxWidth -> 20f
            else -> 18.5f
        }
        val dotR = textSize * 0.25f
        val dotY = baseline - textSize * 0.32f
        var cursor = 0f

        if (pText.isNotEmpty()) {
            val pW = Studio.measure(pText, textSize, Studio.Weight.MEDIUM)
            if (pW < maxWidth * 0.40f) {
                Studio.text(canvas, pText, mx(inL + cursor), baseline, textSize, Studio.TEXT_FAINT, Studio.Weight.MEDIUM, start)
                cursor += pW
            }
        }

        if (priText.isNotEmpty() && cursor + 30f < maxWidth) {
            Studio.dot(canvas, mx(inL + cursor + dotR), dotY, dotR, ExerciseMuscles.PRIMARY_COLOR)
            cursor += dotR * 2f + 7f
            val priMeasured = Studio.measure(priText, textSize, Studio.Weight.SEMIBOLD)
            val secNeeded = if (secText.isNotEmpty()) Studio.measure(secText, textSize, Studio.Weight.MEDIUM) + dotR * 2f + 22f else 0f
            val priBudget = if (cursor + priMeasured + secNeeded <= maxWidth) {
                priMeasured
            } else {
                val secReserve = if (secText.isNotEmpty()) minOf(maxWidth * 0.36f, secNeeded) else 0f
                (maxWidth - cursor - secReserve).coerceAtLeast(maxWidth * 0.45f).coerceAtMost(maxWidth - cursor)
            }
            Studio.text(canvas, priText, mx(inL + cursor), baseline, textSize, Studio.TEXT, Studio.Weight.SEMIBOLD, start, maxWidth = priBudget)
            cursor += minOf(priMeasured, priBudget) + 14f

            if (secText.isNotEmpty() && cursor + 50f < maxWidth) {
                Studio.dot(canvas, mx(inL + cursor + dotR), dotY, dotR, ExerciseMuscles.SECONDARY_COLOR)
                cursor += dotR * 2f + 7f
                Studio.text(canvas, secText, mx(inL + cursor), baseline, textSize, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, start, maxWidth = maxWidth - cursor)
            }
        }
    }

    /** Numbered dots for the steps, the current one lit, then the step's words; step 1 comes first in reading order. */
    private fun drawStep(canvas: Canvas, step: CoachStep, left: Float, stageBottom: Float, width: Float) {
        val dotY = stageBottom + STEP_DOT_Y
        var textStart = 0f
        if (step.count > 1) {
            for (n in 1..step.count) {
                val x = mx(left + STEP_DOT_RADIUS + (n - 1) * STEP_DOT_GAP)
                val current = n == step.number
                if (current) {
                    Studio.dot(canvas, x, dotY, STEP_DOT_RADIUS, Studio.ACCENT)
                } else {
                    val r = STEP_DOT_RADIUS - 1f
                    Studio.outline(canvas, x - r, dotY - r, x + r, dotY + r, r, Studio.TEXT_FAINT, 2f)
                }
                Studio.text(
                    canvas, "$n", x, dotY + STEP_DOT_RADIUS * 0.45f, STEP_DOT_RADIUS * 1.25f,
                    if (current) Studio.SURFACE_SOLID else Studio.TEXT_FAINT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, shadow = false,
                )
            }
            textStart = 2f * STEP_DOT_RADIUS + (step.count - 1) * STEP_DOT_GAP + STEP_TEXT_GAP
        }
        val room = width - textStart
        val size = Studio.fit(step.text, room, STEP_TEXT_SIZE, STEP_TEXT_MIN)
        Studio.text(
            canvas, step.text, mx(left + textStart), dotY + size * 0.36f, size, Studio.TEXT, Studio.Weight.SEMIBOLD, start,
            maxWidth = room,
        )
    }

    // ---- Before and after -----------------------------------------------------------------------------------------

    fun drawWaiting(canvas: Canvas, eyebrow: String, title: String, facts: String, sections: List<Pair<String, Int>>, instruction: String) {
        val left = 440f
        val right = GameSpace.WIDTH - 440f
        val height = 330f + sections.size * 50f + 110f
        // A long list of sections still ends clear of the prompt to begin.
        val top = minOf(230f, BEGIN_PROMPT_TOP - 24f - height)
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
        sidePanel(canvas, left, top, right, Studio.SURFACE)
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

    private fun nextFirstLabel() = tr("First up", "اولین حرکت")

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
                val size = Studio.fit(metric.value, tileW - 52f, 64f, 36f, Studio.Weight.DISPLAY, tabular = true)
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
        private val LONE_DIGIT = Regex("(?<!\\p{Nd})\\p{Nd}(?!\\p{Nd})")
        const val EDGE = 64f
        const val PANEL_WIDTH = 600f

        /** Where the prompt to raise a hand sits, under the start card. */
        const val BEGIN_PROMPT_TOP = 912f
        /** The hand routine's panel, and how far the camera picture moves aside to stay centred in what is left. */
        const val HAND_PANEL_WIDTH = 1040f
        const val HAND_CAMERA_SHIFT = (EDGE - 16f + HAND_PANEL_WIDTH) / 2f
        private const val HAND_BELOW_STAGE = 280f
        /** Ends before the panel does, so the picture beside the panel keeps its full brightness. */
        private const val PICTURE_FADE = 480f
        private const val HAND_PILL_HEIGHT = 52f
        private const val HAND_CAPTION_SIZE = 34f
        const val PANEL_BOTTOM = GameSpace.HEIGHT - 20f
        /** Refresh cadence for animated upcoming-move thumbnails; static poses render once per move. */
        private const val NEXT_PREVIEW_REFRESH_MS = 200L

        /** Where the figure stands across the stage, and where the hand close-up starts, when there is one. */
        const val CLOSE_UP_FIGURE_CENTRE = 0.27f
        const val CLOSE_UP_START = 0.52f
        const val CLOSE_UP_INSET = 12f
        const val CLOSE_UP_FILL = 0x14FFFFFF

        /** Mini Front & Back anatomical muscle map tucked in the stage's upper-end corner. */
        const val MUSCLE_MAP_FIGURE_CENTRE = 0.40f

        /** The 3D figure's floor, up from the stage's bottom, and the room kept above raised hands: shares of its height. */
        const val STAGE_FLOOR_INSET = 0.08f
        const val STAGE_TOP_INSET = 0.04f

        /** Reach with the arms raised overhead, as a share of standing height. */
        const val OVERHEAD_REACH = 1.24f
        const val MUSCLE_MAP_WIDTH = 132f
        const val MUSCLE_MAP_HEIGHT = 114f
        const val MUSCLE_MAP_INSET = 8f
        /** Where the title starts below the panel top, its size, and the most a title and subtitle may take. */
        const val TITLE_TOP = 130f
        const val TITLE_SIZE = 44f
        const val TITLE_MIN_ONE_LINE = 32f
        const val TITLE_SLOT = TITLE_SIZE * 1.08f + 50f
        const val CUE_LINES = 3
        const val CUE_SPACING = 1.1f
        const val CUE_SPACING_FA = 0.92f
        const val CUE_REFERENCE_EN = "Ag\nAg\nAg"
        const val CUE_REFERENCE_FA = "گاف\nگاف\nگاف"
        const val PREVIEW_WIDTH = 142f
        const val FOOTER_HEIGHT = 112f
        const val FOOTER_BASELINE = 58f
        /** The step line under the stage: numbered dots, then the step's words. */
        const val STEP_DOT_Y = 34f
        const val STEP_DOT_RADIUS = 15f
        const val STEP_DOT_GAP = 40f
        const val STEP_TEXT_GAP = 16f
        const val STEP_TEXT_SIZE = 28f
        const val STEP_TEXT_MIN = 21f
        /** Keeps the summary clear of the menu's status line (y 828) and controls below it. */
        const val SUMMARY_BOTTOM = 790f

        fun clock(seconds: Int): String = "%d:%02d".format(Locale.US, seconds.coerceAtLeast(0) / 60, seconds.coerceAtLeast(0) % 60)
    }
}

/**
 * Where the coach panel's blocks sit, from the panel's [top] and [bottom] and the height of the cue's slot alone: no
 * title, subtitle or cue text goes in, so the demonstration keeps one size from one card to the next.
 */
internal data class CoachLayout(val stageTop: Float, val stageBottom: Float, val cueTop: Float, val footerTop: Float) {
    companion object {
        /** Between the title's slot and the stage, and between the stage's step line and the cue. */
        const val STAGE_GAP = 8f
        const val CUE_GAP = 14f
        /** The step line (or movement hint) under the stage. */
        const val STEP_SPACE = 50f
        const val CUE_FOOTER_GAP = 8f

        fun of(top: Float, bottom: Float, cueSlot: Float): CoachLayout {
            val stageTop = top + SessionHud.TITLE_TOP + SessionHud.TITLE_SLOT + STAGE_GAP
            val footerTop = bottom - SessionHud.FOOTER_HEIGHT
            val cueTop = footerTop - CUE_FOOTER_GAP - cueSlot
            return CoachLayout(stageTop, cueTop - CUE_GAP - STEP_SPACE, cueTop, footerTop)
        }
    }
}
