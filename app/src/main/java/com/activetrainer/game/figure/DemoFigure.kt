package com.activetrainer.game.figure

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Canvas
import com.activetrainer.core.NoticeCenter
import com.activetrainer.game.motion.BodyRegion
import com.activetrainer.game.motion.HandDemo
import com.activetrainer.game.motion.HandFrame
import com.activetrainer.game.motion.MoveDemo
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.i18n.tr
import com.activetrainer.settings.DemoCoach
import com.activetrainer.settings.FigureAnatomyStyle
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/**
 * The 3D coach shared by every session. Read in the background at start-up and when another coach is chosen; its place
 * stays empty until then. When it cannot load, the flat figure is drawn instead and a notice says so.
 */
internal object DemoFigure {
    private const val NOTICE_KEY = "figure-3d"

    fun assetOf(coach: DemoCoach) = "${FigureLook.FOLDER}/${coach.folder}/figure.bin"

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

    /** Whether the coach has shoes on: set before drawing, by what the session is. */
    var shoes: Boolean = false

    val showsCloseUps: Boolean get() = closeUps && current() != null
    val showsComparison: Boolean get() = comparison && current() != null

    /** Follows the "Muscle & anatomy view" setting. */
    @Volatile
    var anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL

    /** Convenience flag: true whenever muscle highlights & body map should be shown. */
    @Volatile
    var showMuscles: Boolean = true

    /** One coach, read and dressed in every outfit off the drawing thread, which never waits for it. */
    private class Model(val coach: DemoCoach, assets: AssetManager) {
        private val figure = task("figure") { assets.open(assetOf(coach)).use(FigureAsset::read) }
        private val dressed = Outfit.entries.associateWith { outfit ->
            task("figure-${outfit.name}") { FigureRenderer(FigureSkeleton(figure.get().wearing(outfit))) }
        }
        val look = task("figure-look") { FigureLook.read(assets, coach.folder) }
        private val muscles = task("figure-muscles") { MuscleEffort(FigureSkeleton(figure.get())) }
        val effort: MuscleEffort get() = muscles.get()
        val ready: Boolean get() = look.isDone && muscles.isDone && dressed.values.all { it.isDone }

        fun wearing(outfit: Outfit): FigureRenderer = dressed.getValue(outfit).get()
        fun everyOutfit(): List<FigureRenderer> = dressed.values.map { it.get() }

        private fun <T> task(name: String, work: () -> T) = FutureTask(work).also { Thread(it, name).start() }
    }

    private var model: Model? = null

    /** The coach chosen since, still being read; it takes over between two frames. */
    private var next: Model? = null
    private var wanted: DemoCoach? = null
    private var assets: AssetManager? = null
    private var gpu: FigureGl? = null

    /** Works out how hard each muscle works; a test can put its own here. */
    internal var effort: MuscleEffort? = null
    private var notices: NoticeCenter? = null

    /** Whether the GPU has been tried for this coach; it is set up on the drawing thread. */
    private var gpuTried = false

    /**
     * Within-frame 3D render cache shared across TV and Phone views drawing the same Choreographer tick.
     * The first view (TV) renders fresh OpenGL bitmaps; the second view (Phone mirror) blits them directly.
     */
    private class CachedRender(val asset: FigureAsset, val rendered: FigureGl.Rendered)
    private var lastEngineFrameId: Long = Long.MIN_VALUE
    private val frameRenders = ArrayList<CachedRender>(4)
    private var replayCursor = 0
    private var replaying = false
    private var uncachedPreviewDepth = 0

    internal val isReady: Boolean get() = onStage
    internal val activeCoach: DemoCoach? get() = model?.coach
    internal val isReplaying: Boolean get() = replaying && uncachedPreviewDepth == 0
    internal val isUncachedPreview: Boolean get() = uncachedPreviewDepth > 0

    internal fun recordRender(asset: FigureAsset, rendered: FigureGl.Rendered) {
        if (uncachedPreviewDepth == 0 && !replaying) {
            frameRenders.add(CachedRender(asset, rendered))
        }
    }

    internal fun nextReplayRender(asset: FigureAsset): FigureGl.Rendered? {
        if (!isReplaying) return null
        val entry = frameRenders.getOrNull(replayCursor) ?: return null
        if (entry.asset !== asset) return null
        replayCursor++
        return entry.rendered
    }

    /** Runs [block] without participating in the TV->Phone frame replay list (used for offscreen thumbnail caches). */
    internal inline fun withUncachedPreview(block: () -> Unit) {
        uncachedPreviewDepth++
        try {
            block()
        } finally {
            uncachedPreviewDepth--
        }
    }

    /** True when the 3D figure is drawn and hand close-ups are on, so a session can make room for one. */
    val showsHands: Boolean get() = handCloseUp && current() != null

    fun load(context: Context, notices: NoticeCenter, coach: DemoCoach) {
        this.notices = notices
        try {
            FastSkin.start()
        } catch (e: UnsatisfiedLinkError) {
            notices.fallback(
                SKIN_NOTICE_KEY,
                tr("The 3D figure may move less smoothly on this device.", "حرکت آدمک سه‌بعدی روی این دستگاه ممکن است کمتر روان باشد."),
                area = "figure",
                attempted = "load the native skin code",
                reason = e.message ?: e.javaClass.simpleName,
                fallback = "Kotlin skin bending",
            )
        }
        assets = context.applicationContext.assets
        wanted = coach
        model = Model(coach, context.applicationContext.assets)
    }

    /** Follows the "Coach" setting. */
    fun choose(coach: DemoCoach) {
        if (coach == wanted) return
        wanted = coach
        next = if (coach == model?.coach) null else assets?.let { Model(coach, it) }
    }

    /** Whether [model] has been read; it only changes between two frames, so one frame never mixes two layouts. */
    @Volatile
    private var onStage = false

    /** Whether the coach is still being read: nothing is drawn in its place, so the flat figure does not flash by. */
    val loading: Boolean get() = enabled && model != null && !onStage

    /** What the drawn coach looks like: while this stays equal, a still picture of a pose stays right. */
    val look: Any get() = listOf(model?.coach.takeIf { enabled }, anatomyStyle, showMuscles, handCloseUp, gpu != null)

    /** The coach in the outfit that is due; null while it is [loading] and when the flat figure should be drawn instead. */
    private fun current(): FigureRenderer? {
        val m = model?.takeIf { enabled && onStage } ?: return null
        val outfit = when {
            showMuscles && anatomyStyle == FigureAnatomyStyle.FULL_ANATOMY -> Outfit.ANATOMY
            shoes -> Outfit.SHOD
            else -> Outfit.BAREFOOT
        }
        return try {
            m.wearing(outfit)
        } catch (e: ExecutionException) {
            model = null
            notices?.fallback(
                NOTICE_KEY,
                tr("3D demo figure could not load, so the simple figure is shown.", "آدمک سه‌بعدی بار نشد؛ آدمک ساده نشان داده می‌شود."),
                area = "figure",
                attempted = "load ${assetOf(m.coach)}",
                reason = reasonOf(e),
                fallback = "flat 2D figure",
            )
            null
        }
    }

    /** Puts the coach chosen last on stage once it is ready. */
    private fun changeCoach() {
        val m = next?.takeIf { it.ready } ?: return
        next = null
        try {
            m.everyOutfit()
            m.look.get()
        } catch (e: ExecutionException) {
            notices?.fallback(
                NOTICE_KEY,
                tr("The chosen coach could not load, so the coach stays the same.", "مربی انتخاب‌شده بار نشد؛ مربی قبلی می‌ماند."),
                area = "figure",
                attempted = "load ${assetOf(m.coach)}",
                reason = reasonOf(e),
                fallback = "the coach before",
            )
            return
        }
        model = m
        gpu?.release()
        gpu = null
        gpuTried = false
    }

    private fun reasonOf(e: ExecutionException): String = generateSequence<Throwable>(e) { it.cause }.last().let { it.message ?: it.javaClass.simpleName }

    fun clip(name: String): FigureClip? = current()?.skeleton?.asset?.clips?.get(name)

    /** How far below a figure's centre its floor is, per unit of scale; null while the flat figure is drawn. */
    val floorDrop: Float? get() = current()?.floorDrop

    /** The standing figure's height per unit of scale; null while the flat figure is drawn. */
    val standingHeight: Float? get() = current()?.standingHeight

    /** [demo]'s muscles as hard at work as they are in its frame; unchanged while the 3D figure or its muscles are off. */
    fun litMuscles(demo: MoveDemo, key: Any, rest: PoseGuide, stretch: Boolean, cycle: (Float) -> MoveDemo): ExerciseMuscles {
        if (!enabled || !showMuscles) return demo.muscles
        val e = effort ?: model?.takeIf { current() != null }?.effort ?: return demo.muscles
        return synchronized(e) { e.lit(demo, key, rest, stretch, cycle) }
    }

    private val mapTones = IntArray(FigureRenderer.GROUPS) { com.activetrainer.game.Studio.FIGURE }
    private val mapPose = PoseGuide.REST.lerp(PoseGuide.WINGS, 0.48f)

    fun drawMap(canvas: Canvas, x: Float, bottom: Float, height: Float, yaw: Float, muscles: ExerciseMuscles): Boolean {
        val renderer = current() ?: return false
        ensureGpu(renderer)
        val scale = height / renderer.standingHeight
        renderer.drawGuide(canvas, mapPose, x, bottom - renderer.floorDrop * scale, scale, mapTones, muscles, yawOverrideDegrees = yaw)
        return true
    }

    fun pickMuscle(x: Float, y: Float, radius: Float) = current()?.muscleAt(x, y, radius)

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
        val r = current() ?: return loading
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
        val r = current() ?: return loading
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
        if (arrows) current()?.drawArrows(canvas, from, to, blend, x, y, scale, yaw)
    }

    fun extentOf(guide: PoseGuide, yaw: Float?): FigureRenderer.Extent? = current()?.extentOf(guide, yaw)

    /** Draws a pose [blend] of the way between two, at [unit] pixels per trunk length with the hips' resting point at ([x], [y]). */
    fun drawFitted(canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, x: Float, y: Float, unit: Float, tones: IntArray, yaw: Float?) {
        val r = current() ?: return
        ensureGpu(r)
        r.drawBlend(canvas, from, to, blend, x, y, unit / FigureRenderer.FIT, tones, hasFormStatus = true, yawOverrideDegrees = yaw, anatomyStyle = effectiveStyle())
    }

    /** Draws a close view of one [region] of the body into the box. */
    fun drawRegion(
        canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, region: BodyRegion, yaw: Float?,
        left: Float, top: Float, right: Float, bottom: Float, tones: IntArray, muscles: ExerciseMuscles? = null, musclePulse: Float = 0.5f,
    ) {
        val r = current() ?: return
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
        val r = current() ?: return loading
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
        val r = current() ?: return null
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
        val r = current() ?: return loading
        ensureGpu(r)
        val style = effectiveStyle()
        r.drawClip(
            canvas, clip, timeMs, x, y, scale, tones,
            if (showMuscles) muscles else null, musclePulse, hasFormStatus, style,
        )
        return true
    }

    /** Call once at the start of each view's draw pass, before any figure is drawn. */
    fun beginFrame(engineFrameId: Long = Long.MIN_VALUE) {
        changeCoach()
        onStage = model?.ready == true
        if (engineFrameId != Long.MIN_VALUE && engineFrameId == lastEngineFrameId && frameRenders.isNotEmpty()) {
            replaying = true
            replayCursor = 0
            return
        }
        lastEngineFrameId = engineFrameId
        replaying = false
        replayCursor = 0
        frameRenders.clear()
        gpu?.beginFrame()
    }

    /** Moves drawing to the GPU the first time; when that cannot start, the slower Canvas drawing stays and a notice says so. */
    private fun ensureGpu(r: FigureRenderer) {
        r.onGpuFailure = ::onGpuFailure
        if (gpuTried) {
            r.gpu = gpu
            return
        }
        gpuTried = true
        gpu = try {
            FigureGl.create(checkNotNull(model) { "no coach to draw" }.look.get()).also {
                android.util.Log.i(NoticeCenter.TAG, "[figure] drawing the 3D figure with OpenGL ES 3")
            }
        } catch (e: ExecutionException) {
            reportGpuFallback("read the figure's pictures", e.cause ?: e)
            null
        } catch (e: RuntimeException) {
            reportGpuFallback("start OpenGL ES 3", e)
            null
        }
        r.gpu = gpu
    }

    /** Drawing on the GPU stopped with [e]; the renderer goes on without it. */
    private fun onGpuFailure(e: RuntimeException) {
        gpu = null
        reportGpuFallback("draw on the GPU", e)
    }

    private fun reportGpuFallback(attempted: String, e: Throwable) {
        notices?.fallback(
            GPU_NOTICE_KEY,
            tr("Smooth 3D figure is unavailable on this device, so a simpler shading is shown.", "نمایش روان آدمک سه‌بعدی روی این دستگاه ممکن نیست؛ سایه‌زنی ساده‌تر نشان داده می‌شود."),
            area = "figure",
            attempted = attempted,
            reason = e.message ?: e.javaClass.simpleName,
            fallback = "Canvas triangle drawing",
        )
    }

    private const val GPU_NOTICE_KEY = "figure-gpu"
    private const val SKIN_NOTICE_KEY = "figure-skin"

    private fun effectiveStyle(): FigureAnatomyStyle =
        if (!showMuscles) FigureAnatomyStyle.OFF else anatomyStyle
}
