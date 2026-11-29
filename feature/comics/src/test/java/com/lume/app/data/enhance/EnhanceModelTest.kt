package com.lume.app.data.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class EnhanceModelTest {

    private val model by lazy { EnhanceModel.parse(File("src/main/assets/${EnhanceModel.ASSET}").readBytes()) }

    @Test
    fun halfFloats() {
        assertEquals(1f, EnhanceModel.halfToFloat(0x3C00))
        assertEquals(-2f, EnhanceModel.halfToFloat(0xC000))
        assertEquals(65504f, EnhanceModel.halfToFloat(0x7BFF))
        assertEquals(0.5f, EnhanceModel.halfToFloat(0x3800))
        assertEquals(Math.scalb(1f, -24), EnhanceModel.halfToFloat(0x0001))
        assertEquals(Math.scalb(1023f, -24), EnhanceModel.halfToFloat(0x03FF))
        assertEquals(-0f, EnhanceModel.halfToFloat(0x8000))
    }

    @Test
    fun parsesAllLayers() {
        val layers = model.layers
        assertEquals(18, layers.size)
        assertEquals(3, layers.first().inCh)
        assertEquals(48, layers.last().outCh)
        layers.dropLast(1).forEach { assertNotNull(it.slope); assertEquals(64, it.outCh) }
        assertNull(layers.last().slope)
        assertTrue(layers.all { l -> l.weights.all { it.isFinite() } && l.weights.any { it != 0f } })
    }

    @Test
    fun flatColourStaysFlat() {
        val grey = 0xFF808080.toInt()
        val out = CpuUpscaler.upscale2x(model, IntArray(8 * 8) { grey }, 8, 8)
        assertEquals(16 * 16, out.size)
        val worst = out.maxOf { abs(((it ushr 8) and 0xFF) - 0x80) }
        assertTrue("worst channel difference $worst", worst <= 12)
    }

    @Test
    fun pagesAreEnhancedWhenTheirCopyFitsInMemory() {
        // An old 530-pixel webtoon strip, a normal manga page and a large one.
        assertTrue(PageEnhancer.fitsInMemory(530, 4788))
        assertTrue(PageEnhancer.fitsInMemory(900, 1300))
        assertTrue(PageEnhancer.fitsInMemory(1400, 2000))
        // The ×2 copy would not fit in memory.
        assertFalse(PageEnhancer.fitsInMemory(720, 20000))
        assertFalse(PageEnhancer.fitsInMemory(0, 0))
    }

    @Test
    fun packedWeightsPutInputChannelsInColumns() {
        val layer = model.layers[1]
        val packed = GlesUpscaler.packWeights(layer)
        // Out group 2, in group 3, tap 4, column 1 (input channel 13), row 3 (output channel 11).
        val index = (((2 * 16 + 3) * 9 + 4) * 4 + 1) * 4 + 3
        assertEquals(layer.weights[(11 * 64 + 13) * 9 + 4], packed[index])
        // The first layer has three input channels: the fourth column stays 0.
        val first = GlesUpscaler.packWeights(model.layers[0])
        assertEquals(0f, first[((0 * 9 + 0) * 4 + 3) * 4 + 0])
    }
}
