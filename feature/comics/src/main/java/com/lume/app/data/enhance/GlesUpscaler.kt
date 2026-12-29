package com.lume.app.data.enhance

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLES31
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs [EnhanceModel] ×2 on the GPU with OpenGL ES 3.1 compute shaders, in its own EGL context.
 * Feature maps live in RGBA16F 2D-array textures (4 channels per layer). The page is cut into
 * tiles with a margin of the network's receptive radius, so seams match the untiled result and
 * GPU memory stays small (about 25 MB for 256-pixel tiles).
 *
 * Not thread-safe: create, use and [close] it on one thread. [create] returns null when the
 * device has no OpenGL ES 3.1.
 */
class GlesUpscaler private constructor(
    private val model: EnhanceModel,
    private val tile: Int,
    highPrecision: Boolean,
) : AutoCloseable {

    private lateinit var display: EGLDisplay
    private lateinit var context: EGLContext
    private lateinit var surface: EGLSurface

    private val margin = EnhanceModel.RADIUS + 1
    private val maxBuf = tile + 2 * margin

    private var inTex = 0
    private var featA = 0
    private var featB = 0
    private var bigTex = 0
    private var outTex = 0
    private var fbo = 0
    private val programs = mutableListOf<Int>()
    private val buffers = mutableListOf<Int>()
    private lateinit var layerPrograms: List<Int>
    private lateinit var layerWeights: List<Int>
    private lateinit var layerBias: List<Int>
    private var shuffleProgram = 0
    private var halveProgram = 0

    init {
        try {
            setUpEgl()
            setUpGl(if (highPrecision) "highp" else "mediump")
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /**
     * Returns a new bitmap twice the size of [source], or null when [step] returned false.
     *
     * The page is worked through in bands one tile high, so besides the two bitmaps only a band
     * of pixels is held in memory. The GPU gets the work in small pieces, each finished before
     * the next is sent, so the screen's own drawing never waits long behind it. [step] is called
     * between pieces with the share done (0 … 1); it may block (pause) and returns false to stop.
     */
    fun upscale2x(source: Bitmap, step: (Float) -> Boolean = { true }): Bitmap? {
        val w = source.width
        val h = source.height
        val out = createBitmap(w * 2, h * 2)
        try {
            val bandRows = tile + 2 * margin
            val inPixels = IntArray(w * bandRows)
            val input = ByteBuffer.allocateDirect(w * bandRows * 4).order(ByteOrder.nativeOrder())
            val output = ByteBuffer.allocateDirect(w * 2 * tile * 2 * 4).order(ByteOrder.nativeOrder())
            val outPixels = IntArray(w * 2 * tile * 2)
            val tiles = ((w + tile - 1) / tile) * ((h + tile - 1) / tile)
            var done = 0
            makeCurrent()

            for (ty in 0 until h step tile) {
                val y0 = maxOf(0, ty - margin)
                val y1 = minOf(h, ty + tile + margin)
                val coreRows = minOf(tile, h - ty)
                source.getPixels(inPixels, 0, w, 0, y0, w, y1 - y0)
                val inCount = w * (y1 - y0)
                for (i in 0 until inCount) inPixels[i] = swapRedBlue(inPixels[i])
                input.clear()
                input.asIntBuffer().put(inPixels, 0, inCount)
                for (tx in 0 until w step tile) {
                    val ok = upscaleTile(input, output, w, tx, ty, y0, y1) { part -> step((done + part) / tiles) }
                    if (!ok) {
                        out.recycle()
                        return null
                    }
                    done++
                }
                output.position(0)
                val n = w * 2 * coreRows * 2
                output.asIntBuffer().get(outPixels, 0, n)
                for (i in 0 until n) outPixels[i] = swapRedBlue(outPixels[i]) or OPAQUE
                out.setPixels(outPixels, 0, w * 2, 0, ty * 2, w * 2, coreRows * 2)
            }
            checkGl("upscale")
            return out
        } catch (e: Throwable) {
            out.recycle()
            throw e
        }
    }

    /**
     * One tile at ([tx], [ty]) with its margin. [input] holds rows [y0] until [y1] of the page as
     * RGBA; the tile's ×2 pixels go into [output], a band as wide as the ×2 page. False when
     * [step] (called with the share of this tile done) asked to stop.
     */
    private fun upscaleTile(
        input: ByteBuffer,
        output: ByteBuffer,
        w: Int,
        tx: Int,
        ty: Int,
        y0: Int,
        y1: Int,
        step: (Float) -> Boolean,
    ): Boolean {
        val x0 = maxOf(0, tx - margin)
        val x1 = minOf(w, tx + tile + margin)
        val bw = x1 - x0
        val bh = y1 - y0

        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, w)
        input.position(x0 * 4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, inTex)
        GLES30.glTexSubImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, 0, bw, bh, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, input)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)

        var src = inTex
        val layers = model.layers.size
        model.layers.forEachIndexed { i, layer ->
            val dst = if (i % 2 == 0) featA else featB
            val program = layerPrograms[i]
            GLES31.glUseProgram(program)
            bindSampler(0, src)
            GLES31.glBindImageTexture(0, dst, 0, true, 0, GLES31.GL_WRITE_ONLY, GLES30.GL_RGBA16F)
            GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 1, layerWeights[i])
            GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 2, layerBias[i])
            GLES31.glUniform2i(GLES31.glGetUniformLocation(program, "size"), bw, bh)
            val originAt = GLES31.glGetUniformLocation(program, "origin")
            // A few rows at a time, each piece finished before the next: the GPU is never
            // tied up for longer than a frame or so.
            for (oy in 0 until bh step CHUNK_ROWS) {
                GLES31.glUniform2i(originAt, 0, oy)
                GLES31.glDispatchCompute(blockGroups(bw), blockGroups(minOf(CHUNK_ROWS, bh - oy)), layer.outCh / 4 / OUT_GROUPS_PER_INVOCATION)
                GLES30.glFinish()
                // Between pieces: report progress, wait out a pause, or stop.
                if (!step((i + minOf(oy + CHUNK_ROWS, bh).toFloat() / bh) / (layers + 1))) return false
            }
            GLES31.glMemoryBarrier(GLES31.GL_TEXTURE_FETCH_BARRIER_BIT or GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
            src = dst
        }

        GLES31.glUseProgram(shuffleProgram)
        bindSampler(0, src)
        bindSampler(1, inTex)
        GLES31.glBindImageTexture(0, bigTex, 0, true, 0, GLES31.GL_WRITE_ONLY, GLES30.GL_RGBA16F)
        GLES31.glUniform2i(GLES31.glGetUniformLocation(shuffleProgram, "size"), bw, bh)
        GLES31.glDispatchCompute(groups(bw * 4), groups(bh * 4), 1)
        GLES31.glMemoryBarrier(GLES31.GL_TEXTURE_FETCH_BARRIER_BIT)

        GLES31.glUseProgram(halveProgram)
        bindSampler(0, bigTex)
        GLES31.glBindImageTexture(0, outTex, 0, false, 0, GLES31.GL_WRITE_ONLY, GLES30.GL_RGBA8)
        GLES31.glUniform2i(GLES31.glGetUniformLocation(halveProgram, "size"), bw, bh)
        GLES31.glDispatchCompute(groups(bw * 2), groups(bh * 2), 1)
        GLES31.glMemoryBarrier(GLES31.GL_FRAMEBUFFER_BARRIER_BIT or GLES31.GL_TEXTURE_UPDATE_BARRIER_BIT)

        // Read back only the tile itself, straight into its place in the band.
        val cw = minOf(tile, w - tx) * 2
        val ch = minOf(tile, y1 - ty) * 2
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glPixelStorei(GLES30.GL_PACK_ROW_LENGTH, w * 2)
        output.position(tx * 2 * 4)
        GLES30.glReadPixels((tx - x0) * 2, (ty - y0) * 2, cw, ch, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, output)
        GLES30.glPixelStorei(GLES30.GL_PACK_ROW_LENGTH, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return true
    }

    override fun close() {
        if (!::display.isInitialized || display == EGL14.EGL_NO_DISPLAY) return
        if (::context.isInitialized && context != EGL14.EGL_NO_CONTEXT && ::surface.isInitialized && surface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(display, surface, surface, context)
            programs.forEach { GLES30.glDeleteProgram(it) }
            if (buffers.isNotEmpty()) GLES30.glDeleteBuffers(buffers.size, buffers.toIntArray(), 0)
            GLES30.glDeleteTextures(5, intArrayOf(inTex, featA, featB, bigTex, outTex), 0)
            if (fbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        }
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (::surface.isInitialized && surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (::context.isInitialized && context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }

    private fun groups(n: Int) = (n + LOCAL - 1) / LOCAL

    /** Work groups for [n] pixels in the convolutions, where each invocation does 2×2 pixels. */
    private fun blockGroups(n: Int) = (n + 2 * LOCAL - 1) / (2 * LOCAL)

    private fun bindSampler(unit: Int, tex: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, tex)
    }

    private fun makeCurrent() {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
    }

    private fun setUpEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) { "No ES 3 config" }
        val config = configs[0]
        val lowPriority = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS)?.contains("EGL_IMG_context_priority") == true
        val contextAttribs = if (lowPriority) {
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL_CONTEXT_PRIORITY_LEVEL_IMG, EGL_CONTEXT_PRIORITY_LOW_IMG, EGL14.EGL_NONE)
        } else {
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
        surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(surface != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed" }
        makeCurrent()
        val major = IntArray(1)
        val minor = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0)
        GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, minor, 0)
        if (major[0] < 3 || (major[0] == 3 && minor[0] < 1)) throw UnsupportedOperationException("OpenGL ES ${major[0]}.${minor[0]}")
    }

    private fun setUpGl(precision: String) {
        inTex = arrayTexture(GLES30.GL_RGBA8, maxBuf, maxBuf, 1)
        featA = arrayTexture(GLES30.GL_RGBA16F, maxBuf, maxBuf, EnhanceModel.FEATURES / 4)
        featB = arrayTexture(GLES30.GL_RGBA16F, maxBuf, maxBuf, EnhanceModel.FEATURES / 4)
        bigTex = arrayTexture(GLES30.GL_RGBA16F, maxBuf * 4, maxBuf * 4, 1)

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        outTex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, outTex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, maxBuf * 2, maxBuf * 2)
        GLES30.glGenFramebuffers(1, ids, 0)
        fbo = ids[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, outTex, 0)
        check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer incomplete" }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        val convCache = HashMap<String, Int>()
        layerPrograms = model.layers.map { layer ->
            val src = convShader(precision, (layer.inCh + 3) / 4, layer.outCh / 4, layer.slope != null)
            convCache.getOrPut(src) { program(src) }
        }
        layerWeights = model.layers.map { storageBuffer(packWeights(it)) }
        layerBias = model.layers.map { layer ->
            val og = layer.outCh / 4
            val data = FloatArray(og * 8)
            layer.bias.copyInto(data)
            layer.slope?.copyInto(data, og * 4)
            storageBuffer(data)
        }
        shuffleProgram = program(shuffleShader(precision))
        halveProgram = program(halveShader(precision))
        checkGl("setup")
    }

    private fun arrayTexture(format: Int, w: Int, h: Int, layers: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, ids[0])
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, 1, format, w, h, layers)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        return ids[0]
    }

    private fun storageBuffer(data: FloatArray): Int {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(data)
        fb.position(0)
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, ids[0])
        GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        buffers += ids[0]
        return ids[0]
    }

    private fun program(source: String): Int {
        val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        GLES31.glShaderSource(shader, source)
        GLES31.glCompileShader(shader)
        val ok = IntArray(1)
        GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES31.glGetShaderInfoLog(shader)
            GLES31.glDeleteShader(shader)
            error("Compute shader failed: $log")
        }
        val program = GLES31.glCreateProgram()
        GLES31.glAttachShader(program, shader)
        GLES31.glLinkProgram(program)
        GLES31.glDeleteShader(shader)
        GLES31.glGetProgramiv(program, GLES31.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES31.glGetProgramInfoLog(program)
            GLES31.glDeleteProgram(program)
            error("Program link failed: $log")
        }
        programs += program
        return program
    }

    private fun checkGl(where: String) {
        val err = GLES30.glGetError()
        check(err == GLES30.GL_NO_ERROR) { "GL error 0x${Integer.toHexString(err)} in $where" }
    }

    companion object {
        private const val LOCAL = 8
        private const val OUT_GROUPS_PER_INVOCATION = 2
        private const val OPAQUE = 0xFF shl 24

        /** Rows of a tile per GPU submission in the convolutions (a multiple of 2 × [LOCAL]). */
        private const val CHUNK_ROWS = 128

        // EGL_IMG_context_priority: ask for a low-priority GPU context, so the screen goes first.
        private const val EGL_CONTEXT_PRIORITY_LEVEL_IMG = 0x3100
        private const val EGL_CONTEXT_PRIORITY_LOW_IMG = 0x3103

        /**
         * Android's ARGB int ↔ the int a little-endian RGBA byte buffer holds (0xAABBGGRR): the
         * same swap of red and blue both ways.
         */
        private fun swapRedBlue(c: Int): Int =
            (c and 0xFF00FF00.toInt()) or ((c ushr 16) and 0xFF) or ((c and 0xFF) shl 16)

        /** Null when the device has no OpenGL ES 3.1 or the shaders don't build. */
        fun create(model: EnhanceModel, tile: Int = 256, highPrecision: Boolean = false): GlesUpscaler? =
            runCatching { GlesUpscaler(model, tile, highPrecision) }.getOrNull()

        /** Like [create], but throws with the reason. */
        fun createOrThrow(model: EnhanceModel, tile: Int = 256, highPrecision: Boolean = false): GlesUpscaler =
            GlesUpscaler(model, tile, highPrecision)

        /**
         * Weights as one mat4 per (out group, in group, tap): column j holds the weights from
         * input channel 4·ig+j to output channels 4·og … 4·og+3. Missing input channels are 0.
         */
        internal fun packWeights(layer: ConvLayer): FloatArray {
            val ig = (layer.inCh + 3) / 4
            val og = layer.outCh / 4
            val data = FloatArray(og * ig * 9 * 16)
            for (o in 0 until og) for (i in 0 until ig) for (k in 0 until 9) for (col in 0 until 4) for (row in 0 until 4) {
                val ic = i * 4 + col
                val oc = o * 4 + row
                if (ic >= layer.inCh) continue
                data[(((o * ig + i) * 9 + k) * 4 + col) * 4 + row] = layer.weights[(oc * layer.inCh + ic) * 9 + k]
            }
            return data
        }

        private fun header(p: String) = """
            #version 310 es
            precision $p float;
            precision highp int;
            precision $p sampler2DArray;
            precision $p image2DArray;
            precision $p image2D;
            layout(local_size_x = $LOCAL, local_size_y = $LOCAL, local_size_z = 1) in;
        """.trimIndent()

        internal fun convShader(p: String, inGroups: Int, outGroups: Int, prelu: Boolean): String = header(p) + "\n" + """

            #define IG $inGroups
            #define OG $outGroups
            #define OPG $OUT_GROUPS_PER_INVOCATION
            layout(binding = 0) uniform $p sampler2DArray src;
            layout(rgba16f, binding = 0) writeonly uniform $p image2DArray dst;
            layout(std430, binding = 1) readonly buffer Weights { vec4 w[]; };
            layout(std430, binding = 2) readonly buffer Bias { vec4 bs[]; };
            uniform ivec2 size;
            uniform ivec2 origin;

            vec4 fetch(ivec2 q, int layer) {
                bool inside = q.x >= 0 && q.y >= 0 && q.x < size.x && q.y < size.y;
                return inside ? texelFetch(src, ivec3(q, layer), 0) : vec4(0.0);
            }

            // Each invocation does a 2×2 block of pixels: every weight read serves four pixels,
            // and the block needs 4×4 input texels instead of 4 × 3×3. The body is written out
            // in full (no local arrays), so no GPU has to keep the values in slow memory.
            void main() {
                ivec2 p0 = origin + ivec2(gl_GlobalInvocationID.xy) * 2;
                if (p0.x >= size.x || p0.y >= size.y) return;
                int og0 = int(gl_GlobalInvocationID.z) * OPG;
        """.trimIndent() + "\n" + convBody(prelu)

        /** The unrolled main body of [convShader] for two output groups (o0, o1) per invocation. */
        private fun convBody(prelu: Boolean): String = buildString {
            check(OUT_GROUPS_PER_INVOCATION == 2)
            val blocks = listOf("0" to "0", "1" to "0", "0" to "1", "1" to "1") // (dx, dy) per pixel j
            for (o in 0..1) {
                appendLine("    vec4 b$o = bs[og0 + $o];")
                appendLine("    vec4 " + (0..3).joinToString(", ") { "a${o}_$it = b$o" } + ";")
            }
            appendLine("    for (int ig = 0; ig < IG; ig++) {")
            for (y in 0..3) for (x in 0..3) appendLine("        vec4 v$y$x = fetch(p0 + ivec2(${x - 1}, ${y - 1}), ig);")
            for (o in 0..1) appendLine("        int wb$o = ((og0 + $o) * IG + ig) * 36;")
            appendLine("        mat4 m;")
            for (k in 0 until 9) {
                val ky = k / 3
                val kx = k % 3
                for (o in 0..1) {
                    val base = "wb$o + ${k * 4}"
                    appendLine("        m = mat4(w[$base], w[$base + 1], w[$base + 2], w[$base + 3]);")
                    blocks.forEachIndexed { j, (dx, dy) ->
                        appendLine("        a${o}_$j += m * v${ky + dy.toInt()}${kx + dx.toInt()};")
                    }
                }
            }
            appendLine("    }")
            for (o in 0..1) {
                if (prelu) appendLine("    vec4 s$o = bs[OG + og0 + $o];")
                blocks.forEachIndexed { j, (dx, dy) ->
                    val value = if (prelu) "max(a${o}_$j, 0.0) + s$o * min(a${o}_$j, 0.0)" else "a${o}_$j"
                    appendLine("    { ivec2 p = p0 + ivec2($dx, $dy); if (p.x < size.x && p.y < size.y) imageStore(dst, ivec3(p, og0 + $o), $value); }")
                }
            }
            appendLine("}")
        }

        internal fun shuffleShader(p: String): String = header(p) + "\n" + """

            layout(binding = 0) uniform $p sampler2DArray feat;
            layout(binding = 1) uniform $p sampler2DArray inp;
            layout(rgba16f, binding = 0) writeonly uniform $p image2DArray big;
            uniform ivec2 size;

            void main() {
                ivec2 q = ivec2(gl_GlobalInvocationID.xy);
                if (q.x >= size.x * 4 || q.y >= size.y * 4) return;
                ivec2 p = q / 4;
                int i = q.y % 4;
                int j = q.x % 4;
                vec3 base = texelFetch(inp, ivec3(p, 0), 0).rgb;
                float r = texelFetch(feat, ivec3(p, i), 0)[j];
                float g = texelFetch(feat, ivec3(p, 4 + i), 0)[j];
                float b = texelFetch(feat, ivec3(p, 8 + i), 0)[j];
                imageStore(big, ivec3(q, 0), vec4(vec3(r, g, b) + base, 1.0));
            }
        """.trimIndent()

        internal fun halveShader(p: String): String = header(p) + "\n" + """

            layout(binding = 0) uniform $p sampler2DArray big;
            layout(rgba8, binding = 0) writeonly uniform $p image2D outImg;
            uniform ivec2 size;
            const float taps[4] = float[4](-0.09375, 0.59375, 0.59375, -0.09375);

            void main() {
                ivec2 q = ivec2(gl_GlobalInvocationID.xy);
                if (q.x >= size.x * 2 || q.y >= size.y * 2) return;
                ivec2 lim = size * 4 - 1;
                vec3 s = vec3(0.0);
                for (int b = 0; b < 4; b++) {
                    for (int a = 0; a < 4; a++) {
                        ivec2 t = clamp(q * 2 + ivec2(a - 1, b - 1), ivec2(0), lim);
                        s += taps[a] * taps[b] * texelFetch(big, ivec3(t, 0), 0).rgb;
                    }
                }
                imageStore(outImg, q, vec4(clamp(s, 0.0, 1.0), 1.0));
            }
        """.trimIndent()
    }
}
