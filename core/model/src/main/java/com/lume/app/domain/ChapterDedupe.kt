package com.lume.app.domain

/**
 * Some sources (MangaLib, YaoiLib, HentaiLib) list one chapter once per translation team.
 * These helpers show one row per chapter and let the reader pick a team.
 */

/** One translation team (branch) of a title. */
data class ChapterBranch(
    val id: String,
    val name: String,
    val chapterCount: Int,
)

/**
 * Equal for every team's copy of one chapter: volume + number when the source gives a number,
 * the chapter id otherwise (so chapters without numbers are never merged).
 */
fun dedupeKey(chapter: Chapter): String {
    val number = chapter.number?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }
        ?: return "id:${chapter.id}"
    val normalized = number.toDoubleOrNull()?.let { d ->
        if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()
    } ?: number.lowercase()
    val volume = chapter.volume?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
    return "v$volume#c$normalized"
}

/**
 * The title's teams, most chapters first; empty when there is at most one team. Chapters from
 * linked sources have no team and are not counted.
 */
fun chapterBranches(all: List<Chapter>): List<ChapterBranch> {
    val chapters = all.filterNot { LinkedChapterId.isLinked(it.id) }
    val counts = LinkedHashMap<String, Int>()
    val names = HashMap<String, String>()
    for (ch in chapters) {
        val id = ch.branchId ?: continue
        counts[id] = (counts[id] ?: 0) + 1
        ch.branchName?.takeIf { it.isNotBlank() }?.let { names.putIfAbsent(id, it) }
    }
    if (counts.size <= 1) return emptyList()
    // Only real teams: either some chapter exists in two branches, or at least two branches carry
    // explicit team names (so teams that translated different volumes or non-overlapping ranges
    // still appear, while engines that store per-chapter slugs in branchId without team names do not).
    val teamsPerKey = HashMap<String, MutableSet<String>>()
    val shared = chapters.any { ch ->
        val id = ch.branchId ?: return@any false
        teamsPerKey.getOrPut(dedupeKey(ch)) { HashSet() }.run { add(id); size > 1 }
    }
    if (!shared && names.size < 2) return emptyList()
    return counts.entries
        .map { (id, count) -> ChapterBranch(id, names[id] ?: id, count) }
        .sortedByDescending { it.chapterCount }
}

/**
 * One chapter per [dedupeKey], in the list's order. Each chapter comes from the main source when
 * it has the chapter: from [preferredBranch] when that team has it, else from the team with the
 * most chapters, else the first copy. Chapters the main source lacks come from the first linked
 * source that has them (see [mergeSourceChapters]).
 */
fun dedupeChapters(chapters: List<Chapter>, preferredBranch: String? = null): List<Chapter> {
    if (chapters.size <= 1) return chapters
    if (chapters.any { LinkedChapterId.isLinked(it.id) }) {
        val (linked, own) = chapters.partition { LinkedChapterId.isLinked(it.id) }
        val base = dedupeOwnChapters(own, preferredBranch)
        val taken = base.mapTo(HashSet()) { dedupeKey(it) }
        return base + linked.filter { taken.add(dedupeKey(it)) }
    }
    return dedupeOwnChapters(chapters, preferredBranch)
}

/**
 * Every team's copy of [chapter] in its own source, [chapter] included, ordered like
 * [chapterBranches] (most chapters first). Empty when there is nothing to switch to: one team,
 * a chapter without a number or team, or a chapter from a linked source.
 */
fun chapterTranslations(all: List<Chapter>, chapter: Chapter): List<Chapter> {
    if (chapter.branchId == null || LinkedChapterId.isLinked(chapter.id)) return emptyList()
    val key = dedupeKey(chapter)
    if (key.startsWith("id:")) return emptyList()
    val rank = chapterBranches(all).withIndex().associate { (i, b) -> b.id to i }
    if (rank.isEmpty()) return emptyList()
    val copies = all.filter { it.branchId != null && !LinkedChapterId.isLinked(it.id) && dedupeKey(it) == key }
        .distinctBy { it.branchId }
        .let { list -> if (list.none { it.id == chapter.id }) list.filterNot { it.branchId == chapter.branchId } + chapter else list }
    if (copies.size <= 1) return emptyList()
    return copies.sortedBy { rank[it.branchId] ?: Int.MAX_VALUE }
}

/**
 * Every copy of [chapter] the reader can switch to: every team's copy on the main source (ordered
 * like [chapterBranches], most chapters first) plus one copy per linked source (in linked source
 * order). Empty when there is only one copy or the chapter has no number.
 */
fun chapterCopies(all: List<Chapter>, chapter: Chapter): List<Chapter> {
    val key = dedupeKey(chapter)
    if (key.startsWith("id:")) return emptyList()
    val matches = all.filter { dedupeKey(it) == key }
    val (linked, own) = matches.partition { LinkedChapterId.isLinked(it.id) }
    val rank = chapterBranches(all).withIndex().associate { (i, b) -> b.id to i }
    val ownCopies = if (rank.isNotEmpty()) {
        own.distinctBy { it.branchId ?: it.id }
            .sortedBy { rank[it.branchId] ?: Int.MAX_VALUE }
    } else {
        own.take(1)
    }
    val linkedCopies = linked.distinctBy { LinkedChapterId.decode(it.id)?.sourceId ?: it.id }
    val combined = (ownCopies + linkedCopies).let { list ->
        if (list.any { it.id == chapter.id }) list else list + chapter
    }
    return if (combined.size <= 1) emptyList() else combined
}

private fun dedupeOwnChapters(chapters: List<Chapter>, preferredBranch: String?): List<Chapter> {
    if (chapters.size <= 1) return chapters
    val branchRank = chapterBranches(chapters).withIndex().associate { (i, b) -> b.id to i }
    if (branchRank.isEmpty()) {
        // One team (or none): only exact duplicates can exist.
        return chapters.distinctBy { it.id }
    }
    fun rank(ch: Chapter): Int = when {
        preferredBranch != null && ch.branchId == preferredBranch -> -1
        else -> branchRank[ch.branchId] ?: Int.MAX_VALUE
    }
    val best = LinkedHashMap<String, Chapter>()
    for (ch in chapters) {
        val key = dedupeKey(ch)
        val current = best[key]
        if (current == null || rank(ch) < rank(current)) best[key] = ch
    }
    // Keep the position of the key's first copy, so the list order stays the source's order.
    return best.values.toList()
}
