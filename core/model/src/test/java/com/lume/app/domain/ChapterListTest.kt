package com.lume.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterListTest {
    private fun ch(id: String, number: String, branch: String? = null) =
        Chapter(id = id, title = "Ch $number", url = id, number = number, volume = "1", branchId = branch)

    // Source order: newest first. Team A has 1-3, team B has 2-3.
    private val chapters = listOf(
        ch("3a", "3", "A"), ch("3b", "3", "B"),
        ch("2a", "2", "A"), ch("2b", "2", "B"),
        ch("1a", "1", "A"),
    )

    private fun view(options: ChapterListOptions, readIds: Set<String> = emptySet(), downloaded: Set<String> = emptySet()) =
        chapterListView(chapters, options, ChapterReadState(chapters, readIds), downloaded, emptySet()).map { it.id }

    @Test
    fun defaultIsOnePerChapterNewestFirst() {
        assertEquals(listOf("3a", "2a", "1a"), view(ChapterListOptions()))
    }

    @Test
    fun ascendingAndDuplicates() {
        assertEquals(listOf("1a", "2a", "2b", "3a", "3b"), view(ChapterListOptions(ascending = true, showDuplicates = true)))
    }

    @Test
    fun readingAnotherTeamsCopyCountsAsRead() {
        val unread = view(ChapterListOptions(filter = ChapterFilter.UNREAD), readIds = setOf("2b"))
        assertEquals(listOf("3a", "1a"), unread)
        val read = view(ChapterListOptions(filter = ChapterFilter.READ, branch = "B"), readIds = setOf("2a"))
        assertEquals(listOf("2b"), read)
    }

    @Test
    fun filtersCombine() {
        val options = ChapterListOptions(filter = ChapterFilter.UNREAD or ChapterFilter.DOWNLOADED)
        assertEquals(listOf("3a"), view(options, readIds = setOf("1a"), downloaded = setOf("3a", "1a")))
    }

    @Test
    fun previousChaptersAndNextUnread() {
        val list = dedupeChapters(chapters)
        assertEquals(listOf("1a", "2a"), chaptersBefore(list, list.first { it.id == "3a" }).map { it.id })
        assertEquals(emptyList<String>(), chaptersBefore(list, list.first { it.id == "1a" }).map { it.id })
        val read = ChapterReadState(chapters, setOf("1a"))
        assertEquals(listOf("2a"), nextUnread(list, read, 1).map { it.id })
        assertEquals(listOf("2a", "3a"), nextUnread(list, read, null).map { it.id })
    }

    @Test
    fun selectingTeamFiltersStrictlyToThatTeam() {
        // Team B only has chapters 2 and 3; selecting B must not pull in Team A's chapter 1.
        assertEquals(listOf("3b", "2b"), view(ChapterListOptions(branch = "B")))
        // Also holds when teams use different volume numbers for the same chapter numbers.
        val mixed = listOf(
            Chapter(id = "v2c108", title = "Vol. 2 Ch. 108", url = "1", number = "108", volume = "2", branchId = "B", branchName = "NORIAL"),
            Chapter(id = "v1c108", title = "Vol. 1 Ch. 108", url = "2", number = "108", volume = "1", branchId = "A", branchName = "SRS"),
            Chapter(id = "v1c107", title = "Vol. 1 Ch. 107", url = "3", number = "107", volume = "1", branchId = "A", branchName = "SRS"),
        )
        val onlyB = chapterListView(mixed, ChapterListOptions(branch = "B"), ChapterReadState(mixed, emptySet()), emptySet(), emptySet())
        assertEquals(listOf("v2c108"), onlyB.map { it.id })
    }

    @Test
    fun missingSavedBranchFallsBackToDeduped() {
        assertEquals(listOf("3a", "2a", "1a"), view(ChapterListOptions(branch = "removed")))
    }

    @Test
    fun groupChaptersMergesCopiesWithConsistentBranchOrder() {
        val desc = chapterListView(
            chapters,
            ChapterListOptions(ascending = false, showDuplicates = true),
            ChapterReadState(chapters, emptySet()),
            emptySet(),
            emptySet(),
        )
        val branchOrder = mapOf("A" to 0, "B" to 1)
        val groups = groupChapters(desc, branchOrder)
        assertEquals(listOf("v1#c3", "v1#c2", "v1#c1"), groups.map { it.key })
        assertEquals(listOf("3a", "3b"), groups[0].chapters.map { it.id })
        assertEquals(listOf("2a", "2b"), groups[1].chapters.map { it.id })
        assertEquals(listOf("1a"), groups[2].chapters.map { it.id })
    }

    @Test
    fun chapterSubtitleStripsHeaderPrefix() {
        assertEquals("Кровавое Стихийное Бедствие", chapterSubtitle("Vol. 1 Ch. 108 Кровавое Стихийное Бедствие", "Vol. 1 Ch. 108"))
        assertEquals("Intro", chapterSubtitle("Vol. 1 Ch. 1 - Intro", "Vol. 1 Ch. 1"))
        assertEquals(null, chapterSubtitle("Vol. 1 Ch. 108", "Vol. 1 Ch. 108"))
        assertEquals("Prologue", chapterSubtitle("Prologue", "Vol. 1 Ch. 0"))
    }
}
