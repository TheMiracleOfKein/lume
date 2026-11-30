package com.lume.app.data.downloads

import com.lume.app.data.db.LibraryDao
import com.lume.app.data.network.NetworkMonitor
import com.lume.app.data.prefs.AppPreferences
import com.lume.app.data.source.SourceRegistry
import com.lume.app.data.title.TitleRepository
import com.lume.app.domain.keepAheadChapters
import com.lume.app.domain.keepAheadCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "Keep chapters ahead": the next few unread chapters of a title stay downloaded, so the
 * commute works offline. A title's own count (title screen) wins; the global count covers the
 * titles in Continue reading. Runs when a chapter is marked read and after library checks.
 * Only queues downloads (from the cached chapter list, no network of its own); deleting read
 * chapters stays with "Delete after reading".
 */
class KeepAhead(
    private val dao: LibraryDao,
    private val titles: TitleRepository,
    private val sources: SourceRegistry,
    private val prefs: AppPreferences,
    private val network: NetworkMonitor,
    private val queue: DownloadQueue,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /** Tops up one title in the background (a chapter was finished, or its count changed). */
    fun request(sourceId: String, titleId: String) {
        scope.launch { runSafely { topUp(sourceId, titleId, recentKeys()) } }
    }

    /** Tops up every title that has a count: its own, or the default for recent titles. */
    suspend fun topUpAll() = runSafely {
        val recent = recentKeys()
        val own = dao.allTitlePrefs().filter { (it.keepAhead ?: 0) > 0 }.map { it.sourceId to it.titleId }
        val candidates = (if (prefs.keepAhead.value > 0) recent else emptyList()) + own
        candidates.distinct().forEach { (s, t) -> runSafely { topUp(s, t, recent) } }
    }

    private suspend fun recentKeys(): List<Pair<String, String>> =
        dao.allProgress().take(RECENT_TITLES).map { it.sourceId to it.titleId }

    private suspend fun topUp(sourceId: String, titleId: String, recent: List<Pair<String, String>>) = lock.withLock {
        if (prefs.keepAheadWifiOnly.value && !network.unmetered.value) return@withLock
        if (!DownloadQueue.canDownload(sourceId, sources.sourceById(sourceId)?.manifest?.kind)) return@withLock
        val titlePrefs = dao.getTitlePrefs(sourceId, titleId)
        val count = keepAheadCount(titlePrefs?.keepAhead, prefs.keepAhead.value, (sourceId to titleId) in recent)
        if (count <= 0) return@withLock
        val cached = titles.cached(sourceId, titleId) ?: return@withLock
        val missing = keepAheadChapters(
            chapters = cached.chapters,
            branch = titlePrefs?.branch,
            readIds = dao.readChapterIds(sourceId, titleId).toSet(),
            downloadedIds = dao.downloadedChapterIds(sourceId, titleId).toSet(),
            count = count,
        )
        if (missing.isEmpty()) return@withLock
        queue.enqueueAll(sourceId, titleId, missing, cached.details.title, cached.details.coverUrl)
    }

    private inline fun runSafely(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("KeepAhead", e.message ?: e.toString())
        }
    }

    companion object {
        /** The default count covers this many most recently read titles (Continue reading). */
        const val RECENT_TITLES = 10
    }
}
