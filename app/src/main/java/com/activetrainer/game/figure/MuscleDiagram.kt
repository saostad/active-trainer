package com.activetrainer.game.figure

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import com.activetrainer.game.Studio
import com.activetrainer.i18n.tr

/**
 * Draws a compact Front & Back anatomical muscle diagram (like paid fitness apps) showing primary
 * working muscles in vivid coral-red and secondary/stabilizer muscles in warm amber.
 * Not thread-safe: draw from the UI thread only.
 */
internal object MuscleDiagram {
    private val bodyFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF232934.toInt()
    }
    private val bodyStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = 0x558A96A8
    }
    private val musclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x9912161D.toInt()
    }
    private val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x26FFFFFF
        strokeWidth = 1.2f
    }
    private val rect = RectF()
    private val path = Path()

    /**
     * Draws a side-by-side Front and Back anatomical body map inside ([left], [top], [right], [bottom]).
     * [pulse] (0..1) gently modulates primary muscle intensity.
     */
    fun draw(
        canvas: Canvas,
        muscles: ExerciseMuscles,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        pulse: Float = 0.5f,
    ) {
        val w = right - left
        val h = bottom - top
        if (w < 40f || h < 40f) return

        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, 12f, 12f, cardBg)
        canvas.drawRoundRect(rect, 12f, 12f, cardBorder)

        val padX = w * 0.05f
        val padTop = h * 0.06f
        val labelH = (h * 0.16f).coerceIn(13f, 20f)
        val figH = h - padTop - labelH - h * 0.04f
        val halfW = (w - padX * 2f) / 2f
        val frontCx = left + padX + halfW * 0.5f
        val backCx = left + padX + halfW * 1.5f
        val scale = minOf(halfW / 0.56f, figH / 1.0f)
        val figTop = top + padTop + (figH - scale) * 0.5f

        drawFigure(canvas, frontCx, figTop, scale, back = false, muscles = muscles, pulse = pulse)
        drawFigure(canvas, backCx, figTop, scale, back = true, muscles = muscles, pulse = pulse)

        val labelSize = (labelH * 0.62f).coerceIn(9f, 14f)
        val labelY = bottom - h * 0.05f
        Studio.text(canvas, tr("FRONT", "جلو"), frontCx, labelY, labelSize, Studio.TEXT_FAINT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, shadow = false)
        Studio.text(canvas, tr("BACK", "پشت"), backCx, labelY, labelSize, Studio.TEXT_FAINT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, shadow = false)
    }

    /**
     * Draws one normalized silhouette (height = 1.0, centered at x = 0, y = 0 top of head to 1.0 soles)
     * and paints active muscle pads over it.
     */
    private fun drawFigure(
        canvas: Canvas,
        cx: Float,
        top: Float,
        s: Float,
        back: Boolean,
        muscles: ExerciseMuscles,
        pulse: Float,
    ) {
        fun x(nx: Float) = cx + nx * s
        fun y(ny: Float) = top + ny * s

        // Head
        rect.set(x(-0.055f), y(0.01f), x(0.055f), y(0.135f))
        canvas.drawOval(rect, bodyFill)
        bodyStroke.strokeWidth = (s * 0.012f).coerceAtLeast(1f)
        canvas.drawOval(rect, bodyStroke)

        // Body silhouette (neck, shoulders, arms, torso, legs)
        path.rewind()
        // Start left side of neck, trace clockwise around right half then mirror back up left half
        path.moveTo(x(-0.032f), y(0.132f))
        path.lineTo(x(0.032f), y(0.132f))
        // Right side of neck -> shoulder -> outer arm -> hand -> inner arm -> armpit
        path.lineTo(x(0.048f), y(0.175f))
        path.quadTo(x(0.135f), y(0.185f), x(0.165f), y(0.225f))
        path.lineTo(x(0.215f), y(0.365f))
        path.lineTo(x(0.245f), y(0.505f))
        path.quadTo(x(0.258f), y(0.545f), x(0.232f), y(0.555f))
        path.quadTo(x(0.210f), y(0.545f), x(0.202f), y(0.505f))
        path.lineTo(x(0.165f), y(0.375f))
        path.lineTo(x(0.125f), y(0.265f))
        // Torso right edge -> waist -> hip -> outer thigh -> knee -> calf -> foot
        path.lineTo(x(0.105f), y(0.385f))
        path.lineTo(x(0.118f), y(0.490f))
        path.quadTo(x(0.125f), y(0.590f), x(0.108f), y(0.700f))
        path.lineTo(x(0.112f), y(0.815f))
        path.lineTo(x(0.095f), y(0.960f))
        path.quadTo(x(0.098f), y(0.990f), x(0.068f), y(0.990f))
        path.lineTo(x(0.048f), y(0.960f))
        // Inner right leg up to groin
        path.lineTo(x(0.046f), y(0.740f))
        path.lineTo(x(0.020f), y(0.545f))
        path.lineTo(x(0.0f), y(0.538f))
        // Inner left leg down to foot
        path.lineTo(x(-0.020f), y(0.545f))
        path.lineTo(x(-0.046f), y(0.740f))
        path.lineTo(x(-0.048f), y(0.960f))
        path.lineTo(x(-0.068f), y(0.990f))
        path.quadTo(x(-0.098f), y(0.990f), x(-0.095f), y(0.960f))
        path.lineTo(x(-0.112f), y(0.815f))
        path.lineTo(x(-0.108f), y(0.700f))
        path.quadTo(x(-0.125f), y(0.590f), x(-0.118f), y(0.490f))
        path.lineTo(x(-0.105f), y(0.385f))
        // Left armpit -> arm -> shoulder -> neck
        path.lineTo(x(-0.125f), y(0.265f))
        path.lineTo(x(-0.165f), y(0.375f))
        path.lineTo(x(-0.202f), y(0.505f))
        path.quadTo(x(-0.210f), y(0.545f), x(-0.232f), y(0.555f))
        path.quadTo(x(-0.258f), y(0.545f), x(-0.245f), y(0.505f))
        path.lineTo(x(-0.215f), y(0.365f))
        path.lineTo(x(-0.165f), y(0.225f))
        path.quadTo(x(-0.135f), y(0.185f), x(-0.048f), y(0.175f))
        path.close()
        canvas.drawPath(path, bodyFill)
        canvas.drawPath(path, bodyStroke)

        // Draw secondary muscles first, then primary on top so primary always pops clearly.
        val secColor = ColorUtils.setAlphaComponent(ExerciseMuscles.SECONDARY_COLOR, 200)
        val priAlpha = (210 + pulse * 45f).toInt().coerceIn(200, 255)
        val priColor = ColorUtils.setAlphaComponent(ExerciseMuscles.PRIMARY_COLOR, priAlpha)
        for (target in muscles.secondary) {
            drawMusclePad(canvas, cx, top, s, back, target, secColor)
        }
        for (target in muscles.primary) {
            drawMusclePad(canvas, cx, top, s, back, target, muscles.palette[target.group] ?: priColor)
        }
    }

    /**
     * Paints the muscle pad for [target] on one silhouette, as strongly as it is working now.
     * On FRONT view: figure's RIGHT side is screen-left (sign = -1), LEFT side is screen-right (sign = +1).
     * On BACK view: figure's LEFT side is screen-left (sign = -1), RIGHT side is screen-right (sign = +1).
     */
    private fun drawMusclePad(
        canvas: Canvas,
        cx: Float,
        top: Float,
        s: Float,
        back: Boolean,
        target: MuscleTarget,
        color: Int,
    ) {
        val m = target.group
        if (back && !m.shownOnBack) return
        if (!back && !m.shownOnFront) return
        musclePaint.color = ColorUtils.setAlphaComponent(color, (Color.alpha(color) * target.effort).toInt())

        val drawScreenLeft = when (target.side) {
            MuscleSide.BOTH -> true
            MuscleSide.RIGHT -> !back
            MuscleSide.LEFT -> back
        }
        val drawScreenRight = when (target.side) {
            MuscleSide.BOTH -> true
            MuscleSide.RIGHT -> back
            MuscleSide.LEFT -> !back
        }

        fun oval(nx: Float, ny: Float, rx: Float, ry: Float, rotDeg: Float = 0f) {
            val px = cx + nx * s
            val py = top + ny * s
            val wr = rx * s
            val hr = ry * s
            if (rotDeg == 0f) {
                rect.set(px - wr, py - hr, px + wr, py + hr)
                canvas.drawOval(rect, musclePaint)
            } else {
                canvas.withRotation(rotDeg, px, py) {
                    rect.set(px - wr, py - hr, px + wr, py + hr)
                    drawOval(rect, musclePaint)
                }
            }
        }

        fun mirrored(nx: Float, ny: Float, rx: Float, ry: Float, rotDeg: Float = 0f) {
            if (drawScreenLeft) oval(-nx, ny, rx, ry, -rotDeg)
            if (drawScreenRight) oval(nx, ny, rx, ry, rotDeg)
        }

        when (m) {
            MuscleGroup.NECK_TRAPS -> {
                if (back) {
                    mirrored(0.036f, 0.180f, 0.036f, 0.034f, rotDeg = 22f)
                } else {
                    mirrored(0.032f, 0.168f, 0.026f, 0.024f, rotDeg = 18f)
                }
            }
            MuscleGroup.SHOULDERS -> mirrored(0.132f, 0.220f, 0.034f, 0.036f, rotDeg = 12f)
            MuscleGroup.CHEST -> mirrored(0.056f, 0.252f, 0.048f, 0.036f)
            MuscleGroup.UPPER_BACK -> mirrored(0.052f, 0.246f, 0.046f, 0.044f)
            MuscleGroup.LATS -> mirrored(0.072f, 0.320f, 0.036f, 0.060f, rotDeg = -10f)
            MuscleGroup.LOWER_BACK -> mirrored(0.036f, 0.405f, 0.034f, 0.052f)
            MuscleGroup.ABS -> {
                mirrored(0.026f, 0.340f, 0.024f, 0.032f)
                mirrored(0.024f, 0.415f, 0.023f, 0.036f)
            }
            MuscleGroup.OBLIQUES -> mirrored(0.078f, 0.375f, 0.022f, 0.058f, rotDeg = -6f)
            MuscleGroup.BICEPS -> mirrored(0.165f, 0.312f, 0.024f, 0.052f, rotDeg = -16f)
            MuscleGroup.TRICEPS -> mirrored(0.165f, 0.312f, 0.024f, 0.054f, rotDeg = -16f)
            MuscleGroup.FOREARMS -> mirrored(0.205f, 0.435f, 0.021f, 0.058f, rotDeg = -14f)
            MuscleGroup.HANDS_WRISTS -> mirrored(0.232f, 0.525f, 0.022f, 0.034f, rotDeg = -10f)
            MuscleGroup.GLUTES -> mirrored(0.056f, 0.505f, 0.048f, 0.052f)
            MuscleGroup.OUTER_HIPS -> mirrored(0.104f, 0.510f, 0.022f, 0.046f)
            MuscleGroup.HIP_FLEXORS -> mirrored(0.062f, 0.495f, 0.034f, 0.032f, rotDeg = -20f)
            MuscleGroup.QUADS -> mirrored(0.070f, 0.625f, 0.036f, 0.088f, rotDeg = 3f)
            MuscleGroup.HAMSTRINGS -> mirrored(0.068f, 0.630f, 0.034f, 0.085f, rotDeg = 3f)
            MuscleGroup.INNER_THIGHS -> mirrored(0.038f, 0.600f, 0.022f, 0.068f, rotDeg = -10f)
            MuscleGroup.CALVES -> mirrored(0.078f, 0.825f, 0.026f, 0.072f, rotDeg = 2f)
        }
    }
}
