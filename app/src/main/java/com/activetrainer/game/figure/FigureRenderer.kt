package com.activetrainer.game.figure

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import com.activetrainer.game.motion.GuideView
import com.activetrainer.game.motion.PoseGuide
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the skinned 3D mannequin with a plain [Canvas]: the mesh is skinned and lit on the CPU,
 * back faces are dropped, and the rest are drawn back to front with [Canvas.drawVertices].
 * Not thread-safe: draw from the UI thread only.
 */
internal class FigureRenderer(val skeleton: FigureSkeleton) {
    private val asset = skeleton.asset
    private val vertexCount = asset.vertexCount
    private val triangleCount = asset.indices.size / 3
    private val muscleWeights = FigureMuscleWeights(asset)
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val skin = FloatArray(skeleton.boneCount * 16)
    private val world = FloatArray(vertexCount * 3)
    private val normals = FloatArray(vertexCount * 3)

    /** The skinned figure as the camera sees it: turned for a close-up, otherwise as [world]. */
    private val view = FloatArray(vertexCount * 3)
    private val light = FloatArray(vertexCount)
    private val rim = FloatArray(vertexCount)
    private val screen = FloatArray(vertexCount * 2)
    // Sized for every Android release's bounds check on drawVertices colours.
    private val colors = IntArray(vertexCount * 2)
    private val keys = LongArray(triangleCount)
    private val drawIndices = ShortArray(asset.indices.size)
    private val meshPaint = Paint()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, 0x66000000, 0x00000000, Shader.TileMode.CLAMP)
    }

    /** Which limb each vertex belongs to, for colouring it by that limb's form status. */
    private val group: IntArray = IntArray(vertexCount) { v ->
        var best = 0
        for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
        groupOf(asset.bones[asset.joints[v * 4 + best]].name)
    }

    /** The lowest point of the standing figure: the floor. */
    private val restFloor: Float = (0 until vertexCount).minOf { asset.positions[it * 3 + 1] }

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

    /** The guide last skinned, so a close-up of the same pose reuses it. */
    private var skinned: PoseGuide? = null

    /**
     * Draws [guide] standing on the floor, so squats and seated poses sink rather than lift their feet, seen from the
     * side its view asks for.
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
    ) {
        skin(guide)
        var lowest = Float.MAX_VALUE
        for (v in 0 until vertexCount) lowest = min(lowest, world[v * 3 + 1])
        if (yawOverrideDegrees != null) {
            val yaw = Math.toRadians(yawOverrideDegrees.toDouble())
            toView(cos(yaw).toFloat(), sin(yaw).toFloat())
        } else {
            when (guide.view) {
                GuideView.FRONT -> toView(1f, 0f)
                // A quarter turn either way: cos 0, sin +-1.
                GuideView.FACING_RIGHT -> toView(0f, 1f)
                GuideView.FACING_LEFT -> toView(0f, -1f)
            }
        }
        drawFull(canvas, x, y, scale, tones, lift = restFloor - lowest, lowest = restFloor, muscles = muscles, musclePulse = musclePulse, hasFormStatus = hasFormStatus)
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
    ) {
        FigurePoser.fromClip(skeleton, clip, timeMs, pose)
        skinVertices()
        skinned = null
        var lowest = Float.MAX_VALUE
        for (v in 0 until vertexCount) lowest = min(lowest, world[v * 3 + 1])
        toView(1f, 0f)
        drawFull(canvas, x, y, scale, tones, lift = 0f, lowest = lowest, muscles = muscles, musclePulse = musclePulse, hasFormStatus = hasFormStatus)
    }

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
    ) {
        skin(guide)
        val yaw = Math.toRadians(yawDegrees.toDouble())
        toView(cos(yaw).toFloat(), sin(yaw).toFloat())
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
        for (v in 0 until vertexCount) {
            screen[v * 2] = cx + (view[v * 3] - ox) * k
            screen[v * 2 + 1] = cy - (view[v * 3 + 1] - oy) * k
        }
        shade(tones, muscles, musclePulse, hasFormStatus)
        canvas.withClip(left, top, right, bottom) { drawMesh(this) }
    }

    private fun skin(guide: PoseGuide) {
        if (guide == skinned) return
        FigurePoser.fromGuide(skeleton, guide, pose)
        skinVertices()
        skinned = guide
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
        muscles: ExerciseMuscles? = null,
        musclePulse: Float = 0.5f,
        hasFormStatus: Boolean = false,
    ) {
        val k = scale * FIT / skeleton.torsoLength
        val hip = skeleton.restHipCentre
        // The parts resting on the floor, so a figure lying or sitting stretched out casts its shadow along its length.
        val contact = lowest + skeleton.torsoLength * CONTACT_HEIGHT
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        for (v in 0 until vertexCount) {
            screen[v * 2] = x + (view[v * 3] - hip.x) * k
            screen[v * 2 + 1] = y - (view[v * 3 + 1] + lift - hip.y) * k
            if (view[v * 3 + 1] + lift <= contact) {
                left = min(left, screen[v * 2])
                right = max(right, screen[v * 2])
            }
        }
        shade(tones, muscles, musclePulse, hasFormStatus)

        val floorY = y - (lowest - hip.y) * k
        val standing = skeleton.torsoLength * k * SHADOW_HALF_WIDTH
        val stretched = (right - left) / 2f > standing
        canvas.withTranslation(if (stretched) (left + right) / 2f else x, floorY) {
            scale(if (stretched) (right - left) / 2f else standing, skeleton.torsoLength * k * 0.14f)
            drawCircle(0f, 0f, 1f, shadowPaint)
        }
        drawMesh(canvas)
    }

    /** Turns the skinned figure by the yaw whose cosine and sine are given, into [view], lighting it as it now faces. */
    private fun toView(cos: Float, sin: Float) {
        for (v in 0 until vertexCount) {
            val i = v * 3
            val x = world[i]
            val z = world[i + 2]
            view[i] = x * cos + z * sin
            view[i + 1] = world[i + 1]
            view[i + 2] = -x * sin + z * cos
            val nx = normals[i] * cos + normals[i + 2] * sin
            val ny = normals[i + 1]
            val nz = -normals[i] * sin + normals[i + 2] * cos
            val diffuse = max(0f, nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z)
            val edge = 1f - max(0f, nz)
            light[v] = AMBIENT + DIFFUSE * diffuse
            rim[v] = edge * edge * edge * RIM
        }
    }

    private fun shade(tones: IntArray, muscles: ExerciseMuscles?, musclePulse: Float, hasFormStatus: Boolean) {
        val showMuscles = muscles != null
        if (showMuscles) muscleWeights.prepare(muscles)
        val priGain = if (hasFormStatus) 0.66f else (0.78f + 0.16f * musclePulse.coerceIn(0f, 1f))
        val secGain = if (hasFormStatus) 0.42f else 0.58f
        val priArr = muscleWeights.primaryAmount
        val secArr = muscleWeights.secondaryAmount
        for (v in 0 until vertexCount) {
            val group = group[v]
            var base = if (asset.ring[v]) ColorUtils.blendARGB(tones[group], RING_SHADE, 0.5f) else tones[group]
            var muscleLift = 0f
            if (showMuscles) {
                val ringScale = if (asset.ring[v]) 0.55f else 1f
                val sw = secArr[v] * secGain * ringScale
                if (sw > 0.01f) base = ColorUtils.blendARGB(base, ExerciseMuscles.SECONDARY_COLOR, sw)
                val pw = priArr[v] * priGain * ringScale
                if (pw > 0.01f) {
                    base = ColorUtils.blendARGB(base, ExerciseMuscles.PRIMARY_COLOR, pw)
                    muscleLift = pw * 0.11f
                }
            }
            val l = light[v] + muscleLift
            val glow = rim[v] * 255f
            colors[v] = Color.rgb(
                min(255f, Color.red(base) * l + glow).toInt(),
                min(255f, Color.green(base) * l + glow).toInt(),
                min(255f, Color.blue(base) * l + glow).toInt(),
            )
        }
    }

    /** Drops the triangles facing away and draws the rest back to front. */
    private fun drawMesh(canvas: Canvas) {
        var count = 0
        val indices = asset.indices
        for (t in 0 until triangleCount) {
            val a = indices[t * 3].toInt() and 0xFFFF
            val b = indices[t * 3 + 1].toInt() and 0xFFFF
            val c = indices[t * 3 + 2].toInt() and 0xFFFF
            val ax = view[a * 3]
            val ay = view[a * 3 + 1]
            val facing = (view[b * 3] - ax) * (view[c * 3 + 1] - ay) - (view[b * 3 + 1] - ay) * (view[c * 3] - ax)
            if (facing <= 0f) continue
            val depth = view[a * 3 + 2] + view[b * 3 + 2] + view[c * 3 + 2]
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

    private fun skinVertices() {
        skeleton.globals(pose, globals)
        for (b in 0 until skeleton.boneCount) Mat4.multiply(skin, b * 16, globals, b * 16, asset.bones[b].inverseBind, 0)
        val p = asset.positions
        val nrm = asset.normals
        for (v in 0 until vertexCount) {
            var px = 0f
            var py = 0f
            var pz = 0f
            var nx = 0f
            var ny = 0f
            var nz = 0f
            val x = p[v * 3]
            val y = p[v * 3 + 1]
            val z = p[v * 3 + 2]
            val ix = nrm[v * 3]
            val iy = nrm[v * 3 + 1]
            val iz = nrm[v * 3 + 2]
            for (j in 0 until 4) {
                val w = asset.weights[v * 4 + j]
                if (w == 0f) continue
                val m = asset.joints[v * 4 + j] * 16
                px += w * (skin[m] * x + skin[m + 4] * y + skin[m + 8] * z + skin[m + 12])
                py += w * (skin[m + 1] * x + skin[m + 5] * y + skin[m + 9] * z + skin[m + 13])
                pz += w * (skin[m + 2] * x + skin[m + 6] * y + skin[m + 10] * z + skin[m + 14])
                nx += w * (skin[m] * ix + skin[m + 4] * iy + skin[m + 8] * iz)
                ny += w * (skin[m + 1] * ix + skin[m + 5] * iy + skin[m + 9] * iz)
                nz += w * (skin[m + 2] * ix + skin[m + 6] * iy + skin[m + 10] * iz)
            }
            world[v * 3] = px
            world[v * 3 + 1] = py
            world[v * 3 + 2] = pz
            val inv = 1f / max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
            normals[v * 3] = nx * inv
            normals[v * 3 + 1] = ny * inv
            normals[v * 3 + 2] = nz * inv
        }
    }

    companion object {
        const val TORSO = 0
        const val LEFT_ARM = 1
        const val RIGHT_ARM = 2
        const val LEFT_LEG = 3
        const val RIGHT_LEG = 4
        const val GROUPS = 5

        /** The mannequin's arms are longer than the guide's, so it is drawn a little smaller to stay in frame. */
        private const val FIT = 0.9f

        /** Half the width of the shadow under a standing figure, in trunk lengths. */
        private const val SHADOW_HALF_WIDTH = 0.9f

        /** Parts of the figure up to this high above the floor, in trunk lengths, rest on it and cast the shadow. */
        private const val CONTACT_HEIGHT = 0.12f

        /** A close-up fits one rest hand's width into this share of its box; two hands get [BOTH_HANDS_SPAN] times the room. */
        private const val HAND_FILL = 0.62f
        private const val BOTH_HANDS_SPAN = 1.35f

        private const val RING_SHADE = 0xFF1E293B.toInt()
        private const val AMBIENT = 0.42f
        private const val DIFFUSE = 0.62f
        private const val RIM = 0.22f

        // Key light from the upper left, in front of the figure.
        private const val LIGHT_X = -0.42f
        private const val LIGHT_Y = 0.62f
        private const val LIGHT_Z = 0.66f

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
