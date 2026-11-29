package com.lume.app.data.enhance

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One 3×3 convolution of the upscaling network (stride 1, zero padding 1), followed by a PReLU
 * when [slope] is set. [weights] are laid out as `[outCh][inCh][3][3]`.
 */
class ConvLayer(
    val inCh: Int,
    val outCh: Int,
    val weights: FloatArray,
    val bias: FloatArray,
    val slope: FloatArray?,
)

/**
 * The weights of realesr-animevideov3 (Real-ESRGAN, BSD-3, see `assets/enhance/`): a compact
 * network of 18 convolutions at the input resolution. Its last layer gives 48 channels, which a
 * pixel shuffle turns into a ×4 image added to the input enlarged ×4 (nearest). The ×2 model is
 * the same network followed by a bicubic halving, which [CpuUpscaler] and [GlesUpscaler] do.
 *
 * The asset is the model's ncnn weight file, read as is: for every convolution a 4-byte tag,
 * fp16 weights and fp32 biases, then the PReLU slopes (fp32) for all but the last.
 */
class EnhanceModel(val layers: List<ConvLayer>) {

    companion object {
        const val ASSET = "enhance/realesr-animevideov3.bin"
        const val FEATURES = 64
        const val OUT_CHANNELS = 48
        const val BODY_CONVS = 16

        /** 18 convolutions in a row: a pixel depends on the pixels this far around it. */
        const val RADIUS = BODY_CONVS + 2

        private const val FP16_TAG = 0x01306B47

        fun load(context: Context): EnhanceModel = parse(context.assets.open(ASSET).use { it.readBytes() })

        fun parse(bytes: ByteArray): EnhanceModel {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val shapes = listOf(3 to FEATURES) + List(BODY_CONVS) { FEATURES to FEATURES } + listOf(FEATURES to OUT_CHANNELS)
            val layers = shapes.mapIndexed { index, (inCh, outCh) ->
                val tag = buf.int
                require(tag == FP16_TAG) { "Layer $index: unexpected weight tag ${Integer.toHexString(tag)}" }
                val weights = FloatArray(outCh * inCh * 9) { halfToFloat(buf.short.toInt()) }
                val bias = FloatArray(outCh) { buf.float }
                val slope = if (index < shapes.lastIndex) FloatArray(outCh) { buf.float } else null
                ConvLayer(inCh, outCh, weights, bias, slope)
            }
            require(!buf.hasRemaining()) { "${buf.remaining()} bytes left after the last layer" }
            return EnhanceModel(layers)
        }

        /** IEEE 754 half (the low 16 bits of [bits]) to float, subnormals included. */
        fun halfToFloat(bits: Int): Float {
            val h = bits and 0xFFFF
            val sign = (h ushr 15) and 1
            val exp = (h ushr 10) and 0x1F
            val mant = h and 0x3FF
            val f = when {
                exp == 0 && mant == 0 -> sign shl 31
                exp == 0 -> {
                    // Subnormal: normalise the mantissa.
                    var e = 0
                    var m = mant
                    while (m and 0x400 == 0) { m = m shl 1; e-- }
                    (sign shl 31) or ((e + 127 - 14) shl 23) or ((m and 0x3FF) shl 13)
                }
                exp == 0x1F -> (sign shl 31) or (0xFF shl 23) or (mant shl 13)
                else -> (sign shl 31) or ((exp - 15 + 127) shl 23) or (mant shl 13)
            }
            return Float.fromBits(f)
        }
    }
}
