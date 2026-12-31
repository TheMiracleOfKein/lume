package com.lume.app.domain

/** How the library lays out its titles. */
enum class LibraryDisplay { Grid, Compact, List }

enum class LibrarySort { Title, LastRead, DateAdded, Unread, LatestChapter, ChapterCount, Random }

/** A library filter is off, keeps only matching titles, or hides them. */
enum class TriState {
    Off, Include, Exclude;

    fun next(): TriState = entries[(ordinal + 1) % entries.size]
}

enum class LibraryFilter { Unread, Downloaded, Started, Tracking, Completed }

/** A source present in the library, for the library's source filter. */
data class SourceOption(val id: String, val label: String, val count: Int)

/** The sources present in [items], sorted by label (case-insensitive). */
fun collectLibrarySources(items: List<LibraryItem>, nameOf: (String) -> String): List<SourceOption> {
    if (items.isEmpty()) return emptyList()
    val counts = LinkedHashMap<String, Int>()
    for (item in items) {
        counts[item.sourceId] = (counts[item.sourceId] ?: 0) + 1
    }
    return counts.entries
        .map { (id, count) -> SourceOption(id = id, label = nameOf(id), count = count) }
        .sortedWith(compareBy({ it.label.lowercase() }, { it.id }))
}

/** Everything the library sheet controls, stored in preferences. */
data class LibrarySettings(
    val display: LibraryDisplay = LibraryDisplay.Grid,
    val sort: LibrarySort = LibrarySort.Title,
    val ascending: Boolean = true,
    val filters: Map<LibraryFilter, TriState> = emptyMap(),
    val unreadBadge: Boolean = true,
    val downloadedBadge: Boolean = true,
    val sourcesBadge: Boolean = true,
    /** A row of filter chips above the titles, for one-tap filtering without the sheet. */
    val filterChips: Boolean = true,
    /** A play button on each started title that opens the reader where reading stopped. */
    val continueButton: Boolean = false,
    /** Selected genres as normalized keys (see `normalizeGenre`); a title must have all of them. */
    val genres: Set<String> = emptySet(),
    /** Selected source ids; when non-empty, only titles whose main source is in this set match. */
    val sources: Set<String> = emptySet(),
) {
    fun filter(key: LibraryFilter): TriState = filters[key] ?: TriState.Off

    /** The same settings with [key] moved to its next state (off → include → exclude → off). */
    fun cycled(key: LibraryFilter): LibrarySettings = copy(filters = filters + (key to filter(key).next()))

    /** The same settings with the genre [key] selected or, if it was, deselected. */
    fun withGenreToggled(key: String): LibrarySettings = copy(genres = if (key in genres) genres - key else genres + key)

    /** The same settings with the source [id] selected or, if it was, deselected. */
    fun withSourceToggled(id: String): LibrarySettings = copy(sources = if (id in sources) sources - id else sources + id)

    /** The same settings with all filters, sources and genres cleared. */
    fun withFiltersCleared(): LibrarySettings = copy(filters = emptyMap(), genres = emptySet(), sources = emptySet())

    val activeFilterCount: Int get() = filters.count { it.value != TriState.Off } + genres.size + sources.size
}

/** One title as the library shows it. */
data class LibraryItem(
    val sourceId: String,
    val titleId: String,
    val title: String,
    val altTitle: String? = null,
    val coverUrl: String? = null,
    val typeLabel: String? = null,
    val addedAt: Long = 0L,
    val categoryIds: Set<Long> = emptySet(),
    val totalChapters: Int = 0,
    val unread: Int = 0,
    val downloaded: Int = 0,
    val lastReadAt: Long? = null,
    val latestChapterAt: Long? = null,
    val tracking: Boolean = false,
    val completed: Boolean = false,
    /** Chapters found since the title was last opened. */
    val hasNew: Boolean = false,
    /** The main source plus linked sources. */
    val sources: Int = 1,
    /** Genre names as the source spells them; empty until known. */
    val genres: List<String> = emptyList(),
) {
    val key: String get() = "$sourceId\u0000$titleId"
    val started: Boolean get() = lastReadAt != null || (totalChapters > 0 && unread < totalChapters)

    fun matches(filter: LibraryFilter): Boolean = when (filter) {
        LibraryFilter.Unread -> unread > 0
        LibraryFilter.Downloaded -> downloaded > 0
        LibraryFilter.Started -> started
        LibraryFilter.Tracking -> tracking
        LibraryFilter.Completed -> completed
    }
}

/**
 * The titles to show: in [categoryId] (null = all), matching [search] (title or alternative
 * title), passing every filter, sorted. Ties sort by title so the order never jumps.
 * [randomSeed] fixes the order of [LibrarySort.Random]: the same seed gives the same order.
 */
fun queryLibrary(
    items: List<LibraryItem>,
    settings: LibrarySettings,
    categoryId: Long? = null,
    search: String = "",
    randomSeed: Long = 0L,
): List<LibraryItem> {
    val needle = search.trim().lowercase()
    val filtered = items.filter { item ->
        (categoryId == null || categoryId in item.categoryIds) &&
            (needle.isEmpty() || item.title.lowercase().contains(needle) ||
                item.altTitle?.lowercase()?.contains(needle) == true) &&
            (settings.sources.isEmpty() || item.sourceId in settings.sources) &&
            hasAllGenres(item, settings.genres) &&
            settings.filters.all { (filter, state) ->
                when (state) {
                    TriState.Off -> true
                    TriState.Include -> item.matches(filter)
                    TriState.Exclude -> !item.matches(filter)
                }
            }
    }
    val byTitle = compareBy<LibraryItem> { it.title.lowercase() }
    val primary: Comparator<LibraryItem> = when (settings.sort) {
        LibrarySort.Title -> byTitle
        LibrarySort.LastRead -> compareBy { it.lastReadAt ?: 0L }
        LibrarySort.DateAdded -> compareBy { it.addedAt }
        LibrarySort.Unread -> compareBy { it.unread }
        LibrarySort.LatestChapter -> compareBy { it.latestChapterAt ?: 0L }
        LibrarySort.ChapterCount -> compareBy { it.totalChapters }
        LibrarySort.Random -> compareBy { shuffleRank(it.key, randomSeed) }
    }
    val ordered = if (settings.ascending) primary else primary.reversed()
    return filtered.sortedWith(ordered.then(byTitle))
}

/** A title's place in a shuffle: stable for one [seed], a different order for another. */
internal fun shuffleRank(key: String, seed: Long): Long {
    var h = key.hashCode().toLong() xor (seed * -7046029254386353131L)
    h = (h xor (h ushr 33)) * -49064778989728563L
    h = (h xor (h ushr 33)) * -4265267296055464877L
    return h xor (h ushr 33)
}

/** A finished or completed status, whatever language the source uses. */
fun isCompletedStatus(status: String?): Boolean {
    val s = status?.lowercase() ?: return false
    return COMPLETED_WORDS.any { it in s }
}

// Not "ended": it would match "suspended".
private val COMPLETED_WORDS = listOf("complet", "finished", "заверш", "законч", "окончен")

/**
 * Library filters are stored as `"Unread:Include,Tracking:Exclude"`; unknown parts are skipped,
 * so a newer or older app version never breaks the library.
 */
fun encodeLibraryFilters(filters: Map<LibraryFilter, TriState>): String =
    filters.filterValues { it != TriState.Off }.entries.joinToString(",") { "${it.key.name}:${it.value.name}" }

fun decodeLibraryFilters(raw: String?): Map<LibraryFilter, TriState> {
    if (raw.isNullOrBlank()) return emptyMap()
    return raw.split(',').mapNotNull { part ->
        val (k, v) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        val filter = LibraryFilter.entries.firstOrNull { it.name == k } ?: return@mapNotNull null
        val state = TriState.entries.firstOrNull { it.name == v } ?: return@mapNotNull null
        filter to state
    }.toMap()
}
