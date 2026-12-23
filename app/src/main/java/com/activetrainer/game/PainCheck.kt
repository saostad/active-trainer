package com.activetrainer.game

import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.PainScale
import com.activetrainer.trainer.WorkoutSessionRecord
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The question "how much does it hurt?" before or after a therapy session. It is asked aloud and answered from
 * across the room by holding a raised hand over a number, or by tapping it; without an answer the session goes on.
 */
internal class PainCheck(
    /** The finished session the answer belongs to; null when asking before one. */
    val after: WorkoutSessionRecord? = null,
    private val holdMs: Long,
    private val answerMs: Long,
    /** Waits for the coach to finish the last sentence of the session. */
    private var leadMs: Long,
    private val language: () -> AppLanguage = { AppLocale.current },
    private val speak: (VoiceClip) -> Unit,
) {
    private val lines = ArrayDeque<VoiceClip>(listOf(if (after == null) VoiceCue.PAIN_BEFORE else VoiceCue.PAIN_AFTER, VoiceCue.PAIN_ANSWER))
    private var leftMs = answerMs

    /** The number the hand is over, and how long it has been there. */
    var aimed: Int? = null
        private set
    private var aimedMs = 0L
    val holdFraction: Float get() = (aimedMs.toFloat() / holdMs).coerceIn(0f, 1f)

    var score: Int? = null
        private set

    /** Answered, or given up on. */
    val done: Boolean get() = score != null || leftMs <= 0L
    val secondsLeft: Int get() = ceil(leftMs / 1000.0).toInt()
    val leftFraction: Float get() = leftMs.toFloat() / answerMs

    /** [pose] is the person nearest the middle of the picture, if anyone is seen. */
    fun advance(dtMs: Long, pose: MotionPose?) {
        if (done) return
        if (leadMs > 0L) leadMs -= dtMs
        else lines.removeFirstOrNull()?.let {
            speak(it)
            leadMs = it.durationMs(language()) + LINE_GAP_MS
        }
        val now = pose?.let(::aim)
        if (now != null && now == aimed) {
            aimedMs += dtMs
            if (aimedMs >= holdMs) score = now
        } else {
            aimed = now
            aimedMs = 0L
        }
        // Someone who is choosing gets the time to finish.
        if (now == null && lines.isEmpty() && leadMs <= 0L) leftMs -= dtMs
    }

    fun tap(x: Float, y: Float): Boolean {
        if (abs(y - ROW_Y) > TAP_REACH) return false
        val hit = PainScale.RANGE.firstOrNull { abs(x - centre(it)) <= STEP / 2f } ?: return false
        score = hit
        return true
    }

    /** The number under the higher raised hand. Both hands together reach the whole row; it sticks a little to the last one. */
    private fun aim(pose: MotionPose): Int? {
        val hand = listOfNotNull(
            pose.left.hand?.takeIf { it.y < pose.left.shoulder.y + pose.torsoHeight * RAISED },
            pose.right.hand?.takeIf { it.y < pose.right.shoulder.y + pose.torsoHeight * RAISED },
        ).minByOrNull { it.y } ?: return null
        val middle = (pose.left.shoulder.x + pose.right.shoulder.x) / 2f
        val across = (hand.x - middle) / (pose.torsoHeight * REACH)
        val last = PainScale.RANGE.last
        val place = (across + 1f) / 2f * last
        val at = if (AppLocale.isPersian) last - place else place
        aimed?.let { if (abs(at - it) <= STICKY) return it }
        return at.roundToInt().coerceIn(PainScale.RANGE)
    }

    fun draw(canvas: Canvas) {
        canvas.drawColor(ColorUtils.setAlphaComponent(Studio.SURFACE_SOLID, DIM))
        Studio.panel(canvas, LEFT, TOP, GameSpace.WIDTH - LEFT, BOTTOM, color = Studio.SURFACE_SOLID)
        val middle = GameSpace.WIDTH / 2f
        val title = if (after == null) tr("Pain now", "درد الان") else tr("Pain after the session", "درد بعد از تمرین")
        Studio.text(canvas, title, middle, TOP + 96f, 60f, Studio.TEXT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER)
        val ringX = if (AppLocale.isPersian) LEFT + 90f else GameSpace.WIDTH - LEFT - 90f
        Studio.ring(canvas, ringX, TOP + 78f, 40f, 7f, leftFraction, Studio.ACCENT)
        Studio.text(canvas, AppLocale.num(secondsLeft), ringX, TOP + 89f, 32f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER, tabular = true)
        for (n in PainScale.RANGE) {
            val x = centre(n)
            val over = n == aimed
            val radius = if (over) DOT * 1.18f else DOT
            Studio.dot(canvas, x, ROW_Y, radius, color(n))
            if (over) Studio.ring(canvas, x, ROW_Y, radius + 14f, 10f, holdFraction, Studio.TEXT)
            Studio.text(
                canvas, AppLocale.num(n), x, ROW_Y + radius * 0.36f, radius, Studio.SURFACE_SOLID, Studio.Weight.DISPLAY,
                Paint.Align.CENTER, tabular = true, shadow = false,
            )
        }
        Studio.text(canvas, tr("No pain", "بدون درد"), centre(0), ROW_Y + 130f, 32f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER)
        Studio.text(canvas, tr("Worst pain", "بدترین درد"), centre(PainScale.RANGE.last), ROW_Y + 130f, 32f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER)
    }

    companion object {
        /** How far to each side, in torso lengths, a raised hand reaches the ends of the row. */
        private const val REACH = 1.05f

        /** An arm held out to the side sinks a little below the shoulder. */
        private const val RAISED = 0.2f

        /** How far past the edge of a number the hand may drift before the next one is picked; half a step is the edge. */
        private const val STICKY = 0.7f
        private const val LINE_GAP_MS = 350L

        /** Hides the session waiting behind the question. */
        private const val DIM = 0xE0

        private const val LEFT = 130f
        private const val TOP = 300f
        private const val BOTTOM = 780f
        private const val ROW_Y = 560f
        private const val DOT = 58f
        private const val TAP_REACH = 100f
        private const val STEP = 142f

        /** Persian counts from the right. */
        fun centre(n: Int): Float {
            val x = GameSpace.WIDTH / 2f + (n - PainScale.RANGE.last / 2f) * STEP
            return if (AppLocale.isPersian) GameSpace.WIDTH - x else x
        }

        /** Green through amber to red. */
        private fun color(n: Int): Int {
            val half = PainScale.RANGE.last / 2f
            return if (n <= half) blend(Studio.GOOD, Studio.WARN, n / half) else blend(Studio.WARN, Studio.ALERT, (n - half) / half)
        }

        private fun blend(a: Int, b: Int, t: Float) = ColorUtils.blendARGB(a, b, t)
    }
}
