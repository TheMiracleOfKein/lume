package com.lume.app.data.enhance

/**
 * The upscaling network run plainly on the CPU in float32. Far too slow for real pages (about
 * 620 000 multiply-adds per input pixel); it is the reference the GPU version is checked against.
 */
object CpuUpscaler {

    /** Bicubic (a = -0.75) taps for halving: output pixel x samples 2x-1 … 2x+2. */
    val HALVE_TAPS = floatArrayOf(-0.09375f, 0.59375f, 0.59375f, -0.09375f)

    /** [argb] is [w]×[h] opaque pixels; returns 2w×2h pixels. */
    fun upscale2x(model: EnhanceModel, argb: IntArray, w: Int, h: Int): IntArray {
        require(argb.size == w * h)
        val plane = w * h
        val input = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = argb[i]
            input[i] = ((c ushr 16) and 0xFF) / 255f
            input[plane + i] = ((c ushr 8) and 0xFF) / 255f
            input[2 * plane + i] = (c and 0xFF) / 255f
        }
        var feat = input
        for (layer in model.layers) feat = conv(layer, feat, w, h)

        // Pixel shuffle ×4 plus the input enlarged ×4 (nearest).
        val w4 = w * 4
        val h4 = h * 4
        val big = FloatArray(3 * w4 * h4)
        for (c in 0 until 3) for (y4 in 0 until h4) for (x4 in 0 until w4) {
            val x = x4 / 4
            val y = y4 / 4
            val ch = c * 16 + (y4 % 4) * 4 + (x4 % 4)
            big[(c * h4 + y4) * w4 + x4] = feat[ch * plane + y * w + x] + input[c * plane + y * w + x]
        }

        // Bicubic halving to ×2.
        val w2 = w * 2
        val h2 = h * 2
        val out = IntArray(w2 * h2)
        for (y in 0 until h2) for (x in 0 until w2) {
            var r = 0f
            var g = 0f
            var b = 0f
            for (j in 0 until 4) {
                val sy = (2 * y + j - 1).coerceIn(0, h4 - 1)
                for (i in 0 until 4) {
                    val sx = (2 * x + i - 1).coerceIn(0, w4 - 1)
                    val wt = HALVE_TAPS[i] * HALVE_TAPS[j]
                    val o = sy * w4 + sx
                    r += wt * big[o]
                    g += wt * big[w4 * h4 + o]
                    b += wt * big[2 * w4 * h4 + o]
                }
            }
            out[y * w2 + x] = (0xFF shl 24) or (toByte(r) shl 16) or (toByte(g) shl 8) or toByte(b)
        }
        return out
    }

    private fun toByte(v: Float): Int = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun conv(layer: ConvLayer, src: FloatArray, w: Int, h: Int): FloatArray {
        val plane = w * h
        val dst = FloatArray(layer.outCh * plane)
        for (oc in 0 until layer.outCh) {
            val out = oc * plane
            java.util.Arrays.fill(dst, out, out + plane, layer.bias[oc])
            for (ic in 0 until layer.inCh) {
                val inp = ic * plane
                for (k in 0 until 9) {
                    val wt = layer.weights[(oc * layer.inCh + ic) * 9 + k]
                    val dy = k / 3 - 1
                    val dx = k % 3 - 1
                    for (y in maxOf(0, -dy) until minOf(h, h - dy)) {
                        val row = out + y * w
                        val srow = inp + (y + dy) * w + dx
                        for (x in maxOf(0, -dx) until minOf(w, w - dx)) dst[row + x] += wt * src[srow + x]
                    }
                }
            }
            layer.slope?.let { s ->
                val a = s[oc]
                for (i in out until out + plane) if (dst[i] < 0f) dst[i] *= a
            }
        }
        return dst
    }
}
