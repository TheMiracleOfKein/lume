package com.lume.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class KeepAheadTest {
    private fun ch(id: String, number: String, branch: String? = null) =
        Chapter(id = id, title = "Ch $number", url = id, number = number, volume = "1", branchId = branch)

    // Source order: newest first. Team A has 1-5, team B has 3-4.
    private val chapters = listOf(
        ch("5a", "5", "A"),
        ch("4a", "4", "A"), ch("4b", "4", "B"),
        ch("3a", "3", "A"), ch("3b", "3", "B"),
        ch("2a", "2", "A"),
        ch("1a", "1", "A"),
    )

    private fun ids(readIds: Set<String>, downloaded: Set<String> = emptySet(), count: Int, branch: String? = null) =
        keepAheadChapters(chapters, branch, readIds, downloaded, count).map { it.id }

    @Test
    fun nextUnreadAfterTheFurthestRead() {
        assertEquals(listOf("2a", "3a"), ids(setOf("1a"), count = 2))
        // An unread gap before the furthest read chapter is not filled.
        assertEquals(listOf("4a"), ids(setOf("1a", "3a"), count = 1))
    }

    @Test
    fun downloadedChaptersCountButAreNotQueuedAgain() {
        assertEquals(listOf("3a"), ids(setOf("1a"), downloaded = setOf("2a"), count = 2))
        // Another team's downloaded copy covers the chapter.
        assertEquals(listOf("2a"), ids(setOf("1a"), downloaded = setOf("3b"), count = 2))
    }

    @Test
    fun followsThePreferredTeam() {
        assertEquals(listOf("3b", "4b"), ids(setOf("1a", "2a"), count = 2, branch = "B"))
    }

    @Test
    fun offAndEndOfList() {
        assertEquals(emptyList<String>(), ids(setOf("1a"), count = 0))
        assertEquals(emptyList<String>(), ids(setOf("5a"), count = 3))
        assertEquals(listOf("5a"), ids(setOf("4b"), count = 3))
    }

    @Test
    fun countFromTitleOrDefault() {
        assertEquals(3, keepAheadCount(titleValue = 3, default = 5, recent = false))
        assertEquals(0, keepAheadCount(titleValue = 0, default = 5, recent = true))
        assertEquals(5, keepAheadCount(titleValue = null, default = 5, recent = true))
        assertEquals(0, keepAheadCount(titleValue = null, default = 5, recent = false))
    }
}
