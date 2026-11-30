package com.lume.app.domain

/**
 * "Keep chapters ahead": how many next unread chapters stay downloaded for a title.
 * [titleValue] is the title's own count (null = follow the default, 0 = off); the global
 * [default] only covers titles that are [recent] (in Continue reading).
 */
fun keepAheadCount(titleValue: Int?, default: Int, recent: Boolean): Int = when {
    titleValue != null -> titleValue.coerceAtLeast(0)
    recent -> default.coerceAtLeast(0)
    else -> 0
}

/**
 * The chapters "keep chapters ahead" still has to download: the next [count] unread chapters
 * after the furthest read one (one copy per chapter, in [branch]'s team), minus those already
 * downloaded in any team's copy. [chapters] is the title's full list in source order.
 */
fun keepAheadChapters(
    chapters: List<Chapter>,
    branch: String?,
    readIds: Set<String>,
    downloadedIds: Set<String>,
    count: Int,
): List<Chapter> {
    if (count <= 0 || chapters.isEmpty()) return emptyList()
    val read = ChapterReadState(chapters, readIds)
    val downloaded = ChapterReadState(chapters, downloadedIds)
    return nextUnread(dedupeChapters(chapters, branch), read, count).filterNot { downloaded.isRead(it) }
}
