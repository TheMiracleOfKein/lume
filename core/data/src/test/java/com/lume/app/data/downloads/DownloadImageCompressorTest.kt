package com.lume.app.data.downloads

import com.lume.app.domain.DownloadCompression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadImageCompressorTest {

    private fun webpHeader(chunk: String, vp8xFlags: Byte = 0, totalSize: Int = 600_000): ByteArray {
        val bytes = ByteArray(totalSize)
        "RIFF".toByteArray().copyInto(bytes, 0)
        "WEBP".toByteArray().copyInto(bytes, 8)
        chunk.toByteArray().copyInto(bytes, 12)
        if (chunk == "VP8X") bytes[20] = vp8xFlags
        return bytes
    }

    @Test
    fun `skips compression when mode is OFF or file is small`() {
        val largePng = ByteArray(500_000)
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(largePng, "png", DownloadCompression.OFF))

        val smallPng = ByteArray(DownloadImageCompressor.MIN_BYTES_TO_COMPRESS - 1)
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(smallPng, "png", DownloadCompression.HIGH))
    }

    @Test
    fun `attempts large png and jpeg but skips avif and gif`() {
        val large = ByteArray(400_000)
        assertTrue(DownloadImageCompressor.shouldAttemptBeforeDecode(large, "png", DownloadCompression.HIGH))
        assertTrue(DownloadImageCompressor.shouldAttemptBeforeDecode(large, "jpg", DownloadCompression.COMPACT))
        assertTrue(DownloadImageCompressor.shouldAttemptBeforeDecode(large, "bmp", DownloadCompression.HIGH))
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(large, "avif", DownloadCompression.COMPACT))
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(large, "gif", DownloadCompression.COMPACT))
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(large, "jxl", DownloadCompression.COMPACT))
    }

    @Test
    fun `handles webp subtypes properly`() {
        // Animated WebP is never flattened.
        val animated = webpHeader("VP8X", vp8xFlags = 0x02, totalSize = 900_000)
        assertTrue(DownloadImageCompressor.isAnimatedWebp(animated))
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(animated, "webp", DownloadCompression.COMPACT))

        // Lossless WebP (VP8L) above 200 KB is eligible.
        val lossless = webpHeader("VP8L", totalSize = 300_000)
        assertTrue(DownloadImageCompressor.isLosslessWebp(lossless))
        assertTrue(DownloadImageCompressor.shouldAttemptBeforeDecode(lossless, "webp", DownloadCompression.HIGH))

        // Compact lossy WebP below 500 KB is skipped immediately.
        val compactLossy = webpHeader("VP8 ", totalSize = 350_000)
        assertFalse(DownloadImageCompressor.isLosslessWebp(compactLossy))
        assertFalse(DownloadImageCompressor.shouldAttemptBeforeDecode(compactLossy, "webp", DownloadCompression.HIGH))

        // Very large lossy WebP proceeds to bounds density check.
        val hugeLossy = webpHeader("VP8 ", totalSize = 800_000)
        assertTrue(DownloadImageCompressor.shouldAttemptBeforeDecode(hugeLossy, "webp", DownloadCompression.HIGH))
    }

    @Test
    fun `guards webp dimension limit, pixel memory cap, and lossy webp density`() {
        // Exceeds WebP max side (16383 px).
        assertFalse(DownloadImageCompressor.shouldAttemptForBounds(800, 16_384, 2_000_000, "png", false))
        assertFalse(DownloadImageCompressor.shouldAttemptForBounds(16_384, 800, 2_000_000, "png", false))

        // Exceeds 16M pixel cap (e.g. 2000 x 10000 = 20M px).
        assertFalse(DownloadImageCompressor.shouldAttemptForBounds(2_000, 10_000, 3_000_000, "png", false))

        // Normal manga page (1200 x 1800 = 2.16M px) passes.
        assertTrue(DownloadImageCompressor.shouldAttemptForBounds(1_200, 1_800, 2_500_000, "png", false))

        // Lossy WebP that is already reasonably compressed (0.25 bytes/pixel) is skipped.
        assertFalse(DownloadImageCompressor.shouldAttemptForBounds(1_200, 2_000, 600_000, "webp", losslessWebp = false))

        // Bloated lossy WebP (1.2 bytes/pixel) is accepted.
        assertTrue(DownloadImageCompressor.shouldAttemptForBounds(1_000, 1_000, 1_200_000, "webp", losslessWebp = false))

        // Lossless WebP is accepted regardless of bytes/pixel threshold.
        assertTrue(DownloadImageCompressor.shouldAttemptForBounds(1_200, 2_000, 600_000, "webp", losslessWebp = true))
    }

    @Test
    fun `keeps compressed output only when saving at least 15 percent`() {
        assertTrue(DownloadImageCompressor.shouldKeepCompressed(1_000_000, 850_000))
        assertTrue(DownloadImageCompressor.shouldKeepCompressed(1_000_000, 200_000))
        assertFalse(DownloadImageCompressor.shouldKeepCompressed(1_000_000, 850_001))
        assertFalse(DownloadImageCompressor.shouldKeepCompressed(1_000_000, 1_100_000))
        assertFalse(DownloadImageCompressor.shouldKeepCompressed(1_000_000, 0))
    }

    @Test
    fun `DownloadCompression fromStored maps ordinals safely`() {
        assertEquals(DownloadCompression.OFF, DownloadCompression.fromStored(null))
        assertEquals(DownloadCompression.OFF, DownloadCompression.fromStored(0))
        assertEquals(DownloadCompression.HIGH, DownloadCompression.fromStored(1))
        assertEquals(DownloadCompression.COMPACT, DownloadCompression.fromStored(2))
        assertEquals(DownloadCompression.OFF, DownloadCompression.fromStored(99))
    }
}
