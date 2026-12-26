package com.activetrainer.game

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale

/**
 * The Active Trainer design system for everything drawn on the shared 1920×1080 canvas:
 * a calm, neutral palette with one accent, Inter / Vazirmatn type, flat panels with hairline
 * borders, and soft text shadows so text stays readable over the camera picture from across a room.
 */
internal object Studio {
    // ---- Colour tokens -------------------------------------------------------------------------------------------
    const val BACKDROP = 0xFF0B0D10.toInt()
    const val SURFACE = 0xE6121418.toInt()
    const val SURFACE_SOLID = 0xFF14171B.toInt()
    const val SURFACE_RAISED = 0xFF1B1F25.toInt()
    const val HAIRLINE = 0x26FFFFFF
    const val TRACK = 0x2EFFFFFF

    const val TEXT = 0xFFF4F5F6.toInt()
    const val TEXT_MUTED = 0xFFA4ABB6.toInt()
    const val TEXT_FAINT = 0xFF6E7580.toInt()

    /** The brand accent: a clear volt green that reads well on a TV from across the room. */
    const val ACCENT = 0xFFC8F04B.toInt()
    const val ON_ACCENT = 0xFF0B0D10.toInt()
    const val GOOD = 0xFF4ADE80.toInt()
    const val WARN = 0xFFFBBF24.toInt()
    const val ALERT = 0xFFF87171.toInt()
    const val CALM = 0xFF7DD3FC.toInt()

    /** The neutral figure colour for demonstrations. */
    const val FIGURE = 0xFFE9ECEF.toInt()

    const val RADIUS = 28f
    const val RADIUS_SMALL = 16f

    enum class Weight { REGULAR, MEDIUM, SEMIBOLD, DISPLAY }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val scrimPaint = Paint()
    private var scrimKey = ""

    fun face(weight: Weight): Typeface = when (weight) {
        Weight.REGULAR -> DisplayFont.uiRegular
        Weight.MEDIUM -> DisplayFont.uiMedium
        Weight.SEMIBOLD -> DisplayFont.uiBold
        Weight.DISPLAY -> DisplayFont.display
    }

    // ---- Shapes ---------------------------------------------------------------------------------------------------

    fun panel(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float = RADIUS,
        color: Int = SURFACE,
        border: Int = HAIRLINE,
        borderWidth: Float = 1.5f,
    ) {
        rect.set(left, top, right, bottom)
        fill.color = color
        canvas.drawRoundRect(rect, radius, radius, fill)
        if (border != 0 && borderWidth > 0f) {
            stroke.color = border
            stroke.strokeWidth = borderWidth
            rect.inset(borderWidth / 2f, borderWidth / 2f)
            canvas.drawRoundRect(rect, radius, radius, stroke)
        }
    }

    fun roundRect(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        rect.set(left, top, right, bottom)
        fill.color = color
        canvas.drawRoundRect(rect, radius, radius, fill)
    }

    fun outline(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int, width: Float) {
        rect.set(left, top, right, bottom)
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawRoundRect(rect, radius, radius, stroke)
    }

    fun dot(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(cx, cy, radius, fill)
    }

    /** A thin horizontal progress bar; [fraction] is clamped to 0..1. */
    fun bar(canvas: Canvas, left: Float, top: Float, right: Float, fraction: Float, color: Int, height: Float = 6f, track: Int = TRACK) {
        roundRect(canvas, left, top, right, top + height, height / 2f, track)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) roundRect(canvas, left, top, left + (right - left) * f, top + height, height / 2f, color)
    }

    /** A circular progress ring starting at 12 o'clock. */
    fun ring(canvas: Canvas, cx: Float, cy: Float, radius: Float, thickness: Float, fraction: Float, color: Int, track: Int = TRACK) {
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeWidth = thickness
        stroke.color = track
        canvas.drawCircle(cx, cy, radius, stroke)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) {
            rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
            stroke.color = color
            canvas.drawArc(rect, -90f, 360f * f, false, stroke)
        }
    }

    /** Darkens the top [height] pixels of the camera picture so the header reads clearly. */
    fun topScrim(canvas: Canvas, height: Float = 260f, strength: Int = 0xC8) = scrim(canvas, 0f, height, strength, fromTop = true)

    fun bottomScrim(canvas: Canvas, height: Float = 200f, strength: Int = 0xB0) =
        scrim(canvas, GameSpace.HEIGHT - height, GameSpace.HEIGHT, strength, fromTop = false)

    private fun scrim(canvas: Canvas, top: Float, bottom: Float, strength: Int, fromTop: Boolean) {
        val key = "$top:$bottom:$strength:$fromTop"
        if (key != scrimKey) {
            scrimKey = key
            val dark = ColorUtils.setAlphaComponent(BACKDROP, strength)
            val clear = ColorUtils.setAlphaComponent(BACKDROP, 0)
            scrimPaint.shader = LinearGradient(0f, top, 0f, bottom, if (fromTop) dark else clear, if (fromTop) clear else dark, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, top, GameSpace.WIDTH, bottom, scrimPaint)
    }

    // ---- Text -----------------------------------------------------------------------------------------------------

    private fun prepare(size: Float, color: Int, weight: Weight, align: Paint.Align, shadow: Boolean, tracking: Float, tabular: Boolean) {
        textPaint.typeface = face(weight)
        textPaint.textSize = size
        textPaint.color = color
        textPaint.textAlign = align
        textPaint.letterSpacing = if (AppLocale.isPersian) 0f else tracking
        textPaint.fontFeatureSettings = if (tabular) "tnum" else null
        if (shadow) {
            textPaint.setShadowLayer(size * 0.16f, 0f, size * 0.04f, 0x99000000.toInt())
        } else {
            textPaint.clearShadowLayer()
        }
    }

    fun text(
        canvas: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int = TEXT,
        weight: Weight = Weight.MEDIUM,
        align: Paint.Align = Paint.Align.LEFT,
        shadow: Boolean = true,
        tracking: Float = 0f,
        tabular: Boolean = false,
        maxWidth: Float = 0f,
    ) {
        prepare(size, color, weight, align, shadow, tracking, tabular)
        var rendered = AppLocale.digits(value)
        if (maxWidth > 0f && textPaint.measureText(rendered) > maxWidth) {
            rendered = TextUtils.ellipsize(rendered, textPaint, maxWidth, TextUtils.TruncateAt.END).toString()
        }
        canvas.drawText(rendered, x, y, textPaint)
    }

    /** A small, spaced, upper-case label above a value or section. */
    fun eyebrow(canvas: Canvas, value: String, x: Float, y: Float, color: Int = TEXT_MUTED, size: Float = 20f, align: Paint.Align = Paint.Align.LEFT, maxWidth: Float = 0f) {
        val label = if (AppLocale.isPersian) value else value.uppercase()
        text(canvas, label, x, y, size, color, Weight.SEMIBOLD, align, tracking = 0.12f, maxWidth = maxWidth)
    }

    fun measure(value: String, size: Float, weight: Weight = Weight.MEDIUM, tracking: Float = 0f, tabular: Boolean = false): Float {
        prepare(size, TEXT, weight, Paint.Align.LEFT, shadow = false, tracking = tracking, tabular = tabular)
        return textPaint.measureText(AppLocale.digits(value))
    }

    /** The largest size up to [size] (and at least [minSize]) at which [value] fits in [width]. */
    fun fit(value: String, width: Float, size: Float, minSize: Float = size * 0.6f, weight: Weight = Weight.SEMIBOLD, tabular: Boolean = false): Float {
        val measured = measure(value, size, weight, tabular = tabular)
        return if (measured <= width) size else (size * width / measured).coerceAtLeast(minSize)
    }

    /** A pill-shaped chip with a label; returns the chip's right edge (or left edge when drawn right-to-left). */
    fun chip(
        canvas: Canvas,
        label: String,
        x: Float,
        top: Float,
        color: Int = TEXT,
        background: Int = 0x1FFFFFFF,
        size: Float = 22f,
        height: Float = 44f,
        dotColor: Int? = null,
        alignEnd: Boolean = false,
    ): Float {
        val padding = height * 0.45f
        val dotSpace = if (dotColor != null) size * 0.9f else 0f
        val width = measure(label, size, Weight.SEMIBOLD) + padding * 2 + dotSpace
        val left = if (alignEnd) x - width else x
        roundRect(canvas, left, top, left + width, top + height, height / 2f, background)
        val baseline = top + height / 2f + size * 0.36f
        if (dotColor != null) dot(canvas, left + padding + size * 0.25f, top + height / 2f, size * 0.25f, dotColor)
        text(canvas, label, left + padding + dotSpace, baseline, size, color, Weight.SEMIBOLD, shadow = false)
        return if (alignEnd) left else left + width
    }

    /** [count] small figures side by side from [left], each [height] tall; returns the row's right edge. */
    fun people(canvas: Canvas, count: Int, left: Float, top: Float, height: Float, color: Int): Float {
        val width = height * PERSON_WIDTH
        val pitch = height * PERSON_PITCH
        fill.color = color
        for (i in 0 until count) {
            val cx = left + i * pitch + width / 2f
            canvas.drawCircle(cx, top + height * 0.24f, height * 0.22f, fill)
            // Shoulders: the upper half of a rounded shape, cut flat at the chest.
            rect.set(cx - width / 2f, top + height * 0.54f, cx + width / 2f, top + height * 1.46f)
            canvas.drawArc(rect, 180f, 180f, true, fill)
        }
        return left + peopleWidth(count, height)
    }

    fun peopleWidth(count: Int, height: Float): Float = height * ((count - 1).coerceAtLeast(0) * PERSON_PITCH + PERSON_WIDTH)

    private const val PERSON_WIDTH = 0.8f
    private const val PERSON_PITCH = 0.92f

    /**
     * How many people can take part: as many figures as there are places, and the number in words, centred in a band
     * from [left] to [right]. Solo has its own colour, so it stands out among sessions for several.
     */
    fun peopleBadge(canvas: Canvas, limit: Int, left: Float, top: Float, right: Float, height: Float) {
        val color = if (limit <= 1) CALM else ACCENT
        roundRect(canvas, left, top, right, top + height, height / 2f, ColorUtils.setAlphaComponent(color, 0x2E))
        val label = peopleLabel(limit)
        val icon = height * 0.5f
        val icons = peopleWidth(limit, icon)
        val gap = height * 0.22f
        val size = fit(label, right - left - height * 0.6f - icons - gap, height * 0.54f)
        val text = measure(label, size, Weight.SEMIBOLD)
        val start = (left + right - icons - gap - text) / 2f
        val rtl = AppLocale.isPersian
        people(canvas, limit, if (rtl) start + text + gap else start, top + (height - icon) / 2f, icon, color)
        text(canvas, label, if (rtl) start else start + icons + gap, top + height / 2f + size * 0.36f, size, TEXT, Weight.SEMIBOLD, shadow = false)
    }

    // ---- Paragraphs ----------------------------------------------------------------------------------------------

    /** Caches wrapped text so paragraphs are laid out only when their text, width or language changes. */
    /**
     * A cached multi-line text layout. [faLineSpacing] is the spacing for Persian, whose font already sets lines
     * further apart (1.56 em) than Inter (1.21 em).
     */
    class Paragraph(
        private val size: Float,
        private val weight: Weight = Weight.REGULAR,
        private val lineSpacing: Float = 1.18f,
        private val faLineSpacing: Float = lineSpacing,
    ) {
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private var layout: StaticLayout? = null
        private var key = ""
        private var language: AppLanguage? = null

        fun layout(value: String, width: Int, maxLines: Int = Int.MAX_VALUE, alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL): StaticLayout {
            val rendered = AppLocale.digits(value)
            val k = "$rendered|$width|$maxLines|$alignment"
            val cached = layout
            if (cached != null && k == key && language == AppLocale.current) return cached
            language = AppLocale.current
            key = k
            paint.typeface = face(weight)
            paint.textSize = size
            paint.setShadowLayer(size * 0.14f, 0f, size * 0.04f, 0x88000000.toInt())
            return StaticLayout.Builder.obtain(rendered, 0, rendered.length, paint, width)
                .setAlignment(alignment)
                .setIncludePad(false)
                .setLineSpacing(0f, if (AppLocale.isPersian) faLineSpacing else lineSpacing)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
                .also { layout = it }
        }

        /** Draws [value] with its first line's top at [top]; returns the paragraph's bottom. */
        fun draw(
            canvas: Canvas,
            value: String,
            left: Float,
            top: Float,
            width: Int,
            color: Int,
            maxLines: Int = Int.MAX_VALUE,
            alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        ): Float {
            val l = layout(value, width, maxLines, alignment)
            paint.color = color
            canvas.withTranslation(left, top) { l.draw(this) }
            return top + l.height
        }
    }
}
