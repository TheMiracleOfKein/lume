package com.lume.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import com.lume.app.AppContainer
import com.lume.app.R
import com.lume.app.data.continuity.ReadingRecorder
import com.lume.app.data.db.PageBookmarkEntity
import com.lume.app.data.enhance.PageEnhancer
import com.lume.app.data.db.TitlePrefsEntity
import com.lume.app.data.locale.appString
import com.lume.app.data.prefs.ReaderSettings
import com.lume.app.data.userMessage
import com.lume.app.data.title.TitleLoad
import com.lume.app.domain.Chapter
import com.lume.app.domain.ChapterNeighbours
import com.lume.app.domain.PreloadPacer
import com.lume.app.domain.chaptersToPreload
import com.lume.app.domain.chapterNeighbours
import com.lume.app.domain.hasChapterBeyond
import com.lume.app.domain.CloudflareException
import com.lume.app.domain.ComicPage
import com.lume.app.domain.ReaderMode
import com.lume.app.domain.ReaderTheme
import com.lume.app.domain.chapterBranches
import com.lume.app.domain.chapterCopies
import com.lume.app.domain.dedupeChapters
import com.lume.app.domain.dedupeKey
import com.lume.app.domain.inReadingOrder
import com.lume.app.domain.ReadProgressSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.lume.app.domain.pageData
import java.net.URI

/** Pages after the current one that "Enhance pages" prepares ahead (GPU work, so few). */
private const val ENHANCE_AHEAD = 2

/**
 * Everything the reader knows lives here; `ReaderScreen` only draws it.
 *
 * Position is a chapter-relative [ReaderAnchor]. It is kept in [SavedStateHandle] (so after
 * process death the reader reopens the chapter you were actually in, not the route's chapter),
 * saved to Room 400 ms after scrolling stops, and flushed on stop / when the reader closes in a
 * scope that outlives the screen.
 */
@OptIn(FlowPreview::class)
class ReaderViewModel(
    private val app: AppContainer,
    val sourceId: String,
    val titleId: String,
    routeChapterId: String,
    /** Explicit target (bookmark, Continue); null = resume this chapter's own progress. */
    routePage: Int?,
    routeOffset: Float?,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val dao = app.dao

    // ---- Title ----------------------------------------------------------------------------
    var titleName by mutableStateOf("")
        private set
    var coverUrl by mutableStateOf<String?>(null)
        private set
    private var typeLabel: String? = null

    /** Reading order (oldest → newest). */
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
        private set

    /** Every copy of every chapter (all teams and linked sources), for falling back. */
    private var allCopies: List<Chapter> = emptyList()

    /** The title's chapter list shows every team's copy ("All"), so the reader does too. */
    private var showAllCopies = false

    /** The current chapter's copies across teams and linked sources (empty when there is only one). */
    val translations: List<Chapter>
        get() = currentChapter?.let { chapterCopies(allCopies, it) }.orEmpty()

    /** True when the main source has multiple real translation teams (not per-chapter slugs). */
    val hasMultipleTeams: Boolean
        get() = chapterBranches(allCopies).isNotEmpty()

    /**
     * Set when a chapter came from another source than its own because its own failed
     * ("Loaded from MangaDex"); the screen shows it once and clears it.
     */
    var fallbackNotice by mutableStateOf<String?>(null)
        private set

    fun clearFallbackNotice() {
        fallbackNotice = null
    }

    // ---- Load state -----------------------------------------------------------------------
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var cloudflareUri by mutableStateOf<URI?>(null)
        private set

    var loaded by mutableStateOf<List<LoadedChapter>>(emptyList())
        private set
    var strip by mutableStateOf<List<ReaderStripItem>>(emptyList())
        private set

    /**
     * Changes whenever the strip is rebuilt from scratch (first load, retry, another chapter).
     * The screen keys its list / pager state on it and restores to [anchor] once per session.
     */
    var session by mutableIntStateOf(0)
        private set

    // ---- Position ------------------------------------------------------------------------
    /** Latest position. Not snapshot state on purpose: it changes every scroll frame. */
    var anchor: ReaderAnchor = ReaderAnchor(routeChapterId, routePage ?: 0, routeOffset ?: 0f)
        private set
    var currentChapterId by mutableStateOf(routeChapterId)
        private set
    var currentPageIndex by mutableIntStateOf(0)
        private set
    val currentChapter: Chapter?
        get() = chapters.firstOrNull { chapterIdsMatch(it.id, currentChapterId) }
    /** The chapters before and after the current one in reading order (null at either end). */
    val neighbours: ChapterNeighbours
        get() = chapterNeighbours(chapters, currentChapterId)
    /**
     * Whether a chapter lies beyond the end of what is loaded (the strip's edge), not beyond the
     * chapter currently tracked: the tracked one can lag behind the list while a swipe lands in
     * the next chapter.
     */
    fun hasChapterBeyondStrip(forward: Boolean): Boolean {
        val edge = (if (forward) loaded.lastOrNull() else loaded.firstOrNull())?.chapter?.id ?: currentChapterId
        return hasChapterBeyond(chapters, edge, forward)
    }
    val currentChapterPageCount: Int
        get() = loaded.firstOrNull { chapterIdsMatch(it.chapter.id, currentChapterId) }?.pages?.size ?: 0

    /** Known width / height per page, keyed by [aspectKey]. */
    private val aspects = mutableStateMapOf<String, Float>()

    /** The page the "Share panel" dialog works on. Kept here (too big for a Bundle) so rotating doesn't close it. */
    internal var panelShare by mutableStateOf<PanelSharePage?>(null)
        private set

    internal fun openPanelShare(page: PanelSharePage) {
        panelShare = page
    }

    fun closePanelShare() {
        panelShare = null
    }

    // ---- Settings ------------------------------------------------------------------------
    var settings by mutableStateOf(ReaderSettings())
        private set

    /** The screen waits for this so it never lays out pages in the default mode first. */
    var settingsReady by mutableStateOf(false)
        private set

    // ---- Library + page bookmarks --------------------------------------------------------
    val inLibrary: StateFlow<Boolean> =
        dao.observeIsBookmarked(sourceId, titleId).stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val pageBookmarks: StateFlow<List<PageBookmarkEntity>> =
        dao.observePageBookmarks(sourceId, titleId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---- Saving --------------------------------------------------------------------------
    private val pendingSave = MutableStateFlow<ReaderAnchor?>(null)
    private var dirty = false
    private val markedRead = HashSet<String>()
    private val visited = LinkedHashSet<String>()
    private val prefetchMutex = Mutex()

    /** Page lists fetched for chapters (ahead or opened), so their cached images are found again. */
    private val aheadPages = HashMap<String, AheadPages>()
    private var chapterPreloadJob: Job? = null
    private var chapterPreloadFrom: String? = null
    private val pacer = PreloadPacer()
    private var loadJob: Job? = null

    private val routeHasTarget = routePage != null

    init {
        PageEnhancer.acquireSession()
        // Back from process death: the chapter and spot you were really in.
        val savedChapter = savedState.get<String>(KEY_CHAPTER)
        if (savedChapter != null) {
            anchor = ReaderAnchor(
                savedChapter,
                savedState.get<Int>(KEY_PAGE) ?: 0,
                savedState.get<Float>(KEY_OFFSET) ?: 0f,
            )
        }
        currentChapterId = anchor.chapterId
        viewModelScope.launch { initSettings() }
        viewModelScope.launch {
            pendingSave.filterNotNull().debounce(SAVE_DEBOUNCE_MS).collect { persist(it) }
        }
        // A solved Cloudflare check / reconnect while the error screen is up: try again.
        viewModelScope.launch {
            app.http.networkEpoch.drop(1).collect { if (error != null) reload() }
        }
        load(anchor, explicit = savedChapter != null || routeHasTarget)
    }

    // ---- Loading ---------------------------------------------------------------------------

    fun retry() = reload()

    private fun reload() {
        // A retry asks the source again: the stored page list may be the broken one.
        aheadPages.keys.removeAll { chapterIdsMatch(it, anchor.chapterId) }
        load(anchor, explicit = true)
    }

    /**
     * Opens [target]'s chapter as a fresh strip. When [explicit] is false the chapter's own saved
     * position is used, unless that chapter was finished (then it starts from the top).
     */
    private fun load(target: ReaderAnchor, explicit: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = loaded.isEmpty()
            error = null
            cloudflareUri = null
            runCatching {
                if (chapters.isEmpty()) loadTitle()
                val ch = chapters.firstOrNull { chapterIdsMatch(it.id, target.chapterId) }
                    ?: error(appString(R.string.error_chapter_not_found))
                val pages = loadPagesFor(ch)
                if (pages.isEmpty()) error(appString(R.string.error_no_pages_offline))
                val saved = dao.getChapterProgress(sourceId, titleId, ch.id)
                saved?.let { loadAspects(ch.id, it.pageAspectsJson) }
                val start = when {
                    explicit -> target.copy(chapterId = ch.id)
                    saved != null && !saved.completed -> ReaderAnchor(ch.id, saved.pageIndex, saved.pageOffset)
                    else -> ReaderAnchor(ch.id, 0, 0f)
                }
                LoadedChapter(ch, pages) to start.copy(pageIndex = start.pageIndex.coerceIn(0, pages.size - 1))
            }.onSuccess { (first, start) ->
                replaceLoaded(listOf(first))
                // Stopped with the next chapter's divider at the top: that divider has to exist
                // before the list is built, or the spot can't be restored exactly.
                if (isAtChapterEnd(start, first.pages.size)) prefetchNextChapter()
                anchor = start
                currentChapterId = start.chapterId
                currentPageIndex = start.pageIndex
                visited.clear()
                visited += start.chapterId
                lastFirstVisible = -1
                session++
                loading = false
                warmed.clear()
                warmAhead()
                preloadChaptersAhead(force = true)
                prefetchNextChapter()
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                loading = false
                if (e is CloudflareException) {
                    cloudflareUri = e.uri
                    app.http.requestChallenge(e.uri)
                    error = appString(R.string.error_cloudflare_needed)
                } else {
                    app.errorLog.record(sourceId, e)
                    error = e.userMessage()
                }
            }
        }
    }

    private suspend fun loadTitle() {
        val known = when (val r = app.titles.stream(sourceId, titleId).first { it !is TitleLoad.Loading }) {
            is TitleLoad.Ready -> r.title
            is TitleLoad.Failed -> throw r.error
            TitleLoad.Loading -> error(appString(R.string.error_no_title_offline))
        }
        titleName = known.details.title
        coverUrl = known.details.coverUrl
        typeLabel = known.details.typeLabel
        if (known.chapters.isEmpty()) error(appString(R.string.error_no_chapters))
        allCopies = known.chapters
        // Next / previous follow the chapter list: one copy per chapter, continuing with the team
        // of the chapter that was opened.
        val prefs = dao.getTitlePrefs(sourceId, titleId)
        val opened = known.chapters.firstOrNull { chapterIdsMatch(it.id, currentChapterId) }
        showAllCopies = prefs?.showDuplicates == true
        chapters = readingList(opened?.branchId ?: prefs?.branch, opened)
    }

    private fun readingList(branch: String?, opened: Chapter?): List<Chapter> =
        if (showAllCopies) {
            allCopies.inReadingOrder()
        } else {
            val deduped = dedupeChapters(allCopies, branch)
            val withOpened = if (opened != null && deduped.none { it.id == opened.id }) {
                val key = dedupeKey(opened)
                deduped.filterNot { dedupeKey(it) == key } + opened
            } else {
                deduped
            }
            withOpened.inReadingOrder()
        }

    /**
     * Downloaded pages first. Otherwise the chapter's own source (a linked source for its
     * chapters); when that fails, another source's or team's copy of the same chapter. The
     * chapter keeps its id either way, so the position and read mark stay where they are.
     */
    private suspend fun loadPagesFor(ch: Chapter, notice: Boolean = true): List<ComicPage> {
        withContext(Dispatchers.IO) { app.downloads.localPages(sourceId, titleId, ch.id) }?.let { return it }
        // Fetched ahead: the images are cached under these URLs, so asking again could miss them.
        aheadPages[ch.id]?.let { ahead ->
            val fresh = System.currentTimeMillis() - ahead.fetchedAt < PreloadPacer.PAGE_LIST_FRESH_MS
            if (fresh || ahead.fullyCached) return ahead.pages
        }
        val served = app.titles.loadPages(sourceId, titleId, ch, allCopies)
        if (served.fallback && notice) {
            fallbackNotice = appString(R.string.reader_loaded_from, served.source.manifest.name)
        }
        aheadPages[ch.id] = AheadPages(served.pages, System.currentTimeMillis())
        return served.pages
    }

    // ---- Loading chapters ahead ------------------------------------------------------------

    /** A chapter's page list and when it was fetched; [fullyCached] once every image is on disk. */
    private class AheadPages(val pages: List<ComicPage>, val fetchedAt: Long, var fullyCached: Boolean = false)

    /**
     * Loads the images of the [ReaderSettings.preloadChapters] chapters after the current one into
     * the disk cache, one image at a time with pauses (see [PreloadPacer]). Restarts when the
     * current chapter changes; images already cached are skipped.
     */
    private fun preloadChaptersAhead(force: Boolean = false) {
        if (!settingsReady) return
        val count = settings.preloadChapters
        if (count <= 0 || pacer.gaveUp) {
            chapterPreloadJob?.cancel()
            chapterPreloadFrom = null
            return
        }
        val from = currentChapterId
        if (!force && chapterPreloadFrom == from && chapterPreloadJob?.isActive == true) return
        chapterPreloadJob?.cancel()
        chapterPreloadFrom = from
        chapterPreloadJob = viewModelScope.launch {
            delay(PreloadPacer.START_DELAY_MS)
            // Downloaded chapters need nothing and don't count.
            val targets = ArrayList<Chapter>()
            for (ch in chaptersToPreload(chapters, from, chapters.size)) {
                if (targets.size >= count) break
                val local = withContext(Dispatchers.IO) { app.downloads.localPages(sourceId, titleId, ch.id) }
                if (local == null) targets += ch
            }
            for (ch in targets) {
                if (pacer.gaveUp) return@launch
                val pages = runCatching { loadPagesFor(ch, notice = false) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    .getOrNull()
                if (pages == null) {
                    pacer.onFailure()
                    delay(pacer.nextImageDelayMs())
                    continue
                }
                if (cacheChapterImages(ch.id, pages)) aheadPages[ch.id]?.fullyCached = true
                delay(pacer.nextChapterDelayMs())
            }
        }
    }

    /** Caches [pages] one by one; true when every web page ended up in the disk cache. */
    private suspend fun cacheChapterImages(chapterId: String, pages: List<ComicPage>): Boolean {
        val loader = app.imageLoader
        val width = app.app.resources.displayMetrics.widthPixels
        var all = true
        for ((index, page) in pages.withIndex()) {
            if (pacer.gaveUp) return false
            val url = page.imageUrl
            if (!url.startsWith("http")) continue
            val cached = withContext(Dispatchers.IO) {
                loader.diskCache?.openSnapshot(url)?.use { true } ?: false
            }
            if (cached) continue
            val result = loader.execute(
                ImageRequest.Builder(app.app)
                    .data(pageData(url))
                    // Small decode: the point is the bytes on disk (and the page's shape).
                    .size(width / 2, MAX_DRAW_PX / 2)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .crossfade(false)
                    .build(),
            )
            val image = result.image
            if (result is SuccessResult && image != null) {
                pacer.onSuccess()
                warmed += url
                if (image.width > 0 && image.height > 0) {
                    reportAspect(chapterId, index, image.width.toFloat() / image.height)
                }
            } else {
                pacer.onFailure()
                all = false
            }
            delay(pacer.nextImageDelayMs())
        }
        return all
    }

    private fun replaceLoaded(list: List<LoadedChapter>) {
        loaded = list
        strip = buildReaderStrip(list, stripLayout())
    }

    // ---- Layout of the paged modes ---------------------------------------------------------

    /** Landscape or a wide screen: spreads in "Auto", no splitting. Set by the screen. */
    private var wideScreen by mutableStateOf(false)

    fun onWideScreen(wide: Boolean) {
        if (wide == wideScreen) return
        wideScreen = wide
        rebuildStrip()
    }

    val spreadsActive: Boolean
        get() = settings.mode != ReaderMode.Webtoon && when (settings.spreads) {
            ReaderSettings.SPREADS_ALWAYS -> true
            ReaderSettings.SPREADS_AUTO -> wideScreen
            else -> false
        }

    private val splitActive: Boolean
        get() = settings.mode != ReaderMode.Webtoon && settings.splitWide && !spreadsActive && !wideScreen

    private fun stripLayout() = StripLayout(
        splitWide = splitActive,
        spreads = spreadsActive,
        coverAlone = settings.spreadCoverAlone,
        rightToLeft = settings.mode == ReaderMode.Rtl,
        aspect = ::aspectOf,
    )

    /**
     * Lays the loaded chapters out again (split pages or spreads changed). The screen keeps its
     * pager and moves it to [anchor], so the page on screen stays.
     */
    private fun rebuildStrip() {
        if (loaded.isEmpty()) return
        val next = buildReaderStrip(loaded, stripLayout())
        if (next != strip) strip = next
    }

    /** Seamless reading: keep the chapter after the last loaded one ready, images warmed. */
    private suspend fun prefetchNextChapter() {
        if (!settingsReady || !settings.seamlessReading) return
        prefetchMutex.withLock {
            val last = loaded.lastOrNull() ?: return
            val idx = chapters.indexOfFirst { chapterIdsMatch(it.id, last.chapter.id) }
            val next = chapters.getOrNull(idx + 1) ?: return
            if (loaded.any { chapterIdsMatch(it.chapter.id, next.id) }) return
            val pages = runCatching { loadPagesFor(next, notice = false) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrNull()?.takeIf { it.isNotEmpty() } ?: return
            dao.getChapterProgress(sourceId, titleId, next.id)?.let { loadAspects(next.id, it.pageAspectsJson) }
            // The strip may have been replaced (another chapter opened) while this loaded.
            if (loaded.lastOrNull()?.chapter?.id != last.chapter.id) return
            replaceLoaded(loaded + LoadedChapter(next, pages))
            warmAhead()
        }
    }

    /**
     * Loads the chapter before the first loaded one when the user scrolls backward to the start
     * of the strip (never on initial open or while scrolling forward).
     */
    fun requestPreviousChapter(forSession: Int) {
        if (forSession != session) return
        if (!settingsReady || !settings.seamlessReading || settings.mode != ReaderMode.Webtoon) return
        viewModelScope.launch { prefetchPreviousChapter(forSession) }
    }

    /**
     * Seamless webtoon reading: scrolling near the top puts the chapter before the first loaded
     * one above it. The list keeps its spot by item keys, so nothing on screen moves.
     */
    private suspend fun prefetchPreviousChapter(forSession: Int) {
        if (!settingsReady || !settings.seamlessReading || settings.mode != ReaderMode.Webtoon) return
        if (forSession != session) return
        prefetchMutex.withLock {
            if (forSession != session) return
            val first = loaded.firstOrNull() ?: return
            val idx = chapters.indexOfFirst { chapterIdsMatch(it.id, first.chapter.id) }
            val previous = chapters.getOrNull(idx - 1) ?: return
            if (idx <= 0 || loaded.any { chapterIdsMatch(it.chapter.id, previous.id) }) return
            val pages = runCatching { loadPagesFor(previous, notice = false) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrNull()?.takeIf { it.isNotEmpty() } ?: return
            dao.getChapterProgress(sourceId, titleId, previous.id)?.let { loadAspects(previous.id, it.pageAspectsJson) }
            if (forSession != session || loaded.firstOrNull()?.chapter?.id != first.chapter.id) return
            lastFirstVisible = -1
            replaceLoaded(listOf(LoadedChapter(previous, pages)) + loaded)
        }
    }

    /** Page URLs already sent to the image cache in this session. */
    private val warmed = HashSet<String>()

    /**
     * Loads the [ReaderSettings.preloadPages] pages after the current one (across chapters) into
     * the image cache, and learns their sizes on the way (for split pages and spreads).
     */
    private fun warmAhead() {
        val count = settings.preloadPages
        if (count <= 0) return
        val strip = strip
        val from = stripIndexOf(strip, anchor).coerceAtLeast(0)
        val loader = app.imageLoader
        val width = app.app.resources.displayMetrics.widthPixels
        var left = count
        var enhanceLeft = ENHANCE_AHEAD
        var i = from + 1
        while (left > 0 && i < strip.size) {
            val pages = when (val item = strip[i]) {
                is ReaderStripItem.Page -> listOf(item)
                is ReaderStripItem.Spread -> listOfNotNull(item.first, item.second)
                is ReaderStripItem.Divider -> emptyList()
            }
            for (p in pages) {
                left--
                if (!warmed.add(p.page.imageUrl)) continue
                // The next pages are enhanced ahead too, so they are sharp when reached.
                if (settings.enhancePages && enhanceLeft-- > 0) {
                    val url = p.page.imageUrl
                    viewModelScope.launch { PageEnhancer.enhance(app.app, url, onScreen = false) }
                }
                val chapterId = p.chapter.id
                val index = p.indexInChapter
                loader.enqueue(
                    ImageRequest.Builder(app.app)
                        .data(pageData(p.page.imageUrl))
                        // Screen-wide is enough for the cache; the reader decodes detail itself.
                        .size(width, MAX_DRAW_PX)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .crossfade(false)
                        .listener(
                            onSuccess = { _, result ->
                                val image = result.image
                                if (image.width > 0 && image.height > 0) {
                                    reportAspect(chapterId, index, image.width.toFloat() / image.height)
                                }
                            },
                            onError = { _, _ -> warmed.remove(p.page.imageUrl) },
                        )
                        .build(),
                )
            }
            i++
        }
    }

    // ---- Position ---------------------------------------------------------------------------

    /**
     * Called by the screen when the visible position changes (never while it is restoring),
     * tagged with the [session] its list was built for.
     * [finished] are chapters whose ending is on screen; [firstVisibleIndex] and
     * [lastVisibleIndex] drive loading the chapters before and after.
     */
    fun onPosition(forSession: Int, next: ReaderAnchor, finished: Set<String>, firstVisibleIndex: Int, lastVisibleIndex: Int) {
        // A list from a previous session (being torn down) must not move the new position.
        if (forSession != session) return
        val chapterChanged = !chapterIdsMatch(next.chapterId, anchor.chapterId)
        anchor = next
        dirty = true
        if (chapterChanged) {
            currentChapterId = next.chapterId
            preloadChaptersAhead()
        }
        if (currentPageIndex != next.pageIndex) currentPageIndex = next.pageIndex
        pendingSave.value = next
        recorder.track(next.chapterId, next.pageIndex)

        // Scrolling into a later chapter means the earlier ones you read were finished.
        val order = loaded.indexOfFirst { chapterIdsMatch(it.chapter.id, next.chapterId) }
        val passed = visited.filter { id ->
            val i = loaded.indexOfFirst { chapterIdsMatch(it.chapter.id, id) }
            i in 0 until order
        }
        visited += next.chapterId
        val count = loaded.firstOrNull { chapterIdsMatch(it.chapter.id, next.chapterId) }?.pages?.size ?: 0
        val done = buildSet {
            addAll(finished.filter { id -> visited.any { chapterIdsMatch(it, id) } })
            addAll(passed)
            if (isAtChapterEnd(next, count)) add(next.chapterId)
        }
        done.forEach(::markFinished)

        val scrolledBack = lastFirstVisible >= 0 && firstVisibleIndex < lastFirstVisible
        lastFirstVisible = firstVisibleIndex
        if (settings.seamlessReading && strip.size - 1 - lastVisibleIndex <= PREFETCH_WHEN_REMAINING) {
            viewModelScope.launch { prefetchNextChapter() }
        }
        if (settings.seamlessReading && settings.mode == ReaderMode.Webtoon &&
            scrolledBack && firstVisibleIndex <= PREFETCH_PREVIOUS_WHEN_WITHIN
        ) {
            viewModelScope.launch { prefetchPreviousChapter(forSession) }
        }
        if (chapterChanged || next.pageIndex != lastWarmedFrom) {
            lastWarmedFrom = next.pageIndex
            warmAhead()
        }
    }

    private var lastWarmedFrom = -1
    private var lastFirstVisible = -1

    // ---- Reading statistics -----------------------------------------------------------------

    private val recorder = ReadingRecorder(app, sourceId, titleId, { titleName }, countsPages = true)

    /** A chapter counts as read (and trackers move) only once you reach its end. */
    private fun markFinished(chapterId: String) {
        // Incognito: nothing about this reading is kept (read marks, trackers, downloads).
        if (recorder.incognito) return
        if (!markedRead.add(chapterId)) return
        val lc = loaded.firstOrNull { chapterIdsMatch(it.chapter.id, chapterId) }
        val leftBehind: (suspend () -> Unit)? = if (lc != null && !chapterIdsMatch(chapterId, anchor.chapterId)) {
            // Left behind at its end: reopening it from the list starts from the top.
            { writeChapterProgress(ReaderAnchor(lc.chapter.id, lc.pages.size - 1, 1f), lc.pages.size, completed = true) }
        } else {
            null
        }
        recorder.markRead(chapterId, chapters, leftBehind)
    }

    fun aspectOf(chapterId: String, pageIndex: Int): Float? = aspects[aspectKey(chapterId, pageIndex)]

    fun reportAspect(chapterId: String, pageIndex: Int, aspect: Float) {
        if (aspect <= 0f || aspect.isNaN() || aspect.isInfinite()) return
        val key = aspectKey(chapterId, pageIndex)
        val old = aspects[key]
        if (old == null || kotlin.math.abs(old - aspect) / old > 0.005f) {
            aspects[key] = aspect
            // A page turning out to be a double page changes split pages and spreads.
            val wasWide = (old ?: 0f) > WIDE_PAGE_ASPECT
            if ((splitActive || spreadsActive) && wasWide != aspect > WIDE_PAGE_ASPECT) rebuildStrip()
        }
    }

    private fun loadAspects(chapterId: String, json: String) {
        decodeAspects(json).forEach { (i, a) -> aspects.putIfAbsent(aspectKey(chapterId, i), a) }
    }

    private fun aspectsFor(chapterId: String, pageCount: Int): String {
        val prefix = aspectKey(chapterId, 0).dropLast(1)
        val map = aspects.entries
            .filter { it.key.startsWith(prefix) }
            .mapNotNull { e -> e.key.removePrefix(prefix).toIntOrNull()?.let { it to e.value } }
            .toMap()
        return encodeAspects(map, pageCount)
    }

    /** Save now, in a scope that survives this ViewModel (Back, stop, process going away). */
    fun flush() {
        recorder.finish()
        if (!dirty) return
        dirty = false
        val a = anchor
        savedState[KEY_CHAPTER] = a.chapterId
        savedState[KEY_PAGE] = a.pageIndex
        savedState[KEY_OFFSET] = a.pageOffset
        if (recorder.incognito) return
        val lc = loaded.firstOrNull { chapterIdsMatch(it.chapter.id, a.chapterId) } ?: return
        val count = lc.pages.size
        val atEnd = isAtChapterEnd(a, count)
        val aspectsJson = aspectsFor(a.chapterId, count)
        app.appScope.launch {
            withContext(NonCancellable) {
                persistSnapshot(a, lc, count, atEnd, aspectsJson)
            }
        }
    }

    private suspend fun persist(a: ReaderAnchor) {
        savedState[KEY_CHAPTER] = a.chapterId
        savedState[KEY_PAGE] = a.pageIndex
        savedState[KEY_OFFSET] = a.pageOffset
        // Incognito: the spot survives rotation (saved state) but never reaches history.
        if (recorder.incognito) {
            if (anchor == a) dirty = false
            return
        }
        val lc = loaded.firstOrNull { chapterIdsMatch(it.chapter.id, a.chapterId) } ?: return
        val count = lc.pages.size
        val atEnd = isAtChapterEnd(a, count)
        persistSnapshot(a, lc, count, atEnd, aspectsFor(a.chapterId, count))
        if (anchor == a) dirty = false
    }

    private suspend fun persistSnapshot(
        a: ReaderAnchor,
        lc: LoadedChapter,
        count: Int,
        atEnd: Boolean,
        aspectsJson: String,
    ) {
        recorder.saveChapterProgress(a.chapterId, a.pageIndex, a.pageOffset, count, atEnd, aspectsJson)
        reportToServer(lc.chapter, a.pageIndex, atEnd)
        recorder.saveHistory(
            chapter = lc.chapter,
            coverUrl = coverUrl,
            typeLabel = typeLabel,
            position = a.pageIndex,
            count = count,
            offset = a.pageOffset,
            pageImageUrl = lc.pages.getOrNull(a.pageIndex)?.imageUrl,
            mediaKind = "comics",
        )
    }

    private var serverReport: Job? = null
    private var serverReportFinished = false

    /**
     * Tells a server that keeps reading progress (Komga, Kavita) where you are. Fire and forget:
     * it waits a moment so scrolling sends one update, and a failure is ignored. The scope
     * outlives the reader, so the last position still goes out after Back.
     */
    private fun reportToServer(chapter: Chapter, pageIndex: Int, finished: Boolean) {
        val sink = app.sources.engineById(sourceId) as? ReadProgressSink ?: return
        if (serverReportFinished && serverReport?.isActive == true) return
        serverReport?.cancel()
        serverReportFinished = finished
        serverReport = app.appScope.launch(Dispatchers.IO) {
            if (!finished) delay(SERVER_REPORT_DELAY_MS)
            runCatching { sink.reportProgress(chapter, pageIndex, finished) }
        }
    }

    private suspend fun writeChapterProgress(a: ReaderAnchor, count: Int, completed: Boolean) {
        recorder.saveChapterProgress(a.chapterId, a.pageIndex, a.pageOffset, count, completed, aspectsFor(a.chapterId, count))
    }

    // ---- Navigation inside the reader ------------------------------------------------------

    /** Previous / next chapter without leaving the reader (one reader in the back stack). */
    fun goChapter(delta: Int) {
        val next = (if (delta < 0) neighbours.previous else neighbours.next) ?: return
        flush()
        load(ReaderAnchor(next.id, 0, 0f), explicit = false)
    }

    /**
     * Reads [copy] (another team's translation of the current chapter) at the same page, and
     * follows its team from here on: next / previous, and the title's preferred team.
     */
    fun switchTranslation(copy: Chapter) {
        if (chapterIdsMatch(copy.id, currentChapterId)) return
        val page = currentPageIndex
        flush()
        chapters = readingList(copy.branchId, copy)
        copy.branchId?.let { branch ->
            viewModelScope.launch {
                val row = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
                dao.upsertTitlePrefs(row.copy(branch = branch))
            }
        }
        // load() clamps the page to the new chapter's page count.
        load(ReaderAnchor(copy.id, page, 0f), explicit = true)
    }

    /** Jump to a page bookmark (a fresh strip starting in its chapter). */
    fun jumpTo(bookmark: PageBookmarkEntity) {
        flush()
        load(ReaderAnchor(bookmark.chapterId, bookmark.pageIndex, bookmark.pageOffset), explicit = true)
    }

    fun solveChallenge() {
        val uri = cloudflareUri ?: return
        viewModelScope.launch { app.http.requestChallenge(uri) }
    }

    // ---- Library + bookmarks ---------------------------------------------------------------

    fun toggleLibrary() {
        viewModelScope.launch {
            if (inLibrary.value) {
                app.library.remove(sourceId, titleId)
            } else {
                app.library.add(sourceId, titleId, titleName, coverUrl, typeLabel)
            }
        }
    }

    /** Pins the current spot; returns the new bookmark's id through [onSaved]. */
    fun addPageBookmark(onSaved: (Long) -> Unit) {
        val a = anchor
        val lc = loaded.firstOrNull { chapterIdsMatch(it.chapter.id, a.chapterId) } ?: return
        viewModelScope.launch {
            val id = dao.insertPageBookmark(
                PageBookmarkEntity(
                    sourceId = sourceId,
                    titleId = titleId,
                    chapterId = lc.chapter.id,
                    chapterName = lc.chapter.title,
                    pageIndex = a.pageIndex,
                    pageOffset = a.pageOffset,
                    pageImageUrl = lc.pages.getOrNull(a.pageIndex)?.imageUrl,
                ),
            )
            onSaved(id)
        }
    }

    fun setBookmarkNote(id: Long, note: String) {
        viewModelScope.launch { dao.updatePageBookmarkNote(id, note.trim().ifEmpty { null }) }
    }

    fun deletePageBookmark(id: Long) {
        viewModelScope.launch { dao.deletePageBookmark(id) }
    }

    /** Puts a just-deleted bookmark back (undo). */
    fun restorePageBookmark(bookmark: PageBookmarkEntity) {
        viewModelScope.launch { dao.insertPageBookmark(bookmark) }
    }

    // ---- Settings ---------------------------------------------------------------------------

    /**
     * Global prefs combined with this title's overrides, read once. After that only the sheet
     * changes [settings], so a DataStore round trip can no longer snap a slider back.
     */
    private suspend fun initSettings() {
        val global = app.prefs.readerSettings.first()
        val titlePrefs = dao.getTitlePrefs(sourceId, titleId)
        settings = global.copy(
            mode = titlePrefs?.readerMode?.let { ReaderMode.fromPrefs(it) } ?: global.mode,
            theme = titlePrefs?.readerTheme?.let { ReaderTheme.entries.getOrElse(it) { global.theme } } ?: global.theme,
            gap = titlePrefs?.gap ?: global.gap,
        )
        settingsReady = true
        // The first chapter may have arrived before the settings: lay it out for them.
        rebuildStrip()
        if (settings.seamlessReading && loaded.isNotEmpty()) prefetchNextChapter()
        if (loaded.isNotEmpty()) preloadChaptersAhead(force = true)
    }

    /** Live edit from the sheet (slider drag); [commit] also writes it as the new default. */
    fun updateSettings(next: ReaderSettings, commit: Boolean) {
        val turnedSeamlessOn = next.seamlessReading && !settings.seamlessReading
        val old = settings
        settings = next
        if (layoutChanged(old, next)) rebuildStrip()
        if (commit) viewModelScope.launch { app.prefs.setReaderSettings(next) }
        if (turnedSeamlessOn) viewModelScope.launch { prefetchNextChapter() }
        if (next.enhancePages && !old.enhancePages) warmAhead()
        if (next.preloadChapters != old.preloadChapters) preloadChaptersAhead(force = true)
    }

    private fun layoutChanged(a: ReaderSettings, b: ReaderSettings) =
        a.mode != b.mode || a.splitWide != b.splitWide || a.spreads != b.spreads || a.spreadCoverAlone != b.spreadCoverAlone

    fun saveSettingsForTitle(next: ReaderSettings) {
        val old = settings
        settings = next
        if (layoutChanged(old, next)) rebuildStrip()
        viewModelScope.launch {
            // Keep the chapter list settings stored in the same row.
            val base = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            dao.upsertTitlePrefs(
                base.copy(
                    readerMode = next.mode.prefsIndex,
                    readerTheme = next.theme.ordinal,
                    gap = next.gap,
                ),
            )
        }
    }

    /** Defaults for everything, saved; this title's own mode, theme and gap overrides are dropped too. */
    fun resetSettings() {
        updateSettings(ReaderSettings(), commit = true)
        viewModelScope.launch {
            val prefs = dao.getTitlePrefs(sourceId, titleId) ?: return@launch
            dao.upsertTitlePrefs(prefs.copy(readerMode = null, readerTheme = null, gap = null))
        }
    }

    override fun onCleared() {
        flush()
        PageEnhancer.releaseSession()
        // "Delete after reading": chapters finished in this session lose their download.
        if (app.prefs.deleteAfterRead.value && markedRead.isNotEmpty()) {
            val finished = markedRead.toList()
            app.appScope.launch(Dispatchers.IO) {
                finished.forEach { id -> runCatching { app.downloads.delete(sourceId, titleId, id) } }
            }
        }
    }

    private companion object {
        const val KEY_CHAPTER = "reader.chapterId"
        const val KEY_PAGE = "reader.pageIndex"
        const val KEY_OFFSET = "reader.pageOffset"
        const val SAVE_DEBOUNCE_MS = 400L

        /** Start loading the next chapter this many strip items before the end. */
        const val PREFETCH_WHEN_REMAINING = 12

        /** How long the position must stay put before it is sent to a server. */
        const val SERVER_REPORT_DELAY_MS = 2_000L

        /** Seamless webtoon: load the chapter before this close to the start of the strip. */
        const val PREFETCH_PREVIOUS_WHEN_WITHIN = 3

        fun aspectKey(chapterId: String, pageIndex: Int) = "$chapterId\u0000$pageIndex"
    }
}
