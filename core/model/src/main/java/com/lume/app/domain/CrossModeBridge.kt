package com.lume.app.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A user-confirmed point where a manga chapter lines up with a place in its novel
 * (for example manga chapter 120 ≈ novel volume 9, chapter 3).
 */
@Serializable
data class BridgeAnchor(
    val mangaChapter: Double,
    val novelVolume: Int? = null,
    val novelChapter: Double,
)

/** A position inside a novel: an optional volume number and a chapter number. */
data class NovelPosition(
    val volume: Int? = null,
    val chapter: Double,
)

/**
 * The estimated spot on the other side of a manga ↔ novel link.
 * [exact] is true when the current chapter hit a saved anchor directly rather than being
 * interpolated or extrapolated. [chapter] is the matching chapter from the target title's list,
 * when that list was available.
 */
data class BridgeEstimate<T>(
    val position: T,
    val exact: Boolean,
    val chapter: Chapter? = null,
)

/** A hint found in a title's description ("Adapted up to vol. 9, ch. 3", etc.). */
data class AdaptationHint(
    val novelVolume: Int? = null,
    val novelChapter: Double? = null,
    val mangaChapter: Double? = null,
    val rawSnippet: String,
)

private val bridgeJson = Json { ignoreUnknownKeys = true }

/** Parses a stored JSON array of [BridgeAnchor]s, sorted by manga chapter and stripped of invalid rows. */
fun parseBridgeAnchors(raw: String): List<BridgeAnchor> {
    if (raw.isBlank()) return emptyList()
    val decoded = runCatching { bridgeJson.decodeFromString<List<BridgeAnchor>>(raw) }.getOrNull() ?: return emptyList()
    return normalizeBridgeAnchors(decoded)
}

/** Encodes [anchors] in canonical order for storage, backup and sync. */
fun encodeBridgeAnchors(anchors: List<BridgeAnchor>): String =
    bridgeJson.encodeToString(normalizeBridgeAnchors(anchors))

/** Keeps valid anchors (positive chapter numbers), deduplicates same manga chapter (last wins), sorted ascending. */
fun normalizeBridgeAnchors(anchors: List<BridgeAnchor>): List<BridgeAnchor> {
    val valid = anchors.filter {
        it.mangaChapter.isFinite() && it.mangaChapter > 0.0 &&
            it.novelChapter.isFinite() && it.novelChapter > 0.0 &&
            (it.novelVolume == null || it.novelVolume > 0)
    }
    if (valid.isEmpty()) return emptyList()
    val byManga = LinkedHashMap<Long, BridgeAnchor>()
    for (anchor in valid) {
        val key = (anchor.mangaChapter * 100.0).roundToInt().toLong()
        byManga[key] = anchor
    }
    return byManga.values.sortedBy { it.mangaChapter }
}

/** Formats a chapter number cleanly: `120.0` → `"120"`, `12.5` → `"12.5"`. */
fun formatBridgeNumber(value: Double): String {
    val rounded = (value * 10.0).roundToInt() / 10.0
    val whole = rounded.toLong()
    return if (abs(rounded - whole.toDouble()) < 0.001) whole.toString() else rounded.toString()
}

private val VOL_CH_REGEX = Regex(
    """(?:vol(?:ume)?\.?|v\.?|том|т\.?)\s*(\d+)\s*[,.:;/\-\s]*(?:ch(?:apter)?\.?|c\.?|глава|гл\.?)\s*(\d+(?:[.,]\d+)?)""",
    RegexOption.IGNORE_CASE,
)
private val CH_ONLY_REGEX = Regex(
    """(?:ch(?:apter)?\.?|глава|гл\.?)\s*(\d+(?:[.,]\d+)?)""",
    RegexOption.IGNORE_CASE,
)
private val VOL_ONLY_REGEX = Regex(
    """(?:vol(?:ume)?\.?|v\.?|том|т\.?)\s*(\d+)""",
    RegexOption.IGNORE_CASE,
)

/**
 * Extracts a chapter's (volume, chapterNumber) pair from its structured fields first, then from its
 * title ("Vol. 9 Ch. 3", "Том 9 Глава 3"), falling back to [chapterSortKey].
 */
fun chapterNovelPosition(chapter: Chapter): NovelPosition? {
    val structuredVol = chapter.volume?.trim()?.toIntOrNull()?.takeIf { it > 0 }
    val structuredNum = chapter.number?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 }
    if (structuredNum != null) {
        val vol = structuredVol ?: VOL_ONLY_REGEX.find(chapter.title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
        return NovelPosition(volume = vol, chapter = structuredNum)
    }
    VOL_CH_REGEX.find(chapter.title)?.let { m ->
        val vol = structuredVol ?: m.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
        val num = m.groupValues[2].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
        if (num != null) return NovelPosition(volume = vol, chapter = num)
    }
    CH_ONLY_REGEX.find(chapter.title)?.let { m ->
        val num = m.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
        if (num != null) {
            val vol = structuredVol ?: VOL_ONLY_REGEX.find(chapter.title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
            return NovelPosition(volume = vol, chapter = num)
        }
    }
    val fallback = chapterSortKey(chapter)?.takeIf { it > 0.0 } ?: return null
    return NovelPosition(volume = structuredVol, chapter = fallback)
}

/**
 * Orders novel chapters oldest → newest, respecting volume numbers when present (many light novels
 * restart chapter numbering at 1 in each volume).
 */
fun List<Chapter>.inNovelReadingOrder(): List<Chapter> {
    if (size <= 1) return this
    val positions = mapIndexed { index, ch -> Triple(ch, chapterNovelPosition(ch), index) }
    val withVolume = positions.count { it.second?.volume != null }
    if (withVolume >= (size + 1) / 2) {
        return positions.sortedWith(
            compareBy<Triple<Chapter, NovelPosition?, Int>> { it.second?.volume ?: Int.MAX_VALUE }
                .thenBy { it.second?.chapter ?: Double.MAX_VALUE }
                .thenBy { it.third },
        ).map { it.first }
    }
    return inReadingOrder()
}

/** Finds the chapter in [chapters] matching [target] (volume + chapter when set, else closest chapter). */
fun findNovelChapter(chapters: List<Chapter>, target: NovelPosition): Chapter? {
    if (chapters.isEmpty()) return null
    val ordered = chapters.inNovelReadingOrder()
    val parsed = ordered.mapNotNull { ch -> chapterNovelPosition(ch)?.let { ch to it } }
    if (parsed.isEmpty()) return null

    if (target.volume != null) {
        val inVol = parsed.filter { it.second.volume == target.volume }
        if (inVol.isNotEmpty()) {
            inVol.firstOrNull { abs(it.second.chapter - target.chapter) < EXACT_EPS }?.let { return it.first }
            return inVol.minByOrNull { abs(it.second.chapter - target.chapter) }?.first
        }
    }
    parsed.firstOrNull { abs(it.second.chapter - target.chapter) < EXACT_EPS }?.let { return it.first }
    return parsed.minByOrNull { abs(it.second.chapter - target.chapter) }?.first
}

/** Finds the manga chapter in [chapters] closest to [targetMangaChapter]. */
fun findMangaChapter(chapters: List<Chapter>, targetMangaChapter: Double): Chapter? {
    if (chapters.isEmpty()) return null
    val ordered = chapters.inReadingOrder()
    val parsed = ordered.mapNotNull { ch -> chapterSortKey(ch)?.let { ch to it } }
    if (parsed.isEmpty()) return null
    parsed.firstOrNull { abs(it.second - targetMangaChapter) < EXACT_EPS }?.let { return it.first }
    return parsed.minByOrNull { abs(it.second - targetMangaChapter) }?.first
}

/**
 * Estimates where [mangaChapter] falls in the linked novel using [anchors].
 * When [novelChapters] is provided and every anchor resolves to a chapter in it, interpolation runs
 * over the real chapter list indices (accurate even when chapter numbers reset per volume).
 * Otherwise, interpolation runs over chapter numbers (or a monotonic volume-stride coordinate when
 * anchors span multiple volumes).
 */
fun estimateNovelFromManga(
    mangaChapter: Double,
    anchors: List<BridgeAnchor>,
    novelChapters: List<Chapter> = emptyList(),
): BridgeEstimate<NovelPosition>? {
    if (!mangaChapter.isFinite() || mangaChapter <= 0.0) return null
    val sorted = normalizeBridgeAnchors(anchors)
    if (sorted.isEmpty()) return null

    sorted.firstOrNull { abs(it.mangaChapter - mangaChapter) < EXACT_EPS }?.let { hit ->
        val pos = NovelPosition(hit.novelVolume, hit.novelChapter)
        return BridgeEstimate(pos, exact = true, chapter = findNovelChapter(novelChapters, pos))
    }

    // Prefer real novel chapter indices when the target chapter list is loaded.
    if (novelChapters.isNotEmpty()) {
        val ordered = novelChapters.inNovelReadingOrder()
        val indexPairs = sorted.mapNotNull { a ->
            val ch = findNovelChapter(ordered, NovelPosition(a.novelVolume, a.novelChapter)) ?: return@mapNotNull null
            val idx = ordered.indexOf(ch)
            if (idx < 0) null else a.mangaChapter to idx.toDouble()
        }
        if (indexPairs.size == sorted.size) {
            val estIdx = interpolate1D(mangaChapter, indexPairs, minOutput = 0.0)
                .roundToInt()
                .coerceIn(0, ordered.lastIndex)
            val matched = ordered[estIdx]
            val pos = chapterNovelPosition(matched) ?: NovelPosition(null, (estIdx + 1).toDouble())
            return BridgeEstimate(pos, exact = false, chapter = matched)
        }
    }

    val volumes = sorted.map { it.novelVolume }.distinct()
    val position = if (volumes.size == 1) {
        val vol = volumes.single()
        val pairs = sorted.map { it.mangaChapter to it.novelChapter }
        val est = interpolate1D(mangaChapter, pairs, minOutput = 1.0)
        NovelPosition(volume = vol, chapter = roundEstimate(est))
    } else {
        val stride = volumeStride(sorted)
        val pairs = sorted.map { it.mangaChapter to toVolumeCoord(it.novelVolume, it.novelChapter, stride) }
        val estCoord = interpolate1D(mangaChapter, pairs, minOutput = 1.0)
        fromVolumeCoord(estCoord, stride)
    }
    return BridgeEstimate(position, exact = false, chapter = findNovelChapter(novelChapters, position))
}

/**
 * Estimates which manga chapter corresponds to [novelPos] using [anchors].
 */
fun estimateMangaFromNovel(
    novelPos: NovelPosition,
    anchors: List<BridgeAnchor>,
    mangaChapters: List<Chapter> = emptyList(),
    novelChapters: List<Chapter> = emptyList(),
): BridgeEstimate<Double>? {
    if (!novelPos.chapter.isFinite() || novelPos.chapter <= 0.0) return null
    val sorted = normalizeBridgeAnchors(anchors)
    if (sorted.isEmpty()) return null

    sorted.firstOrNull { anchor ->
        val volMatch = anchor.novelVolume == null || novelPos.volume == null || anchor.novelVolume == novelPos.volume
        volMatch && abs(anchor.novelChapter - novelPos.chapter) < EXACT_EPS
    }?.let { hit ->
        return BridgeEstimate(hit.mangaChapter, exact = true, chapter = findMangaChapter(mangaChapters, hit.mangaChapter))
    }

    // Prefer real novel chapter indices when available and current chapter resolves cleanly.
    if (novelChapters.isNotEmpty()) {
        val ordered = novelChapters.inNovelReadingOrder()
        val targetCh = findNovelChapter(ordered, novelPos)
        val targetIdx = targetCh?.let { ordered.indexOf(it) } ?: -1
        if (targetIdx >= 0) {
            val indexPairs = sorted.mapNotNull { a ->
                val ch = findNovelChapter(ordered, NovelPosition(a.novelVolume, a.novelChapter)) ?: return@mapNotNull null
                val idx = ordered.indexOf(ch)
                if (idx < 0) null else idx.toDouble() to a.mangaChapter
            }.distinctBy { it.first }.sortedBy { it.first }
            if (indexPairs.size == sorted.size) {
                val estManga = roundEstimate(interpolate1D(targetIdx.toDouble(), indexPairs, minOutput = 1.0))
                return BridgeEstimate(estManga, exact = false, chapter = findMangaChapter(mangaChapters, estManga))
            }
        }
    }

    val volumes = sorted.map { it.novelVolume }.distinct()
    val estManga = if (volumes.size == 1 && (novelPos.volume == null || novelPos.volume == volumes.single())) {
        val pairs = sorted.map { it.novelChapter to it.mangaChapter }.sortedBy { it.first }
        roundEstimate(interpolate1D(novelPos.chapter, pairs, minOutput = 1.0))
    } else {
        val stride = volumeStride(sorted, novelPos.chapter)
        val inputCoord = toVolumeCoord(novelPos.volume ?: 1, novelPos.chapter, stride)
        val pairs = sorted.map { toVolumeCoord(it.novelVolume, it.novelChapter, stride) to it.mangaChapter }
            .sortedBy { it.first }
        roundEstimate(interpolate1D(inputCoord, pairs, minOutput = 1.0))
    }
    return BridgeEstimate(estManga, exact = false, chapter = findMangaChapter(mangaChapters, estManga))
}

/**
 * Piecewise linear interpolation/extrapolation over sorted `(x, y)` pairs.
 * - Single pair `(x0, y0)`: proportional scaling from `(0, 0)` when `x0 > 0`.
 * - Below first pair: linear from `(0, 0)` to `(x0, y0)` when `x0 > 0`.
 * - Between two pairs: exact linear interpolation.
 * - Above last pair: linear extrapolation with the last segment's slope when positive, else ratio.
 */
internal fun interpolate1D(x: Double, sortedPairs: List<Pair<Double, Double>>, minOutput: Double): Double {
    if (sortedPairs.isEmpty()) return minOutput
    if (sortedPairs.size == 1) {
        val (x0, y0) = sortedPairs.single()
        if (x0 <= 0.0) return y0.coerceAtLeast(minOutput)
        return (y0 * (x / x0)).coerceAtLeast(minOutput)
    }
    val first = sortedPairs.first()
    if (x <= first.first) {
        return if (first.first > 0.0) (first.second * (x / first.first)).coerceAtLeast(minOutput) else first.second.coerceAtLeast(minOutput)
    }
    for (i in 0 until sortedPairs.lastIndex) {
        val (x0, y0) = sortedPairs[i]
        val (x1, y1) = sortedPairs[i + 1]
        if (x <= x1) {
            val dx = x1 - x0
            if (dx <= 0.0) return y1.coerceAtLeast(minOutput)
            val t = (x - x0) / dx
            return (y0 + (y1 - y0) * t).coerceAtLeast(minOutput)
        }
    }
    val (xPrev, yPrev) = sortedPairs[sortedPairs.lastIndex - 1]
    val (xLast, yLast) = sortedPairs.last()
    val dx = xLast - xPrev
    val slope = if (dx > 0.0) (yLast - yPrev) / dx else 0.0
    val extrapolated = if (slope > 0.0) {
        yLast + slope * (x - xLast)
    } else if (xLast > 0.0) {
        yLast * (x / xLast)
    } else {
        yLast
    }
    return extrapolated.coerceAtLeast(minOutput)
}

private fun volumeStride(anchors: List<BridgeAnchor>, extraChapter: Double = 0.0): Double {
    val maxCh = maxOf(extraChapter, anchors.maxOfOrNull { it.novelChapter } ?: 0.0)
    return maxOf(DEFAULT_CHAPTERS_PER_VOLUME, floor(maxCh) + 2.0)
}

private fun toVolumeCoord(volume: Int?, chapter: Double, stride: Double): Double =
    ((volume ?: 1) - 1) * stride + chapter

private fun fromVolumeCoord(coord: Double, stride: Double): NovelPosition {
    val clamped = coord.coerceAtLeast(1.0)
    val volIndex = floor((clamped - 1.0) / stride).toInt().coerceAtLeast(0)
    val ch = (clamped - volIndex * stride).coerceAtLeast(1.0)
    return NovelPosition(volume = volIndex + 1, chapter = roundEstimate(ch))
}

private fun roundEstimate(value: Double): Double =
    value.coerceAtLeast(1.0).roundToInt().toDouble()

private const val EXACT_EPS = 0.01
private const val DEFAULT_CHAPTERS_PER_VOLUME = 10.0

// ---- Adaptation hint parsing from descriptions -------------------------------------------------

private val ADAPTED_VOL_CH_EN = Regex(
    """(?:adapt(?:ed|s)?|cover(?:ed|s)?|up\s+to|ends?\s+at|continues?\s+(?:at|from))\s+(?:up\s+to\s+)?(?:vol(?:ume)?\.?|v\.?)\s*(\d+)\s*[,.:;/\-\s]*(?:ch(?:apter)?\.?|c\.?)\s*(\d+(?:[.,]\d+)?)""",
    RegexOption.IGNORE_CASE,
)
private val ADAPTED_CH_EN = Regex(
    """(?:adapt(?:ed|s)?|cover(?:ed|s)?)\s+(?:up\s+to\s+)?(?:ch(?:apter)?\.?)\s*(\d+(?:[.,]\d+)?)""",
    RegexOption.IGNORE_CASE,
)
private val ADAPTED_VOL_EN = Regex(
    """(?:adapt(?:ed|s)?|cover(?:ed|s)?)\s+(?:up\s+to\s+)?(?:vol(?:ume)?\.?)\s*(\d+)""",
    RegexOption.IGNORE_CASE,
)
private val ADAPTED_VOL_CH_RU = Regex(
    """(?:адаптирован[ао]?|адаптация|экранизирован[ао]?|продолжать\s+с)\s+(?:до\s+)?(?:том[аеу]?|т\.?)\s*(\d+)\s*[,.:;/\-\s]*(?:глав[аыеу]?|гл\.?)\s*(\d+(?:[.,]\d+)?)""",
    RegexOption.IGNORE_CASE,
)
private val ADAPTED_NUM_VOL_CH_RU = Regex(
    """(?:адаптирован[ао]?|адаптация|экранизирован[ао]?|продолжать\s+с)\s+(?:до\s+)?(\d+)\s*(?:том[аеу]?|т\.?)\s*[,.:;/\-\s]*(\d+(?:[.,]\d+)?)\s*(?:глав[аыеу]?|гл\.?)""",
    RegexOption.IGNORE_CASE,
)
private val ADAPTED_CH_RU = Regex(
    """(?:адаптирован[ао]?|адаптация|экранизирован[ао]?)\s+(?:до\s+)?(?:(?:глав[аыеу]?|гл\.?)\s*(\d+(?:[.,]\d+)?)|(\d+(?:[.,]\d+)?)\s*(?:глав[аыеу]?|гл\.?))""",
    RegexOption.IGNORE_CASE,
)

/**
 * Looks for an "adapted up to ..." note in a title's description (English or Russian).
 * Purely advisory — shown as a one-tap hint when editing anchors.
 */
fun parseAdaptationHint(description: String?): AdaptationHint? {
    if (description.isNullOrBlank()) return null
    ADAPTED_VOL_CH_EN.find(description)?.let { m ->
        val vol = m.groupValues[1].toIntOrNull()
        val ch = m.groupValues[2].replace(',', '.').toDoubleOrNull()
        if (vol != null && ch != null) {
            return AdaptationHint(novelVolume = vol, novelChapter = ch, rawSnippet = m.value.trim())
        }
    }
    ADAPTED_VOL_CH_RU.find(description)?.let { m ->
        val vol = m.groupValues[1].toIntOrNull()
        val ch = m.groupValues[2].replace(',', '.').toDoubleOrNull()
        if (vol != null && ch != null) {
            return AdaptationHint(novelVolume = vol, novelChapter = ch, rawSnippet = m.value.trim())
        }
    }
    ADAPTED_NUM_VOL_CH_RU.find(description)?.let { m ->
        val vol = m.groupValues[1].toIntOrNull()
        val ch = m.groupValues[2].replace(',', '.').toDoubleOrNull()
        if (vol != null && ch != null) {
            return AdaptationHint(novelVolume = vol, novelChapter = ch, rawSnippet = m.value.trim())
        }
    }
    ADAPTED_CH_EN.find(description)?.let { m ->
        val ch = m.groupValues[1].replace(',', '.').toDoubleOrNull()
        if (ch != null) return AdaptationHint(novelChapter = ch, rawSnippet = m.value.trim())
    }
    ADAPTED_CH_RU.find(description)?.let { m ->
        val ch = (m.groupValues[1].ifEmpty { m.groupValues[2] }).replace(',', '.').toDoubleOrNull()
        if (ch != null) return AdaptationHint(novelChapter = ch, rawSnippet = m.value.trim())
    }
    ADAPTED_VOL_EN.find(description)?.let { m ->
        val vol = m.groupValues[1].toIntOrNull()
        if (vol != null) return AdaptationHint(novelVolume = vol, novelChapter = 1.0, rawSnippet = m.value.trim())
    }
    return null
}
