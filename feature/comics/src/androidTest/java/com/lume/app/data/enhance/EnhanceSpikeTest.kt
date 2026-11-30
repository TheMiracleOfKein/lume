package com.lume.app.data.enhance

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * GPU upscaler checks on a device: the shaders match the CPU reference, tiles join without
 * seams, and how long a page takes. Timings and sample images go to logcat (tag EnhanceSpike)
 * and the test app's external files folder.
 */
@RunWith(AndroidJUnit4::class)
class EnhanceSpikeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val model by lazy { EnhanceModel.load(context) }

    /** The upscaler, or the test is skipped on devices without OpenGL ES 3.1 (CI's emulator). */
    private fun upscaler(tile: Int = 256, highPrecision: Boolean = false): GlesUpscaler = try {
        GlesUpscaler.createOrThrow(model, tile, highPrecision)
    } catch (e: UnsupportedOperationException) {
        assumeTrue("no GPU upscaler here: ${e.message}", false)
        throw e
    }

    @Test
    fun gpuMatchesCpu() {
        val src = pattern(40, 36)
        val cpu = CpuUpscaler.upscale2x(model, src.pixels(), src.width, src.height)
        for (high in listOf(true, false)) {
            val gpu = upscaler(highPrecision = high).use { it.upscale2x(src)!! }
            val (max, mean) = diff(cpu, gpu.pixels())
            Log.i(TAG, "GPU vs CPU, highp=$high: max $max, mean $mean")
            assertTrue("highp=$high max diff $max", max <= if (high) 3 else 24)
        }
    }

    @Test
    fun tilesJoinWithoutSeams() {
        val src = pattern(150, 130)
        val whole = upscaler(tile = 256, highPrecision = true).use { it.upscale2x(src)!! }
        val tiled = upscaler(tile = 48, highPrecision = true).use { it.upscale2x(src)!! }
        val (max, mean) = diff(whole.pixels(), tiled.pixels())
        Log.i(TAG, "tile 48 vs 256: max $max, mean $mean")
        assertTrue("tile seams: max diff $max", max <= 2)
    }

    @Test
    fun pageTiming() {
        val page = textPage(720, 1024)
        val dir = context.getExternalFilesDir(null)!!
        save(page, File(dir, "enhance-input.png"))
        save(Bitmap.createScaledBitmap(page, 1440, 2048, true), File(dir, "enhance-bilinear.png"))
        for ((tile, high) in listOf(256 to false, 384 to false, 256 to true)) {
            upscaler(tile = tile, highPrecision = high).use { up ->
                up.upscale2x(pattern(64, 64)) // warm-up: shader compile and first dispatch
                val start = SystemClock.elapsedRealtime()
                val out = up.upscale2x(page)!!
                val ms = SystemClock.elapsedRealtime() - start
                Log.i(TAG, "720x1024 page, tile $tile, highp=$high: $ms ms")
                if (tile == 256) save(out, File(dir, "enhance-gpu-${if (high) "highp" else "mediump"}.png"))
            }
        }
    }

    /**
     * A real page pushed by hand to the test app's files folder as `scan-input.jpg` (skipped
     * when it isn't there). Saves the enhanced page and a bilinear ×2 for comparison.
     */
    @Test
    fun realScan() {
        val dir = context.getExternalFilesDir(null)!!
        val file = File(dir, "scan-input.jpg")
        assumeTrue("no scan-input.jpg in $dir", file.exists())
        val scan = BitmapFactory.decodeFile(file.path)
        upscaler().use { up ->
            up.upscale2x(pattern(64, 64))
            val start = SystemClock.elapsedRealtime()
            val out = up.upscale2x(scan)!!
            Log.i(TAG, "scan ${scan.width}x${scan.height}: ${SystemClock.elapsedRealtime() - start} ms")
            save(out, File(dir, "scan-enhanced.png"))
        }
        save(Bitmap.createScaledBitmap(scan, scan.width * 2, scan.height * 2, true), File(dir, "scan-bilinear.png"))
    }

    /** Smooth gradients, hard lines and dots: the kinds of detail the shaders must agree on. */
    private fun pattern(w: Int, h: Int): Bitmap {
        val px = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val line = (x + 2 * y) % 11 < 2 || (x * x + y) % 17 == 0
            if (line) Color.rgb(20, 20, 30) else Color.rgb((x * 255) / w, (y * 255) / h, ((x + y) * 97) % 256)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** A manga-like page: text and line art drawn large, then shrunk to a blurry low-res page. */
    private fun textPage(w: Int, h: Int): Bitmap {
        val big = Bitmap.createBitmap(w * 3, h * 3, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(big)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = 6f; style = Paint.Style.STROKE }
        canvas.drawOval(200f, 300f, 1400f, 1100f, paint)
        canvas.drawRect(60f, 60f, w * 3 - 60f, h * 3 - 60f, paint)
        for (i in 0 until 40) canvas.drawLine(1500f + i * 14, 300f, 1300f + i * 20, 1500f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 90f
        listOf("WHAT ARE YOU", "DOING HERE?!", "Lume upscaling", "Мы встретимся снова").forEachIndexed { i, s ->
            canvas.drawText(s, 300f, 600f + i * 130f, paint)
        }
        paint.color = Color.GRAY
        for (i in 0 until 30) canvas.drawCircle(300f + i * 55f, 2200f, 18f, paint)
        return Bitmap.createScaledBitmap(big, w, h, true)
    }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun diff(a: IntArray, b: IntArray): Pair<Int, Double> {
        var max = 0
        var sum = 0L
        for (i in a.indices) for (shift in intArrayOf(0, 8, 16)) {
            val d = abs(((a[i] ushr shift) and 0xFF) - ((b[i] ushr shift) and 0xFF))
            max = maxOf(max, d)
            sum += d
        }
        return max to sum.toDouble() / (a.size * 3)
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val TAG = "EnhanceSpike"
    }
}
