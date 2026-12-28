package com.activetrainer.game.figure

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** One coach's pictures, in the order of [FigureGl]'s textures, and the shaders. */
internal class FigureLook(val pictures: List<Bitmap>, val shaders: Map<String, String>) {
    companion object {
        const val FOLDER = "figure"

        /** Skin colour, skin relief and shine; hair, eyes, brows and lashes; shirt and shoes, and their relief. */
        private val PICTURES = listOf("skin", "skin_normal", "parts", "wear", "wear_normal")
        private val SHADERS = listOf("figure.vert", "figure.frag", "shadow.vert", "shadow.frag")

        /** Throws when anything is missing or cannot be read. */
        fun read(assets: AssetManager, coach: String): FigureLook {
            // Transparent parts keep their colour under the alpha, so their soft edges do not darken.
            val options = BitmapFactory.Options().apply {
                inPremultiplied = false
                inScaled = false
            }
            fun picture(name: String): Bitmap = assets.open("$FOLDER/$coach/$name.webp").use {
                checkNotNull(BitmapFactory.decodeStream(it, null, options)) { "$coach/$name is not a picture" }
            }
            return FigureLook(
                PICTURES.map(::picture),
                SHADERS.associateWith { name -> assets.open("$FOLDER/$name").use { it.readBytes().decodeToString() } },
            )
        }
    }
}

/**
 * Renders the skinned figure off screen with OpenGL ES 3: a photographed skin with its fine relief, light that spreads
 * under it, soft shadows the body casts on itself, see-through hair and 4x multisampled edges. The result is read back
 * into a bitmap that the caller draws on its [android.graphics.Canvas], so the figure stays part of the ordinary view
 * drawing. The shaders are assets, shared with the tools that preview the figure on a computer.
 *
 * The caller still does the skinning: each vertex arrives in camera space. Not thread-safe: use from one thread.
 */
internal class FigureGl private constructor(
    private val display: EGLDisplay,
    private val context: EGLContext,
    private val surface: EGLSurface,
    look: FigureLook,
) {
    private lateinit var solidShading: Shading
    private lateinit var hairShading: Shading
    private var uEdges = 0
    private var shadowProgram = 0
    private var uCasterFrom = 0
    private var shadowFbo = 0
    private val shadowFrom = FloatArray(16)

    /** One for each name of [SAMPLERS]. */
    private val textures = IntArray(SAMPLERS.size)
    private var samples = 0

    /** The coach in each outfit drawn so far. */
    private val meshes = IdentityHashMap<FigureAsset, Mesh>()

    /** A second mesh drawn with the figure, such as a table, sent whole each time. */
    private var propVao = 0
    private var propVbo = 0
    private var propIbo = 0
    private var propData: FloatBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** The buffers of one outfit. Made with the context current. */
    private inner class Mesh(asset: FigureAsset) {
        private val vertexCount = asset.vertexCount
        val solidCount = asset.indices.size
        val hairCount = asset.hairIndices.size
        val vao: Int
        private val vbo: Int
        private val vertexData: FloatBuffer = ByteBuffer.allocateDirect(vertexCount * FLOATS_PER_VERTEX * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        private val vertexArray = FloatArray(vertexCount * FLOATS_PER_VERTEX).also { a ->
            // What never changes from frame to frame.
            for (v in 0 until vertexCount) {
                val o = v * FLOATS_PER_VERTEX
                a[o + UV] = asset.uv[v * 2]
                a[o + UV + 1] = asset.uv[v * 2 + 1]
                a[o + KIND] = asset.material[v].toFloat()
            }
        }

        init {
            val ids = IntArray(2)
            GLES30.glGenBuffers(2, ids, 0)
            vbo = ids[0]
            val va = IntArray(1)
            GLES30.glGenVertexArrays(1, va, 0)
            vao = va[0]
            layOut(vao, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexCount * FLOATS_PER_VERTEX * 4, null, GLES30.GL_DYNAMIC_DRAW)
            val indices = asset.indices + asset.hairIndices
            val indexBuffer = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            indexBuffer.put(indices).position(0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, indexBuffer, GLES30.GL_STATIC_DRAW)
            GLES30.glBindVertexArray(0)
        }

        /** Sends this frame's figure, and leaves its vertex array bound. */
        fun send(view: FloatArray, normal: FloatArray, tint: FloatArray, open: FloatArray, glow: FloatArray) {
            val arr = vertexArray
            val n = vertexCount
            var o = 0
            var v3 = 0
            var v4 = 0
            for (v in 0 until n) {
                arr[o] = view[v3]
                arr[o + 1] = view[v3 + 1]
                arr[o + 2] = view[v3 + 2]
                arr[o + 3] = normal[v3]
                arr[o + 4] = normal[v3 + 1]
                arr[o + 5] = normal[v3 + 2]
                arr[o + TINT] = tint[v4]
                arr[o + TINT + 1] = tint[v4 + 1]
                arr[o + TINT + 2] = tint[v4 + 2]
                arr[o + TINT + 3] = tint[v4 + 3]
                arr[o + OPEN] = open[v]
                arr[o + OPEN + 1] = glow[v]
                o += FLOATS_PER_VERTEX
                v3 += 3
                v4 += 4
            }
            vertexData.position(0)
            vertexData.put(arr).position(0)
            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, n * FLOATS_PER_VERTEX * 4, vertexData)
        }
    }

    private var msaaFbo = 0
    private var msaaColor = 0
    private var msaaDepth = 0
    private var resolveFbo = 0
    private var resolveColor = 0
    private var targetWidth = 0
    private var targetHeight = 0
    private var pixels: ByteBuffer = ByteBuffer.allocateDirect(4)

    /**
     * One bitmap per figure drawn in the current frame. A hardware canvas only records each bitmap and reads it after
     * the frame, so a bitmap is never redrawn within the frame that used it.
     */
    private val pool = ArrayList<Bitmap>()
    private var used = 0

    init {
        withContext {
            shadowProgram = link(look.shaders.getValue("shadow.vert"), look.shaders.getValue("shadow.frag"))
            uCasterFrom = GLES30.glGetUniformLocation(shadowProgram, "uShadowFrom")
            solidShading = Shading(look, "")
            hairShading = Shading(look, "#define STRANDS\n")
            uEdges = GLES30.glGetUniformLocation(hairShading.program, "uEdges")
            GLES30.glGenTextures(textures.size, textures, 0)
            look.pictures.zip(PICTURE_UNITS) { picture, unit -> paint(textures[unit], picture) }
            setUpShadow()
            val ids = IntArray(2)
            GLES30.glGenBuffers(2, ids, 0)
            propVbo = ids[0]
            propIbo = ids[1]
            val va = IntArray(1)
            GLES30.glGenVertexArrays(1, va, 0)
            propVao = va[0]
            layOut(propVao, propVbo)
            GLES30.glBindVertexArray(0)
            val maxSamples = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, maxSamples, 0)
            samples = min(MSAA_SAMPLES, maxSamples[0]).coerceAtLeast(0)
            checkError("set up")
        }
    }

    /** The figure's shader made for one of its passes by [define], and where its settings go. */
    private class Shading(look: FigureLook, define: String) {
        val program = link(
            look.shaders.getValue("figure.vert"),
            look.shaders.getValue("figure.frag").replaceFirst("\n", "\n$define"),
        )
        private val uLens = GLES30.glGetUniformLocation(program, "uLens")
        private val uRect = GLES30.glGetUniformLocation(program, "uRect")
        private val uDepthRange = GLES30.glGetUniformLocation(program, "uDepthRange")
        private val uShadowFrom = GLES30.glGetUniformLocation(program, "uShadowFrom")
        private val uShadowTexel = GLES30.glGetUniformLocation(program, "uShadowTexel")

        init {
            GLES30.glUseProgram(program)
            for ((unit, name) in SAMPLERS.withIndex()) {
                GLES30.glUniform1i(GLES30.glGetUniformLocation(program, name), unit)
            }
        }

        fun use(lens: Lens, rect: FloatArray, shadowFrom: FloatArray) {
            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(uShadowFrom, 1, false, shadowFrom, 0)
            GLES30.glUniform1f(uShadowTexel, 1f / SHADOW_SIZE)
            GLES30.glUniform3f(uLens, lens.x, lens.y, lens.scale)
            GLES30.glUniform4fv(uRect, 1, rect, 0)
            GLES30.glUniform1f(uDepthRange, DEPTH_RANGE)
        }
    }

    /** Puts [picture] into [texture], with smaller copies for a figure drawn small. */
    private fun paint(texture: Int, picture: Bitmap) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        if (GLES30.glGetString(GLES30.GL_EXTENSIONS)?.contains("GL_EXT_texture_filter_anisotropic") == true) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT, ANISOTROPY)
        }
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, picture, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
    }

    private fun setUpShadow() {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[SHADOW])
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_DEPTH_COMPONENT24, SHADOW_SIZE, SHADOW_SIZE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_COMPARE_REF_TO_TEXTURE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_FUNC, GLES30.GL_LEQUAL)
        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        shadowFbo = fbo[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, textures[SHADOW], 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "shadow framebuffer incomplete: 0x${Integer.toHexString(status)}" }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /** Fits the key light's view, column-major into [shadowFrom], round the figure at [view]. */
    private fun aimShadow(view: FloatArray) {
        val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (axis in 0..2) {
            val a = LIGHT_AXES[axis]
            for (v in view.indices step 3) {
                val at = view[v] * a.x + view[v + 1] * a.y + view[v + 2] * a.z
                if (at < lo[axis]) lo[axis] = at
                if (at > hi[axis]) hi[axis] = at
            }
        }
        shadowFrom.fill(0f)
        for (axis in 0..2) {
            val from = lo[axis] - SHADOW_MARGIN
            val to = hi[axis] + SHADOW_MARGIN
            val k = 2f / (to - from)
            val a = LIGHT_AXES[axis]
            shadowFrom[axis] = a.x * k
            shadowFrom[4 + axis] = a.y * k
            shadowFrom[8 + axis] = a.z * k
            shadowFrom[12 + axis] = -(from + to) / (to - from)
        }
        shadowFrom[15] = 1f
    }

    /** Binds [vertexArray] and describes the vertex layout of [buffer] to it; both stay bound. */
    private fun layOut(vertexArray: Int, buffer: Int) {
        GLES30.glBindVertexArray(vertexArray)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffer)
        val stride = FLOATS_PER_VERTEX * 4
        var offset = 0
        for ((location, size) in listOf(0 to 3, 1 to 3, 2 to 2, 3 to 4, 4 to 3)) {
            GLES30.glEnableVertexAttribArray(location)
            GLES30.glVertexAttribPointer(location, size, GLES30.GL_FLOAT, false, stride, offset)
            offset += size * 4
        }
    }

    /**
     * Something the figure uses, drawn with it so each hides the other where it should. [vertices] holds, for each
     * vertex, what the figure's own do: see [FLOATS_PER_VERTEX].
     */
    class Prop(val vertices: FloatArray, val indices: ShortArray)

    private fun drawProp(prop: Prop) {
        if (propData.capacity() < prop.vertices.size) {
            propData = ByteBuffer.allocateDirect(prop.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        }
        propData.position(0)
        propData.put(prop.vertices).position(0)
        val order = ByteBuffer.allocateDirect(prop.indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        order.put(prop.indices).position(0)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(propVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, propVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, prop.vertices.size * 4, propData, GLES30.GL_STREAM_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, propIbo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, prop.indices.size * 2, order, GLES30.GL_STREAM_DRAW)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, prop.indices.size, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
    }

    /** Where camera space lands on the canvas: ([x] + x * [scale], [y] - y * [scale]). */
    class Lens(val x: Float, val y: Float, val scale: Float)

    /**
     * Draws [asset] into a bitmap covering [left], [top], [width] x [height] canvas units at [pixelsPerUnit], and
     * returns it with the part that holds the picture; null when the box is empty.
     *
     * [view] holds each vertex's camera-space position (z toward the camera) and [normal] its camera-space normal.
     * [tint] is the colour (0..1) laid over its picture and the share of the picture left, [open] its openness to the
     * room and [glow] the light it gives of its own.
     */
    fun render(
        asset: FigureAsset,
        view: FloatArray,
        normal: FloatArray,
        tint: FloatArray,
        open: FloatArray,
        glow: FloatArray,
        lens: Lens,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        pixelsPerUnit: Float,
        prop: Prop? = null,
        target: Bitmap? = null,
    ): Rendered? {
        if (width <= 0f || height <= 0f) return null
        val scale = min(pixelsPerUnit, sqrt(MAX_PIXELS / (width * height)))
        val pw = ceil(width * scale).toInt().coerceIn(1, MAX_SIDE)
        val ph = ceil(height * scale).toInt().coerceIn(1, MAX_SIDE)

        aimShadow(view)

        val bitmap = if (target != null && !target.isRecycled && target.width > pw && target.height > ph) {
            target
        } else {
            nextBitmap(pw, ph)
        }
        withContext {
            ensureTarget(pw, ph)
            val mesh = meshes.getOrPut(asset) { Mesh(asset) }
            mesh.send(view, normal, tint, open, glow)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glDepthMask(true)
            GLES30.glClearDepthf(1f)

            // What the key light sees: everything else is in shadow.
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, SHADOW_SIZE, SHADOW_SIZE)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glUseProgram(shadowProgram)
            GLES30.glUniformMatrix4fv(uCasterFrom, 1, false, shadowFrom, 0)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.solidCount, GLES30.GL_UNSIGNED_SHORT, 0)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (samples > 0) msaaFbo else resolveFbo)
            GLES30.glViewport(0, 0, pw, ph)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            // Canvas Y points down and is not flipped on the way to the framebuffer, so front faces wind clockwise.
            GLES30.glFrontFace(GLES30.GL_CW)
            GLES30.glCullFace(GLES30.GL_BACK)

            for (unit in textures.indices) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[unit])
            }
            // The part of the canvas the framebuffer covers, at whole pixels.
            val rect = floatArrayOf(left, top, pw / scale, ph / scale)
            solidShading.use(lens, rect, shadowFrom)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.solidCount, GLES30.GL_UNSIGNED_SHORT, 0)
            prop?.let(::drawProp)

            // Hair is thin sheets seen from both sides: first where it is dense, then its soft edges over that.
            GLES30.glBindVertexArray(mesh.vao)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            hairShading.use(lens, rect, shadowFrom)
            GLES30.glUniform1i(uEdges, 0)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.hairCount, GLES30.GL_UNSIGNED_SHORT, mesh.solidCount * 2)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            GLES30.glUniform1i(uEdges, 1)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.hairCount, GLES30.GL_UNSIGNED_SHORT, mesh.solidCount * 2)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glBindVertexArray(0)

            // The picture plus one cleared row and column: the bitmap is drawn filtered, so its edge samples them.
            val readW = min(pw + 1, bitmap.width)
            val readH = min(ph + 1, bitmap.height)
            if (samples > 0) {
                // The depth, and then the samples, are done with: kept in the tiles, they never go out to memory.
                GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, DEPTH_ONLY, 0)
                GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
                GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, resolveFbo)
                GLES30.glBlitFramebuffer(0, 0, readW, readH, 0, 0, readW, readH, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
                GLES30.glInvalidateFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 1, COLOUR_ONLY, 0)
            }
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, resolveFbo)
            // Rows land straight in the bitmap's memory: same width, top row first (canvas top is framebuffer row 0).
            GLES30.glPixelStorei(GLES30.GL_PACK_ROW_LENGTH, bitmap.width)
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 4)
            val need = bitmap.width * bitmap.height * 4
            if (pixels.capacity() < need) pixels = ByteBuffer.allocateDirect(need).order(ByteOrder.nativeOrder())
            pixels.position(0)
            GLES30.glReadPixels(0, 0, readW, readH, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            GLES30.glPixelStorei(GLES30.GL_PACK_ROW_LENGTH, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            checkError("draw")
        }
        pixels.position(0)
        pixels.limit(bitmap.width * bitmap.height * 4)
        bitmap.copyPixelsFromBuffer(pixels)
        pixels.limit(pixels.capacity())
        return Rendered(bitmap, pw, ph, left, top, pw / scale, ph / scale)
    }

    /** A rendered picture: the [bitmap]'s top-left [pixelWidth] x [pixelHeight] covers the canvas box given. */
    class Rendered(
        val bitmap: Bitmap,
        val pixelWidth: Int,
        val pixelHeight: Int,
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
    )

    fun release() {
        if (EGL14.eglGetCurrentContext() == context) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        }
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        pool.clear()
    }

    /** Starts a new frame: every pooled bitmap may be drawn into again. */
    fun beginFrame() {
        used = 0
    }

    /** Allocates or reuses a bitmap large enough for [width] x [height] plus the 1px transparent border. */
    fun allocateBitmap(width: Int, height: Int, previous: Bitmap?): Bitmap {
        if (previous != null && !previous.isRecycled && previous.width > width && previous.height > height) {
            return previous
        }
        return Bitmap.createBitmap(
            roundUp(max(width + 1, previous?.width ?: 0)),
            roundUp(max(height + 1, previous?.height ?: 0)),
            Bitmap.Config.ARGB_8888,
        )
    }

    private fun nextBitmap(width: Int, height: Int): Bitmap {
        val slot = used++
        val current = pool.getOrNull(slot)
        if (current != null && current.width > width && current.height > height) {
            return current
        }
        // A replaced bitmap is left to the garbage collector: the last frame's drawing may still hold it.
        // Rounded up so a figure that moves a little keeps its bitmap.
        val made = Bitmap.createBitmap(roundUp(max(width + 1, current?.width ?: 0)), roundUp(max(height + 1, current?.height ?: 0)), Bitmap.Config.ARGB_8888)
        if (current == null) pool.add(made) else pool[slot] = made
        return made
    }

    private fun ensureTarget(width: Int, height: Int) {
        if (width < targetWidth && height < targetHeight) return
        deleteTarget()
        targetWidth = roundUp(max(width + 1, targetWidth))
        targetHeight = roundUp(max(height + 1, targetHeight))
        val fbos = IntArray(2)
        GLES30.glGenFramebuffers(2, fbos, 0)
        msaaFbo = fbos[0]
        resolveFbo = fbos[1]
        val rbs = IntArray(3)
        GLES30.glGenRenderbuffers(3, rbs, 0)
        msaaColor = rbs[0]
        msaaDepth = rbs[1]
        resolveColor = rbs[2]

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, resolveColor)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, targetWidth, targetHeight)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, resolveFbo)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, resolveColor)

        if (samples > 0) {
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaColor)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_RGBA8, targetWidth, targetHeight)
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaDepth)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_DEPTH_COMPONENT24, targetWidth, targetHeight)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaFbo)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, msaaColor)
        } else {
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaDepth)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, targetWidth, targetHeight)
        }
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, msaaDepth)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "framebuffer incomplete: 0x${Integer.toHexString(status)}" }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun deleteTarget() {
        if (msaaFbo == 0) return
        GLES30.glDeleteFramebuffers(2, intArrayOf(msaaFbo, resolveFbo), 0)
        GLES30.glDeleteRenderbuffers(3, intArrayOf(msaaColor, msaaDepth, resolveColor), 0)
        msaaFbo = 0
    }

    /** Runs [block] with our context current, then puts back whatever context the thread had. */
    private inline fun withContext(block: () -> Unit) {
        val prevContext = EGL14.eglGetCurrentContext()
        val prevDisplay = EGL14.eglGetCurrentDisplay()
        val prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        try {
            block()
        } finally {
            if (prevContext != EGL14.EGL_NO_CONTEXT && prevDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(prevDisplay, prevDraw, prevRead, prevContext)
            } else {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
        }
    }

    companion object {
        /**
         * Camera-space position; its normal; texture coordinate; the colour laid over the picture and the share of the
         * picture left; openness to the room, glow, and the kind of surface ([FigureAsset.material], or [PLAIN]).
         */
        const val FLOATS_PER_VERTEX = 15
        const val UV = 6
        const val TINT = 8
        const val OPEN = 12
        const val KIND = 14
        const val PLAIN = 6f

        private val DEPTH_ONLY = intArrayOf(GLES30.GL_DEPTH_ATTACHMENT)
        private val COLOUR_ONLY = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0)

        private const val ANISOTROPY = 4f

        /** The figure's textures as figure.frag names them, by texture unit; and the units of a look's pictures, in order. */
        private val SAMPLERS = listOf("uSkin", "uSkinNormal", "uParts", "uShadow", "uWear", "uWearNormal")
        private val PICTURE_UNITS = listOf(0, 1, 2, 4, 5)
        private const val SHADOW = 3
        private const val SHADOW_SIZE = 512

        /** Metres kept clear round the figure in the light's view. */
        private const val SHADOW_MARGIN = 0.02f

        /** Across, up and away along the key light (KEY in figure.frag) in camera space. */
        private val LIGHT_AXES = run {
            val light = Vec3(-0.420f, 0.640f, 0.643f).normalized()
            val across = Vec3(0f, 1f, 0f).cross(light).normalized()
            arrayOf(across, light.cross(across), light * -1f)
        }
        private const val MSAA_SAMPLES = 4

        /** The largest picture made, in pixels, and the longest side. */
        private const val MAX_PIXELS = 1_600_000f
        private const val MAX_SIDE = 2048

        /** Camera-space depth, in metres either side of the hips, that the depth buffer spans. */
        private const val DEPTH_RANGE = 3f

        private fun roundUp(n: Int) = ((n + 63) / 64) * 64

        private fun sqrt(x: Float) = kotlin.math.sqrt(x)

        /** Sets up a context on its own small off-screen surface; throws when the device cannot. */
        fun create(look: FigureLook): FigureGl {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            check(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no OpenGL ES 3 config" }
            val config = configs[0]!!
            val context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
            )
            check(context != null && context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
            val surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            check(surface != null && surface != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed" }
            return try {
                FigureGl(display, context, surface, look)
            } catch (e: RuntimeException) {
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
                throw e
            }
        }

        private const val EGL_OPENGL_ES3_BIT = 0x40

        private fun checkError(step: String) {
            val error = GLES30.glGetError()
            check(error == GLES30.GL_NO_ERROR) { "GL error 0x${Integer.toHexString(error)} during $step" }
        }

        private fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader did not compile: ${GLES30.glGetShaderInfoLog(shader)}" }
            return shader
        }

        private fun link(vertex: String, fragment: String): Int {
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, compile(GLES30.GL_VERTEX_SHADER, vertex))
            GLES30.glAttachShader(program, compile(GLES30.GL_FRAGMENT_SHADER, fragment))
            GLES30.glLinkProgram(program)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "shader program did not link: ${GLES30.glGetProgramInfoLog(program)}" }
            return program
        }
    }
}
