package com.activetrainer.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Vector emblem artwork for each session card in the console hub. */
internal object GameMenuArt {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val spriteRect = RectF()

    fun drawEmblem(canvas: Canvas, kind: GameKind, cx: Float, cy: Float, radius: Float, context: Context? = null) {
        val t = (SystemClock.uptimeMillis() % 4000L) / 4000f
        val bob = sin(t * 2f * PI.toFloat()) * radius * 0.05f

        fill.color = ColorUtils.setAlphaComponent(kind.accentColor, 42)
        canvas.drawCircle(cx, cy, radius * 1.06f, fill)
        fill.color = 0xEE101C34.toInt()
        canvas.drawCircle(cx, cy, radius * 0.94f, fill)
        stroke.color = ColorUtils.setAlphaComponent(kind.accentColor, 180)
        stroke.strokeWidth = 5f
        canvas.drawCircle(cx, cy, radius * 0.94f, stroke)

        when (kind) {
            GameKind.YOGA_TRAINER -> {
                stroke.color = 0xFF2DD4BF.toInt()
                stroke.strokeWidth = 7f
                canvas.drawCircle(cx, cy, radius * 0.66f, stroke)
                if (drawFigure(canvas, context, kind, cx, cy, radius, bob)) return
                fill.color = 0xFF99F6E4.toInt()
                canvas.drawCircle(cx, cy - radius * 0.42f + bob * 0.6f, radius * 0.13f, fill)
                stroke.color = 0xFF34D399.toInt()
                stroke.strokeWidth = 10f
                canvas.drawLine(cx, cy - radius * 0.26f, cx, cy + radius * 0.14f, stroke)
                canvas.drawLine(cx, cy - radius * 0.16f, cx - radius * 0.36f, cy - radius * 0.45f, stroke)
                canvas.drawLine(cx, cy - radius * 0.16f, cx + radius * 0.36f, cy - radius * 0.45f, stroke)
                canvas.drawLine(cx, cy + radius * 0.14f, cx, cy + radius * 0.54f, stroke)
                canvas.drawLine(cx, cy + radius * 0.14f, cx - radius * 0.26f, cy + radius * 0.30f, stroke)
                canvas.drawLine(cx - radius * 0.26f, cy + radius * 0.30f, cx, cy + radius * 0.38f, stroke)
            }
            GameKind.YOGA_FLOW -> {
                stroke.color = 0x66818CF8
                stroke.strokeWidth = 10f
                canvas.drawCircle(cx, cy, radius * 0.66f, stroke)
                stroke.color = 0xFF38BDF8.toInt()
                stroke.strokeWidth = 10f
                rect.set(cx - radius * 0.66f, cy - radius * 0.66f, cx + radius * 0.66f, cy + radius * 0.66f)
                canvas.drawArc(rect, -90f, 240f, false, stroke)
                if (drawFigure(canvas, context, kind, cx, cy, radius, bob)) return
                fill.color = 0xFF99F6E4.toInt()
                canvas.drawOval(RectF(cx - radius * 0.14f, cy - radius * 0.42f + bob, cx + radius * 0.14f, cy + radius * 0.25f + bob), fill)
                fill.color = 0xAA6EE7B7.toInt()
                canvas.drawOval(RectF(cx - radius * 0.38f, cy - radius * 0.18f + bob, cx - radius * 0.04f, cy + radius * 0.32f + bob), fill)
                canvas.drawOval(RectF(cx + radius * 0.04f, cy - radius * 0.18f + bob, cx + radius * 0.38f, cy + radius * 0.32f + bob), fill)
            }
            GameKind.MORNING_WORKOUT -> {
                fill.color = 0x55FB923C
                canvas.drawCircle(cx, cy - radius * 0.05f + bob * 0.4f, radius * 0.52f, fill)
                fill.color = 0xFFFBBF24.toInt()
                canvas.drawCircle(cx, cy - radius * 0.05f + bob * 0.4f, radius * 0.34f, fill)
                stroke.color = 0xFFFDE68A.toInt()
                stroke.strokeWidth = 6f
                for (i in 0 until 7) {
                    val a = (-160f + i * (140f / 6f)) * PI.toFloat() / 180f
                    val r0 = radius * 0.44f
                    val r1 = radius * 0.66f
                    canvas.drawLine(
                        cx + cos(a) * r0, cy - radius * 0.05f + sin(a) * r0 + bob * 0.4f,
                        cx + cos(a) * r1, cy - radius * 0.05f + sin(a) * r1 + bob * 0.4f,
                        stroke,
                    )
                }
                if (drawFigure(canvas, context, kind, cx, cy, radius, bob)) return
                fill.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(cx, cy - radius * 0.16f, radius * 0.11f, fill)
                stroke.color = Color.WHITE
                stroke.strokeWidth = 9f
                canvas.drawLine(cx, cy - radius * 0.04f, cx, cy + radius * 0.28f, stroke)
                canvas.drawLine(cx, cy + radius * 0.05f, cx - radius * 0.34f, cy - radius * 0.26f, stroke)
                canvas.drawLine(cx, cy + radius * 0.05f, cx + radius * 0.34f, cy - radius * 0.26f, stroke)
                canvas.drawLine(cx, cy + radius * 0.28f, cx - radius * 0.22f, cy + radius * 0.58f, stroke)
                canvas.drawLine(cx, cy + radius * 0.28f, cx + radius * 0.22f, cy + radius * 0.58f, stroke)
            }
            GameKind.DESK_RELIEF -> {
                fill.color = 0x4414B8A6
                canvas.drawCircle(cx, cy, radius * 0.72f, fill)
                stroke.color = 0xFF2DD4BF.toInt()
                stroke.strokeWidth = 7f
                canvas.drawCircle(cx, cy, radius * 0.66f, stroke)
                if (drawFigure(canvas, context, kind, cx, cy, radius, bob)) return
                // Open-chest W/Y posture & wrist-release silhouette
                fill.color = 0xFF99F6E4.toInt()
                canvas.drawCircle(cx, cy - radius * 0.34f + bob * 0.4f, radius * 0.12f, fill)
                stroke.color = Color.WHITE
                stroke.strokeWidth = 9f
                canvas.drawLine(cx, cy - radius * 0.20f, cx, cy + radius * 0.28f, stroke)
                canvas.drawLine(cx, cy - radius * 0.08f, cx - radius * 0.42f, cy - radius * 0.10f, stroke)
                canvas.drawLine(cx - radius * 0.42f, cy - radius * 0.10f, cx - radius * 0.42f, cy - radius * 0.42f + bob, stroke)
                canvas.drawLine(cx, cy - radius * 0.08f, cx + radius * 0.42f, cy - radius * 0.10f, stroke)
                canvas.drawLine(cx + radius * 0.42f, cy - radius * 0.10f, cx + radius * 0.42f, cy - radius * 0.42f + bob, stroke)
                stroke.color = 0xFF38BDF8.toInt()
                stroke.strokeWidth = 5f
                canvas.drawCircle(cx - radius * 0.42f, cy - radius * 0.42f + bob, radius * 0.10f, stroke)
                canvas.drawCircle(cx + radius * 0.42f, cy - radius * 0.42f + bob, radius * 0.10f, stroke)
            }
        }
    }

    private fun drawFigure(canvas: Canvas, context: Context?, kind: GameKind, cx: Float, cy: Float, radius: Float, bob: Float): Boolean {
        val icon = MenuIconAssets.icon(context, kind) ?: return false
        val half = radius * 0.8f
        spriteRect.set(cx - half, cy - half + bob * 0.5f, cx + half, cy + half + bob * 0.5f)
        canvas.drawBitmap(icon, null, spriteRect, bitmapPaint)
        return true
    }
}
