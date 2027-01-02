package com.lume.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lume.app.AppContainer
import com.lume.app.R
import com.lume.app.data.ai.NovelAiBatchState
import com.lume.app.data.bridge.BridgeSearchRow
import com.lume.app.data.bridge.RelatedTitleCandidate
import com.lume.app.data.bridge.hasCrossModeBridge
import com.lume.app.data.bridge.oppositeBridgeKind
import com.lume.app.data.db.BookmarkEntity
import com.lume.app.data.db.ChapterProgressEntity
import com.lume.app.data.db.CrossModeLinkEntity
import com.lume.app.data.db.PageBookmarkEntity
import com.lume.app.data.db.ProgressEntity
import com.lume.app.data.db.TitlePrefsEntity
import com.lume.app.data.db.TitleSourceEntity
import com.lume.app.data.db.TrackerLinkEntity
import com.lume.app.data.db.WATCHED_TITLES_LIMIT
import com.lume.app.data.similar.SimilarResult
import com.lume.app.data.similar.SimilarTitle
import com.lume.app.data.source.SourceEngines
import com.lume.app.data.title.SourceCandidate
import com.lume.app.data.title.SourceLookup
import com.lume.app.data.locale.appString
import com.lume.app.data.userMessage
import com.lume.app.data.title.TitleLoad
import com.lume.app.domain.AdaptationHint
import com.lume.app.domain.BridgeAnchor
import com.lume.app.domain.Chapter
import com.lume.app.domain.ChapterListOptions
import com.lume.app.domain.ChapterReadState
import com.lume.app.domain.LinkedChapterId
import com.lume.app.domain.MediaKind
import com.lume.app.domain.NovelPosition
import com.lume.app.domain.SourceChapterSummary
import com.lume.app.domain.chaptersBefore
import com.lume.app.domain.chapterNovelPosition
import com.lume.app.domain.chapterSortKey
import com.lume.app.domain.estimateMangaFromNovel
import com.lume.app.domain.estimateNovelFromManga
import com.lume.app.domain.inNovelReadingOrder
import com.lume.app.domain.inReadingOrder
import com.lume.app.domain.nextUnread
import com.lume.app.domain.parseAdaptationHint
import com.lume.app.domain.parseBridgeAnchors
import com.lume.app.domain.CloudflareException
import com.lume.app.domain.TitleDetails
import com.lume.app.domain.allNames
import com.lume.app.domain.sameNamed
import com.lume.app.domain.SearchPick
import com.lume.app.domain.pickSearchResult
import com.lume.app.domain.ReleaseForecast
import com.lume.app.domain.ReleaseForecasts
import com.lume.app.domain.summarizeSourceChapters
import com.lume.app.ui.nav.Routes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI

/**
 * Shared loading for screens that show one title. State lives in the ViewModel, so coming back
 * to the screen shows the content at once instead of replaying spinner → content.
 */
abstract class TitleBackedViewModel(
    protected val app: AppContainer,
    val sourceId: String,
    val titleId: String,
) : ViewModel() {
    protected val dao = app.dao

    private val initial = app.titles.peek(sourceId, titleId)

    var details by mutableStateOf(initial?.details)
        private set

    /** Source order (usually newest first). */
    var chapters by mutableStateOf(initial?.chapters.orEmpty())
        private set

    /** True only while there is nothing to show yet. */
    var loading by mutableStateOf(initial == null)
        private set

    /** Fetching a newer copy while cached content is on screen. */
    var refreshing by mutableStateOf(false)
        private set

    /** Set only when there is nothing to show. */
    var error by mutableStateOf<String?>(null)
        private set
    var cloudflareUri by mutableStateOf<URI?>(null)
        private set

    private var loadJob: Job? = null

    init {
        load(force = false)
        // A solved Cloudflare check or a reconnect bumps the epoch: try the network again.
        viewModelScope.launch { app.http.networkEpoch.drop(1).collect { load(force = true) } }
        // A source linked, unlinked or reordered: the merged chapter list changes.
        viewModelScope.launch {
            dao.observeTitleSources(sourceId, titleId)
                .map { rows -> rows.filter { it.state == TitleSourceEntity.LINKED }.map { Triple(it.linkSourceId, it.linkTitleId, it.priority) } }
                .distinctUntilChanged()
                .drop(1)
                .collect { load(force = false) }
        }
    }

    fun refresh() = load(force = true)

    protected fun load(force: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            app.titles.stream(sourceId, titleId, force).collect { result ->
                when (result) {
                    TitleLoad.Loading -> {
                        if (details == null) loading = true
                        error = null
                    }
                    is TitleLoad.Ready -> {
                        details = result.title.details
                        chapters = result.title.chapters
                        loading = false
                        refreshing = result.refreshing
                        error = null
                        cloudflareUri = null
                    }
                    is TitleLoad.Failed -> {
                        loading = false
                        refreshing = false
                        val e = result.error
                        if (e is CloudflareException) {
                            cloudflareUri = e.uri
                            app.http.requestChallenge(e.uri)
                            error = appString(R.string.error_cloudflare_needed)
                        } else {
                            error = e.userMessage()
                        }
                    }
                }
            }
        }
    }

    fun solveChallenge() {
        val uri = cloudflareUri ?: return
        viewModelScope.launch { app.http.requestChallenge(uri) }
    }

    protected fun <T> kotlinx.coroutines.flow.Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.Eagerly, initial)
}

class TitleViewModel(app: AppContainer, sourceId: String, titleId: String) : TitleBackedViewModel(app, sourceId, titleId) {
    val inLibrary: StateFlow<Boolean> = dao.observeIsBookmarked(sourceId, titleId).state(false)

    /** Linked, suggested and dismissed sources of this title. */
    val titleSources: StateFlow<List<TitleSourceEntity>> = app.titleSources.observe(sourceId, titleId).state(emptyList())

    /** Per source, while "Find on other sources" runs and after. */
    var lookups by mutableStateOf<List<SourceLookup>>(emptyList())
        private set
    var finding by mutableStateOf(false)
        private set

    /** Manual search query inside the Sources dialog. */
    var sourceSearchQuery by mutableStateOf("")

    /** Chapter counts per `(sourceId, titleId)` shown in the Sources dialog. */
    var sourceChapterCounts by mutableStateOf<Map<Pair<String, String>, SourceChapterCount>>(emptyMap())
        private set

    private val countPermits = Semaphore(4)
    private val countJobs = HashMap<Pair<String, String>, Job>()

    /** A source change in progress (link, unlink, make main): buttons wait. */
    var busy by mutableStateOf(false)
        private set

    /** Set after the title moved to another main source; the screen opens it. */
    var movedTo by mutableStateOf<Pair<String, String>?>(null)
        private set

    /** "Next chapter in ~3 days" or "likely on hiatus", from the chapter dates; null when unclear. */
    var forecast by mutableStateOf<ReleaseForecast?>(null)
        private set

    init {
        viewModelScope.launch {
            snapshotFlow { chapters to details?.status }
                .distinctUntilChanged()
                .collectLatest { (list, status) ->
                    val discovered = dao.libraryChapters(sourceId, titleId).mapNotNull { it.discoveredAt }
                    forecast = withContext(Dispatchers.Default) {
                        ReleaseForecasts.forecast(ReleaseForecasts.datesFor(list, discovered, status), System.currentTimeMillis())
                    }
                }
        }
    }

    init {
        viewModelScope.launch {
            combine(
                snapshotFlow { chapters },
                titleSources,
            ) { list, rows -> list to rows }
                .collectLatest { (list, rows) ->
                    val updated = HashMap(sourceChapterCounts)
                    val own = list.filterNot { LinkedChapterId.isLinked(it.id) }
                    if (own.isNotEmpty()) {
                        updated[sourceId to titleId] = SourceChapterCount.Ready(
                            withContext(Dispatchers.Default) { summarizeSourceChapters(own) },
                        )
                    }
                    val linkedRows = rows.filter { it.state == TitleSourceEntity.LINKED }
                    for (row in linkedRows) {
                        val key = row.linkSourceId to row.linkTitleId
                        val cachedChapters = app.titles.ownCached(row.linkSourceId, row.linkTitleId)?.chapters
                        val srcChapters = if (!cachedChapters.isNullOrEmpty()) {
                            cachedChapters
                        } else {
                            list.filter { ch ->
                                LinkedChapterId.decode(ch.id)?.let {
                                    it.sourceId == row.linkSourceId && it.titleId == row.linkTitleId
                                } == true
                            }
                        }
                        if (srcChapters.isNotEmpty()) {
                            updated[key] = SourceChapterCount.Ready(
                                withContext(Dispatchers.Default) { summarizeSourceChapters(srcChapters) },
                            )
                        }
                    }
                    sourceChapterCounts = updated
                }
        }
    }

    /** Lazily loads chapter counts for any `(sourceId, titleId)` not yet fetched in this session. */
    fun ensureSourceCounts(pairs: List<Pair<String, String>>) {
        for (pair in pairs.distinct()) {
            if (pair in countJobs) continue
            val current = sourceChapterCounts[pair]
            if (current is SourceChapterCount.Ready || current is SourceChapterCount.Loading) continue
            sourceChapterCounts = sourceChapterCounts + (pair to SourceChapterCount.Loading)
            countJobs[pair] = viewModelScope.launch {
                val summary = countPermits.withPermit {
                    app.titleSources.chapterSummary(pair.first, pair.second)
                }
                sourceChapterCounts = sourceChapterCounts + (
                    pair to (summary?.let { SourceChapterCount.Ready(it) } ?: SourceChapterCount.Unavailable)
                )
            }
        }
    }

    private var findJob: Job? = null

    fun findOtherSources() {
        val d = details ?: return
        findJob?.cancel()
        findJob = viewModelScope.launch {
            finding = true
            lookups = emptyList()
            try {
                app.titleSources.find(sourceId, d) { lookup ->
                    lookups = lookups.filterNot { it.sourceId == lookup.sourceId } + lookup
                    if (lookup is SourceLookup.Found && lookup.candidates.isNotEmpty()) {
                        ensureSourceCounts(lookup.candidates.map { it.sourceId to it.titleId })
                    }
                }
            } finally {
                if (coroutineContext[Job] === findJob) finding = false
            }
        }
    }

    fun searchOtherSources(query: String = sourceSearchQuery) {
        val d = details ?: return
        val q = query.trim()
        if (q.isEmpty()) return
        sourceSearchQuery = q
        findJob?.cancel()
        findJob = viewModelScope.launch {
            finding = true
            lookups = emptyList()
            try {
                app.titleSources.findByQuery(sourceId, q, d) { lookup ->
                    lookups = lookups.filterNot { it.sourceId == lookup.sourceId } + lookup
                    if (lookup is SourceLookup.Found && lookup.candidates.isNotEmpty()) {
                        ensureSourceCounts(lookup.candidates.map { it.sourceId to it.titleId })
                    }
                }
            } finally {
                if (coroutineContext[Job] === findJob) finding = false
            }
        }
    }

    private fun sourceChange(block: suspend () -> Unit) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    fun link(candidate: SourceCandidate) = sourceChange {
        app.titleSources.link(sourceId, titleId, candidate.sourceId, candidate.titleId, candidate.title, candidate.coverUrl)
    }

    fun linkSuggestion(row: TitleSourceEntity) = sourceChange { app.titleSources.linkSuggestion(row) }

    fun linkAllSuggestions() = sourceChange {
        titleSources.value.filter { it.state == TitleSourceEntity.SUGGESTED }.forEach { app.titleSources.linkSuggestion(it) }
    }

    fun dismiss(row: TitleSourceEntity) = sourceChange { app.titleSources.dismiss(row) }

    fun dismissAllSuggestions() = sourceChange {
        titleSources.value.filter { it.state == TitleSourceEntity.SUGGESTED }.forEach { app.titleSources.dismiss(it) }
    }

    fun unlink(row: TitleSourceEntity) = sourceChange { app.titleSources.unlink(row) }

    fun moveSource(row: TitleSourceEntity, delta: Int) = sourceChange { app.titleSources.move(row, delta) }

    fun makeMain(row: TitleSourceEntity) = sourceChange { movedTo = app.titleSources.makeMain(row) }

    fun moveTo(candidate: SourceCandidate) = sourceChange { movedTo = app.titleSources.moveTo(sourceId, titleId, candidate) }
    val progress: StateFlow<ProgressEntity?> = dao.observeProgress(sourceId, titleId).state(null)
    val trackerLinks: StateFlow<List<TrackerLinkEntity>> = dao.observeTrackerLinks(sourceId, titleId).state(emptyList())
    val pageBookmarks: StateFlow<List<PageBookmarkEntity>> = dao.observePageBookmarks(sourceId, titleId).state(emptyList())

    fun deletePageBookmark(id: Long) {
        viewModelScope.launch { dao.deletePageBookmark(id) }
    }

    /** Puts a just-deleted bookmark back (undo). */
    fun restorePageBookmark(bookmark: PageBookmarkEntity) {
        viewModelScope.launch { dao.insertPageBookmark(bookmark) }
    }

    init {
        viewModelScope.launch {
            val meta = dao.getTitleMeta(sourceId, titleId)
            if (meta != null && meta.unreadNewCount > 0) {
                dao.upsertTitleMeta(meta.copy(unreadNewCount = 0))
            }
        }
    }

    /** "Similar titles": null while loading, switched off or after a failed request. */
    var similar by mutableStateOf<SimilarResult?>(null)
        private set

    init {
        // Once the title has a name: ask again whenever the setting or the 18+ choice changes.
        viewModelScope.launch {
            val d = snapshotFlow { details }.filterNotNull().first()
            combine(app.prefs.similarTitles, app.prefs.globalSearchNsfw) { on, adult -> on to adult }
                .distinctUntilChanged()
                .collectLatest { (on, adult) ->
                    similar = if (on) app.similarTitles.find(sourceId, titleId, d, adult) else null
                }
        }
    }

    /** The name of the recommended title being looked up on this source, or null. */
    var similarLookup by mutableStateOf<String?>(null)
        private set

    /** Where a finished lookup leads (a title or this source's search); the screen navigates once. */
    var similarRoute by mutableStateOf<String?>(null)
        private set

    /** A recommended title this source had nothing for: the screen offers a global search. */
    var similarNotFound by mutableStateOf<SimilarNotFound?>(null)
        private set

    private var similarJob: Job? = null

    /**
     * A tap on a recommended title: searches this title's source for it. One result with exactly
     * its name opens; other results open as this source's search; no results (or a failed search)
     * offer a search of every source. A local source has nothing to search, so that goes global.
     */
    fun openSimilar(item: SimilarTitle) {
        if (similarLookup == item.title) return
        similarJob?.cancel()
        similarNotFound = null
        val source = app.sources.sourceById(sourceId)
        if (source == null || SourceEngines.isLocal(source.manifest.engine)) {
            similarRoute = Routes.searchAll(item.title)
            return
        }
        similarLookup = item.title
        similarJob = viewModelScope.launch {
            val results = try {
                withTimeout(SIMILAR_LOOKUP_TIMEOUT_MS) { source.search(item.title, 1).items }
            } catch (e: TimeoutCancellationException) {
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                if (coroutineContext[Job] === similarJob) similarLookup = null
            }
            when (val pick = results?.let { pickSearchResult(item.title, it) }) {
                is SearchPick.Open -> similarRoute = Routes.title(sourceId, pick.titleId)
                SearchPick.Choose -> similarRoute = Routes.browse(sourceId, query = item.title)
                SearchPick.None, null -> similarNotFound = SimilarNotFound(
                    title = item.title,
                    sourceName = source.manifest.name,
                    failed = results == null,
                )
            }
        }
    }

    /** The screen left, or navigated: a lookup still running is dropped. */
    fun cancelSimilar() {
        similarJob?.cancel()
        similarLookup = null
    }

    fun similarRouteTaken() {
        similarRoute = null
    }

    fun dismissSimilarNotFound() {
        similarNotFound = null
    }

    /** The bell: update checks look at this title (and download its new chapters for subscribed titles). */
    val subscribed: StateFlow<Boolean> = dao.observeTitlePrefs(sourceId, titleId).map { it?.autoDownload == true }.state(false)

    /** Automatic library updates leave this title out; "Update now" on this screen still checks it. */
    val skipUpdates: StateFlow<Boolean> = dao.observeTitlePrefs(sourceId, titleId).map { it?.skipUpdates == true }.state(false)

    /** Whether this title's chapters can be downloaded at all (local files can't). */
    val canKeepAhead: Boolean =
        com.lume.app.data.downloads.DownloadQueue.canDownload(sourceId, app.sources.sourceById(sourceId)?.manifest?.kind)

    /** True when this title belongs to a novel source and the novel module is installed. */
    val isNovel: Boolean = app.novelEpubExporter != null && app.titles.kindOf(sourceId) == MediaKind.Novel

    /** Downloaded chapter IDs for this title, used for EPUB export availability. */
    val downloadedIds: StateFlow<Set<String>> =
        combine(app.downloadQueue.items, dao.observeDownloads()) { _, _ -> }
            .map { app.downloads.downloadedChapterIds(sourceId, titleId) }
            .state(emptySet())

    /** Chapter IDs with a saved AI translation, for EPUB export summary. */
    val aiTranslatedIds: StateFlow<Set<String>> =
        app.aiTranslations.observeChapterIds(sourceId, titleId).map { it.toSet() }.state(emptySet())

    /** "Keep chapters ahead" for this title: its own count, or null for the global default. */
    val keepAhead: StateFlow<Int?> = dao.observeTitlePrefs(sourceId, titleId).map { it?.keepAhead }.state(null)
    val keepAheadDefault: StateFlow<Int> = app.prefs.keepAhead

    fun setKeepAhead(count: Int?) {
        viewModelScope.launch {
            val base = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            dao.upsertTitlePrefs(base.copy(keepAhead = count))
            app.keepAhead.request(sourceId, titleId)
        }
    }

    fun setSkipUpdates(skip: Boolean) {
        viewModelScope.launch {
            val base = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            dao.upsertTitlePrefs(base.copy(skipUpdates = skip))
        }
    }

    /**
     * Rings or silences the bell; [onDone] gets the message to show. At most
     * [WATCHED_TITLES_LIMIT] titles can have it, so a full pool refuses one more.
     */
    fun toggleSubscribed(onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val base = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            val next = !base.autoDownload
            if (next && dao.watchedBookmarks().size >= WATCHED_TITLES_LIMIT) {
                onDone(R.string.title_watch_full)
                return@launch
            }
            dao.upsertTitlePrefs(base.copy(autoDownload = next))
            onDone(if (next) R.string.title_subscribed else R.string.title_unsubscribed)
        }
    }

    /**
     * A library title with the same name, found when this one was about to be added: the screen
     * asks whether to link this source to it, open it, or add this one anyway.
     */
    var duplicate by mutableStateOf<LibraryDuplicate?>(null)
        private set

    fun toggleLibrary() {
        val d = details ?: return
        viewModelScope.launch {
            if (inLibrary.value) {
                app.library.remove(sourceId, titleId)
                return@launch
            }
            val other = sameNamed(allNames(d), dao.allBookmarks()) { it.titleName }
                .firstOrNull { it.sourceId != sourceId || it.titleId != titleId }
            if (other == null) {
                app.library.add(sourceId, titleId, d.title, d.coverUrl, d.typeLabel)
                return@launch
            }
            val linked = dao.titleSources(other.sourceId, other.titleId).any {
                it.linkSourceId == sourceId && it.linkTitleId == titleId && it.state == TitleSourceEntity.LINKED
            }
            duplicate = LibraryDuplicate(
                sourceId = other.sourceId,
                titleId = other.titleId,
                titleName = other.titleName,
                sourceName = app.sources.sourceById(other.sourceId)?.manifest?.name ?: other.sourceId,
                linked = linked,
            )
        }
    }

    fun dismissDuplicate() {
        duplicate = null
    }

    /** Adds this title next to the library title of the same name. */
    fun addDespiteDuplicate() {
        val d = details ?: return
        duplicate = null
        viewModelScope.launch { app.library.add(sourceId, titleId, d.title, d.coverUrl, d.typeLabel) }
    }

    /** Links this source to the library title of the same name instead of adding a second entry. */
    fun linkToDuplicate(onDone: () -> Unit) {
        val d = details ?: return
        val dup = duplicate ?: return
        duplicate = null
        viewModelScope.launch {
            app.titleSources.link(dup.sourceId, dup.titleId, sourceId, titleId, d.title, d.coverUrl)
            onDone()
        }
    }

    // ---- Manga ↔ novel cross-mode bridge (full flavor only) ------------------------------------

    val titleKind: MediaKind = app.titles.kindOf(sourceId) ?: app.prefs.activeMode.value
    val bridgeTargetKind: MediaKind? = oppositeBridgeKind(titleKind)
    val canBridge: Boolean = hasCrossModeBridge(app.installedModules) && bridgeTargetKind != null

    val bridgeLinks: StateFlow<List<CrossModeLinkEntity>> = if (canBridge) {
        app.crossModeBridge.observeLinks(sourceId, titleId, titleKind).state(emptyList())
    } else {
        kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    }

    var bridgeCards by mutableStateOf<List<BridgeCardData>>(emptyList())
        private set

    var bridgeHint by mutableStateOf<AdaptationHint?>(null)
        private set

    var bridgeJumping by mutableStateOf(false)
        private set

    var bridgeNav by mutableStateOf<BridgeNavigation?>(null)
        private set

    var bridgeDiscovering by mutableStateOf(false)
        private set

    var bridgeRelated by mutableStateOf<List<RelatedTitleCandidate>>(emptyList())
        private set

    var bridgeQuery by mutableStateOf("")
        private set

    var bridgeLibraryMatches by mutableStateOf<List<BookmarkEntity>>(emptyList())
        private set

    var bridgeSearchRows by mutableStateOf<List<BridgeSearchRow>>(emptyList())
        private set

    var bridgeSearching by mutableStateOf(false)
        private set

    private var bridgeDiscoveryRan = false
    private var bridgeSearchJob: Job? = null

    init {
        if (canBridge) {
            viewModelScope.launch {
                combine(
                    bridgeLinks,
                    progress,
                    dao.observeReadChapterIds(sourceId, titleId),
                    snapshotFlow { chapters to details?.description },
                ) { links, prog, readIds, (chList, desc) ->
                    Triple(links, prog to readIds.toSet(), chList to desc)
                }.collectLatest { (links, progAndReads, chAndDesc) ->
                    val (prog, readSet) = progAndReads
                    val (chList, desc) = chAndDesc
                    bridgeHint = parseAdaptationHint(desc) ?: links.firstNotNullOfOrNull { link ->
                        val targetSrc = if (titleKind == MediaKind.Comics) link.novelSourceId else link.mangaSourceId
                        val targetId = if (titleKind == MediaKind.Comics) link.novelTitleId else link.mangaTitleId
                        parseAdaptationHint(app.titles.cached(targetSrc, targetId)?.details?.description)
                    }
                    bridgeCards = buildBridgeCards(links, prog, readSet, chList)
                }
            }
        }
    }

    private suspend fun buildBridgeCards(
        links: List<CrossModeLinkEntity>,
        prog: ProgressEntity?,
        readIds: Set<String>,
        ownChapters: List<Chapter>,
    ): List<BridgeCardData> {
        val targetKind = bridgeTargetKind ?: return emptyList()
        if (links.isEmpty()) return emptyList()
        val currentMangaCh = if (titleKind == MediaKind.Comics) currentMangaChapter(prog, readIds, ownChapters) else null
        val currentNovelPos = if (titleKind == MediaKind.Novel) currentNovelPosition(prog, readIds, ownChapters) else null

        return links.map { link ->
            val targetSourceId = if (targetKind == MediaKind.Novel) link.novelSourceId else link.mangaSourceId
            val targetTitleId = if (targetKind == MediaKind.Novel) link.novelTitleId else link.mangaTitleId
            val targetTitleName = if (targetKind == MediaKind.Novel) link.novelTitleName else link.mangaTitleName
            val targetCover = if (targetKind == MediaKind.Novel) link.novelCoverUrl else link.mangaCoverUrl
            val targetSourceName = app.sources.sourceById(targetSourceId)?.manifest?.name ?: targetSourceId
            val anchors = parseBridgeAnchors(link.anchorsJson)
            val targetChapters = app.titles.cached(targetSourceId, targetTitleId)?.chapters.orEmpty()
            val linkedProg = dao.getProgress(targetSourceId, targetTitleId)

            val novelEst = if (targetKind == MediaKind.Novel && currentMangaCh != null && anchors.isNotEmpty()) {
                estimateNovelFromManga(currentMangaCh, anchors, targetChapters)
            } else null

            val mangaEst = if (targetKind == MediaKind.Comics && currentNovelPos != null && anchors.isNotEmpty()) {
                estimateMangaFromNovel(currentNovelPos, anchors, targetChapters, ownChapters)
            } else null

            val adaptedUpTo = if (targetKind == MediaKind.Comics) {
                anchors.maxOfOrNull { it.mangaChapter }
                    ?: targetChapters.inReadingOrder().lastOrNull()?.let(::chapterSortKey)
            } else null

            BridgeCardData(
                link = link,
                targetKind = targetKind,
                targetSourceId = targetSourceId,
                targetTitleId = targetTitleId,
                targetTitleName = targetTitleName,
                targetCoverUrl = targetCover,
                targetSourceName = targetSourceName,
                anchors = anchors,
                novelEstimate = novelEst,
                mangaEstimate = mangaEst,
                adaptedUpToManga = adaptedUpTo,
                linkedProgressChapterName = linkedProg?.chapterName,
            )
        }
    }

    private fun currentMangaChapter(prog: ProgressEntity?, readIds: Set<String>, ownChapters: List<Chapter>): Double? {
        if (prog != null) {
            ownChapters.firstOrNull { it.id == prog.chapterId }?.let(::chapterSortKey)?.let { return it }
            chapterSortKey(Chapter(prog.chapterId, prog.chapterName, prog.chapterUrl))?.let { return it }
        }
        if (readIds.isNotEmpty()) {
            val state = ChapterReadState(ownChapters, readIds)
            val lastRead = ownChapters.inReadingOrder().lastOrNull { state.isRead(it) }
            if (lastRead != null) return chapterSortKey(lastRead)
        }
        return null
    }

    private fun currentNovelPosition(prog: ProgressEntity?, readIds: Set<String>, ownChapters: List<Chapter>): NovelPosition? {
        if (prog != null) {
            ownChapters.firstOrNull { it.id == prog.chapterId }?.let(::chapterNovelPosition)?.let { return it }
            chapterNovelPosition(Chapter(prog.chapterId, prog.chapterName, prog.chapterUrl))?.let { return it }
        }
        if (readIds.isNotEmpty()) {
            val state = ChapterReadState(ownChapters, readIds)
            val lastRead = ownChapters.inNovelReadingOrder().lastOrNull { state.isRead(it) }
            if (lastRead != null) return chapterNovelPosition(lastRead)
        }
        return null
    }

    fun currentMangaChapterForAnchor(): Double? =
        if (titleKind == MediaKind.Comics) currentMangaChapter(progress.value, emptySet(), chapters) else null

    fun currentNovelPositionForAnchor(): NovelPosition? =
        if (titleKind == MediaKind.Novel) currentNovelPosition(progress.value, emptySet(), chapters) else null

    fun startBridgeDiscovery() {
        val targetKind = bridgeTargetKind ?: return
        val d = details ?: return
        if (bridgeQuery.isBlank()) {
            bridgeQuery = d.title
        }
        viewModelScope.launch {
            bridgeLibraryMatches = app.crossModeBridge.libraryTitlesFor(targetKind, bridgeQuery)
        }
        if (bridgeDiscoveryRan) return
        bridgeDiscoveryRan = true
        viewModelScope.launch {
            bridgeDiscovering = true
            val related = try {
                app.crossModeBridge.discoverRelated(sourceId, titleId, d, titleKind)
            } finally {
                bridgeDiscovering = false
            }
            bridgeRelated = related
            val bestQuery = related.firstOrNull()?.title?.takeIf { it.isNotBlank() } ?: d.title
            if (bridgeQuery == d.title || bridgeQuery.isBlank()) {
                bridgeQuery = bestQuery
            }
            bridgeLibraryMatches = app.crossModeBridge.libraryTitlesFor(targetKind, bridgeQuery)
            searchBridge(bridgeQuery)
        }
    }

    fun updateBridgeQuery(value: String) {
        bridgeQuery = value
        val targetKind = bridgeTargetKind ?: return
        viewModelScope.launch {
            bridgeLibraryMatches = app.crossModeBridge.libraryTitlesFor(targetKind, value)
        }
    }

    fun searchBridge(query: String) {
        val targetKind = bridgeTargetKind ?: return
        val q = query.trim()
        bridgeQuery = q
        bridgeSearchJob?.cancel()
        if (q.isEmpty()) {
            bridgeSearchRows = emptyList()
            bridgeSearching = false
            return
        }
        bridgeSearchJob = viewModelScope.launch {
            bridgeSearching = true
            bridgeLibraryMatches = app.crossModeBridge.libraryTitlesFor(targetKind, q)
            try {
                app.crossModeBridge.searchOtherMode(q, targetKind, sourceId) { rows ->
                    bridgeSearchRows = rows
                }
            } finally {
                if (coroutineContext[Job] === bridgeSearchJob) bridgeSearching = false
            }
        }
    }

    fun linkCrossMode(targetSourceId: String, targetTitleId: String, targetTitleName: String, targetCoverUrl: String?) {
        val d = details ?: return
        viewModelScope.launch {
            if (titleKind == MediaKind.Comics) {
                app.crossModeBridge.saveLink(
                    mangaSourceId = sourceId,
                    mangaTitleId = titleId,
                    mangaTitleName = d.title,
                    mangaCoverUrl = d.coverUrl,
                    novelSourceId = targetSourceId,
                    novelTitleId = targetTitleId,
                    novelTitleName = targetTitleName,
                    novelCoverUrl = targetCoverUrl,
                )
            } else {
                app.crossModeBridge.saveLink(
                    mangaSourceId = targetSourceId,
                    mangaTitleId = targetTitleId,
                    mangaTitleName = targetTitleName,
                    mangaCoverUrl = targetCoverUrl,
                    novelSourceId = sourceId,
                    novelTitleId = titleId,
                    novelTitleName = d.title,
                    novelCoverUrl = d.coverUrl,
                )
            }
        }
    }

    fun saveBridgeAnchors(link: CrossModeLinkEntity, anchors: List<BridgeAnchor>) {
        viewModelScope.launch { app.crossModeBridge.updateAnchors(link, anchors) }
    }

    fun unlinkCrossMode(link: CrossModeLinkEntity) {
        viewModelScope.launch { app.crossModeBridge.unlink(link) }
    }

    /** Switches active mode and opens either the linked title or the estimated mapped chapter. */
    fun openBridged(data: BridgeCardData, openChapter: Boolean) {
        if (bridgeJumping) return
        viewModelScope.launch {
            bridgeJumping = true
            try {
                val chapterId = if (openChapter) {
                    val estChapter = data.novelEstimate?.chapter ?: data.mangaEstimate?.chapter
                    estChapter?.id
                        ?: app.crossModeBridge.resolveTargetChapter(
                            targetSourceId = data.targetSourceId,
                            targetTitleId = data.targetTitleId,
                            targetKind = data.targetKind,
                            targetNovel = data.novelEstimate?.position,
                            targetManga = data.mangaEstimate?.position,
                        )?.id
                        ?: dao.getProgress(data.targetSourceId, data.targetTitleId)?.chapterId
                } else {
                    null
                }
                app.prefs.setActiveMode(data.targetKind)
                bridgeNav = BridgeNavigation(
                    sourceId = data.targetSourceId,
                    titleId = data.targetTitleId,
                    chapterId = chapterId,
                )
            } finally {
                bridgeJumping = false
            }
        }
    }

    fun openBridgedLink(link: CrossModeLinkEntity) {
        val targetKind = bridgeTargetKind ?: return
        val targetSourceId = if (targetKind == MediaKind.Novel) link.novelSourceId else link.mangaSourceId
        val targetTitleId = if (targetKind == MediaKind.Novel) link.novelTitleId else link.mangaTitleId
        viewModelScope.launch {
            app.prefs.setActiveMode(targetKind)
            bridgeNav = BridgeNavigation(targetSourceId, targetTitleId, chapterId = null)
        }
    }

    fun bridgeNavTaken() {
        bridgeNav = null
    }
}

/** Chapter-count load state for one `(sourceId, titleId)` row in [TitleSourcesDialog]. */
sealed interface SourceChapterCount {
    data object Loading : SourceChapterCount
    data class Ready(val summary: SourceChapterSummary) : SourceChapterCount
    data object Unavailable : SourceChapterCount
}

/** Read state, progress and per-title list options loaded together so initial scroll waits for Room. */
internal data class ChaptersMeta(
    val readIds: Set<String> = emptySet(),
    val currentChapterId: String? = null,
    val options: ChapterListOptions = ChapterListOptions(),
    val loaded: Boolean = false,
)

class ChaptersViewModel(app: AppContainer, sourceId: String, titleId: String) : TitleBackedViewModel(app, sourceId, titleId) {
    internal val meta: StateFlow<ChaptersMeta> = combine(
        dao.observeReadChapterIds(sourceId, titleId),
        dao.observeProgress(sourceId, titleId),
        dao.observeTitlePrefs(sourceId, titleId),
    ) { read, progress, prefs ->
        ChaptersMeta(
            readIds = read.toSet(),
            currentChapterId = progress?.chapterId,
            options = if (prefs == null) ChapterListOptions()
            else ChapterListOptions(prefs.chapterFilter, prefs.chapterSortAsc, prefs.branch, prefs.showDuplicates),
            loaded = true,
        )
    }.state(ChaptersMeta())

    /** Chapters started but not finished, for the "p. 12 / 40" hint. */
    val partialProgress: StateFlow<Map<String, ChapterProgressEntity>> =
        dao.observeChapterProgress(sourceId, titleId)
            .map { rows ->
                rows.filter { !it.completed && it.pageCount > 0 && (it.pageIndex > 0 || it.pageOffset > 0.02f) }
                    .associateBy { it.chapterId }
            }
            .state(emptyMap())

    /** Re-read whenever the queue or the downloads change, so ticks come and go at once. */
    val downloadedIds: StateFlow<Set<String>> =
        combine(app.downloadQueue.items, dao.observeDownloads()) { _, _ -> }
            .map { app.downloads.downloadedChapterIds(sourceId, titleId) }
            .state(emptySet())

    val bookmarkedIds: StateFlow<Set<String>> =
        dao.observePageBookmarkChapterIds(sourceId, titleId).map { it.toSet() }.state(emptySet())

    /** True for novel sources when the novel AI batch controller is available. */
    val isNovel: Boolean = app.novelAiBatch?.isNovelSource(sourceId) == true

    /** Chapters of this title that have a persistently saved AI translation or polish. */
    val aiStatuses: StateFlow<Map<String, com.lume.app.data.db.AiTranslationStatus>> =
        app.aiTranslations.observeStatuses(sourceId, titleId).state(emptyMap())

    /** All chapter IDs with a saved AI version (translated or polished). */
    val aiTranslatedIds: StateFlow<Set<String>> =
        aiStatuses.map { it.keys }.state(emptySet())

    /** Subset of [aiTranslatedIds] that were AI-polished (same source and target language). */
    val aiPolishedIds: StateFlow<Set<String>> =
        aiStatuses.map { map -> map.values.filter { it.isPolish }.mapTo(HashSet()) { it.chapterId } }.state(emptySet())

    /** Chapters of this title that have been AI-indexed (digest / codex extraction). */
    val aiIndexedIds: StateFlow<Set<String>> =
        dao.observeDigestedChapterIds(sourceId, titleId).map { it.toSet() }.state(emptySet())

    /** Live progress of any bulk AI translate/index job for this title. */
    val aiBatchState: StateFlow<NovelAiBatchState?> =
        app.novelAiBatch?.state
            ?.map { s -> s?.takeIf { it.sourceId == sourceId && it.titleId == titleId } }
            ?.state(null)
            ?: MutableStateFlow(null)

    init {
        // Back online after a failed first load: try again without a tap.
        viewModelScope.launch {
            app.network.online.drop(1).filter { it && error != null }.collect { load(force = true) }
        }
    }

    private fun updateOptions(transform: (ChapterListOptions) -> ChapterListOptions) {
        viewModelScope.launch {
            val next = transform(meta.value.options)
            val base = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            dao.upsertTitlePrefs(
                base.copy(
                    chapterFilter = next.filter,
                    chapterSortAsc = next.ascending,
                    branch = next.branch,
                    showDuplicates = next.showDuplicates,
                ),
            )
        }
    }

    fun toggleFilter(bit: Int) = updateOptions { it.copy(filter = it.filter xor bit) }

    fun toggleSort() = updateOptions { it.copy(ascending = !it.ascending) }

    /** A team (null = the one with the most chapters), shown one copy per chapter. */
    fun preferBranch(branch: String?) = updateOptions { it.copy(branch = branch, showDuplicates = false) }

    fun showDuplicates() = updateOptions { it.copy(showDuplicates = true) }

    // ---- Selection ----------------------------------------------------------------------------

    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    private var anchorId: String? = null

    val selecting: Boolean get() = selected.isNotEmpty()

    fun toggle(chapter: Chapter) {
        selected = if (chapter.id in selected) selected - chapter.id else selected + chapter.id
        anchorId = chapter.id
    }

    /** Long-press while selecting: everything between the last tapped chapter and this one. */
    fun selectRange(chapter: Chapter, shown: List<Chapter>) {
        val from = shown.indexOfFirst { it.id == anchorId }
        val to = shown.indexOfFirst { it.id == chapter.id }
        if (from < 0 || to < 0) return toggle(chapter)
        selected = selected + shown.subList(minOf(from, to), maxOf(from, to) + 1).map { it.id }
        anchorId = chapter.id
    }

    fun selectAll(shown: List<Chapter>) {
        selected = selected + shown.map { it.id }
    }

    fun clearSelection() {
        selected = emptySet()
        anchorId = null
    }

    private fun takeSelection(): List<String> = selected.toList().also { clearSelection() }

    // ---- Actions ------------------------------------------------------------------------------

    fun markSelected(read: Boolean) {
        val ids = takeSelection()
        viewModelScope.launch {
            if (read) app.library.markRead(sourceId, titleId, ids) else app.library.markUnread(sourceId, titleId, ids)
        }
    }

    /** Marks every chapter before the selected one read (every team's copy). */
    fun markPreviousRead() {
        val target = chapters.firstOrNull { it.id in selected } ?: return
        clearSelection()
        val before = chaptersBefore(chapters, target).map { it.id }
        viewModelScope.launch { app.library.markRead(sourceId, titleId, before) }
    }

    fun downloadSelected() {
        val ids = takeSelection().toSet()
        enqueue(chapters.filter { it.id in ids })
    }

    fun deleteSelectedDownloads() = deleteDownloads(takeSelection())

    /** The next [count] unread chapters (null = all unread), as the list shows them. */
    fun downloadNext(count: Int?, shown: List<Chapter>) {
        val read = ChapterReadState(chapters, meta.value.readIds)
        enqueue(nextUnread(shown, read, count))
    }

    fun deleteAllDownloads() = deleteDownloads(downloadedIds.value.toList())

    private fun deleteDownloads(ids: List<String>) {
        val downloaded = downloadedIds.value
        viewModelScope.launch {
            ids.filter { it in downloaded }.forEach { app.downloads.delete(sourceId, titleId, it) }
        }
    }

    fun enqueue(chapters: List<Chapter>) {
        val d: TitleDetails? = details
        app.downloadQueue.enqueueAll(
            sourceId = sourceId,
            titleId = titleId,
            chapters = chapters.filter { it.id !in downloadedIds.value },
            titleName = d?.title ?: titleId,
            coverUrl = d?.coverUrl,
        )
    }

    fun cancelDownload(chapterId: String) = app.downloadQueue.cancel(sourceId, titleId, chapterId)

    // ---- Bulk AI actions (novels) -------------------------------------------------------------

    fun aiTranslateSelected() {
        val ids = takeSelection().toSet()
        val picked = chapters.filter { it.id in ids }
        app.novelAiBatch?.translateChapters(sourceId, titleId, picked, chapters)
    }

    fun aiPolishSelected() {
        val ids = takeSelection().toSet()
        val picked = chapters.filter { it.id in ids }
        app.novelAiBatch?.polishChapters(sourceId, titleId, picked, chapters)
    }

    fun aiIndexSelected() {
        val ids = takeSelection().toSet()
        val picked = chapters.filter { it.id in ids }
        app.novelAiBatch?.indexChapters(sourceId, titleId, picked, chapters)
    }

    fun deleteSelectedAiTranslations() {
        val ids = takeSelection()
        if (ids.isEmpty()) return
        viewModelScope.launch { app.aiTranslations.deleteMany(sourceId, titleId, ids) }
    }

    fun aiTranslateDownloaded() {
        val downloaded = downloadedIds.value
        val picked = chapters.filter { it.id in downloaded }
        app.novelAiBatch?.translateChapters(sourceId, titleId, picked, chapters)
    }

    fun aiPolishDownloaded() {
        val downloaded = downloadedIds.value
        val picked = chapters.filter { it.id in downloaded }
        app.novelAiBatch?.polishChapters(sourceId, titleId, picked, chapters)
    }

    fun aiIndexDownloaded() {
        val downloaded = downloadedIds.value
        val picked = chapters.filter { it.id in downloaded }
        app.novelAiBatch?.indexChapters(sourceId, titleId, picked, chapters)
    }

    fun deleteAllAiTranslations() {
        viewModelScope.launch { app.aiTranslations.deleteTitle(sourceId, titleId) }
    }

    fun clearTitleIndexing() {
        viewModelScope.launch { dao.clearTitleIndexing(sourceId, titleId) }
    }

    fun cancelAiBatch() = app.novelAiBatch?.cancel(sourceId, titleId)

    fun dismissAiBatchError() = app.novelAiBatch?.dismissError(sourceId, titleId)
}

/** A library title with the same name as the one being added; [linked]: this one is already its source. */
data class LibraryDuplicate(
    val sourceId: String,
    val titleId: String,
    val titleName: String,
    val sourceName: String,
    val linked: Boolean,
)

/** A recommended [title] that [sourceName] had no results for; [failed]: the search itself failed. */
data class SimilarNotFound(
    val title: String,
    val sourceName: String,
    val failed: Boolean,
)

/** How long a tap on a recommended title waits for the source's search. */
private const val SIMILAR_LOOKUP_TIMEOUT_MS = 20_000L
