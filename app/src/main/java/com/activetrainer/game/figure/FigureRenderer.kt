package com.activetrainer.game.figure

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import com.activetrainer.game.motion.PoseGuide
import kotlin.math.max
import kotlin.math.min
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
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val skin = FloatArray(skeleton.boneCount * 16)
    private val world = FloatArray(vertexCount * 3)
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

    /** Draws [guide] standing on the floor, so squats and seated poses sink rather than lift their feet. */
    fun drawGuide(canvas: Canvas, guide: PoseGuide, x: Float, y: Float, scale: Float, tones: IntArray) {
        FigurePoser.fromGuide(skeleton, guide, pose)
        render(canvas, x, y, scale, tones, grounded = true)
    }

    /** Plays [clip] as captured, jumps included. */
    fun drawClip(canvas: Canvas, clip: FigureClip, timeMs: Float, x: Float, y: Float, scale: Float, tones: IntArray) {
        FigurePoser.fromClip(skeleton, clip, timeMs, pose)
        render(canvas, x, y, scale, tones, grounded = false)
    }

    private fun render(canvas: Canvas, x: Float, y: Float, scale: Float, tones: IntArray, grounded: Boolean) {
        skinVertices()
        var lowest = Float.MAX_VALUE
        for (v in 0 until vertexCount) lowest = min(lowest, world[v * 3 + 1])
        val lift = if (grounded) restFloor - lowest else 0f
        lowest += lift
        val k = scale * FIT / skeleton.torsoLength
        val hip = skeleton.restHipCentre
        for (v in 0 until vertexCount) {
            screen[v * 2] = x + (world[v * 3] - hip.x) * k
            screen[v * 2 + 1] = y - (world[v * 3 + 1] + lift - hip.y) * k
            val group = group[v]
            val base = if (asset.ring[v]) ColorUtils.blendARGB(tones[group], RING_SHADE, 0.5f) else tones[group]
            val l = light[v]
            val glow = rim[v] * 255f
            colors[v] = Color.rgb(
                min(255f, Color.red(base) * l + glow).toInt(),
                min(255f, Color.green(base) * l + glow).toInt(),
                min(255f, Color.blue(base) * l + glow).toInt(),
            )
        }

        // A soft contact shadow under the feet.
        val floorY = y - (lowest - hip.y) * k
        canvas.withTranslation(x, floorY) {
            scale(skeleton.torsoLength * k * 0.9f, skeleton.torsoLength * k * 0.14f)
            drawCircle(0f, 0f, 1f, shadowPaint)
        }

        var count = 0
        val indices = asset.indices
        for (t in 0 until triangleCount) {
            val a = indices[t * 3].toInt() and 0xFFFF
            val b = indices[t * 3 + 1].toInt() and 0xFFFF
            val c = indices[t * 3 + 2].toInt() and 0xFFFF
            val ax = world[a * 3]
            val ay = world[a * 3 + 1]
            val facing = (world[b * 3] - ax) * (world[c * 3 + 1] - ay) - (world[b * 3 + 1] - ay) * (world[c * 3] - ax)
            if (facing <= 0f) continue
            val depth = world[a * 3 + 2] + world[b * 3 + 2] + world[c * 3 + 2]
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
            nx *= inv
            ny *= inv
            nz *= inv
            val diffuse = max(0f, nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z)
            light[v] = AMBIENT + DIFFUSE * diffuse
            val edge = 1f - max(0f, nz)
            rim[v] = edge * edge * edge * RIM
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
