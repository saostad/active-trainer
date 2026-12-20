package com.activetrainer.game.figure

import android.content.Context
import android.graphics.Canvas
import com.activetrainer.core.NoticeCenter
import com.activetrainer.game.motion.PoseGuide

/**
 * The 3D demo figure shared by every session. Loaded once at start-up; when it cannot load, the
 * flat figure is drawn instead and a notice says so.
 */
internal object DemoFigure {
    const val ASSET = "figure/mannequin.bin"
    private const val NOTICE_KEY = "figure-3d"

    /** Follows the "3D demo figure" setting. */
    @Volatile
    var enabled: Boolean = true

    /** Follows the "Hand close-up" setting. */
    @Volatile
    var handCloseUp: Boolean = true

    /** Follows the "Active muscle highlights" setting. */
    @Volatile
    var showMuscles: Boolean = true

    private var renderer: FigureRenderer? = null

    /** True when the 3D figure is drawn and hand close-ups are on, so a session can make room for one. */
    val showsHands: Boolean get() = renderer != null && enabled && handCloseUp

    fun load(context: Context, notices: NoticeCenter) {
        renderer = try {
            val asset = context.assets.open(ASSET).use { FigureAsset.read(it) }
            FigureRenderer(FigureSkeleton(asset))
        } catch (e: Exception) {
            notices.fallback(
                NOTICE_KEY,
                "3D demo figure could not load, so the simple figure is shown.",
                area = "figure",
                attempted = "load $ASSET",
                reason = e.message ?: e.javaClass.simpleName,
                fallback = "flat 2D figure",
            )
            null
        }
    }

    fun clip(name: String): FigureClip? = renderer?.skeleton?.asset?.clips?.get(name)

    /** Draws [guide] in 3D. Returns false when the flat figure should be drawn instead. */
    fun drawGuide(
        canvas: Canvas,
        guide: PoseGuide,
        x: Float,
        y: Float,
        scale: Float,
        tones: IntArray,
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        hasFormStatus: Boolean = false,
        yawOverrideDegrees: Float? = null,
    ): Boolean {
        val r = renderer ?: return false
        if (!enabled) return false
        r.drawGuide(canvas, guide, x, y, scale, tones, if (showMuscles) muscles else null, musclePulse, hasFormStatus, yawOverrideDegrees)
        return true
    }

    /** Draws a close view of [guide]'s hands into the box. Returns false when there is no 3D figure to show. */
    fun drawHands(
        canvas: Canvas,
        guide: PoseGuide,
        focus: HandCloseUp,
        yawDegrees: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tones: IntArray,
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        hasFormStatus: Boolean = false,
    ): Boolean {
        val r = renderer ?: return false
        if (!enabled) return false
        r.drawHands(canvas, guide, focus, yawDegrees, left, top, right, bottom, tones, if (showMuscles) muscles else null, musclePulse, hasFormStatus)
        return true
    }

    fun drawClip(
        canvas: Canvas,
        clip: FigureClip,
        timeMs: Float,
        x: Float,
        y: Float,
        scale: Float,
        tones: IntArray,
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        hasFormStatus: Boolean = false,
    ): Boolean {
        val r = renderer ?: return false
        if (!enabled) return false
        r.drawClip(canvas, clip, timeMs, x, y, scale, tones, if (showMuscles) muscles else null, musclePulse, hasFormStatus)
        return true
    }
}
