package com.lume.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingOrderTest {
    private fun ch(id: String, title: String = "Chapter $id", number: String? = null, volume: String? = null) =
        Chapter(id = id, title = title, url = "/$id", number = number, volume = volume)

    private fun ids(list: List<Chapter>) = list.map { it.id }

    @Test
    fun newestFirstIsReversed() {
        val list = listOf(ch("3", number = "3"), ch("2", number = "2"), ch("1", number = "1"))
        assertEquals(listOf("1", "2", "3"), ids(list.inReadingOrder()))
    }

    @Test
    fun oldestFirstStaysAsIs() {
        val list = listOf(ch("1", number = "1"), ch("2", number = "2"), ch("3", number = "3"))
        assertEquals(listOf("1", "2", "3"), ids(list.inReadingOrder()))
    }

    @Test
    fun decimalsAndCommaDecimalsSortNumerically() {
        val list = listOf(ch("b", number = "10,5"), ch("c", number = "11"), ch("a", number = "10"), ch("d", number = "9.5"))
        assertEquals(listOf("d", "a", "b", "c"), ids(list.inReadingOrder()))
    }

    @Test
    fun numberComesFromTitleWhenMissing() {
        val list = listOf(ch("x", title = "Глава 12"), ch("y", title = "Глава 2"), ch("z", title = "Chapter 7: The end"))
        assertEquals(listOf("y", "z", "x"), ids(list.inReadingOrder()))
    }

    @Test
    fun equalNumbersKeepSourceOrder() {
        // Two teams' copies of chapter 5: the source's order decides which comes first.
        val list = listOf(ch("5b", number = "5"), ch("6", number = "6"), ch("5a", number = "5"))
        assertEquals(listOf("5b", "5a", "6"), ids(list.inReadingOrder()))
    }

    @Test
    fun unnumberedChaptersGoLastWhenMostAreNumbered() {
        val list = listOf(ch("extra", title = "Extra"), ch("2", number = "2"), ch("1", number = "1"))
        assertEquals(listOf("1", "2", "extra"), ids(list.inReadingOrder()))
    }

    @Test
    fun mostlyUnnumberedListIsReversedOnlyWhenEndsSayNewestFirst() {
        // Fewer than half numbered: no sorting, only the two ends decide the direction.
        val newestFirst = listOf(
            ch("c", title = "Part 3"), ch("b", title = "Prologue"), ch("x", title = "Intro"),
            ch("y", title = "Bonus"), ch("a", title = "Part 1"),
        )
        assertEquals(listOf("a", "y", "x", "b", "c"), ids(newestFirst.inReadingOrder()))
        val unknown = listOf(ch("p", title = "Prologue"), ch("q", title = "Interlude"), ch("r", title = "Finale"))
        assertEquals(listOf("p", "q", "r"), ids(unknown.inReadingOrder()))
    }

    @Test
    fun shortListsAreUnchanged() {
        assertEquals(emptyList<String>(), ids(emptyList<Chapter>().inReadingOrder()))
        assertEquals(listOf("only"), ids(listOf(ch("only")).inReadingOrder()))
    }

    @Test
    fun sortKeyPrefersNumberField() {
        assertEquals(3.0, chapterSortKey(ch("a", title = "Chapter 99", number = "3"))!!, 0.0)
        assertEquals(99.0, chapterSortKey(ch("a", title = "Chapter 99", number = "n/a"))!!, 0.0)
        assertNull(chapterSortKey(ch("a", title = "Prologue")))
    }

    @Test
    fun overlappingVolumesPutLowerVolumeFirst() {
        // Source returns newest-first: Vol. 2 Ch. 108..110 come before Vol. 1 Ch. 107..110.
        val list = listOf(
            ch("v2c110", number = "110", volume = "2"),
            ch("v2c109", number = "109", volume = "2"),
            ch("v2c108", number = "108", volume = "2"),
            ch("v1c110", number = "110", volume = "1"),
            ch("v1c109", number = "109", volume = "1"),
            ch("v1c108", number = "108", volume = "1"),
            ch("v1c107", number = "107", volume = "1"),
        )
        assertEquals(
            listOf("v1c107", "v1c108", "v1c109", "v1c110", "v2c108", "v2c109", "v2c110"),
            ids(list.inReadingOrder()),
        )
    }

    @Test
    fun resettingVolumeChaptersSortVolumeThenChapter() {
        val list = listOf(
            ch("v2c2", number = "2", volume = "2"),
            ch("v2c1", number = "1", volume = "2"),
            ch("v1c2", number = "2", volume = "1"),
            ch("v1c1", number = "1", volume = "1"),
        )
        assertEquals(listOf("v1c1", "v1c2", "v2c1", "v2c2"), ids(list.inReadingOrder()))
    }

    @Test
    fun continuousVolumesKeepUnvolumedChaptersInPosition() {
        // MangaDex-style uncollected chapters and linked-source gap fills without a volume.
        val list = listOf(
            ch("c7", number = "7", volume = null),
            ch("v2c6", number = "6", volume = "2"),
            ch("v2c5", number = "5", volume = "2"),
            ch("v1c4", number = "4", volume = "1"),
            ch("c3", number = "3", volume = null),
            ch("v1c2", number = "2", volume = "1"),
            ch("v1c1", number = "1", volume = "1"),
        )
        assertEquals(listOf("v1c1", "v1c2", "c3", "v1c4", "v2c5", "v2c6", "c7"), ids(list.inReadingOrder()))
    }

    @Test
    fun volumeAndChapterParsedFromTitleWhenFieldsMissing() {
        val c = ch("a", title = "Vol. 2 Ch. 10 - Battle")
        assertEquals(2.0, chapterVolumeKey(c)!!, 0.0)
        assertEquals(10.0, chapterSortKey(c)!!, 0.0)
    }
}
