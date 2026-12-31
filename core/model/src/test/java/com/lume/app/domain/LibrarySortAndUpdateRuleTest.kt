package com.lume.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chapter count and random library sorts, and which titles automatic updates leave out. */
class LibrarySortAndUpdateRuleTest {

    private fun item(title: String, chapters: Int) =
        LibraryItem(sourceId = "s", titleId = title, title = title, totalChapters = chapters)

    private val items = listOf(item("b", 10), item("a", 30), item("c", 20), item("d", 30))

    @Test
    fun chapterCountSortsByCountThenTitle() {
        val asc = queryLibrary(items, LibrarySettings(sort = LibrarySort.ChapterCount, ascending = true))
        assertEquals(listOf("b", "c", "a", "d"), asc.map { it.title })
        val desc = queryLibrary(items, LibrarySettings(sort = LibrarySort.ChapterCount, ascending = false))
        assertEquals(listOf("a", "d", "c", "b"), desc.map { it.title })
    }

    @Test
    fun randomOrderIsStablePerSeedAndKeepsEveryTitle() {
        val many = (1..40).map { item("t$it", it) }
        val settings = LibrarySettings(sort = LibrarySort.Random)
        val first = queryLibrary(many, settings, randomSeed = 1L)
        assertEquals(first, queryLibrary(many, settings, randomSeed = 1L))
        assertEquals(many.map { it.key }.toSet(), first.map { it.key }.toSet())
        assertNotEquals(first, queryLibrary(many, settings, randomSeed = 2L))
        assertNotEquals(many.sortedBy { it.title.lowercase() }, first)
    }

    @Test
    fun uncategorizedAndIncludedTitlesUpdate() {
        assertFalse(skipsAutoUpdate(emptySet(), excludedCategories = setOf(1L), skipTitle = false))
        assertFalse(skipsAutoUpdate(setOf(2L), excludedCategories = setOf(1L), skipTitle = false))
        assertFalse(skipsAutoUpdate(setOf(1L), excludedCategories = emptySet(), skipTitle = false))
    }

    @Test
    fun excludedCategorySkipsOnlyWhenAllCategoriesAreExcluded() {
        assertTrue(skipsAutoUpdate(setOf(1L), excludedCategories = setOf(1L), skipTitle = false))
        assertTrue(skipsAutoUpdate(setOf(1L, 2L), excludedCategories = setOf(1L, 2L), skipTitle = false))
        // One included category is enough to keep the title updating.
        assertFalse(skipsAutoUpdate(setOf(1L, 2L), excludedCategories = setOf(1L), skipTitle = false))
    }

    @Test
    fun titleSwitchSkipsWhateverTheCategories() {
        assertTrue(skipsAutoUpdate(emptySet(), excludedCategories = emptySet(), skipTitle = true))
        assertTrue(skipsAutoUpdate(setOf(3L), excludedCategories = emptySet(), skipTitle = true))
    }

    @Test
    fun sourceFilterAndCollectLibrarySourcesWork() {
        val mixed = listOf(
            LibraryItem(sourceId = "mangalib", titleId = "1", title = "Alpha"),
            LibraryItem(sourceId = "mangadex", titleId = "2", title = "Beta"),
            LibraryItem(sourceId = "mangalib", titleId = "3", title = "Gamma"),
        )
        val options = collectLibrarySources(mixed) { if (it == "mangalib") "MangaLib" else "MangaDex" }
        assertEquals(
            listOf(SourceOption("mangadex", "MangaDex", 1), SourceOption("mangalib", "MangaLib", 2)),
            options,
        )

        val settings = LibrarySettings().withSourceToggled("mangalib")
        assertEquals(1, settings.activeFilterCount)
        assertEquals(listOf("Alpha", "Gamma"), queryLibrary(mixed, settings).map { it.title })

        val both = settings.withSourceToggled("mangadex")
        assertEquals(2, both.activeFilterCount)
        assertEquals(3, queryLibrary(mixed, both).size)

        val cleared = both.withGenreToggled("action").cycled(LibraryFilter.Unread).withFiltersCleared()
        assertEquals(0, cleared.activeFilterCount)
        assertTrue(cleared.sources.isEmpty())
        assertTrue(cleared.genres.isEmpty())
        assertTrue(cleared.filters.isEmpty())
    }
}
