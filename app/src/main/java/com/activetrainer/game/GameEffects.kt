package com.activetrainer.game

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activetrainer.i18n.AppLocale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class ParticleStyle {
    CONFETTI, SPARKLE, RING, BUBBLE_DROP, EMBER, SNOW, NOTE, PETAL,
}

class Particle(
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var gravity: Float = 0f,
    var size: Float = 12f,
    var color: Int = Color.WHITE,
    var style: ParticleStyle = ParticleStyle.SPARKLE,
    var ageMs: Long = 0L,
    var lifeMs: Long = 600L,
    var angle: Float = 0f,
    var spin: Float = 0f,
)

class PopupText(
    var text: String,
    var x: Float,
    var y: Float,
    var color: Int,
    var size: Float = 52f,
    var ageMs: Long = 0L,
    var durationMs: Long = 850L,
)

/** Fixed-capacity ring buffer for smooth glowing hand trails with zero per-frame allocations. */
class HandTrail(private val capacity: Int = 8) {
    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private var head = 0
    private var count = 0

    fun record(x: Float, y: Float) {
        xs[head] = x
        ys[head] = y
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    fun clear() {
        head = 0
        count = 0
    }

    fun draw(canvas: Canvas, color: Int, baseRadius: Float) {
        if (count < 2) return
        for (i in 0 until count) {
            val idx = (head - count + i + capacity) % capacity
            val t = (i + 1).toFloat() / count
            val alpha = (t * t * 145).toInt().coerceIn(0, 255)
            val r = baseRadius * (0.22f + 0.55f * t)
            ArcadeArt.drawGlowDot(canvas, xs[idx], ys[idx], r, ColorUtils.setAlphaComponent(color, alpha))
        }
    }
}

/** Pooled particle, popup, screen shake, and flash engine for arcade game feel. */
class GameEffects(private val random: Random = Random.Default) {
    private val particles = ArrayList<Particle>(MAX_PARTICLES)
    private val popups = ArrayList<PopupText>(MAX_POPUPS)

    private var shakeIntensity = 0f
    private var shakeRemainingMs = 0L
    private var shakeDurationMs = 1L

    private var flashColor = 0
    private var flashMaxAlpha = 0
    private var flashRemainingMs = 0L
    private var flashDurationMs = 1L

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val path = Path()
    private val rect = RectF()

    val particleCount: Int get() = particles.size
    val popupCount: Int get() = popups.size

    fun update(dtMs: Long) {
        if (dtMs <= 0L) return
        val dtSec = dtMs / 1000f

        var i = particles.size - 1
        while (i >= 0) {
            val p = particles[i]
            p.ageMs += dtMs
            if (p.ageMs >= p.lifeMs) {
                particles.removeAt(i)
            } else {
                p.vy += p.gravity * dtSec
                p.x += p.vx * dtSec
                p.y += p.vy * dtSec
                p.angle += p.spin * dtSec
            }
            i--
        }

        var j = popups.size - 1
        while (j >= 0) {
            val pop = popups[j]
            pop.ageMs += dtMs
            if (pop.ageMs >= pop.durationMs) {
                popups.removeAt(j)
            } else {
                pop.y = (pop.y - 70f * dtSec).coerceAtLeast(285f)
            }
            j--
        }

        if (shakeRemainingMs > 0L) {
            shakeRemainingMs = (shakeRemainingMs - dtMs).coerceAtLeast(0L)
        }
        if (flashRemainingMs > 0L) {
            flashRemainingMs = (flashRemainingMs - dtMs).coerceAtLeast(0L)
        }
    }

    /** The trainer keeps feedback calm: every burst is one soft pulse ring rather than a particle spray. */
    @Suppress("UNUSED_PARAMETER")
    fun burst(
        x: Float,
        y: Float,
        style: ParticleStyle,
        count: Int,
        color: Int,
        speed: Float = 320f,
        size: Float = 16f,
        lifeMs: Long = 650L,
    ) {
        addParticle(
            Particle(
                x = x, y = y, size = if (style == ParticleStyle.RING) size else size * 4f,
                color = ColorUtils.setAlphaComponent(color, 150), style = ParticleStyle.RING,
                lifeMs = lifeMs,
            ),
        )
    }

    /** Ambient drifting particles are not used in the trainer's calm style; kept so game code stays unchanged. */
    @Suppress("UNUSED_PARAMETER")
    fun ambientDrop(
        x: Float,
        y: Float,
        style: ParticleStyle,
        color: Int,
        vx: Float = 0f,
        vy: Float = 65f,
        size: Float = 10f,
        lifeMs: Long = 1600L,
    ) = Unit

    /** Confetti is not used in the trainer's calm style; kept so game code stays unchanged. */
    @Suppress("UNUSED_PARAMETER")
    fun confettiShower(width: Float = GameSpace.WIDTH, count: Int = 34) = Unit

    fun popup(text: String, x: Float, y: Float, color: Int, size: Float = 50f, durationMs: Long = 850L) {
        if (popups.size >= MAX_POPUPS) popups.removeAt(0)
        popups.add(PopupText(text, x.coerceIn(130f, GameSpace.WIDTH - 130f), y.coerceIn(290f, GameSpace.HEIGHT - 70f), color, size, 0L, durationMs))
    }

    fun shake(intensity: Float, durationMs: Long = 220L) {
        shakeIntensity = intensity
        shakeDurationMs = durationMs.coerceAtLeast(1L)
        shakeRemainingMs = durationMs
    }

    fun flash(color: Int, alpha: Int = 80, durationMs: Long = 180L) {
        flashColor = color
        flashMaxAlpha = alpha.coerceIn(0, 255)
        flashDurationMs = durationMs.coerceAtLeast(1L)
        flashRemainingMs = durationMs
    }

    fun shakeOffset(): Pair<Float, Float> {
        if (shakeRemainingMs <= 0L) return 0f to 0f
        val ratio = shakeRemainingMs.toFloat() / shakeDurationMs
        val mag = shakeIntensity * ratio
        return (random.nextFloat() * 2f - 1f) * mag to (random.nextFloat() * 2f - 1f) * mag
    }

    fun draw(canvas: Canvas) {
        for (i in 0 until particles.size) {
            drawParticle(canvas, particles[i])
        }
        for (i in 0 until popups.size) {
            drawPopup(canvas, popups[i])
        }
        if (flashRemainingMs > 0L) {
            val alpha = (flashMaxAlpha * (flashRemainingMs.toFloat() / flashDurationMs)).toInt().coerceIn(0, 255)
            fillPaint.color = ColorUtils.setAlphaComponent(flashColor, alpha)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, fillPaint)
        }
    }

    private fun addParticle(p: Particle) {
        if (particles.size >= MAX_PARTICLES) particles.removeAt(0)
        particles.add(p)
    }

    private fun drawParticle(canvas: Canvas, p: Particle) {
        val t = (p.ageMs.toFloat() / p.lifeMs).coerceIn(0f, 1f)
        val alpha = ((1f - t) * 255).toInt().coerceIn(0, 255)
        val c = ColorUtils.setAlphaComponent(p.color, alpha)
        when (p.style) {
            ParticleStyle.RING -> {
                strokePaint.color = c
                strokePaint.strokeWidth = (14f * (1f - t) + 2f)
                canvas.drawCircle(p.x, p.y, p.size * (0.7f + t * 1.4f), strokePaint)
            }
            ParticleStyle.CONFETTI -> {
                fillPaint.color = c
                canvas.withSave {
                    translate(p.x, p.y)
                    rotate(p.angle)
                    val w = p.size
                    val h = p.size * (0.4f + 0.5f * kotlin.math.abs(cos(p.angle * 0.04f)))
                    rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                    drawRoundRect(rect, 3f, 3f, fillPaint)
                }
            }
            ParticleStyle.SPARKLE -> {
                val r = p.size * (1f - t * 0.35f)
                path.rewind()
                path.moveTo(p.x, p.y - r)
                path.lineTo(p.x + r * 0.28f, p.y - r * 0.28f)
                path.lineTo(p.x + r, p.y)
                path.lineTo(p.x + r * 0.28f, p.y + r * 0.28f)
                path.lineTo(p.x, p.y + r)
                path.lineTo(p.x - r * 0.28f, p.y + r * 0.28f)
                path.lineTo(p.x - r, p.y)
                path.lineTo(p.x - r * 0.28f, p.y - r * 0.28f)
                path.close()
                fillPaint.color = c
                canvas.drawPath(path, fillPaint)
            }
            ParticleStyle.BUBBLE_DROP -> {
                fillPaint.color = c
                canvas.drawCircle(p.x, p.y, p.size * (1f - t * 0.45f), fillPaint)
                fillPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.7f).toInt())
                canvas.drawCircle(p.x - p.size * 0.25f, p.y - p.size * 0.25f, p.size * 0.25f, fillPaint)
            }
            ParticleStyle.EMBER -> {
                fillPaint.color = ColorUtils.setAlphaComponent(p.color, (alpha * 0.45f).toInt())
                canvas.drawCircle(p.x, p.y, p.size * 1.4f * (1f - t * 0.3f), fillPaint)
                fillPaint.color = ColorUtils.setAlphaComponent(0xFFFFF3C4.toInt(), alpha)
                canvas.drawCircle(p.x, p.y, p.size * 0.6f * (1f - t * 0.4f), fillPaint)
            }
            ParticleStyle.SNOW -> {
                fillPaint.color = c
                canvas.drawCircle(p.x, p.y, p.size * 0.55f, fillPaint)
            }
            ParticleStyle.NOTE -> {
                textPaint.textSize = p.size * 1.7f
                textPaint.color = c
                canvas.drawText("♪", p.x, p.y, textPaint)
            }
            ParticleStyle.PETAL -> {
                fillPaint.color = c
                canvas.withSave {
                    translate(p.x, p.y)
                    rotate(p.angle)
                    rect.set(-p.size * 0.6f, -p.size * 0.3f, p.size * 0.6f, p.size * 0.3f)
                    drawOval(rect, fillPaint)
                }
            }
        }
    }

    private fun drawPopup(canvas: Canvas, pop: PopupText) {
        val t = (pop.ageMs.toFloat() / pop.durationMs).coerceIn(0f, 1f)
        val alpha = when {
            t < 0.12f -> (t / 0.12f * 255).toInt()
            t < 0.72f -> 255
            else -> (((1f - t) / 0.28f) * 255).toInt()
        }.coerceIn(0, 255)
        val rise = -24f * t
        Studio.text(
            canvas, pop.text, pop.x, pop.y + rise, pop.size * 0.8f,
            ColorUtils.setAlphaComponent(pop.color, alpha), Studio.Weight.SEMIBOLD, Paint.Align.CENTER,
        )
    }

    companion object {
        const val MAX_PARTICLES = 140
        const val MAX_POPUPS = 20
        private val CONFETTI_COLORS = intArrayOf(
            0xFFFFD166.toInt(),
            0xFF56CCF2.toInt(),
            0xFFFF6B9D.toInt(),
            0xFF6EE7B7.toInt(),
            0xFFC084FC.toInt(),
            0xFFFF9F43.toInt(),
        )
    }
}

/** Shared cached-paint vector primitives for console-grade HUD pills, icons, and ambient framing. */
object ArcadeArt {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val rect = RectF()

    private var cachedGradTop = 0
    private var cachedGradBottom = 0
    private var cachedGradHeight = -1f
    private var cachedGradPaint: Paint? = null

    fun drawGlowDot(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        fillPaint.color = color
        canvas.drawCircle(x, y, radius, fillPaint)
    }

    fun drawGlassPill(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        corner: Float,
        bgColor: Int = 0xD8121E33.toInt(),
        borderColor: Int = 0x997AB8FF.toInt(),
        borderWidth: Float = 3f,
    ) {
        val alpha = Color.alpha(bgColor).coerceAtLeast(0xC8)
        val neutral = ColorUtils.blendARGB(bgColor or 0xFF000000.toInt(), Studio.SURFACE_SOLID, 0.78f)
        val border = ColorUtils.setAlphaComponent(borderColor, (Color.alpha(borderColor) * 0.42f).toInt())
        Studio.panel(
            canvas, left, top, right, bottom,
            radius = corner.coerceAtMost(Studio.RADIUS),
            color = ColorUtils.setAlphaComponent(neutral, alpha),
            border = border,
            borderWidth = borderWidth.coerceAtMost(2f),
        )
    }

    fun drawStar(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        outerR: Float,
        innerR: Float,
        fillColor: Int,
        strokeColor: Int? = null,
        strokeWidth: Float = 3f,
        rotationDeg: Float = 0f,
    ) {
        path.rewind()
        val rotRad = Math.toRadians(rotationDeg.toDouble())
        for (i in 0 until 10) {
            val angle = i * PI / 5 - PI / 2 + rotRad
            val r = if (i % 2 == 0) outerR else innerR
            val vx = cx + cos(angle).toFloat() * r
            val vy = cy + sin(angle).toFloat() * r
            if (i == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
        }
        path.close()
        fillPaint.color = fillColor
        canvas.drawPath(path, fillPaint)
        if (strokeColor != null) {
            strokePaint.color = strokeColor
            strokePaint.strokeWidth = strokeWidth
            canvas.drawPath(path, strokePaint)
        }
    }

    fun drawArcRing(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        thickness: Float,
        progress: Float,
        bgColor: Int,
        fgColor: Int,
        @Suppress("UNUSED_PARAMETER") startAngle: Float = -90f,
    ) = Studio.ring(canvas, cx, cy, radius, (thickness * 0.7f).coerceAtLeast(4f), progress, fgColor, Studio.TRACK.takeIf { bgColor != 0 } ?: 0)

    /** Text with a soft shadow in the app's UI face. The outline parameters are kept for callers but no longer drawn. */
    fun drawOutlinedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        @Suppress("UNUSED_PARAMETER") outlineColor: Int = 0,
        @Suppress("UNUSED_PARAMETER") outlineWidth: Float = 0f,
        typeface: Typeface? = null,
    ) {
        val weight = if (typeface != null && typeface === DisplayFont.display) Studio.Weight.DISPLAY else Studio.Weight.SEMIBOLD
        Studio.text(canvas, text, x, y, size, color, weight, align)
    }

    /** Large titles and numbers in the display face. */
    fun drawDisplayText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        @Suppress("UNUSED_PARAMETER") outlineColor: Int = 0,
        @Suppress("UNUSED_PARAMETER") outlineWidth: Float = 0f,
    ) = Studio.text(canvas, text, x, y, size, color, Studio.Weight.DISPLAY, align)

    /** A full-screen backdrop: the callers' colours are only tints over the neutral [Studio.BACKDROP]. */
    fun drawGradientBackdrop(canvas: Canvas, topColor: Int, bottomColor: Int, height: Float = GameSpace.HEIGHT) {
        val top = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(topColor or 0xFF000000.toInt(), Studio.BACKDROP, 0.85f), Color.alpha(topColor))
        val bottom = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(bottomColor or 0xFF000000.toInt(), Studio.BACKDROP, 0.85f), Color.alpha(bottomColor))
        val paint = cachedGradPaint?.takeIf {
            cachedGradTop == top && cachedGradBottom == bottom && cachedGradHeight == height
        } ?: Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height, top, bottom, Shader.TileMode.CLAMP)
        }.also {
            cachedGradTop = top
            cachedGradBottom = bottom
            cachedGradHeight = height
            cachedGradPaint = it
        }
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, height, paint)
    }

    /** Soft scrims at the top and bottom of the camera picture; no coloured frame. */
    fun drawAmbientVignette(
        canvas: Canvas,
        @Suppress("UNUSED_PARAMETER") topBandColor: Int,
        @Suppress("UNUSED_PARAMETER") bottomBandColor: Int,
        @Suppress("UNUSED_PARAMETER") accentGlowColor: Int,
    ) {
        Studio.topScrim(canvas)
        Studio.bottomScrim(canvas)
    }
}
