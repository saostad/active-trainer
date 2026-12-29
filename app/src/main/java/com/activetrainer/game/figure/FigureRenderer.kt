package com.activetrainer.game.figure

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import com.activetrainer.game.Studio
import com.activetrainer.game.motion.BodyRegion
import com.activetrainer.game.motion.GuideView
import com.activetrainer.game.motion.HandDemo
import com.activetrainer.game.motion.HandFrame
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.StageBlock
import com.activetrainer.game.motion.StageProp
import com.activetrainer.settings.FigureAnatomyStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the demo athlete on a [Canvas]: the body is posed and its skin bent on the CPU (see [FigureSkin]), seen through
 * a studio camera, and drawn by [FigureGl]. Without a GPU it is shaded per vertex in its flat colours and drawn back to
 * front with [Canvas.drawVertices]. Not thread-safe: draw from the UI thread only.
 */
internal class FigureRenderer(val skeleton: FigureSkeleton) {
    private val asset = skeleton.asset
    private val vertexCount = asset.vertexCount
    private val muscleWeights = FigureMuscleWeights(asset)
    private val pose = FigurePose(skeleton.boneCount)
    private val poseA = FigurePose(skeleton.boneCount)
    private val poseB = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val world = FloatArray(vertexCount * 3)
    private val normals = FloatArray(vertexCount * 3)

    /** The skinned figure in camera space (after 3/4 yaw and elevation pitch). */
    private val view = FloatArray(vertexCount * 3)
    private val viewNormal = FloatArray(vertexCount * 3)

    /** Per vertex, the colour laid over its picture and the share of the picture left; its openness to the room; its glow. */
    private val tint = FloatArray(vertexCount * 4)
    private val open = FloatArray(vertexCount)
    private val glow = FloatArray(vertexCount)

    /** Where camera space lands on the canvas. */
    private var lens = FigureGl.Lens(0f, 0f, 1f)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val srcRect = android.graphics.Rect()
    private val dstRect = android.graphics.RectF()
    private val clipRect = android.graphics.Rect()
    private val canvasMatrix = android.graphics.Matrix()
    private val matrixValues = FloatArray(9)

    /** Draws on the GPU when set; [onGpuFailure] hears why it stopped, and the Canvas path takes over. */
    var gpu: FigureGl? = null
    var onGpuFailure: ((RuntimeException) -> Unit)? = null
    private val screen = FloatArray(vertexCount * 2)
    // Sized for every Android release's bounds check on drawVertices colours.
    private val colors = IntArray(vertexCount * 2)

    /** What is drawn without a GPU: the body and the hair, but not the wisps that need see-through pictures. */
    private val flatIndices = asset.indices + asset.hairIndices.toList().chunked(3)
        .filter { asset.material[it[0].toInt() and 0xFFFF] == FigureAsset.HAIR }.flatten()
    private val keys = LongArray(flatIndices.size / 3)
    private val drawIndices = ShortArray(flatIndices.size)
    private val meshPaint = Paint()
    private val matPath = Path()
    private val matFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF1A202B.toInt()
    }
    private val matEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        color = 0x3393C5FD
    }
    private val shadowAmbientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, 0x62000000, 0x00000000, Shader.TileMode.CLAMP)
    }
    private val shadowCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, 0x88000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
    }

    /** Which limb each vertex belongs to, for colouring it by that limb's form status. */
    private val group: IntArray = IntArray(vertexCount) { v ->
        var best = 0
        for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
        groupOf(asset.bones[asset.joints[v * 4 + best]].name)
    }

    /** True for head, hands, and feet vertices rendered as pale connective/mannequin tips in Full Anatomy mode. */
    private val isExtremity: BooleanArray = BooleanArray(vertexCount) { v ->
        val py = asset.positions[v * 3 + 1]
        val ax = abs(asset.positions[v * 3])
        var best = 0
        for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
        val name = asset.bones[asset.joints[v * 4 + best]].name
        name == "head" || py > 1.56f || py < 0.11f || ax > 0.67f ||
            name.startsWith("hand") || name.startsWith("foot") || name.startsWith("ball") ||
            listOf("thumb", "index", "middle", "ring", "pinky").any { name.startsWith(it) }
    }

    /** The lowest point of the standing figure: the floor. */
    private val restFloor: Float = lowestOf(asset.positions)

    /** The top of the standing figure's head. */
    private val restTop: Float = (0 until vertexCount).maxOf { asset.positions[it * 3 + 1] }

    private val clipFloors = HashMap<String, Float>()

    /** For each vertex, the hand it belongs to (0 screen-left, 1 screen-right), or -1. */
    private val handOf: IntArray = IntArray(vertexCount) { v ->
        var best = 0
        for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
        val bone = asset.joints[v * 4 + best]
        when {
            bone == skeleton.hand[0] || skeleton.fingerRole[bone] in 0..99 -> 0
            bone == skeleton.hand[1] || skeleton.fingerRole[bone] >= 100 -> 1
            else -> -1
        }
    }

    /** How far each vertex is along the upper arm at rest: 0 on the body and at the shoulder, 1 from the elbow on. */
    private val alongArm: FloatArray = FloatArray(vertexCount) { v ->
        val side = when (group[v]) {
            LEFT_ARM -> 0
            RIGHT_ARM -> 1
            else -> return@FloatArray 0f
        }
        val shoulder = skeleton.restPosition[skeleton.upperArm[side]]
        val arm = skeleton.restPosition[skeleton.lowerArm[side]] - shoulder
        val p = Vec3(asset.positions[v * 3], asset.positions[v * 3 + 1], asset.positions[v * 3 + 2]) - shoulder
        val t = ((p.x * arm.x + p.y * arm.y + p.z * arm.z) / (arm.length * arm.length)).coerceIn(0f, 1f)
        t * t * (3f - 2f * t)
    }

    /** The widest a hand reaches across in the rest pose: the close-up frames this much. */
    private val handSpan: Float = run {
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (v in 0 until vertexCount) if (handOf[v] == 1) {
            lo = min(lo, asset.positions[v * 3])
            hi = max(hi, asset.positions[v * 3])
        }
        hi - lo
    }

    /** Cached skinning keys so a hand close-up or Phone mirror reuses already-skinned vertices. */
    private var skinnedGuide: PoseGuide? = null
    private var skinnedFrom: PoseGuide? = null
    private var skinnedTo: PoseGuide? = null
    private var skinnedBlend: Float = Float.NaN
    private var skinnedClip: FigureClip? = null
    private var skinnedClipTime: Float = Float.NaN
    private var skinnedVitality: Float = Float.NaN

    /** Cached vertex-shading key so static holds and Phone mirrors skip the 12k-vertex shade pass. */
    private val shadedTones = IntArray(GROUPS)
    private var shadedMuscles: ExerciseMuscles? = null
    private var shadedPulseBucket = -1
    private var shadedHasForm = false
    private var shadedStyle: FigureAnatomyStyle? = null
    private var shadedValid = false

    /** Double-buffered GPU render slots so unchanged or 30fps-paced 3D frames blit in 0.05ms with zero CPU/GPU work. */
    private class StageSlot {
        val bitmaps = arrayOfNulls<android.graphics.Bitmap>(2)
        var flip = 0
        var lastKey: Any? = null
        var lastDensity: Float = 0f
        var lastRendered: FigureGl.Rendered? = null
        var lastAnchors: HandAnchors? = null
        var floorY = 0f
        var shadowCx = 0f
        var shadowHalfW = 0f
        var torsoK = 0f
        var onFloor = false
        var above = 0f
    }
    private val stageSlots = Array(4) { StageSlot() }
    private var activeSlotIndex = -1
    private var activeRenderKey: Any? = null

    private fun quantizeBlend(t: Float): Float = kotlin.math.round(t * 30f) / 30f
    private fun quantizeVitality(phase: Float): Float = kotlin.math.round(phase * 8f) / 8f
    private fun quantizeClipMs(ms: Float): Float = kotlin.math.round(ms / 33f) * 33f
    private fun pulseBucketOf(pulse: Float): Int = (pulse.coerceIn(0f, 1f) * 12f).toInt()

    private fun blitCached(canvas: Canvas, cached: FigureGl.Rendered) {
        DemoFigure.recordRender(asset, cached)
        srcRect.set(0, 0, cached.pixelWidth, cached.pixelHeight)
        dstRect.set(cached.left, cached.top, cached.left + cached.width, cached.top + cached.height)
        canvas.drawBitmap(cached.bitmap, srcRect, dstRect, bitmapPaint)
    }

    private fun tryFastDrawMain(
        canvas: Canvas,
        key: Any,
        x: Float,
        y: Float,
        scale: Float,
        prop: StageProp?,
        yaw: Float,
        pitch: Float,
    ): Boolean {
        if (DemoFigure.isUncachedPreview || gpu == null) return false
        val slot = stageSlots[0]
        val cached = slot.lastRendered ?: return false
        if (key != slot.lastKey || cached.bitmap.isRecycled) return false
        if (slot.onFloor && scale >= 32f) {
            drawFloorMat(canvas, x, slot.floorY, slot.torsoK, slot.above)
        }
        canvas.withTranslation(slot.shadowCx, slot.floorY) {
            scale(slot.shadowHalfW * 1.15f, slot.torsoK * 0.16f)
            drawCircle(0f, 0f, 1f, shadowAmbientPaint)
        }
        canvas.withTranslation(slot.shadowCx, slot.floorY) {
            scale(slot.shadowHalfW * 0.78f, slot.torsoK * 0.085f)
            drawCircle(0f, 0f, 1f, shadowCorePaint)
        }
        if (prop != null) {
            val k = scale * FIT / skeleton.torsoLength
            drawProp(canvas, prop, x, y, k, yaw, pitch)
        }
        blitCached(canvas, cached)
        return true
    }

    private inline fun withRenderSlot(slot: Int, key: Any?, block: () -> Unit) {
        activeSlotIndex = if (DemoFigure.isUncachedPreview) -1 else slot
        activeRenderKey = if (DemoFigure.isUncachedPreview) null else key
        try {
            block()
        } finally {
            activeSlotIndex = -1
            activeRenderKey = null
        }
    }

    /**
     * Draws [guide] standing on the floor, viewed through our 3/4 studio camera.
     */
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
        anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL,
        vitalityPhase: Float = 0f,
    ) {
        val qVit = quantizeVitality(vitalityPhase)
        val key = listOf(
            0, guide, qVit, x, y, scale, yawOverrideDegrees,
            tones.contentHashCode(), muscles, pulseBucketOf(musclePulse), hasFormStatus, anatomyStyle,
        )
        val (yaw, pitch) = camera(guide, guide.onFloor, yawOverrideDegrees)
        if (tryFastDrawMain(canvas, key, x, y, scale, guide.prop, yaw, pitch)) return
        withRenderSlot(0, key) {
            skinGuide(guide, qVit)
            renderSkinned(
                canvas, guide, guide.onFloor, x, y, scale, tones,
                muscles, musclePulse, hasFormStatus, yawOverrideDegrees, anatomyStyle, guide.prop,
            )
        }
    }

    /**
     * Smoothly blends between [guideA] and [guideB] by [blend] (0..1) using true 3D quaternion SLERP on
     * every bone so arms, legs, and spine sweep along natural rigid anatomical arcs without shrinking.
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
        anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL,
        vitalityPhase: Float = 0f,
    ) {
        val t = quantizeBlend(blend.coerceIn(0f, 1f))
        if (t <= 0.001f || guideA === guideB) {
            drawGuide(canvas, guideA, x, y, scale, tones, muscles, musclePulse, hasFormStatus, yawOverrideDegrees, anatomyStyle, vitalityPhase)
            return
        }
        if (t >= 0.999f) {
            drawGuide(canvas, guideB, x, y, scale, tones, muscles, musclePulse, hasFormStatus, yawOverrideDegrees, anatomyStyle, vitalityPhase)
            return
        }
        val qVit = quantizeVitality(vitalityPhase)
        val key = listOf(
            1, guideA, guideB, t, qVit, x, y, scale, yawOverrideDegrees,
            tones.contentHashCode(), muscles, pulseBucketOf(musclePulse), hasFormStatus, anatomyStyle,
        )
        val near = if (t < 0.5f) guideA else guideB
        val onFloor = guideA.onFloor || guideB.onFloor
        val prop = guideA.prop ?: guideB.prop
        val (yaw, pitch) = camera(near, onFloor, yawOverrideDegrees)
        if (tryFastDrawMain(canvas, key, x, y, scale, prop, yaw, pitch)) return
        withRenderSlot(0, key) {
            skinBlend(guideA, guideB, t, qVit)
            renderSkinned(
                canvas, near, onFloor, x, y, scale, tones,
                muscles, musclePulse, hasFormStatus, yawOverrideDegrees, anatomyStyle, prop,
            )
        }
    }

    /** Plays [clip] as captured, jumps included. */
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
        anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL,
    ) {
        val qTime = quantizeClipMs(timeMs)
        val key = listOf(
            2, clip.name, qTime, x, y, scale,
            tones.contentHashCode(), muscles, pulseBucketOf(musclePulse), hasFormStatus, anatomyStyle,
        )
        if (tryFastDrawMain(canvas, key, x, y, scale, null, STUDIO_STANDING_YAW_DEG, STUDIO_STANDING_PITCH_DEG)) return
        withRenderSlot(0, key) {
            val clipFloor = floorOf(clip)
            if (skinnedClip !== clip || skinnedClipTime != qTime) {
                FigurePoser.fromClip(skeleton, clip, qTime, pose)
                skinVertices()
                skinnedGuide = null
                skinnedFrom = null
                skinnedClip = clip
                skinnedClipTime = qTime
            }
            toView(STUDIO_STANDING_YAW_DEG, STUDIO_STANDING_PITCH_DEG)
            // The clip's lowest stance stands on the floor, so a jump leaves it and every landing meets it.
            drawFull(
                canvas, x, y, scale, tones, lift = restFloor - clipFloor, lowest = restFloor, onFloor = false,
                muscles = muscles, musclePulse = musclePulse, hasFormStatus = hasFormStatus, anatomyStyle = anatomyStyle,
            )
        }
    }

    /** The lowest any part of the figure reaches over the whole of [clip], worked out once per clip. */
    private fun floorOf(clip: FigureClip): Float = clipFloors.getOrPut(clip.name) {
        var low = Float.MAX_VALUE
        for (f in 0 until clip.frameCount) {
            FigurePoser.fromClip(skeleton, clip, f * 1000f / clip.fps, pose)
            skinVertices(relax = false)
            low = min(low, lowestOf(world))
        }
        skinnedGuide = null
        skinnedFrom = null
        skinnedClip = null
        low
    }

    /** How far below the hip centre ([drawGuide]'s y) the floor is, per unit of scale. */
    val floorDrop: Float get() = (skeleton.restHipCentre.y - restFloor) * FIT / skeleton.torsoLength

    /** The standing figure's height, per unit of scale. */
    val standingHeight: Float get() = (restTop - restFloor) * FIT / skeleton.torsoLength

    /**
     * Draws a close view of the hands [focus] picks in [guide], with the figure turned [yawDegrees], filling the box
     * from ([left], [top]) to ([right], [bottom]) and clipped to it.
     */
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
        anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL,
    ) {
        val key = listOf(
            3, guide, focus, yawDegrees, left, top, right, bottom,
            tones.contentHashCode(), muscles, pulseBucketOf(musclePulse), hasFormStatus, anatomyStyle,
        )
        if (!DemoFigure.isUncachedPreview && gpu != null) {
            val slot = stageSlots[2]
            val cached = slot.lastRendered
            if (key == slot.lastKey && cached != null && !cached.bitmap.isRecycled) {
                canvas.withClip(left, top, right, bottom) { blitCached(this, cached) }
                return
            }
        }
        withRenderSlot(2, key) {
            skinGuide(guide, 0f)
            toView(yawDegrees, 2f)
            var x0 = Float.MAX_VALUE
            var x1 = -Float.MAX_VALUE
            var y0 = Float.MAX_VALUE
            var y1 = -Float.MAX_VALUE
            for (v in 0 until vertexCount) {
                val hand = handOf[v]
                if (hand < 0 || !focus.shows(hand)) continue
                x0 = min(x0, view[v * 3])
                x1 = max(x1, view[v * 3])
                y0 = min(y0, view[v * 3 + 1])
                y1 = max(y1, view[v * 3 + 1])
            }
            if (x0 > x1) return
            val box = min(right - left, bottom - top)
            val k = box * HAND_FILL / (handSpan * (if (focus.screenLeft && focus.screenRight) BOTH_HANDS_SPAN else 1f))
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            val ox = (x0 + x1) / 2f
            val oy = (y0 + y1) / 2f
            lens = FigureGl.Lens(cx - ox * k, cy + oy * k, k)
            shade(tones, muscles, musclePulse, hasFormStatus, anatomyStyle)
            canvas.withClip(left, top, right, bottom) { drawMesh(this) }
        }
    }

    private val handFraming = HandFraming(skeleton)
    private val handTable = HandTable(skeleton)

    /**
     * Draws one moment of a hand move: both hands large in the box, the body behind them dimmed, and the table when
     * the move uses one. The view is framed once for the whole of [demo], so the hands move in it, never it with them.
     * Returns where the hands are on the canvas.
     */
    fun drawHandDemo(canvas: Canvas, demo: HandDemo, frame: HandFrame, showMuscles: Boolean, left: Float, top: Float, right: Float, bottom: Float): HandAnchors {
        val qLoad = (frame.load * 16f).toInt()
        val key = listOf(4, demo, frame.guide, qLoad, showMuscles, left, top, right, bottom)
        if (!DemoFigure.isUncachedPreview && gpu != null) {
            val slot = stageSlots[3]
            val cached = slot.lastRendered
            val cachedAnchors = slot.lastAnchors
            if (key == slot.lastKey && cached != null && cachedAnchors != null && !cached.bitmap.isRecycled) {
                canvas.withClip(left, top, right, bottom) { blitCached(this, cached) }
                return cachedAnchors
            }
        }
        var anchors: HandAnchors? = null
        withRenderSlot(3, key) {
            skinGuide(frame.guide, 0f)
            toView(demo.camera.yaw, demo.camera.pitch)
            val framed = handFraming.of(demo).lens(left, top, right, bottom)
            lens = framed.gl
            // The hands redden less than the forearms that drive them, so every finger stays easy to make out.
            val working = if (!showMuscles) null else ExerciseMuscles(
                listOf(
                    MuscleTarget(MuscleGroup.FOREARMS, effort = qLoad / 16f),
                    MuscleTarget(MuscleGroup.HANDS_WRISTS, effort = (qLoad / 16f) * HAND_LOAD),
                ),
            )
            shade(HAND_TONES, working, 0f, hasFormStatus = false, if (working == null) FigureAnatomyStyle.OFF else FigureAnatomyStyle.STUDIO_PEARL)
            for (v in 0 until vertexCount) {
                val light = BEHIND_HANDS + (1f - BEHIND_HANDS) * alongArm[v]
                if (light >= 1f) continue
                for (c in 0 until 4) tint[v * 4 + c] *= light
            }
            shadedValid = false
            val table = demo.table?.let { handTable.build(it, globals, demo.camera, framed) }
            canvas.withClip(left, top, right, bottom) { drawMesh(this, table) }
            anchors = HandAnchors.of(skeleton, globals, demo.camera, framed).also { stageSlots[3].lastAnchors = it }
        }
        return anchors!!
    }

    // ---- Closer looks and comparisons -----------------------------------------------------------------------------

    /** What a pose fills of the screen, in body units from the hips' resting point: left, bottom, right, top. */
    class Extent(val left: Float, val bottom: Float, val right: Float, val top: Float) {
        fun with(o: Extent) = Extent(min(left, o.left), min(bottom, o.bottom), max(right, o.right), max(top, o.top))
        val width: Float get() = right - left
        val height: Float get() = top - bottom
    }

    private data class Seen(val guide: PoseGuide, val yaw: Float?)
    private val extents = lru<Seen, Extent>(CACHED_POSES)

    /** The space [guide] takes up, standing on its floor, turned [yaw] degrees or as its view asks. */
    fun extentOf(guide: PoseGuide, yaw: Float?): Extent = extents.getOrPut(Seen(guide, yaw)) {
        measure { skinGuide(guide, 0f) }
        turnToView(guide, guide.onFloor, yaw)
        val lift = liftToFloor()
        val hip = skeleton.restHipCentre
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        for (v in 0 until vertexCount) {
            x0 = min(x0, view[v * 3] - hip.x)
            x1 = max(x1, view[v * 3] - hip.x)
            y0 = min(y0, view[v * 3 + 1] + lift - hip.y)
            y1 = max(y1, view[v * 3 + 1] + lift - hip.y)
        }
        val unit = skeleton.torsoLength
        Extent(x0 / unit, y0 / unit, x1 / unit, y1 / unit)
    }

    /** The bones a close look at [region] keeps in the middle, and how much it shows around them, in trunk lengths. */
    private fun framing(region: BodyRegion): Pair<IntArray, Float> = when (region) {
        BodyRegion.NECK -> intArrayOf(skeleton.neck, skeleton.head) to 0.62f
        BodyRegion.SHOULDERS -> intArrayOf(skeleton.neck, skeleton.spine[2]) to 0.68f
        BodyRegion.UPPER_BODY -> intArrayOf(skeleton.neck, skeleton.spine[1]) to 0.95f
        BodyRegion.HIPS -> intArrayOf(skeleton.pelvis) to 0.80f
        BodyRegion.LEFT_KNEE -> intArrayOf(skeleton.calf[0]) to 0.72f
        BodyRegion.RIGHT_KNEE -> intArrayOf(skeleton.calf[1]) to 0.72f
        BodyRegion.LEFT_FOOT -> intArrayOf(skeleton.foot[0], skeleton.ball[0]) to 0.62f
        BodyRegion.RIGHT_FOOT -> intArrayOf(skeleton.foot[1], skeleton.ball[1]) to 0.62f
        BodyRegion.FEET -> intArrayOf(skeleton.foot[0], skeleton.foot[1]) to 0.62f
    }

    private data class Framed(val from: PoseGuide, val to: PoseGuide, val region: BodyRegion, val yaw: Float?)
    private val frames = lru<Framed, Vec3>(CACHED_POSES)

    /** The middle of [region] over the whole move, so the body moves in the picture and the picture stays still. */
    private fun middleOf(key: Framed): Vec3 = frames.getOrPut(key) {
        val bones = framing(key.region).first
        var sum = Vec3.ZERO
        for (guide in listOf(key.from, key.to)) {
            measure { skinGuide(guide, 0f) }
            val at = bones.fold(Vec3.ZERO) { a, b -> a + Mat4.translation(globals, b * 16) } * (1f / bones.size)
            val (yaw, pitch) = camera(guide, guide.onFloor, key.yaw)
            sum += turned(at, yaw, pitch) + Vec3(0f, liftToFloor(), 0f)
        }
        sum * 0.5f
    }

    /** Draws [region] of a move [blend] of the way from [from] to [to], filling the box. */
    fun drawRegion(
        canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, region: BodyRegion, yaw: Float?,
        left: Float, top: Float, right: Float, bottom: Float, tones: IntArray, muscles: ExerciseMuscles?, musclePulse: Float,
        hasFormStatus: Boolean, anatomyStyle: FigureAnatomyStyle,
    ) {
        val qBlend = quantizeBlend(blend.coerceIn(0f, 1f))
        val key = listOf(
            5, from, to, qBlend, region, yaw, left, top, right, bottom,
            tones.contentHashCode(), muscles, pulseBucketOf(musclePulse), hasFormStatus, anatomyStyle,
        )
        if (!DemoFigure.isUncachedPreview && gpu != null) {
            val slot = stageSlots[1]
            val cached = slot.lastRendered
            if (key == slot.lastKey && cached != null && !cached.bitmap.isRecycled) {
                canvas.withClip(left, top, right, bottom) { blitCached(this, cached) }
                return
            }
        }
        withRenderSlot(1, key) {
            val middle = middleOf(Framed(from, to, region, yaw))
            skinBlend(from, to, qBlend, 0f)
            val near = if (qBlend < 0.5f) from else to
            turnToView(near, from.onFloor || to.onFloor, yaw)
            val lift = liftToFloor()
            val k = min(right - left, bottom - top) / 2f / (framing(region).second * skeleton.torsoLength)
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            lens = FigureGl.Lens(cx - middle.x * k, cy - (lift - middle.y) * k, k)
            shade(tones, muscles, musclePulse, hasFormStatus, anatomyStyle)
            canvas.withClip(left, top, right, bottom) { drawMesh(this) }
        }
    }

    // ---- Movement arrows ------------------------------------------------------------------------------------------

    private data class Move(val from: PoseGuide, val to: PoseGuide, val yaw: Float?)
    private val trails = lru<Move, List<JointTrail>>(CACHED_POSES)
    private val arrows = ArrowPainter()

    /** The paths of the joints that lead the move, on the screen. */
    private fun trailsOf(move: Move): List<JointTrail> = trails.getOrPut(move) {
        val left = skeleton.hand[0]
        val right = skeleton.hand[1]
        val bones = intArrayOf(skeleton.pelvis, left, right, skeleton.foot[0], skeleton.foot[1], skeleton.calf[0], skeleton.calf[1], skeleton.head)
        val xs = Array(bones.size) { FloatArray(TRAIL_POINTS) }
        val ys = Array(bones.size) { FloatArray(TRAIL_POINTS) }
        val hip = skeleton.restHipCentre
        for (i in 0 until TRAIL_POINTS) {
            val t = i / (TRAIL_POINTS - 1f)
            measure { skinBlend(move.from, move.to, t, 0f) }
            val near = if (t < 0.5f) move.from else move.to
            val (yaw, pitch) = camera(near, move.from.onFloor || move.to.onFloor, move.yaw)
            val lift = liftToFloor()
            bones.forEachIndexed { b, bone ->
                val p = turned(Mat4.translation(globals, bone * 16), yaw, pitch)
                xs[b][i] = (p.x - hip.x) / skeleton.torsoLength
                ys[b][i] = (p.y + lift - hip.y) / skeleton.torsoLength
            }
        }
        val all = bones.indices.map { JointTrail(xs[it], ys[it]) }
        MoveTrails.pick(MoveTrails.Joints(all[0], all.subList(1, 3), all.subList(3, 5), all.subList(5, 7), all[7]))
    }

    /** Points out where the figure drawn at ([x], [y]) goes next, from [blend] of the way on. */
    fun drawArrows(canvas: Canvas, from: PoseGuide, to: PoseGuide, blend: Float, x: Float, y: Float, scale: Float, yaw: Float?) {
        for (trail in trailsOf(Move(from, to, yaw))) arrows.draw(canvas, trail, blend, x, y, scale * FIT)
    }

    private fun turned(p: Vec3, yawDeg: Float, pitchDeg: Float): Vec3 {
        val yaw = Math.toRadians(yawDeg.toDouble())
        val pitch = Math.toRadians(pitchDeg.toDouble())
        val wy = p.y - skeleton.restHipCentre.y
        val z = (-p.x * sin(yaw) + p.z * cos(yaw)).toFloat()
        return Vec3(
            (p.x * cos(yaw) + p.z * sin(yaw)).toFloat(),
            (wy * cos(pitch) - z * sin(pitch)).toFloat() + skeleton.restHipCentre.y,
            (wy * sin(pitch) + z * cos(pitch)).toFloat(),
        )
    }

    /** How far the skinned figure has to rise for its lowest point to rest on the floor. */
    private fun liftToFloor(): Float = restFloor - lowestOf(world) + pose.clearance

    /** The height of the lowest solid part of the figure at [places]. */
    private fun lowestOf(places: FloatArray): Float {
        var lowest = Float.MAX_VALUE
        for (v in asset.solid) lowest = min(lowest, places[v * 3 + 1])
        return lowest
    }

    /** Poses the figure with [skin] only to see how far it reaches: that needs no relaxed skin, and is not to be drawn. */
    private inline fun measure(skin: () -> Unit) {
        relaxing = false
        skinnedGuide = null
        skin()
        skinnedGuide = null
        relaxing = true
    }

    private fun skinBlend(from: PoseGuide, to: PoseGuide, t: Float, vitalityPhase: Float) {
        if (t <= 0.001f || from === to) return skinGuide(from, vitalityPhase)
        if (t >= 0.999f) return skinGuide(to, vitalityPhase)
        if (from === skinnedFrom && to === skinnedTo && t == skinnedBlend && vitalityPhase == skinnedVitality) return
        FigurePoser.between(skeleton, from, to, t, poseA, poseB, pose)
        if (vitalityPhase != 0f) FigurePoser.addVitality(skeleton, pose, vitalityPhase)
        skinVertices()
        skinnedGuide = null
        skinnedClip = null
        skinnedFrom = from
        skinnedTo = to
        skinnedBlend = t
        skinnedVitality = vitalityPhase
    }

    private fun skinGuide(guide: PoseGuide, vitalityPhase: Float) {
        if (guide == skinnedGuide && vitalityPhase == skinnedVitality) return
        FigurePoser.fromGuide(skeleton, guide, pose)
        if (vitalityPhase != 0f) FigurePoser.addVitality(skeleton, pose, vitalityPhase)
        skinVertices()
        skinnedGuide = guide
        skinnedFrom = null
        skinnedClip = null
        skinnedVitality = vitalityPhase
    }

    private fun renderSkinned(
        canvas: Canvas,
        guide: PoseGuide,
        onFloor: Boolean,
        x: Float,
        y: Float,
        scale: Float,
        tones: IntArray,
        muscles: ExerciseMuscles?,
        musclePulse: Float,
        hasFormStatus: Boolean,
        yawOverrideDegrees: Float?,
        anatomyStyle: FigureAnatomyStyle,
        prop: StageProp? = null,
    ) {
        turnToView(guide, onFloor, yawOverrideDegrees)
        val (yaw, pitch) = camera(guide, onFloor, yawOverrideDegrees)
        drawFull(
            canvas, x, y, scale, tones, lift = liftToFloor(), lowest = restFloor, onFloor = onFloor,
            muscles = muscles, musclePulse = musclePulse, hasFormStatus = hasFormStatus, anatomyStyle = anatomyStyle, above = guide.above,
        ) { k -> if (prop != null) drawProp(canvas, prop, x, y, k, yaw, pitch) }
    }

    private fun turnToView(guide: PoseGuide, onFloor: Boolean, yaw: Float?) {
        val (y, p) = camera(guide, onFloor, yaw)
        toView(y, p)
    }

    /** The turn and tilt of the studio camera, in degrees. */
    private fun camera(guide: PoseGuide, onFloor: Boolean, yaw: Float?): Pair<Float, Float> {
        val (turn, down) = when {
            yaw != null -> yaw to 3f
            guide.view == GuideView.FRONT ->
                if (onFloor) 6f to STUDIO_FLOOR_PITCH_DEG else STUDIO_STANDING_YAW_DEG to STUDIO_STANDING_PITCH_DEG
            // Gentle 3/4 profile (14 deg off pure 90) so both limbs and exercise mat read with real 3D depth.
            guide.view == GuideView.FACING_RIGHT -> STUDIO_SIDE_YAW_DEG to STUDIO_FLOOR_PITCH_DEG
            else -> -STUDIO_SIDE_YAW_DEG to STUDIO_FLOOR_PITCH_DEG
        }
        return turn to down + guide.above
    }

    /** Draws the figure already turned into [view], with the rest pose's hip centre at ([x], [y]). */
    private fun drawFull(
        canvas: Canvas,
        x: Float,
        y: Float,
        scale: Float,
        tones: IntArray,
        lift: Float,
        lowest: Float,
        onFloor: Boolean,
        muscles: ExerciseMuscles?,
        musclePulse: Float,
        hasFormStatus: Boolean,
        anatomyStyle: FigureAnatomyStyle,
        /** Degrees the camera looks down beyond its usual height. */
        above: Float = 0f,
        /** Draws what stands behind the figure, at this many pixels a metre. */
        behind: (Float) -> Unit = {},
    ) {
        val k = scale * FIT / skeleton.torsoLength
        val hip = skeleton.restHipCentre
        val contact = lowest + skeleton.torsoLength * CONTACT_HEIGHT
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var screenBottom = -Float.MAX_VALUE
        // Orthographic: near and far limbs keep the same scale.
        lens = FigureGl.Lens(x - hip.x * k, y - (lift - hip.y) * k, k)
        for (v in 0 until vertexCount) {
            val sx = lens.x + view[v * 3] * k
            val sy = lens.y - view[v * 3 + 1] * k
            if (sy > screenBottom) screenBottom = sy
            if (world[v * 3 + 1] + lift <= contact) {
                left = min(left, sx)
                right = max(right, sx)
            }
        }
        shade(tones, muscles, musclePulse, hasFormStatus, anatomyStyle)

        val floorY = max(y - (lowest - hip.y) * k, screenBottom - skeleton.torsoLength * k * 0.03f)
        val standing = skeleton.torsoLength * k * SHADOW_HALF_WIDTH
        val spanHalf = if (left < right) (right - left) / 2f else standing
        val shadowHalfW = max(standing, spanHalf * 1.08f)
        val shadowCx = if (left < right && spanHalf > standing * 0.85f) (left + right) / 2f else x
        if (activeSlotIndex == 0) {
            val slot = stageSlots[0]
            slot.floorY = floorY
            slot.shadowCx = shadowCx
            slot.shadowHalfW = shadowHalfW
            slot.torsoK = skeleton.torsoLength * k
            slot.onFloor = onFloor
            slot.above = above
        }

        // Sleek 3D perspective studio exercise mat under floor poses (like ExerciseMotionLibrary)
        if (onFloor && scale >= 32f) {
            drawFloorMat(canvas, x, floorY, skeleton.torsoLength * k, above)
        }

        // Dual-layer grounded contact shadow (soft wide studio bounce + tight dark contact core)
        canvas.withTranslation(shadowCx, floorY) {
            scale(shadowHalfW * 1.15f, skeleton.torsoLength * k * 0.16f)
            drawCircle(0f, 0f, 1f, shadowAmbientPaint)
        }
        canvas.withTranslation(shadowCx, floorY) {
            scale(shadowHalfW * 0.78f, skeleton.torsoLength * k * 0.085f)
            drawCircle(0f, 0f, 1f, shadowCorePaint)
        }
        behind(k)
        drawMesh(canvas)
    }

    /** The wall, bench, chair or bed the figure presses on, in plain shaded blocks. */
    private fun drawProp(canvas: Canvas, prop: StageProp, x: Float, y: Float, k: Float, yaw: Float, pitch: Float) = when (prop.kind) {
        StageProp.Kind.ROLL -> drawRoll(canvas, prop, x, y, k, yaw, pitch)
        StageProp.Kind.WALL -> drawBlock(canvas, StageBlock(-0.62f, 0.62f, 0f, prop.top, prop.z, prop.z + 0.10f), x, y, k, yaw, pitch)
        StageProp.Kind.BENCH -> drawBlock(canvas, StageBlock(-0.48f, 0.48f, 0f, prop.top, prop.z, prop.z + 0.36f), x, y, k, yaw, pitch)
        StageProp.Kind.BLOCKS -> prop.blocks.forEach { drawBlock(canvas, it, x, y, k, yaw, pitch) }
    }

    private fun drawBlock(canvas: Canvas, block: StageBlock, x: Float, y: Float, k: Float, yaw: Float, pitch: Float) {
        val hip = skeleton.restHipCentre
        // Corners by bit: 1 across, 2 up, 4 away from the figure.
        val corners = Array(8) { i ->
            turned(
                Vec3(
                    if (i and 1 == 0) block.left else block.right,
                    restFloor + if (i and 2 == 0) block.bottom else block.top,
                    if (i and 4 == 0) block.back else block.front,
                ),
                yaw, pitch,
            )
        }
        for ((face, tone) in PROP_FACES) {
            val (a, b, c) = face.map { corners[it] }
            // Only the sides turned to the viewer.
            if ((b - a).cross(c - a).z <= 0f) continue
            matPath.rewind()
            face.forEachIndexed { i, corner ->
                val px = x + (corners[corner].x - hip.x) * k
                val py = y - (corners[corner].y - hip.y) * k
                if (i == 0) matPath.moveTo(px, py) else matPath.lineTo(px, py)
            }
            matPath.close()
            propPaint.color = if (block.soft) ColorUtils.blendARGB(tone, Color.WHITE, SOFT_LIGHT) else tone
            canvas.drawPath(matPath, propPaint)
            canvas.drawPath(matPath, matEdgePaint)
        }
    }

    /** A towel rolled up under the knee of the screen-left leg, or of the other one for a figure facing left, or a roller under the back. */
    private fun drawRoll(canvas: Canvas, prop: StageProp, x: Float, y: Float, k: Float, yaw: Float, pitch: Float) {
        val r = prop.top / 2f
        val side = if (yaw < 0f) 1f else -1f
        val hip = skeleton.restHipCentre
        val ends = prop.across.toList().map { turned(Vec3(it * side, restFloor + r, prop.z), yaw, pitch) }
        fun px(v: Vec3) = x + (v.x - hip.x) * k
        fun py(v: Vec3) = y - (v.y - hip.y) * k
        propPaint.color = ROLL_SIDE
        propPaint.style = Paint.Style.STROKE
        propPaint.strokeCap = Paint.Cap.ROUND
        propPaint.strokeWidth = 2f * r * k
        canvas.drawLine(px(ends[0]), py(ends[0]), px(ends[1]), py(ends[1]), propPaint)
        // The rolled end nearest the viewer, with a turn of its spiral.
        propPaint.style = Paint.Style.FILL
        propPaint.color = ROLL_END
        canvas.drawCircle(px(ends[1]), py(ends[1]), r * k * 0.94f, propPaint)
        propPaint.style = Paint.Style.STROKE
        propPaint.color = ROLL_SIDE
        propPaint.strokeWidth = r * k * 0.12f
        for (turn in ROLL_TURNS) canvas.drawCircle(px(ends[1]), py(ends[1]), r * k * turn, propPaint)
        propPaint.style = Paint.Style.FILL
    }

    private val propPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun drawFloorMat(canvas: Canvas, cx: Float, floorY: Float, unitPx: Float, above: Float) {
        val matHalfFront = unitPx * 2.5f
        val matHalfBack = matHalfFront * 0.86f
        // Seen from higher up, the mat shows more of its depth.
        val depth = (sin(Math.toRadians((STUDIO_FLOOR_PITCH_DEG + above).toDouble())) / sin(Math.toRadians(STUDIO_FLOOR_PITCH_DEG.toDouble()))).toFloat()
        val depthUp = unitPx * 0.24f * depth
        val depthDown = unitPx * 0.14f * depth
        matPath.rewind()
        matPath.moveTo(cx - matHalfBack, floorY - depthUp)
        matPath.lineTo(cx + matHalfBack, floorY - depthUp)
        matPath.lineTo(cx + matHalfFront, floorY + depthDown)
        matPath.lineTo(cx - matHalfFront, floorY + depthDown)
        matPath.close()
        canvas.drawPath(matPath, matFillPaint)
        canvas.drawPath(matPath, matEdgePaint)
    }

    /** Turns the skinned figure by [yawDeg] around Y and [pitchDeg] around X into [view]. */
    private fun toView(yawDeg: Float, pitchDeg: Float) {
        val yaw = Math.toRadians(yawDeg.toDouble())
        val pit = Math.toRadians(pitchDeg.toDouble())
        val cy = cos(yaw).toFloat()
        val sy = sin(yaw).toFloat()
        val cp = cos(pit).toFloat()
        val sp = sin(pit).toFloat()
        val pivotY = skeleton.restHipCentre.y
        for (v in 0 until vertexCount) {
            val i = v * 3
            val wx = world[i]
            val wy = world[i + 1] - pivotY
            val wz = world[i + 2]
            // Yaw around Y
            val vx = wx * cy + wz * sy
            val vz1 = -wx * sy + wz * cy
            // Elevation pitch around X
            val vy = wy * cp - vz1 * sp
            val vz = wy * sp + vz1 * cp
            view[i] = vx
            view[i + 1] = vy + pivotY
            view[i + 2] = vz

            val nwx = normals[i]
            val nwy = normals[i + 1]
            val nwz = normals[i + 2]
            val nx = nwx * cy + nwz * sy
            val nz1 = -nwx * sy + nwz * cy
            val ny = nwy * cp - nz1 * sp
            val nz = nwy * sp + nz1 * cp
            viewNormal[i] = nx
            viewNormal[i + 1] = ny
            viewNormal[i + 2] = nz
        }
    }

    /** Pick on the same skinned, rotated and projected surface that the user sees. */
    fun muscleAt(x: Float, y: Float, radius: Float): MuscleGroup? {
        val regions = muscleWeights.region
        var best = radius * radius
        var hit: MuscleGroup? = null
        for (v in 0 until vertexCount) {
            if (viewNormal[v * 3 + 2] <= 0f || regions[v] == null) continue
            val dx = lens.x + view[v * 3] * lens.scale - x
            val dy = lens.y - view[v * 3 + 1] * lens.scale - y
            val d = dx * dx + dy * dy
            if (d < best) {
                best = d
                hit = regions[v]
            }
        }
        return hit
    }

    /** Lays [amount] of [color], [by] times as bright, over what [tint] holds for vertex [v]. */
    private fun lay(v: Int, color: Int, amount: Float, by: Float = 1f) {
        val i = v * 4
        val left = 1f - amount
        val k = by * amount / 255f
        tint[i] = tint[i] * left + Color.red(color) * k
        tint[i + 1] = tint[i + 1] * left + Color.green(color) * k
        tint[i + 2] = tint[i + 2] * left + Color.blue(color) * k
        tint[i + 3] *= left
    }

    /** Fills [tint], [open] and [glow]: for each vertex, the colour laid over the picture and the share of it left. */
    private fun shade(
        tones: IntArray,
        muscles: ExerciseMuscles?,
        musclePulse: Float,
        hasFormStatus: Boolean,
        anatomyStyle: FigureAnatomyStyle,
    ) {
        val showMuscles = muscles != null && anatomyStyle != FigureAnatomyStyle.OFF
        val ecorche = anatomyStyle == FigureAnatomyStyle.FULL_ANATOMY
        if (showMuscles) muscleWeights.prepare(muscles)
        val pulseBucket = pulseBucketOf(musclePulse)
        if (
            shadedValid &&
            shadedHasForm == hasFormStatus &&
            shadedStyle == anatomyStyle &&
            shadedMuscles == muscles &&
            shadedPulseBucket == pulseBucket &&
            tones.contentEquals(shadedTones)
        ) {
            return
        }
        val pulse = pulseBucket / 12f
        // On skin the highlight lets the skin show through; among bare muscles it has to stand out.
        val priGain = if (hasFormStatus) 0.66f else (if (ecorche) 0.84f else 0.62f) + 0.15f * pulse
        val secGain = if (ecorche) 0.60f else if (hasFormStatus) 0.42f else 0.46f
        val palette = muscles?.palette?.takeIf { it.isNotEmpty() }
        val regions = if (palette != null) muscleWeights.region else null
        val priArr = muscleWeights.primaryAmount
        val secArr = muscleWeights.secondaryAmount

        for (v in 0 until vertexCount) {
            val mat = asset.material[v]
            val fib = asset.fiber[v]
            val tone = tones[group[v]]
            tint.fill(0f, v * 4, v * 4 + 4)
            when {
                mat == FigureAsset.SHORTS || mat == FigureAsset.LEGGINGS -> {
                    lay(v, SHORTS_COLOR, 1f)
                    if (hasFormStatus) lay(v, tone, 0.22f)
                }
                mat != FigureAsset.SKIN && mat != FigureAsset.WEAR -> tint[v * 4 + 3] = 1f
                ecorche && !isExtremity[v] -> {
                    // Bare muscle: crimson bellies with their fibres.
                    lay(v, ECORCHE_MUSCLE, 1f, 0.60f + 0.40f * fib)
                    if (hasFormStatus) lay(v, tone, 0.32f)
                }
                else -> {
                    tint[v * 4 + 3] = 1f
                    // A limb tints towards its form colour only while form is being judged.
                    if (tone != Studio.FIGURE) lay(v, tone, FORM_TINT)
                }
            }

            var emissive = 0f
            val cover = when (mat) {
                FigureAsset.SKIN -> 1f
                // Clothes show the muscle under them a little more faintly, so chest, glute and hip work still read.
                FigureAsset.WEAR, FigureAsset.LEGGINGS, FigureAsset.SHORTS -> CLOTH_SHOW_THROUGH
                else -> 0f
            }
            val activity = regions?.get(v)?.let { palette?.get(it) }
            if (activity != null && cover > 0f) {
                lay(v, activity, priGain, 0.86f + 0.14f * fib)
            } else if (showMuscles && cover > 0f) {
                val grain = 0.86f + 0.14f * fib
                val sw = secArr[v] * secGain * cover
                if (sw > 0.01f) lay(v, ExerciseMuscles.SECONDARY_COLOR, sw, grain)
                val pw = priArr[v] * priGain * cover
                if (pw > 0.01f) {
                    lay(v, if (ecorche) ECORCHE_PRIMARY else ExerciseMuscles.PRIMARY_COLOR, pw, grain)
                    emissive = pw * (0.06f + 0.05f * pulse)
                }
            }
            open[v] = asset.ao[v]
            glow[v] = emissive
        }
        System.arraycopy(tones, 0, shadedTones, 0, GROUPS)
        shadedMuscles = muscles
        shadedPulseBucket = pulseBucket
        shadedHasForm = hasFormStatus
        shadedStyle = anatomyStyle
        shadedValid = true
    }

    /** Draws the shaded figure: on the GPU when it can, else by dropping back faces and drawing back to front. */
    private fun drawMesh(canvas: Canvas, table: HandTable.Top? = null) {
        val g = gpu
        if (g != null) {
            try {
                if (drawOnGpu(canvas, g, table)) return
            } catch (e: RuntimeException) {
                gpu = null
                onGpuFailure?.invoke(e)
                g.release()
            }
        }
        table?.draw(canvas, meshPaint)
        drawSorted(canvas, hiddenBelow = table?.height)
    }

    /** Renders into a bitmap the size of the figure's on-screen box, at the canvas's own pixel density. */
    @Suppress("DEPRECATION")
    private fun drawOnGpu(canvas: Canvas, g: FigureGl, table: HandTable.Top?): Boolean {
        DemoFigure.nextReplayRender(asset)?.let { cached ->
            srcRect.set(0, 0, cached.pixelWidth, cached.pixelHeight)
            dstRect.set(cached.left, cached.top, cached.left + cached.width, cached.top + cached.height)
            canvas.drawBitmap(cached.bitmap, srcRect, dstRect, bitmapPaint)
            return true
        }
        val slot = stageSlots.getOrNull(activeSlotIndex)
        val key = activeRenderKey
        if (slot != null && key != null && key == slot.lastKey) {
            val cached = slot.lastRendered
            if (cached != null && !cached.bitmap.isRecycled) {
                DemoFigure.recordRender(asset, cached)
                srcRect.set(0, 0, cached.pixelWidth, cached.pixelHeight)
                dstRect.set(cached.left, cached.top, cached.left + cached.width, cached.top + cached.height)
                canvas.drawBitmap(cached.bitmap, srcRect, dstRect, bitmapPaint)
                return true
            }
        }
        var x0 = Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        for (v in 0 until vertexCount) {
            val sx = lens.x + view[v * 3] * lens.scale
            val sy = lens.y - view[v * 3 + 1] * lens.scale
            if (sx < x0) x0 = sx
            if (sx > x1) x1 = sx
            if (sy < y0) y0 = sy
            if (sy > y1) y1 = sy
        }
        // A table reaches past the figure on every side.
        if (table != null) {
            x0 = -Float.MAX_VALUE
            y0 = -Float.MAX_VALUE
            x1 = Float.MAX_VALUE
            y1 = Float.MAX_VALUE
        }
        // Only the part that can be seen: a close-up clips the figure to its box.
        if (canvas.getClipBounds(clipRect)) {
            x0 = max(x0, clipRect.left.toFloat())
            y0 = max(y0, clipRect.top.toFloat())
            x1 = min(x1, clipRect.right.toFloat())
            y1 = min(y1, clipRect.bottom.toFloat())
        }
        x0 -= EDGE_PAD
        y0 -= EDGE_PAD
        x1 += EDGE_PAD
        y1 += EDGE_PAD
        if (x1 <= x0 || y1 <= y0) return true
        canvas.getMatrix(canvasMatrix)
        canvasMatrix.getValues(matrixValues)
        val density = sqrt(matrixValues[0] * matrixValues[0] + matrixValues[3] * matrixValues[3]).coerceIn(0.5f, 4f)
        val boxW = x1 - x0
        val boxH = y1 - y0
        val targetBmp = if (slot != null && key != null) {
            slot.flip = slot.flip xor 1
            val scale = min(density, sqrt(1_600_000f / (boxW * boxH)))
            val pw = kotlin.math.ceil(boxW * scale).toInt().coerceIn(1, 2048)
            val ph = kotlin.math.ceil(boxH * scale).toInt().coerceIn(1, 2048)
            g.allocateBitmap(pw, ph, slot.bitmaps[slot.flip]).also { slot.bitmaps[slot.flip] = it }
        } else {
            null
        }
        val out = g.render(asset, view, viewNormal, tint, open, glow, lens, x0, y0, boxW, boxH, density, table?.prop, targetBmp) ?: return true
        if (slot != null && key != null) {
            slot.lastKey = key
            slot.lastDensity = density
            slot.lastRendered = out
        }
        DemoFigure.recordRender(asset, out)
        srcRect.set(0, 0, out.pixelWidth, out.pixelHeight)
        dstRect.set(out.left, out.top, out.left + out.width, out.top + out.height)
        canvas.drawBitmap(out.bitmap, srcRect, dstRect, bitmapPaint)
        return true
    }

    /** Places every vertex on the canvas and lights its flat colour, for drawing without a GPU. */
    private fun lightFlat() {
        for (v in 0 until vertexCount) {
            screen[v * 2] = lens.x + view[v * 3] * lens.scale
            screen[v * 2 + 1] = lens.y - view[v * 3 + 1] * lens.scale
            val nx = viewNormal[v * 3]
            val ny = viewNormal[v * 3 + 1]
            val nz = viewNormal[v * 3 + 2]
            val ndotl = nx * KEY_X + ny * KEY_Y + nz * KEY_Z
            val halfL = max(0f, ndotl * 0.5f + 0.5f)
            val key = (AMBIENT + DIFFUSE * (halfL * halfL * 0.72f + max(0f, ndotl) * 0.28f)) * open[v] + glow[v]
            val fill = max(0f, nx * FILL_X + ny * FILL_Y + nz * FILL_Z) * FILL_STRENGTH * open[v]
            val edge = max(0f, 1f - max(0f, nz))
            val rim = edge * edge * sqrt(edge) * FLAT_RIM
            val flat = asset.flatColor[v]
            fun lit(channel: Int, own: Int, fillShare: Float, rimLight: Float) =
                ((own / 255f * tint[v * 4 + 3] + tint[v * 4 + channel]) * (key + fill * fillShare) * 255f + rim * rimLight).coerceIn(0f, 255f).toInt()
            colors[v] = Color.rgb(
                lit(0, Color.red(flat), 0.80f, 176f), lit(1, Color.green(flat), 0.94f, 218f), lit(2, Color.blue(flat), 1.15f, 255f),
            )
        }
    }

    /**
     * Drops the triangles facing away and draws the rest back to front. With [hiddenBelow], a table already drawn at
     * that height hides the body under it; the arms rest on top.
     */
    private fun drawSorted(canvas: Canvas, hiddenBelow: Float? = null) {
        lightFlat()
        var count = 0
        val indices = flatIndices
        for (t in keys.indices) {
            val a = indices[t * 3].toInt() and 0xFFFF
            val b = indices[t * 3 + 1].toInt() and 0xFFFF
            val c = indices[t * 3 + 2].toInt() and 0xFFFF
            val ax = screen[a * 2]
            val ay = screen[a * 2 + 1]
            // Screen Y points down, so front-facing CCW triangles have negative 2D cross product.
            val facing = (screen[b * 2] - ax) * (screen[c * 2 + 1] - ay) - (screen[b * 2 + 1] - ay) * (screen[c * 2] - ax)
            if (facing >= 0f) continue
            if (hiddenBelow != null && group[a] != LEFT_ARM && group[a] != RIGHT_ARM && world[a * 3 + 1] < hiddenBelow) continue
            // Hair lies so close to the scalp that whole triangles would sort through each other.
            val nearer = if (asset.material[a] == FigureAsset.HAIR) HAIR_LIFT else 0f
            val depth = view[a * 3 + 2] + view[b * 3 + 2] + view[c * 3 + 2] + nearer
            val sortable = ((depth + DEPTH_OFFSET) * DEPTH_SCALE).toLong().coerceIn(0L, MAX_DEPTH_KEY)
            keys[count++] = (sortable shl TRIANGLE_BITS) or t.toLong()
        }
        java.util.Arrays.sort(keys, 0, count)
        for (i in 0 until count) {
            val t = (keys[i] and TRIANGLE_MASK).toInt()
            drawIndices[i * 3] = indices[t * 3]
            drawIndices[i * 3 + 1] = indices[t * 3 + 1]
            drawIndices[i * 3 + 2] = indices[t * 3 + 2]
        }
        canvas.drawVertices(
            Canvas.VertexMode.TRIANGLES, vertexCount * 2, screen, 0, null, 0,
            colors, 0, drawIndices, 0, count * 3, meshPaint,
        )
    }

    /** Off while a pose is only measured. */
    private var relaxing = true

    private fun skinVertices(relax: Boolean = relaxing) {
        skeleton.globals(pose, globals)
        asset.skin.skin(globals, world, normals, relax)
    }

    companion object {
        const val TORSO = 0
        const val LEFT_ARM = 1
        const val RIGHT_ARM = 2
        const val LEFT_LEG = 3
        const val RIGHT_LEG = 4
        const val GROUPS = 5

        /** Poses and moves measured once; a session comes back to the same few. */
        private const val CACHED_POSES = 48
        private const val TRAIL_POINTS = 9

        private fun <K, V> lru(size: Int): MutableMap<K, V> = object : LinkedHashMap<K, V>(size, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>) = this.size > size
        }

        /** The mannequin's arms are longer than the guide's, so it is drawn a little smaller to stay in frame. */
        /** The figure is drawn this much smaller than the flat one it replaces. */
        const val FIT = 0.9f

        /** Natural studio 3/4 angles (degrees) so every standing & floor move shows crisp 3D depth. */
        private const val STUDIO_STANDING_YAW_DEG = 13f
        private const val STUDIO_STANDING_PITCH_DEG = 5f
        private const val STUDIO_SIDE_YAW_DEG = 76f
        private const val STUDIO_FLOOR_PITCH_DEG = 7f

        /** Half the width of the shadow under a standing figure, in trunk lengths. */
        private const val SHADOW_HALF_WIDTH = 0.92f

        /** Parts of the figure up to this high above the floor, in trunk lengths, rest on it and cast the shadow. */
        private const val CONTACT_HEIGHT = 0.13f

        /** A close-up fits one rest hand's width into this share of its box; two hands get [BOTH_HANDS_SPAN] times the room. */
        private const val HAND_FILL = 0.62f
        private const val BOTH_HANDS_SPAN = 1.35f

        /** How brightly the body behind the hands is drawn in a hand demonstration, so the hands stand out. */
        private const val BEHIND_HANDS = 0.36f
        private val HAND_TONES = IntArray(GROUPS) { Studio.FIGURE }

        private const val SHORTS_COLOR = 0xFF262B36.toInt()

        /** How much of a judged limb's colour is its form status. */
        private const val FORM_TINT = 0.5f

        /** Bare muscle in the full anatomy view. */
        private const val ECORCHE_MUSCLE = 0xFFB0302E.toInt()

        /** The working-muscle red in the full anatomy view, warmer against its dark muscle. */
        private const val ECORCHE_PRIMARY = 0xFFFF6226.toInt()

        /** How red the hands get in their own close-up, next to the forearms. */
        private const val HAND_LOAD = 0.55f

        /** A rolled towel. */
        private const val ROLL_SIDE = 0xFF7C8798.toInt()
        private const val ROLL_END = 0xFFA3AEBE.toInt()
        private val ROLL_TURNS = floatArrayOf(0.62f, 0.30f)

        /** How strongly a muscle under the clothes shows through them. */
        private const val CLOTH_SHOW_THROUGH = 0.92f
        /** A block's sides, each wound to face outward, with its shade: toward the figure, right, left, top, away. */
        private val PROP_FACES = listOf(
            intArrayOf(1, 0, 2, 3) to 0xFF3A4352.toInt(),
            intArrayOf(5, 1, 3, 7) to 0xFF2C3340.toInt(),
            intArrayOf(0, 4, 6, 2) to 0xFF2C3340.toInt(),
            intArrayOf(2, 6, 7, 3) to 0xFF4A5567.toInt(),
            intArrayOf(4, 5, 7, 6) to 0xFF262C37.toInt(),
        )
        /** How much lighter a pillow or mattress is than a wall. */
        private const val SOFT_LIGHT = 0.28f

        private const val AMBIENT = 0.24f
        private const val DIFFUSE = 0.80f
        private const val FILL_STRENGTH = 0.28f

        // Key light from upper-left front (normalized).
        private const val KEY_X = -0.382f
        private const val KEY_Y = 0.703f
        private const val KEY_Z = 0.600f

        // Cool fill bounce from opposite right-front (normalized).
        private const val FILL_X = 0.744f
        private const val FILL_Y = 0.336f
        private const val FILL_Z = 0.576f

        /** How much nearer hair counts when triangles are sorted: three corners at 2 cm. */
        private const val HAIR_LIFT = 0.06f

        /** How bright the edges facing away are drawn without a GPU. */
        private const val FLAT_RIM = 0.24f

        /** Canvas units added round the figure's box, so its anti-aliased edge is not cut. */
        private const val EDGE_PAD = 2f

        private const val TRIANGLE_BITS = 20
        private const val TRIANGLE_MASK = (1L shl TRIANGLE_BITS) - 1
        private const val MAX_DEPTH_KEY = (1L shl 40) - 1
        private const val DEPTH_OFFSET = 100f
        private const val DEPTH_SCALE = 10_000f

        /** Screen-left limbs are the figure's right side (_r bones), since it faces the viewer. */
        fun groupOf(bone: String): Int {
            val arm = bone.startsWith("upperarm") || bone.startsWith("lowerarm") || bone.startsWith("hand") ||
                listOf("thumb", "index", "middle", "ring", "pinky").any { bone.startsWith(it) }
            val leg = bone.startsWith("thigh") || bone.startsWith("calf") || bone.startsWith("foot") || bone.startsWith("ball")
            val screenLeft = bone.endsWith("_r")
            return when {
                arm && screenLeft -> LEFT_ARM
                arm -> RIGHT_ARM
                leg && screenLeft -> LEFT_LEG
                leg -> RIGHT_LEG
                else -> TORSO
            }
        }
    }
}
