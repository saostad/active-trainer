package com.activetrainer.game.figure

import android.content.Context
import android.graphics.Canvas
import com.activetrainer.core.NoticeCenter
import com.activetrainer.game.motion.BodyRegion
import com.activetrainer.game.motion.HandDemo
import com.activetrainer.game.motion.HandFrame
import com.activetrainer.game.motion.MoveDemo
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.settings.FigureAnatomyStyle
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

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

    /** Follow the settings for movement arrows, close-ups of small moves, and the right and wrong demonstration. */
    @Volatile
    var arrows: Boolean = true

    @Volatile
    var closeUps: Boolean = true

    @Volatile
    var comparison: Boolean = true

    val showsCloseUps: Boolean get() = renderer != null && enabled && closeUps
    val showsComparison: Boolean get() = renderer != null && enabled && comparison

    /** Follows the "Muscle & anatomy view" setting. */
    @Volatile
    var anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL

    /** Convenience flag: true whenever muscle highlights & body map should be shown. */
    @Volatile
    var showMuscles: Boolean = true

    private var renderer: FigureRenderer? = null

    /** Works out how hard each muscle works; null until the 3D figure has loaded. */
    internal var effort: MuscleEffort? = null
    private var notices: NoticeCenter? = null

    /** Whether the GPU renderer has been tried; it is set up once, on the drawing thread. */
    private var gpuTried = false

    /** The figure's pictures and shaders, read in the background while the app starts. */
    private var look: FutureTask<FigureLook>? = null

    /** True when the 3D figure is drawn and hand close-ups are on, so a session can make room for one. */
    val showsHands: Boolean get() = renderer != null && enabled && handCloseUp

    fun load(context: Context, notices: NoticeCenter) {
        this.notices = notices
        renderer = try {
            val asset = context.assets.open(ASSET).use { FigureAsset.read(it) }
            look = FutureTask { FigureLook.read(context.applicationContext.assets) }.also { Thread(it, "figure-look").start() }
            FigureRenderer(FigureSkeleton(asset)).also { effort = MuscleEffort(it.skeleton) }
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

    /** [demo]'s muscles as hard at work as they are in its frame; unchanged while the 3D figure or its muscles are off. */
    fun litMuscles(demo: MoveDemo, key: Any, rest: PoseGuide, stretch: Boolean, cycle: (Float) -> MoveDemo): ExerciseMuscles {
        val e = effort?.takeIf { enabled && showMuscles } ?: return demo.muscles
        return synchronized(e) { e.lit(demo, key, rest, stretch, cycle) }
    }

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

    /** Points out where the figure of [drawBlend] goes next. */
    fun drawArrows(canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, x: Float, y: Float, scale: Float, yaw: Float?) {
        if (enabled && arrows) renderer?.drawArrows(canvas, from, to, blend, x, y, scale, yaw)
    }

    fun extentOf(guide: PoseGuide, yaw: Float?): FigureRenderer.Extent? = renderer?.takeIf { enabled }?.extentOf(guide, yaw)

    /** Draws a pose [blend] of the way between two, at [unit] pixels per trunk length with the hips' resting point at ([x], [y]). */
    fun drawFitted(canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, x: Float, y: Float, unit: Float, tones: IntArray, yaw: Float?) {
        val r = renderer?.takeIf { enabled } ?: return
        ensureGpu(r)
        r.drawBlend(canvas, from, to, blend, x, y, unit / FigureRenderer.FIT, tones, hasFormStatus = true, yawOverrideDegrees = yaw, anatomyStyle = effectiveStyle())
    }

    /** Draws a close view of one [region] of the body into the box. */
    fun drawRegion(
        canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, region: BodyRegion, yaw: Float?,
        left: Float, top: Float, right: Float, bottom: Float, tones: IntArray, muscles: ExerciseMuscles? = null, musclePulse: Float = 0.5f,
    ) {
        val r = renderer?.takeIf { enabled } ?: return
        ensureGpu(r)
        r.drawRegion(
            canvas, from, to, blend, region, yaw, left, top, right, bottom, tones, if (showMuscles) muscles else null, musclePulse,
            hasFormStatus = muscles == null, anatomyStyle = effectiveStyle(),
        )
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
    fun drawHandDemo(canvas: Canvas, demo: HandDemo, frame: HandFrame, left: Float, top: Float, right: Float, bottom: Float): HandAnchors? {
        val r = renderer ?: return null
        if (!enabled) return null
        ensureGpu(r)
        return r.drawHandDemo(canvas, demo, frame, showMuscles, left, top, right, bottom)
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
            FigureGl.create(r.skeleton.asset, checkNotNull(look) { "no pictures were asked for" }.get()).also {
                android.util.Log.i(NoticeCenter.TAG, "[figure] drawing the 3D figure with OpenGL ES 3")
            }
        } catch (e: ExecutionException) {
            reportGpuFallback("read the figure's pictures", e.cause ?: e)
            null
        } catch (e: RuntimeException) {
            reportGpuFallback("start OpenGL ES 3", e)
            null
        }
        look = null
    }

    private fun reportGpuFallback(attempted: String, e: Throwable) {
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
