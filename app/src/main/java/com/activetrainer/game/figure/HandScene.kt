package com.activetrainer.game.figure

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.activetrainer.game.motion.HandCamera
import com.activetrainer.game.motion.HandDemo
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Turns a point of the figure's space the way [camera] looks at it: yaw about the vertical, then pitch, about the hips. */
internal class HandView(skeleton: FigureSkeleton, camera: HandCamera) {
    private val pivotY = skeleton.restHipCentre.y
    private val yaw = Math.toRadians(camera.yaw.toDouble())
    private val pitch = Math.toRadians(camera.pitch.toDouble())
    private val cy = cos(yaw).toFloat()
    private val sy = sin(yaw).toFloat()
    private val cp = cos(pitch).toFloat()
    private val sp = sin(pitch).toFloat()

    fun turn(v: Vec3): Vec3 {
        val x = v.x * cy + v.z * sy
        val z = -v.x * sy + v.z * cy
        return Vec3(x, v.y * cp - z * sp, v.y * sp + z * cp)
    }

    fun place(p: Vec3): Vec3 {
        val v = turn(Vec3(p.x, p.y - pivotY, p.z))
        return Vec3(v.x, v.y + pivotY, v.z)
    }
}

/** Maps camera-space metres onto the canvas. */
internal class HandLens(private val cx: Float, private val cy: Float, private val ox: Float, private val oy: Float, val scale: Float) {
    fun x(viewX: Float) = cx + (viewX - ox) * scale
    fun y(viewY: Float) = cy - (viewY - oy) * scale
}

/** The part of the view, in camera-space metres, that every pose of a hand demonstration stays inside. */
internal data class HandFrameBox(val left: Float, val bottom: Float, val right: Float, val top: Float) {
    /** The lens that fits this whole box, centred, into a canvas box. */
    fun lens(boxLeft: Float, boxTop: Float, boxRight: Float, boxBottom: Float): HandLens {
        val scale = min((boxRight - boxLeft) / (right - left), (boxBottom - boxTop) / (top - bottom))
        return HandLens((boxLeft + boxRight) / 2f, (boxTop + boxBottom) / 2f, (left + right) / 2f, (bottom + top) / 2f, scale)
    }
}

/** Works out, once per demonstration, the box its hands need. */
internal class HandFraming(private val skeleton: FigureSkeleton) {
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val boxes = HashMap<HandDemo, HandFrameBox>()

    fun of(demo: HandDemo): HandFrameBox = boxes.getOrPut(demo) { measure(demo) }

    private fun measure(demo: HandDemo): HandFrameBox {
        val view = HandView(skeleton, demo.camera)
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        for (guide in demo.poses) {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            for (side in 0..1) for (bone in listOf(skeleton.hand[side]) + skeleton.fingers[side].flatMap { it.asList() }) {
                val p = view.place(Mat4.translation(globals, bone * 16))
                x0 = min(x0, p.x)
                x1 = max(x1, p.x)
                y0 = min(y0, p.y)
                y1 = max(y1, p.y)
            }
        }
        return HandFrameBox(x0 - SIDE_MARGIN, y0 - BOTTOM_MARGIN, x1 + SIDE_MARGIN, y1 + TOP_MARGIN)
    }

    private companion object {
        /** Metres kept clear round the hands' joints: their flesh, a little air, and room above for the arrows. */
        const val SIDE_MARGIN = 0.035f
        const val BOTTOM_MARGIN = 0.03f
        const val TOP_MARGIN = 0.045f
    }
}

/** Where each hand's knuckles are on the canvas (screen-left hand first), and how many pixels a metre is there. */
internal class HandAnchors(val x: FloatArray, val y: FloatArray, val scale: Float) {
    companion object {
        fun of(skeleton: FigureSkeleton, globals: FloatArray, camera: HandCamera, lens: HandLens): HandAnchors {
            val view = HandView(skeleton, camera)
            val x = FloatArray(2)
            val y = FloatArray(2)
            for (side in 0..1) {
                var centre = Vec3.ZERO
                for (finger in 0 until 4) centre += Mat4.translation(globals, skeleton.fingers[side][finger][0] * 16) * 0.25f
                val p = view.place(centre)
                x[side] = lens.x(p.x)
                y[side] = lens.y(p.y)
            }
            return HandAnchors(x, y, lens.scale)
        }
    }
}

/** The table top the hands work on, with the soft shadow they cast on it. */
internal class HandTable(private val skeleton: FigureSkeleton) {
    private val vertices = FloatArray(COLUMNS * ROWS * FigureGl.FLOATS_PER_VERTEX)
    private val indices = ShortArray((COLUMNS - 1) * (ROWS - 1) * 6).also { out ->
        var o = 0
        for (r in 0 until ROWS - 1) for (c in 0 until COLUMNS - 1) {
            val a = r * COLUMNS + c
            for (i in intArrayOf(a, a + 1, a + COLUMNS, a + 1, a + COLUMNS + 1, a + COLUMNS)) out[o++] = i.toShort()
        }
    }

    /** One frame's table top at [height]. */
    class Top(val height: Float, val prop: FigureGl.Prop) {
        /** The table without the GPU: flat shaded triangles under the hands. */
        fun draw(canvas: Canvas, paint: Paint) {
            val v = prop.vertices
            val n = v.size / FigureGl.FLOATS_PER_VERTEX
            val points = FloatArray(n * 2)
            // Sized for every Android release's bounds check on drawVertices colours.
            val colors = IntArray(n * 2)
            for (i in 0 until n) {
                val o = i * FigureGl.FLOATS_PER_VERTEX
                points[i * 2] = v[o]
                points[i * 2 + 1] = v[o + 1]
                val light = v[o + AO] * FLAT_LIGHT * 255f
                colors[i] = Color.rgb((v[o + RED] * light).toInt(), (v[o + RED + 1] * light).toInt(), (v[o + RED + 2] * light).toInt())
            }
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, points.size, points, 0, null, 0, colors, 0, prop.indices, 0, prop.indices.size, paint)
        }
    }

    fun build(height: Float, globals: FloatArray, camera: HandCamera, lens: HandLens): Top {
        val view = HandView(skeleton, camera)
        val up = view.turn(Vec3(0f, 1f, 0f))
        // Everything of the arms that can shade the table: finger joints, and the forearm in steps.
        val casters = ArrayList<Vec3>(64)
        for (side in 0..1) {
            for (finger in skeleton.fingers[side]) for (bone in finger) casters += Mat4.translation(globals, bone * 16)
            val wrist = Mat4.translation(globals, skeleton.hand[side] * 16)
            val elbow = Mat4.translation(globals, skeleton.lowerArm[side] * 16)
            for (i in 0..FOREARM_STEPS) casters += wrist + (elbow - wrist) * (i.toFloat() / FOREARM_STEPS)
        }
        var o = 0
        for (r in 0 until ROWS) for (c in 0 until COLUMNS) {
            val p = Vec3(
                -HALF_WIDTH + 2f * HALF_WIDTH * c / (COLUMNS - 1),
                height,
                BACK_EDGE + (FRONT_EDGE - BACK_EDGE) * r / (ROWS - 1),
            )
            var light = 1f
            for (q in casters) {
                val dx = q.x - p.x
                val dz = q.z - p.z
                val h = max(0f, q.y - height)
                val reach = SHADOW_REACH + h
                val d2 = (dx * dx + dz * dz) / (reach * reach)
                if (d2 < 1f) light *= 1f - SHADOW_DEPTH * (1f - d2) * (1f - d2) * (SHADOW_REACH / reach)
            }
            val seen = view.place(p)
            vertices[o++] = lens.x(seen.x)
            vertices[o++] = lens.y(seen.y)
            vertices[o++] = seen.z
            vertices[o++] = up.x
            vertices[o++] = up.y
            vertices[o++] = up.z
            for (channel in COLOR) vertices[o++] = channel
            vertices[o++] = 0f
            vertices[o++] = 0f
            vertices[o++] = 0f
            vertices[o++] = light
        }
        return Top(height, FigureGl.Prop(vertices, indices))
    }

    private companion object {
        const val COLUMNS = 97
        const val ROWS = 49

        /** The table's reach, in the figure's metres: well past the edges of the view except behind the hands. */
        const val HALF_WIDTH = 0.62f
        const val BACK_EDGE = 0.17f
        const val FRONT_EDGE = 0.76f

        /** Metres a hand resting on the table darkens round itself, and how dark each joint's shadow is. */
        const val SHADOW_REACH = 0.030f
        const val SHADOW_DEPTH = 0.42f
        const val FOREARM_STEPS = 10

        /** Warm grey, a little darker than the hands so they stand out. */
        val COLOR = floatArrayOf(0.36f, 0.33f, 0.31f)

        /** Offsets of the colour and the light in a vertex. */
        const val RED = 6
        const val AO = 12
        const val FLAT_LIGHT = 0.95f
    }
}
