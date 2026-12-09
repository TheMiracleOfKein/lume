package com.lume.app.domain

/** Chapter list filters, stored per title as a bitmask (`title_prefs.chapterFilter`). */
object ChapterFilter {
    const val UNREAD = 1
    const val READ = 2
    const val DOWNLOADED = 4
    const val BOOKMARKED = 8

    val all = listOf(UNREAD, READ, DOWNLOADED, BOOKMARKED)
}

/** How one title's chapter list is shown. */
data class ChapterListOptions(
    val filter: Int = 0,
    /** Oldest first; otherwise newest first. */
    val ascending: Boolean = false,
    /** Preferred translation team; null = the team with the most chapters. */
    val branch: String? = null,
    val showDuplicates: Boolean = false,
)

/**
 * Read state per chapter, not per copy: reading one team's chapter 12 makes every team's
 * chapter 12 count as read.
 */
class ChapterReadState(chapters: List<Chapter>, readIds: Set<String>) {
    private val readKeys: Set<String> = chapters.filter { it.id in readIds }.mapTo(HashSet()) { dedupeKey(it) }

    fun isRead(chapter: Chapter): Boolean = dedupeKey(chapter) in readKeys
}

/**
 * The chapters to show: all copies when [ChapterListOptions.showDuplicates], strictly the chosen
 * team when [ChapterListOptions.branch] is set and present in [chapters], otherwise one copy per
 * chapter via [dedupeChapters]; then the filters (all chosen filters must match), then sorted.
 * [chapters] is in source order.
 */
fun chapterListView(
    chapters: List<Chapter>,
    options: ChapterListOptions,
    read: ChapterReadState,
    downloadedIds: Set<String>,
    bookmarkedIds: Set<String>,
): List<Chapter> {
    val base = when {
        options.showDuplicates -> chapters
        options.branch != null && chapters.any { it.branchId == options.branch } ->
            chapters.filter { it.branchId == options.branch }.distinctBy { it.id }
        else -> dedupeChapters(chapters, options.branch)
    }
    val f = options.filter
    val filtered = base.filter { ch ->
        val isRead = read.isRead(ch)
        ((f and ChapterFilter.UNREAD) == 0 || !isRead) &&
            ((f and ChapterFilter.READ) == 0 || isRead) &&
            ((f and ChapterFilter.DOWNLOADED) == 0 || ch.id in downloadedIds) &&
            ((f and ChapterFilter.BOOKMARKED) == 0 || ch.id in bookmarkedIds)
    }
    val oldestFirst = filtered.inReadingOrder()
    return if (options.ascending) oldestFirst else oldestFirst.asReversed()
}

/**
 * One item in the grouped chapter list: either a single chapter or several translation copies
 * sharing the same [dedupeKey] (same volume + chapter number).
 */
data class ChapterGroup(
    val key: String,
    val chapters: List<Chapter>,
)

/**
 * Groups chapters that share the same [dedupeKey] while keeping the order of first appearance.
 * When [branchOrder] is provided (e.g. teams ranked most chapters first), copies inside a group
 * are ordered consistently regardless of ascending/descending list sort.
 */
fun groupChapters(
    chapters: List<Chapter>,
    branchOrder: Map<String, Int> = emptyMap(),
): List<ChapterGroup> {
    if (chapters.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<Chapter>>()
    for (ch in chapters) {
        grouped.getOrPut(dedupeKey(ch)) { ArrayList() }.add(ch)
    }
    return grouped.entries.map { (key, list) ->
        val ordered = if (list.size > 1 && branchOrder.isNotEmpty()) {
            list.sortedBy { branchOrder[it.branchId] ?: Int.MAX_VALUE }
        } else {
            list
        }
        ChapterGroup(key, ordered)
    }
}

/**
 * Extracts a chapter's subtitle by stripping a leading [headerPrefix] (such as `"Vol. 1 Ch. 108"`)
 * and any separator punctuation. Returns null when nothing remains.
 */
fun chapterSubtitle(title: String, headerPrefix: String): String? {
    val trimmed = title.trim()
    if (trimmed.isEmpty() || headerPrefix.isBlank()) return trimmed.takeIf { it.isNotEmpty() }
    if (!trimmed.startsWith(headerPrefix, ignoreCase = true)) return trimmed
    val rest = trimmed.substring(headerPrefix.length).trimStart(' ', '-', '–', '—', ':', '.', '·')
    return rest.takeIf { it.isNotEmpty() }
}

/** Every chapter before [chapter] in reading order (for "mark previous as read"). */
fun chaptersBefore(chapters: List<Chapter>, chapter: Chapter): List<Chapter> {
    val ordered = chapters.inReadingOrder()
    val index = ordered.indexOfFirst { it.id == chapter.id }
    return if (index <= 0) emptyList() else ordered.subList(0, index)
}

/** The next [count] unread chapters after the furthest read one, oldest first (null = all). */
fun nextUnread(chapters: List<Chapter>, read: ChapterReadState, count: Int?): List<Chapter> {
    val ordered = chapters.inReadingOrder()
    val lastRead = ordered.indexOfLast { read.isRead(it) }
    val unread = ordered.drop(lastRead + 1).filterNot { read.isRead(it) }
    return if (count == null) unread else unread.take(count)
}

/**
 * Index in [groups] of the last chapter read, for scrolling the chapter list into view on open.
 * Prefers [currentChapterId] (or another translation copy sharing its [dedupeKey]), falling back
 * to the furthest read chapter in reading order. Returns null when no read chapter is shown.
 */
fun lastReadGroupIndex(
    groups: List<ChapterGroup>,
    allChapters: List<Chapter>,
    currentChapterId: String?,
    read: ChapterReadState,
    ascending: Boolean,
): Int? {
    if (groups.isEmpty()) return null
    if (currentChapterId != null) {
        val exact = groups.indexOfFirst { g -> g.chapters.any { it.id == currentChapterId } }
        if (exact >= 0) return exact
        val currentKey = allChapters.firstOrNull { it.id == currentChapterId }?.let(::dedupeKey)
        if (currentKey != null) {
            val sameChapter = groups.indexOfFirst { g -> g.chapters.any { dedupeKey(it) == currentKey } }
            if (sameChapter >= 0) return sameChapter
        }
    }
    val fallback = if (ascending) {
        groups.indexOfLast { g -> g.chapters.any { read.isRead(it) } }
    } else {
        groups.indexOfFirst { g -> g.chapters.any { read.isRead(it) } }
    }
    return fallback.takeIf { it >= 0 }
}

/** Filters [chapters] by a user search query against title, chapter number, volume, or team name. */
fun filterChaptersByQuery(chapters: List<Chapter>, query: String): List<Chapter> {
    val q = query.trim()
    if (q.isEmpty()) return chapters
    return chapters.filter { ch ->
        ch.title.contains(q, ignoreCase = true) ||
            ch.number?.contains(q, ignoreCase = true) == true ||
            ch.volume?.contains(q, ignoreCase = true) == true ||
            ch.branchName?.contains(q, ignoreCase = true) == true
    }
}

/** A contiguous run of chapter groups belonging to the same [volume] (null = uncollected). */
data class ChapterVolumeSection(
    val volume: String?,
    val groups: List<ChapterGroup>,
)

/**
 * Splits [groups] into contiguous volume sections when at least two distinct non-blank volumes
 * are present. Returns null when the list has fewer than two volumes (no section headers needed).
 */
fun chapterVolumeSections(groups: List<ChapterGroup>): List<ChapterVolumeSection>? {
    if (groups.isEmpty()) return null
    val distinctVolumes = groups.mapNotNull { g ->
        g.chapters.firstOrNull()?.volume?.trim()?.takeIf { it.isNotEmpty() }
    }.distinct()
    if (distinctVolumes.size < 2) return null

    val sections = ArrayList<ChapterVolumeSection>()
    var currentVol: String? = groups.first().chapters.firstOrNull()?.volume?.trim()?.takeIf { it.isNotEmpty() }
    var bucket = ArrayList<ChapterGroup>()
    for (g in groups) {
        val vol = g.chapters.firstOrNull()?.volume?.trim()?.takeIf { it.isNotEmpty() }
        if (vol != currentVol && bucket.isNotEmpty()) {
            sections += ChapterVolumeSection(currentVol, bucket)
            bucket = ArrayList()
            currentVol = vol
        }
        bucket += g
    }
    if (bucket.isNotEmpty()) sections += ChapterVolumeSection(currentVol, bucket)
    return sections
}

/** Short label for the fast-scroll bubble (e.g. "Vol. 2 · Ch. 14", "Ch. 142", or truncated title). */
fun chapterFastScrollLabel(chapter: Chapter): String {
    val vol = chapter.volume?.trim()?.takeIf { it.isNotEmpty() }
    val num = chapter.number?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        vol != null && num != null -> "V$vol · #$num"
        num != null -> "#$num"
        else -> chapter.title.trim().take(20)
    }
}
