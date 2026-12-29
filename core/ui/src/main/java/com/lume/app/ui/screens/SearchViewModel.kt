package com.lume.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lume.app.AppContainer
import com.lume.app.R
import com.lume.app.data.locale.appString
import com.lume.app.data.source.SourceEngines
import com.lume.app.domain.CatalogSource
import com.lume.app.domain.CloudflareException
import com.lume.app.domain.FilterList
import com.lume.app.domain.carryOver
import com.lume.app.domain.PagedResult
import com.lume.app.domain.RANK_NO_RESULTS
import com.lume.app.domain.bestNameMatchRank
import com.lume.app.domain.rankSearchResults
import kotlinx.coroutines.flow.StateFlow
import com.lume.app.domain.TitleSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds

/**
 * Search state lives here (not in the composable) so results survive opening a title and
 * coming back, and so a running search is cancelled when a new one starts.
 *
 * Global search streams: every source gets its own row that fills in as soon as *that* source
 * answers. A slow or blocked site can no longer hold the whole screen on a spinner — each
 * source has a hard timeout and only a few run at once.
 */
class SearchViewModel(private val app: AppContainer) : ViewModel() {
    enum class Mode { Current, Global }

    sealed interface SourceState {
        data object Loading : SourceState
        data class Done(val items: List<TitleSummary>) : SourceState
        data class Failed(val message: String, val challenge: URI? = null) : SourceState
    }

    data class SourceRow(
        val sourceId: String,
        val sourceName: String,
        val state: SourceState,
    )

    /** The last failure of each source, kept across restarts. */
    val problems: StateFlow<Map<String, com.lume.app.data.source.SourceProblem>> = app.sources.health.problems

    var query by mutableStateOf("")
    var mode by mutableStateOf(Mode.Current)
    var searched by mutableStateOf(false)
        private set

    // Current-source mode
    var currentSourceId by mutableStateOf("")
        private set
    var currentState by mutableStateOf<SourceState?>(null)
        private set

    /** Current-source paging: the last page loaded and whether the source has more. */
    var currentHasNext by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    private var currentPage = 1

    /** The filters the current-source search ran with; the panel may since hold another source's. */
    private var currentFilters = FilterList()

    /** The active source's filters as set in the panel, and that source's defaults. */
    var filters by mutableStateOf(FilterList())
        private set
    var defaultFilters by mutableStateOf(FilterList())
        private set
    var filtersSourceId by mutableStateOf<String?>(null)
        private set
    private var filtersComplete = false

    val filtersActive: Boolean get() = !filters.sameAs(defaultFilters)

    /** The active source can't combine search text with filters (see [CatalogSource.filtersWithQuery]). */
    val filtersNeedEmptyQuery: Boolean
        get() = filtersSourceId?.let { app.sources.sourceById(it) }?.filtersWithQuery == false

    val history: StateFlow<List<String>> = app.prefs.searchHistory

    // Global mode, in display order
    var globalRows by mutableStateOf<List<SourceRow>>(emptyList())
        private set
    var globalPending by mutableIntStateOf(0)
        private set

    /** Counts the re-sorts of [globalRows] by name match, so the list can follow them. */
    var globalRankings by mutableIntStateOf(0)
        private set

    private var job: Job? = null

    private var searchGen = 0
    private var currentQuery = ""
    private val retryJobs = mutableListOf<Job>()

    fun search() {
        val q = query.trim()
        // Filters alone are a search too ("all completed titles"), in the current source.
        if (q.isEmpty() && !(mode == Mode.Current && filtersActive)) return
        searchGen++
        job?.cancel()
        retryJobs.forEach { it.cancel() }
        retryJobs.clear()
        searched = true
        if (q.isNotEmpty()) remember(q)
        job = when (mode) {
            Mode.Current -> viewModelScope.launch { searchCurrent(q) }
            Mode.Global -> viewModelScope.launch { searchGlobal(q) }
        }
    }

    /** Retry a single source in global mode (e.g. after solving its Cloudflare check). */
    fun retrySource(sourceId: String) {
        val q = query.trim().ifEmpty { return }
        val source = app.sources.sourceById(sourceId) ?: return
        val gen = searchGen
        val retry = viewModelScope.launch {
            update(sourceId, SourceState.Loading)
            globalPending++
            try {
                val result = runSource(source, q)
                if (gen == searchGen) update(sourceId, result)
            } finally {
                if (gen == searchGen) globalPending = (globalPending - 1).coerceAtLeast(0)
            }
        }
        retryJobs += retry
    }

    /** After a Cloudflare check is solved, re-run only the sources that were blocked by one. */
    fun retryChallenged() {
        if (mode == Mode.Current) {
            if ((currentState as? SourceState.Failed)?.challenge != null) search()
            return
        }
        globalRows.filter { (it.state as? SourceState.Failed)?.challenge != null }
            .forEach { retrySource(it.sourceId) }
    }

    private suspend fun searchCurrent(q: String) {
        currentState = SourceState.Loading
        currentPage = 1
        currentHasNext = false
        val source = app.sources.activeSource()
        if (source == null) {
            currentState = SourceState.Failed(appString(R.string.error_no_sources))
            return
        }
        currentSourceId = source.manifest.id
        currentQuery = q
        // Don't hold the search for the site's genre lists; the panel loads them.
        ensureFilters(source, load = false)
        currentFilters = filters
        currentState = runSource(source, q, timeoutMs = CURRENT_TIMEOUT_MS, filters = currentFilters, onPage = { currentHasNext = it.hasNext })
    }

    /** Next results page of the current source, appended below. */
    fun loadMore() {
        val done = currentState as? SourceState.Done ?: return
        if (!currentHasNext || loadingMore || mode != Mode.Current) return
        val source = app.sources.sourceById(currentSourceId) ?: return
        val q = currentQuery
        loadingMore = true
        job = viewModelScope.launch {
            try {
                val result = withTimeout(CURRENT_TIMEOUT_MS.milliseconds) { source.search(q, currentPage + 1, currentFilters) }
                val known = done.items.mapTo(HashSet()) { it.id }
                currentState = SourceState.Done(done.items + rankSearchResults(q, result.items.filter { it.id !in known }))
                currentPage = result.page
                // A page with nothing new means the source repeats itself: stop asking.
                currentHasNext = result.hasNext && result.items.any { it.id !in known }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentHasNext = false
            } finally {
                if (coroutineContext[Job] === job) loadingMore = false
            }
        }
    }

    /** Loads the active source's filters into the panel (keeps them while the source stays the same). */
    fun prepareFilters() {
        viewModelScope.launch {
            val source = app.sources.activeSource() ?: return@launch
            filtersLoading = true
            try {
                ensureFilters(source)
            } finally {
                filtersLoading = false
            }
        }
    }

    /** True while the panel waits for the site's own lists (genres, tags). */
    var filtersLoading by mutableStateOf(false)
        private set

    /**
     * The site's own lists (genres, tags) come with [CatalogSource.loadFilters]; a slow site gets
     * the static filters instead, and the next opening of the panel tries again.
     */
    private suspend fun ensureFilters(source: CatalogSource, load: Boolean = true) {
        val id = source.manifest.id
        if (filtersSourceId == id && (filtersComplete || !load)) return
        if (filtersSourceId != id) {
            // A new source starts afresh, at once: the panel must not show the old source's filters
            // while the site's lists load.
            val static = runCatching { source.getFilters() }.getOrDefault(FilterList())
            filtersSourceId = id
            filtersComplete = false
            defaultFilters = static
            filters = static
        }
        if (!load) return
        val loaded = try {
            withTimeoutOrNull(FILTERS_TIMEOUT_MS.milliseconds) { source.loadFilters() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return
        // Another source may have become active meanwhile.
        if (filtersSourceId != id) return
        // Same source, longer lists: keep what the user already set.
        filters = loaded.carryOver(filters)
        defaultFilters = loaded
        filtersComplete = true
    }

    fun applyFilters(next: FilterList) {
        filters = next
        mode = Mode.Current
        search()
    }

    private fun remember(q: String) {
        viewModelScope.launch {
            val now = app.prefs.searchHistory.value
            app.prefs.setSearchHistory(listOf(q) + now.filterNot { it.equals(q, ignoreCase = true) })
        }
    }

    fun forget(q: String) {
        viewModelScope.launch { app.prefs.setSearchHistory(app.prefs.searchHistory.value - q) }
    }

    fun clearHistory() {
        viewModelScope.launch { app.prefs.setSearchHistory(emptyList()) }
    }

    fun searchFromHistory(q: String) {
        query = q
        search()
    }

    private suspend fun searchGlobal(q: String) {
        val registry = app.sources
        val includeNsfw = app.prefs.globalSearchNsfw.first()
        val disabled = app.prefs.disabledSources.value
        val pinned = app.prefs.pinnedSources.value
        val activeId = registry.activeSource()?.manifest?.id
        val mode = app.prefs.activeMode.value
        val sources = registry.sources.value
            // Ranobe searches novel sources, Manga searches comics: never the other mode's.
            .filter { it.manifest.kind == mode }
            .filter { includeNsfw || !it.manifest.nsfw }
            .filter { it.manifest.id !in disabled || it.manifest.id == activeId }
            // Active source first, local files last, the rest alphabetically.
            .sortedWith(
                compareBy<CatalogSource>(
                    { it.manifest.id != activeId },
                    { it.manifest.id !in pinned },
                    { SourceEngines.isLocal(it.manifest.engine) },
                    { it.manifest.name.lowercase() },
                ),
            )
        globalRows = sources.map { SourceRow(it.manifest.id, it.manifest.name, SourceState.Loading) }
        globalPending = sources.size
        val permits = Semaphore(MAX_PARALLEL_SOURCES)
        // Children of this search's job: cancelling the search cancels every source request.
        coroutineScope {
            sources.forEach { source ->
                launch {
                    val result = permits.withPermit { runSource(source, q) }
                    update(source.manifest.id, result)
                    globalPending--
                    // Once every source answered, the ones whose names match best move up. Not
                    // before: rows must not jump under the finger while results stream in.
                    if (globalPending == 0) {
                        globalRows = rankSourceRows(q, globalRows)
                        globalRankings++
                    }
                }
            }
        }
    }

    private suspend fun runSource(
        source: CatalogSource,
        q: String,
        timeoutMs: Long = GLOBAL_TIMEOUT_MS,
        filters: FilterList = FilterList(),
        onPage: (PagedResult<TitleSummary>) -> Unit = {},
    ): SourceState = try {
        withTimeout(timeoutMs.milliseconds) {
            val result = source.search(q, 1, filters)
            onPage(result)
            // Name matches first; a source also finds the words in descriptions and tags.
            SourceState.Done(rankSearchResults(q, result.items))
        }
    } catch (e: TimeoutCancellationException) {
        SourceState.Failed(appString(R.string.search_source_timeout))
    } catch (e: CancellationException) {
        throw e
    } catch (e: CloudflareException) {
        SourceState.Failed(appString(R.string.error_cloudflare_needed), challenge = e.uri)
    } catch (e: kotlinx.serialization.SerializationException) {
        SourceState.Failed(appString(R.string.search_source_bad_response))
    } catch (e: Exception) {
        SourceState.Failed(e.message ?: e::class.simpleName.orEmpty())
    }

    private fun update(sourceId: String, state: SourceState) {
        globalRows = globalRows.map { if (it.sourceId == sourceId) it.copy(state = state) else it }
    }

    internal companion object {
        /**
         * Global search rows, the source whose results match [query] by name best first: a
         * source with the exact title beats one that found the words only in descriptions or
         * answered in another language. Failed sources go last; the first order (active and
         * pinned sources first, then by name) settles ties.
         */
        fun rankSourceRows(query: String, rows: List<SourceRow>): List<SourceRow> =
            rows.withIndex()
                .sortedWith(
                    compareBy(
                        { (_, row) ->
                            when (val state = row.state) {
                                is SourceState.Done -> bestNameMatchRank(query, state.items)
                                is SourceState.Loading -> RANK_NO_RESULTS
                                is SourceState.Failed -> RANK_NO_RESULTS + 1
                            }
                        },
                        { it.index },
                    ),
                )
                .map { it.value }

        /** Per source in global search; anything slower is reported, not waited for. */
        const val GLOBAL_TIMEOUT_MS = 15_000L
        const val CURRENT_TIMEOUT_MS = 45_000L
        const val MAX_PARALLEL_SOURCES = 5
        const val FILTERS_TIMEOUT_MS = 10_000L
    }
}
