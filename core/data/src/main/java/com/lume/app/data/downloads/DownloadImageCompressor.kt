package com.lume.app.data.downloads

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.lume.app.domain.DownloadCompression
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Smart WebP compressor for downloaded comic pages.
 *
 * Skips already-compact files, AVIF/GIF/animated WebP images, and oversized tall strips that could
 * exceed WebP's dimension limit or risk an OOM. Falls back to the original bytes on any failure or
 * if compression saves less than [MIN_SAVINGS_PERCENT]%.
 */
object DownloadImageCompressor {
    /** Skip files already smaller than 200 KB to spend zero CPU on lightweight sources. */
    internal const val MIN_BYTES_TO_COMPRESS = 200 * 1024

    /** Lossy WebP files are only considered if unusually large and dense. */
    internal const val LOSSY_WEBP_MIN_BYTES = 500 * 1024
    internal const val LOSSY_WEBP_MIN_BYTES_PER_PIXEL = 0.9

    /** WebP format hard limit per side (pixels). */
    internal const val WEBP_MAX_DIMENSION = 16_383

    /** ~64 MB decoded ARGB_8888 cap to keep peak memory safe on tall webtoon strips. */
    internal const val MAX_PIXELS = 16_000_000L

    /** Keep the WebP output only when it is at least 15% smaller than the original. */
    internal const val MIN_SAVINGS_PERCENT = 15

    /** At most 2 pages decoded/encoded at once even when parallel downloads are set to 4. */
    private val encodePermits = Semaphore(2)

    suspend fun compressIfBeneficial(
        bytes: ByteArray,
        ext: String,
        mode: DownloadCompression,
    ): Pair<ByteArray, String> {
        if (!shouldAttemptBeforeDecode(bytes, ext, mode)) return bytes to ext
        return encodePermits.withPermit {
            withContext(Dispatchers.Default) {
                runCatching { compressSync(bytes, ext, mode) }
                    .getOrElse { bytes to ext }
            }
        }
    }

    internal fun shouldAttemptBeforeDecode(
        bytes: ByteArray,
        ext: String,
        mode: DownloadCompression,
    ): Boolean {
        if (mode == DownloadCompression.OFF) return false
        if (bytes.size < MIN_BYTES_TO_COMPRESS) return false
        return when (ext.lowercase()) {
            "png", "jpg", "jpeg", "bmp" -> true
            "webp" -> !isAnimatedWebp(bytes) && (isLosslessWebp(bytes) || bytes.size >= LOSSY_WEBP_MIN_BYTES)
            else -> false // avif, gif, heic, jxl stay untouched
        }
    }

    internal fun shouldAttemptForBounds(
        width: Int,
        height: Int,
        byteSize: Int,
        ext: String,
        losslessWebp: Boolean,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        if (width > WEBP_MAX_DIMENSION || height > WEBP_MAX_DIMENSION) return false
        val pixels = width.toLong() * height.toLong()
        if (pixels > MAX_PIXELS) return false
        if (ext.equals("webp", ignoreCase = true) && !losslessWebp) {
            val bytesPerPixel = byteSize.toDouble() / pixels.toDouble()
            if (bytesPerPixel < LOSSY_WEBP_MIN_BYTES_PER_PIXEL) return false
        }
        return true
    }

    internal fun shouldKeepCompressed(originalSize: Int, compressedSize: Int): Boolean {
        if (compressedSize <= 0 || originalSize <= 0) return false
        val maxKeptSize = (originalSize.toLong() * (100 - MIN_SAVINGS_PERCENT)) / 100L
        return compressedSize.toLong() <= maxKeptSize
    }

    /** True when RIFF/WEBP starts with a `VP8L` (lossless) chunk. */
    internal fun isLosslessWebp(bytes: ByteArray): Boolean =
        bytes.size >= 16 &&
            bytes[12] == 'V'.code.toByte() &&
            bytes[13] == 'P'.code.toByte() &&
            bytes[14] == '8'.code.toByte() &&
            bytes[15] == 'L'.code.toByte()

    /** True when RIFF/WEBP has a `VP8X` extended header with the animation flag (bit 1) set. */
    internal fun isAnimatedWebp(bytes: ByteArray): Boolean =
        bytes.size >= 21 &&
            bytes[12] == 'V'.code.toByte() &&
            bytes[13] == 'P'.code.toByte() &&
            bytes[14] == '8'.code.toByte() &&
            bytes[15] == 'X'.code.toByte() &&
            (bytes[20].toInt() and 0x02) != 0

    private fun compressSync(
        bytes: ByteArray,
        ext: String,
        mode: DownloadCompression,
    ): Pair<ByteArray, String> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val lossless = ext.equals("webp", ignoreCase = true) && isLosslessWebp(bytes)
        if (!shouldAttemptForBounds(bounds.outWidth, bounds.outHeight, bytes.size, ext, lossless)) {
            return bytes to ext
        }
        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: OutOfMemoryError) {
            return bytes to ext
        } ?: return bytes to ext

        val encoded = try {
            val out = ByteArrayOutputStream((bytes.size / 3).coerceAtLeast(32 * 1024))
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            if (!bitmap.compress(format, mode.quality, out)) return bytes to ext
            out.toByteArray()
        } catch (_: OutOfMemoryError) {
            return bytes to ext
        } finally {
            bitmap.recycle()
        }

        return if (shouldKeepCompressed(bytes.size, encoded.size)) {
            encoded to "webp"
        } else {
            bytes to ext
        }
    }
}
