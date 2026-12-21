package com.activetrainer.game.figure

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Renders the skinned figure off screen with OpenGL ES 3: a depth buffer instead of sorted triangles, lighting worked
 * out for every pixel from the interpolated normal, and 4x multisampled edges. The result is read back into a bitmap
 * that the caller draws on its [android.graphics.Canvas], so the figure stays part of the ordinary view drawing.
 *
 * The caller still does the skinning and the projection: each vertex arrives with its screen position, its depth
 * toward the camera, its normal in camera space and its unlit material. Not thread-safe: use from one thread.
 */
internal class FigureGl private constructor(
    private val display: EGLDisplay,
    private val context: EGLContext,
    private val surface: EGLSurface,
    indices: ShortArray,
    private val vertexCount: Int,
) {
    private var program = 0
    private var uRect = 0
    private var uDepthRange = 0
    private var vbo = 0
    private var ibo = 0
    private var vao = 0
    private val indexCount = indices.size
    private var samples = 0

    /** A second mesh drawn with the figure, such as a table, sent whole each time. */
    private var propVao = 0
    private var propVbo = 0
    private var propIbo = 0
    private var propData: FloatBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private val vertexData: FloatBuffer = ByteBuffer.allocateDirect(vertexCount * FLOATS_PER_VERTEX * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val vertexArray = FloatArray(vertexCount * FLOATS_PER_VERTEX)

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
            program = link(VERTEX_SHADER, FRAGMENT_SHADER)
            uRect = GLES30.glGetUniformLocation(program, "uRect")
            uDepthRange = GLES30.glGetUniformLocation(program, "uDepthRange")
            val ids = IntArray(4)
            GLES30.glGenBuffers(4, ids, 0)
            vbo = ids[0]
            ibo = ids[1]
            propVbo = ids[2]
            propIbo = ids[3]
            val va = IntArray(2)
            GLES30.glGenVertexArrays(2, va, 0)
            vao = va[0]
            propVao = va[1]
            layOut(propVao, propVbo)
            layOut(vao, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexCount * FLOATS_PER_VERTEX * 4, null, GLES30.GL_DYNAMIC_DRAW)
            val indexBuffer = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            indexBuffer.put(indices).position(0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, indexBuffer, GLES30.GL_STATIC_DRAW)
            GLES30.glBindVertexArray(0)
            val maxSamples = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, maxSamples, 0)
            samples = min(MSAA_SAMPLES, maxSamples[0]).coerceAtLeast(0)
            checkError("set up")
        }
    }

    /** Binds [vertexArray] and describes the vertex layout of [buffer] to it; both stay bound. */
    private fun layOut(vertexArray: Int, buffer: Int) {
        GLES30.glBindVertexArray(vertexArray)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffer)
        val stride = FLOATS_PER_VERTEX * 4
        var offset = 0
        for ((location, size) in listOf(0 to 3, 1 to 3, 2 to 3, 3 to 4)) {
            GLES30.glEnableVertexAttribArray(location)
            GLES30.glVertexAttribPointer(location, size, GLES30.GL_FLOAT, false, stride, offset)
            offset += size * 4
        }
    }

    /**
     * Something the figure uses, drawn with it so each hides the other where it should. [vertices] holds, for each
     * vertex, its canvas position and depth, normal, colour and material, laid out as the figure's own are.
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

    /**
     * Draws the triangles [indices] of the figure into a bitmap covering [left], [top], [width] x [height] canvas units
     * at [pixelsPerUnit], and returns it with the part that holds the picture; null when the box is empty.
     *
     * [screen] holds each vertex's canvas position, [view] its camera-space position (z toward the camera), [normal] its camera-space
     * normal, [albedo] its unlit colour (0..1) and [material] its specular, rim, glow and ambient occlusion.
     */
    fun render(
        screen: FloatArray,
        view: FloatArray,
        normal: FloatArray,
        albedo: FloatArray,
        material: FloatArray,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        pixelsPerUnit: Float,
        prop: Prop? = null,
    ): Rendered? {
        if (width <= 0f || height <= 0f) return null
        val scale = min(pixelsPerUnit, sqrt(MAX_PIXELS / (width * height)))
        val pw = ceil(width * scale).toInt().coerceIn(1, MAX_SIDE)
        val ph = ceil(height * scale).toInt().coerceIn(1, MAX_SIDE)

        var o = 0
        for (v in 0 until vertexCount) {
            vertexArray[o++] = screen[v * 2]
            vertexArray[o++] = screen[v * 2 + 1]
            vertexArray[o++] = view[v * 3 + 2]
            vertexArray[o++] = normal[v * 3]
            vertexArray[o++] = normal[v * 3 + 1]
            vertexArray[o++] = normal[v * 3 + 2]
            vertexArray[o++] = albedo[v * 3]
            vertexArray[o++] = albedo[v * 3 + 1]
            vertexArray[o++] = albedo[v * 3 + 2]
            vertexArray[o++] = material[v * 4]
            vertexArray[o++] = material[v * 4 + 1]
            vertexArray[o++] = material[v * 4 + 2]
            vertexArray[o++] = material[v * 4 + 3]
        }
        vertexData.position(0)
        vertexData.put(vertexArray).position(0)

        val bitmap = nextBitmap(pw, ph)
        withContext {
            ensureTarget(pw, ph)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (samples > 0) msaaFbo else resolveFbo)
            GLES30.glViewport(0, 0, pw, ph)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClearDepthf(1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            // Canvas Y points down and is not flipped on the way to the framebuffer, so front faces wind clockwise.
            GLES30.glFrontFace(GLES30.GL_CW)
            GLES30.glCullFace(GLES30.GL_BACK)
            GLES30.glDisable(GLES30.GL_BLEND)

            GLES30.glUseProgram(program)
            // The part of the canvas the framebuffer covers, at whole pixels.
            GLES30.glUniform4f(uRect, left, top, pw / scale, ph / scale)
            GLES30.glUniform1f(uDepthRange, DEPTH_RANGE)
            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vertexCount * FLOATS_PER_VERTEX * 4, vertexData)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
            GLES30.glBindVertexArray(0)
            prop?.let(::drawProp)

            // The picture plus one cleared row and column: the bitmap is drawn filtered, so its edge samples them.
            val readW = min(pw + 1, bitmap.width)
            val readH = min(ph + 1, bitmap.height)
            if (samples > 0) {
                GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
                GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, resolveFbo)
                GLES30.glBlitFramebuffer(0, 0, readW, readH, 0, 0, readW, readH, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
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
        /** Screen x, y and depth; normal; albedo; specular, rim, glow and ambient occlusion. */
        const val FLOATS_PER_VERTEX = 13
        private const val MSAA_SAMPLES = 4

        /** The largest picture made, in pixels, and the longest side. */
        private const val MAX_PIXELS = 1_600_000f
        private const val MAX_SIDE = 2048

        /** Camera-space depth, in metres either side of the hips, that the depth buffer spans. */
        private const val DEPTH_RANGE = 3f

        private fun roundUp(n: Int) = ((n + 63) / 64) * 64

        private fun sqrt(x: Float) = kotlin.math.sqrt(x)

        /** Sets up a context on its own small off-screen surface; throws when the device cannot. */
        fun create(indices: ShortArray, vertexCount: Int): FigureGl {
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
                FigureGl(display, context, surface, indices, vertexCount)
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
            GLES30.glBindAttribLocation(program, 0, "aPos")
            GLES30.glLinkProgram(program)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "shader program did not link: ${GLES30.glGetProgramInfoLog(program)}" }
            return program
        }

        private val VERTEX_SHADER = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec3 aAlbedo;
            layout(location = 3) in vec4 aMaterial;
            uniform vec4 uRect;
            uniform float uDepthRange;
            out vec3 vNormal;
            out vec3 vAlbedo;
            out vec4 vMaterial;
            void main() {
                vec2 ndc = (aPos.xy - uRect.xy) / uRect.zw * 2.0 - 1.0;
                gl_Position = vec4(ndc, clamp(-aPos.z / uDepthRange, -1.0, 1.0), 1.0);
                vNormal = aNormal;
                vAlbedo = aAlbedo;
                vMaterial = aMaterial;
            }
        """.trimIndent()

        /**
         * The studio lighting the Canvas path uses per vertex, worked out per pixel: a wrapped key light from the
         * upper left, a cool fill from the right, a soft specular, a cool rim on the edges facing away, plus a sky
         * and ground ambient so the underside of a limb is not flat.
         */
        private val FRAGMENT_SHADER = """
            #version 300 es
            precision highp float;
            in vec3 vNormal;
            in vec3 vAlbedo;
            in vec4 vMaterial;
            out vec4 fragColor;
            const vec3 KEY = vec3(-0.382, 0.703, 0.600);
            const vec3 FILL = vec3(0.744, 0.336, 0.576);
            const vec3 HALF_V = vec3(-0.214, 0.394, 0.894);
            void main() {
                vec3 n = normalize(vNormal);
                float ao = vMaterial.w;
                float ndl = dot(n, KEY);
                float wrapped = max(0.0, ndl * 0.5 + 0.5);
                float key = 0.20 + 0.80 * (wrapped * wrapped * 0.72 + max(0.0, ndl) * 0.28);
                float sky = 0.06 * (0.5 + 0.5 * n.y);
                float fill = max(0.0, dot(n, FILL)) * 0.28;
                float spec = pow(max(0.0, dot(n, HALF_V)), 24.0) * vMaterial.x;
                float edge = 1.0 - max(0.0, n.z);
                float rim = edge * edge * sqrt(edge) * vMaterial.y;
                vec3 light = vec3(key * ao + sky * ao + vMaterial.z) + fill * ao * vec3(0.80, 0.94, 1.15);
                vec3 color = vAlbedo * light + vec3(spec) + rim * vec3(0.69, 0.85, 1.0);
                fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """.trimIndent()
    }
}
