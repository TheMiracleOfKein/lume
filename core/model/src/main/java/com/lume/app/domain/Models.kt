package com.lume.app.domain

import kotlinx.serialization.Serializable

data class TitleSummary(
    val id: String,
    val title: String,
    val coverUrl: String? = null,
    val typeLabel: String? = null,
    val latestChapter: String? = null,
    val updatedLabel: String? = null,
    val subtitle: String? = null,
)

@Serializable
data class TitleDetails(
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val coverUrl: String? = null,
    val description: String? = null,
    val typeLabel: String? = null,
    val status: String? = null,
    val authors: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    /** Every other name the source knows (translations, romanizations); for matching, not shown. */
    val otherNames: List<String> = emptyList(),
    /** Year of the first release. */
    val year: Int? = null,
    /** The site's users' average score on a 0–10 scale. */
    val score: Double? = null,
)

@Serializable
data class Chapter(
    val id: String,
    val title: String,
    val url: String,
    val number: String? = null,
    val volume: String? = null,
    val dateLabel: String? = null,
    val branchId: String? = null,
    val branchName: String? = null,
)

private val VOLUME_IN_TITLE = Regex("""(?:vol(?:ume)?\.?|том|т\.?)\s*(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)
private val CHAPTER_IN_TITLE = Regex("""(?:ch(?:apter)?\.?|глава|гл\.?)\s*(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)
private val ANY_NUMBER_IN_TITLE = Regex("""(\d+(?:[.,]\d+)?)""")

/** Numeric volume key when present on the chapter or in its title. */
fun chapterVolumeKey(chapter: Chapter): Double? {
    chapter.volume?.trim()?.replace(',', '.')?.toDoubleOrNull()?.let { return it }
    return VOLUME_IN_TITLE.find(chapter.title)?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()
}

/** Numeric key for sorting chapters oldest → newest. */
fun chapterSortKey(chapter: Chapter): Double? {
    chapter.number?.trim()?.replace(',', '.')?.toDoubleOrNull()?.let { return it }
    CHAPTER_IN_TITLE.find(chapter.title)?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()?.let { return it }
    val match = ANY_NUMBER_IN_TITLE.find(chapter.title)
    return match?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()
}

private data class IndexedChapter(
    val chapter: Chapter,
    val volume: Double?,
    val number: Double?,
    val index: Int,
)

/**
 * Sources often return newest-first. Reader next/prev and seamless prefetch
 * need oldest → newest (reading order).
 */
fun List<Chapter>.inReadingOrder(): List<Chapter> {
    if (size <= 1) return this
    val keyed = mapIndexed { index, ch -> IndexedChapter(ch, chapterVolumeKey(ch), chapterSortKey(ch), index) }
    val keyedCount = keyed.count { it.number != null }
    if (keyedCount >= (size + 1) / 2) {
        val comparator = if (volumesOverlapOrReset(keyed)) {
            compareBy<IndexedChapter> { it.volume ?: Double.MAX_VALUE }
                .thenBy { it.number ?: Double.MAX_VALUE }
                .thenBy { it.index }
        } else {
            compareBy<IndexedChapter> { it.number ?: Double.MAX_VALUE }
                .thenBy { it.volume ?: Double.MAX_VALUE }
                .thenBy { it.index }
        }
        return keyed.sortedWith(comparator).map { it.chapter }
    }
    val first = chapterSortKey(first())
    val last = chapterSortKey(last())
    if (first != null && last != null && first > last) return asReversed()
    return this
}

/**
 * True when chapter numbers restart or overlap across volumes (e.g. Vol. 1 Ch. 1..10 & Vol. 2 Ch. 1..10,
 * or two teams putting Ch. 108 in Vol. 1 vs Vol. 2). Otherwise chapter numbers increase strictly
 * across volumes, so sorting by (number, volume) keeps uncollected or linked chapters without a
 * volume in their proper chapter position.
 */
private fun volumesOverlapOrReset(keyed: List<IndexedChapter>): Boolean {
    val byVolume = sortedMapOf<Double, Pair<Double, Double>>()
    for (item in keyed) {
        val v = item.volume ?: continue
        val n = item.number ?: continue
        val prev = byVolume[v]
        byVolume[v] = if (prev == null) n to n else minOf(prev.first, n) to maxOf(prev.second, n)
    }
    if (byVolume.size < 2) return false
    var prevMax = Double.NEGATIVE_INFINITY
    for ((_, range) in byVolume) {
        if (range.first <= prevMax) return true
        prevMax = range.second
    }
    return false
}

/** The text of one novel chapter as HTML. */
data class NovelChapter(
    val chapterId: String,
    val html: String,
)

data class ComicPage(
    val index: Int,
    val imageUrl: String,
)

data class PagedResult<T>(
    val items: List<T>,
    val page: Int,
    val hasNext: Boolean = false,
)

data class HomeFeed(
    val spotlight: List<TitleSummary> = emptyList(),
    val latest: List<TitleSummary> = emptyList(),
)

/** Order matches Flutter: rtl=0, webtoon=1, ltr=2 */
enum class ReaderMode(val prefsIndex: Int) {
    Rtl(0),
    Webtoon(1),
    Ltr(2);

    companion object {
        fun fromPrefs(index: Int): ReaderMode =
            entries.firstOrNull { it.prefsIndex == index } ?: Webtoon
    }
}

enum class ReaderTheme { Light, Dark, System }
