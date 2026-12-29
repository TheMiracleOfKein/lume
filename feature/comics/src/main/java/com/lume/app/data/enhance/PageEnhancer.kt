package com.lume.app.data.enhance

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.lume.app.data.local.pdf.PdfPageUrl
import com.lume.app.ui.screens.readerPageBytes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Upscales reader pages ×2 on the GPU (sharper lines, JPEG noise removed) and keeps the results
 * as JPEG files in `cacheDir/enhanced/`, so the reader shows them like downloaded pages (Coil,
 * tall-page tiles and sharp zoom all read the file).
 *
 * One background thread does the work, one page at a time. Pages on screen go before pages
 * prepared ahead, and the newest request first, so scrolling on never leaves the reader waiting
 * behind pages already passed. [progress] says which page is being worked on and how far along
 * it is; [pause] holds the work while the reader is zoomed in.
 *
 * Every page is enhanced except PDF pages and pages too big to hold twice in memory. If the
 * phone has no OpenGL ES 3.1, or the GPU fails once, enhancing stays off until the app restarts.
 */
object PageEnhancer {

    /** The page being enhanced, how far along it is (0 … 1) and how many more are waiting. */
    data class Progress(val imageUrl: String, val fraction: Float, val waiting: Int)

    private const val TAG = "PageEnhancer"
    private const val DIR = "enhanced"

    /** Limit for the ×2 page (pixels): about 96 MB as a bitmap. Longer strips stay as they are. */
    internal const val MAX_OUTPUT_PIXELS = 24_000_000L

    /** Requests kept waiting; the oldest that no page on screen waits for are dropped first. */
    private const val MAX_QUEUE = 8

    private const val CACHE_BYTES = 300L * 1024 * 1024
    private const val JPEG_QUALITY = 94
    private const val TILE = 256

    private val dispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "lume-enhance").apply { priority = Thread.NORM_PRIORITY - 1 }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private class Request(val imageUrl: String, val context: Context) {
        val result = CompletableDeferred<String?>()
        /** Pages on screen waiting for this one; 0 = only prepared ahead. Guarded by [lock]. */
        var watchers = 0
        var order = 0L

        /** Set by [cancelAll]: the work stops at the next piece. */
        @Volatile var cancelled = false
    }

    private val lock = Any()
    private val queue = LinkedHashMap<String, Request>() // guarded by lock
    private var counter = 0L // guarded by lock
    @SuppressLint("StaticFieldLeak")
    private var current: Request? = null // guarded by lock
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val pauseLock = Object()
    private val pauses = AtomicInteger(0)
    private val sessions = AtomicInteger(0)

    /** Pages checked once and left as they are (too big, unreadable). */
    private val skipped: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var unavailable = false

    // Touched only on the enhancer thread.
    private var model: EnhanceModel? = null
    private var upscaler: GlesUpscaler? = null

    init {
        scope.launch {
            while (true) {
                val next = synchronized(lock) { takeNext() }
                if (next == null) {
                    wake.receive()
                    continue
                }
                val path = runCatching { make(next) }.onFailure { Log.w(TAG, "Enhancing failed", it) }.getOrNull()
                synchronized(lock) { current = null }
                _progress.value = null
                next.result.complete(path)
            }
        }
    }

    /** True when the ×2 version of a page [width]×[height] still fits in memory. */
    internal fun fitsInMemory(width: Int, height: Int): Boolean =
        width in 1..MAX_INPUT_DIM && height in 1..MAX_INPUT_DIM && 4L * width * height <= MAX_OUTPUT_PIXELS

    private const val MAX_INPUT_DIM = 32_768

    /** The enhanced copy of [imageUrl] if it is already on disk. */
    fun cachedPath(context: Context, imageUrl: String): String? =
        fileFor(context, imageUrl).takeIf { it.isFile }?.also { it.setLastModified(System.currentTimeMillis()) }?.path

    /**
     * The path of the enhanced page, made now if needed; null when the page is left as it is.
     * [onScreen] pages go before pages prepared ahead. Callers asking for the same page share
     * one request.
     */
    suspend fun enhance(context: Context, imageUrl: String, onScreen: Boolean = true): String? {
        if (unavailable || PdfPageUrl.isPdfPage(imageUrl) || imageUrl in skipped) return null
        cachedPath(context, imageUrl)?.let { return it }
        val request = synchronized(lock) {
            val r = queue.getOrPut(imageUrl) { Request(imageUrl, context.applicationContext) }
            r.order = ++counter
            if (onScreen) r.watchers++
            trim()
            r
        }
        wake.trySend(Unit)
        try {
            return request.result.await()
        } finally {
            if (onScreen) synchronized(lock) { request.watchers-- }
        }
    }

    /** Registers an active reader using the enhancer so another reader closing won't tear it down. */
    fun acquireSession() {
        sessions.incrementAndGet()
    }

    /** Releases an active reader; cancels and frees GPU resources only when the last reader closes. */
    fun releaseSession() {
        if (sessions.updateAndGet { maxOf(0, it - 1) } == 0) {
            cancelAll()
            release()
        }
    }

    /** Drops every waiting page and stops the one in progress (the last reader was closed). */
    fun cancelAll() {
        val dropped = synchronized(lock) {
            current?.cancelled = true
            queue.values.toList().also { queue.clear() }
        }
        dropped.forEach { it.result.complete(null) }
        pauses.set(0)
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    /** Holds the GPU work (between two small pieces) until [resume]; calls nest. */
    fun pause() {
        pauses.incrementAndGet()
    }

    fun resume() {
        if (pauses.updateAndGet { maxOf(0, it - 1) } == 0) {
            synchronized(pauseLock) { pauseLock.notifyAll() }
        }
    }

    /** Frees the GPU context and the model; the next page builds them again. */
    fun release() {
        scope.launch {
            upscaler?.close()
            upscaler = null
            model = null
        }
    }

    /** The newest request a page on screen waits for, else the newest prepared ahead. */
    private fun takeNext(): Request? {
        val pick = queue.values.filter { it.watchers > 0 }.maxByOrNull { it.order }
            ?: queue.values.maxByOrNull { it.order }
            ?: return null
        queue.remove(pick.imageUrl)
        current = pick
        return pick
    }

    /**
     * True when [request] should give way: the reader closed, or no page on screen waits for it
     * any more while one waits for another page (the reader moved on).
     */
    private fun shouldStop(request: Request): Boolean = request.cancelled || synchronized(lock) {
        request.watchers == 0 && queue.values.any { it.watchers > 0 }
    }

    private fun trim() {
        while (queue.size > MAX_QUEUE) {
            val drop = queue.values.filter { it.watchers == 0 }.minByOrNull { it.order } ?: return
            queue.remove(drop.imageUrl)
            drop.result.complete(null)
        }
    }

    private fun waiting(): Int = synchronized(lock) { queue.size }

    private suspend fun make(request: Request): String? {
        val context = request.context
        val imageUrl = request.imageUrl
        cachedPath(context, imageUrl)?.let { return it }
        _progress.value = Progress(imageUrl, 0f, waiting())
        val bytes = runCatching { readerPageBytes(context, imageUrl).first }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrNull() ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (!fitsInMemory(bounds.outWidth, bounds.outHeight)) {
            skipped += imageUrl
            return null
        }
        val up = upscaler ?: createUpscaler(context) ?: return null
        val source = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
        ) ?: run { skipped += imageUrl; return null }

        val srcW = source.width
        val srcH = source.height
        val start = SystemClock.elapsedRealtime()
        val out = try {
            var shownPercent = -1
            up.upscale2x(source) { fraction ->
                // The share written to disk at the end counts as the last few percent; the badge
                // only changes when the whole percent does.
                val share = fraction * 0.95f
                val percent = (share * 100).toInt()
                if (percent != shownPercent) {
                    shownPercent = percent
                    _progress.value = Progress(imageUrl, percent / 100f, waiting())
                }
                if (pauses.get() > 0 && !request.cancelled) {
                    synchronized(pauseLock) {
                        while (pauses.get() > 0 && !request.cancelled) {
                            runCatching { pauseLock.wait() }
                        }
                    }
                }
                !shouldStop(request)
            }
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "OOM upscaling ${srcW}x${srcH}; skipping page", e)
            skipped += imageUrl
            null
        } catch (e: Throwable) {
            Log.w(TAG, "GPU upscaling failed; turned off until restart", e)
            unavailable = true
            runCatching { up.close() }
            upscaler = null
            null
        } finally {
            source.recycle()
        } ?: return null
        Log.i(TAG, "${srcW}x${srcH} in ${SystemClock.elapsedRealtime() - start} ms")

        val target = fileFor(context, imageUrl)
        val tmp = File(target.parentFile, target.name + ".tmp")
        val written = runCatching {
            target.parentFile?.mkdirs()
            tmp.outputStream().buffered().use { out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            check(tmp.renameTo(target))
        }.onFailure {
            tmp.delete()
        }.isSuccess
        out.recycle()
        if (!written) return null
        trimCache(target.parentFile)
        return target.path
    }

    private fun createUpscaler(context: Context): GlesUpscaler? {
        val m = model ?: runCatching { EnhanceModel.load(context) }.getOrNull()?.also { model = it }
        val up = m?.let {
            runCatching { GlesUpscaler.createOrThrow(it, tile = TILE) }.onFailure { e -> Log.w(TAG, "No GPU upscaler", e) }.getOrNull()
        }
        if (up == null) unavailable = true
        upscaler = up
        return up
    }

    private fun fileFor(context: Context, imageUrl: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(imageUrl.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, DIR), "$name.jpg")
    }

    /** Oldest pages go first once the folder is over [CACHE_BYTES]. Stale `.tmp` files are always pruned. */
    private fun trimCache(dir: File?) {
        val now = System.currentTimeMillis()
        dir?.listFiles { f -> f.name.endsWith(".tmp") && now - f.lastModified() > 60_000L }?.forEach { it.delete() }
        val files = dir?.listFiles { f -> f.name.endsWith(".jpg") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        if (total <= CACHE_BYTES) return
        for (f in files) {
            if (total <= CACHE_BYTES * 8 / 10) break
            total -= f.length()
            f.delete()
        }
    }
}
