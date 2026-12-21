package com.activetrainer.game.figure

import android.content.Context
import android.graphics.Canvas
import com.activetrainer.core.NoticeCenter
import com.activetrainer.game.motion.HandDemo
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.settings.FigureAnatomyStyle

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

    /** Follows the "Muscle & anatomy view" setting. */
    @Volatile
    var anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL

    /** Convenience flag: true whenever muscle highlights & body map should be shown. */
    @Volatile
    var showMuscles: Boolean = true

    private var renderer: FigureRenderer? = null
    private var notices: NoticeCenter? = null

    /** Whether the GPU renderer has been tried; it is set up once, on the drawing thread. */
    private var gpuTried = false

    /** True when the 3D figure is drawn and hand close-ups are on, so a session can make room for one. */
    val showsHands: Boolean get() = renderer != null && enabled && handCloseUp

    fun load(context: Context, notices: NoticeCenter) {
        this.notices = notices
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

    /** How far below a figure's centre its floor is, per unit of scale; null while the flat figure is drawn. */
    val floorDrop: Float? get() = renderer?.takeIf { enabled }?.floorDrop

    /** The standing figure's height per unit of scale; null while the flat figure is drawn. */
    val standingHeight: Float? get() = renderer?.takeIf { enabled }?.standingHeight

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
        vitalityPhase: Float = 0f,
    ): Boolean {
        val r = renderer ?: return false
        if (!enabled) return false
        ensureGpu(r)
        val style = effectiveStyle()
        r.drawGuide(
            canvas, guide, x, y, scale, tones,
            if (showMuscles) muscles else null, musclePulse, hasFormStatus, yawOverrideDegrees, style, vitalityPhase,
        )
        return true
    }

    /**
     * Smoothly blends [guideA] -> [guideB] in 3D quaternion bone space (SLERP) so limbs sweep along natural
     * anatomical circular arcs without shrinking. Returns false when the flat figure should be drawn instead.
     */
    fun drawBlend(
        canvas: Canvas,
        guideA: PoseGuide,
        guideB: PoseGuide,
        blend: Float,
        x: Float,
        y: Float,
        scale: Float,
        tones: IntArray,
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        hasFormStatus: Boolean = false,
        yawOverrideDegrees: Float? = null,
        vitalityPhase: Float = 0f,
    ): Boolean {
        val r = renderer ?: return false
        if (!enabled) return false
        ensureGpu(r)
        val style = effectiveStyle()
        r.drawBlend(
            canvas, guideA, guideB, blend, x, y, scale, tones,
            if (showMuscles) muscles else null, musclePulse, hasFormStatus, yawOverrideDegrees, style, vitalityPhase,
        )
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
        ensureGpu(r)
        val style = effectiveStyle()
        r.drawHands(
            canvas, guide, focus, yawDegrees, left, top, right, bottom, tones,
            if (showMuscles) muscles else null, musclePulse, hasFormStatus, style,
        )
        return true
    }

    /**
     * Draws one moment of a hand move, large, into the box, and returns where the hands are; null when there is no 3D
     * figure to show.
     */
    fun drawHandDemo(canvas: Canvas, demo: HandDemo, guide: PoseGuide, left: Float, top: Float, right: Float, bottom: Float): HandAnchors? {
        val r = renderer ?: return null
        if (!enabled) return null
        ensureGpu(r)
        return r.drawHandDemo(canvas, demo, guide, left, top, right, bottom)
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
        ensureGpu(r)
        val style = effectiveStyle()
        r.drawClip(
            canvas, clip, timeMs, x, y, scale, tones,
            if (showMuscles) muscles else null, musclePulse, hasFormStatus, style,
        )
        return true
    }

    /** Call once at the start of each frame, before any figure is drawn. */
    fun beginFrame() {
        renderer?.gpu?.beginFrame()
    }

    /** Moves drawing to the GPU the first time; when that cannot start, the slower Canvas drawing stays and a notice says so. */
    private fun ensureGpu(r: FigureRenderer) {
        if (gpuTried) return
        gpuTried = true
        r.onGpuFailure = { e -> reportGpuFallback("draw on the GPU", e) }
        r.gpu = try {
            FigureGl.create(r.skeleton.asset.indices, r.skeleton.asset.vertexCount).also {
                android.util.Log.i(NoticeCenter.TAG, "[figure] drawing the 3D figure with OpenGL ES 3")
            }
        } catch (e: RuntimeException) {
            reportGpuFallback("start OpenGL ES 3", e)
            null
        }
    }

    private fun reportGpuFallback(attempted: String, e: RuntimeException) {
        notices?.fallback(
            GPU_NOTICE_KEY,
            "Smooth 3D figure is unavailable on this device, so a simpler shading is shown.",
            area = "figure",
            attempted = attempted,
            reason = e.message ?: e.javaClass.simpleName,
            fallback = "Canvas triangle drawing",
        )
    }

    private const val GPU_NOTICE_KEY = "figure-gpu"

    private fun effectiveStyle(): FigureAnatomyStyle =
        if (!showMuscles) FigureAnatomyStyle.OFF else anatomyStyle
}
