package com.lume.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossModeBridgeTest {
    @Test
    fun `anchors round-trip sorted and deduplicated`() {
        val raw = encodeBridgeAnchors(
            listOf(
                BridgeAnchor(120.0, 9, 3.0),
                BridgeAnchor(0.0, 1, 1.0), // invalid
                BridgeAnchor(45.0, 3, 2.0),
                BridgeAnchor(120.0, 9, 4.0), // overwrites earlier 120.0
            ),
        )
        val parsed = parseBridgeAnchors(raw)
        assertEquals(2, parsed.size)
        assertEquals(BridgeAnchor(45.0, 3, 2.0), parsed[0])
        assertEquals(BridgeAnchor(120.0, 9, 4.0), parsed[1])
    }

    @Test
    fun `invalid anchor json returns empty`() {
        assertTrue(parseBridgeAnchors("").isEmpty())
        assertTrue(parseBridgeAnchors("not json").isEmpty())
    }

    @Test
    fun `exact anchor hit returns exact estimate in both directions`() {
        val anchors = listOf(
            BridgeAnchor(50.0, 3, 4.0),
            BridgeAnchor(120.0, 9, 3.0),
        )
        val toNovel = estimateNovelFromManga(120.0, anchors)
        assertNotNull(toNovel)
        assertTrue(toNovel!!.exact)
        assertEquals(NovelPosition(9, 3.0), toNovel.position)

        val toManga = estimateMangaFromNovel(NovelPosition(9, 3.0), anchors)
        assertNotNull(toManga)
        assertTrue(toManga!!.exact)
        assertEquals(120.0, toManga.position, 0.001)
    }

    @Test
    fun `flat novel chapters interpolate linearly between anchors and extrapolate beyond`() {
        val anchors = listOf(
            BridgeAnchor(10.0, null, 20.0),
            BridgeAnchor(50.0, null, 100.0),
        )
        val mid = estimateNovelFromManga(30.0, anchors)!!
        assertFalse(mid.exact)
        assertNull(mid.position.volume)
        assertEquals(60.0, mid.position.chapter, 0.001)

        val below = estimateNovelFromManga(5.0, anchors)!!
        assertEquals(10.0, below.position.chapter, 0.001)

        val above = estimateNovelFromManga(60.0, anchors)!!
        assertEquals(120.0, above.position.chapter, 0.001)

        val back = estimateMangaFromNovel(NovelPosition(null, 60.0), anchors)!!
        assertFalse(back.exact)
        assertEquals(30.0, back.position, 0.001)
    }

    @Test
    fun `single anchor scales proportionally for flat chapters`() {
        val anchors = listOf(BridgeAnchor(100.0, null, 150.0))
        val half = estimateNovelFromManga(50.0, anchors)!!
        assertFalse(half.exact)
        assertEquals(75.0, half.position.chapter, 0.001)

        val back = estimateMangaFromNovel(NovelPosition(null, 75.0), anchors)!!
        assertEquals(50.0, back.position, 0.001)
    }

    @Test
    fun `volume-based interpolation uses real novel chapter list when provided`() {
        // 3 volumes with 4 chapters each (12 chapters total)
        val novelChapters = buildList {
            for (v in 1..3) {
                for (c in 1..4) {
                    add(Chapter(id = "v${v}c$c", title = "Vol. $v Ch. $c", url = "/v$v/$c", number = "$c", volume = "$v"))
                }
            }
        }
        // Manga ch 10 = Vol 1 Ch 1 (index 0), Manga ch 120 = Vol 3 Ch 4 (index 11)
        val anchors = listOf(
            BridgeAnchor(10.0, 1, 1.0),
            BridgeAnchor(120.0, 3, 4.0),
        )
        // Halfway between 10 and 120 is 65 -> index ~5.5 -> rounds to index 6 (Vol 2 Ch 3)
        val est = estimateNovelFromManga(65.0, anchors, novelChapters)!!
        assertFalse(est.exact)
        assertEquals("v2c3", est.chapter?.id)
        assertEquals(NovelPosition(2, 3.0), est.position)

        // Reverse from Vol 2 Ch 3 (index 6) -> 10 + (120 - 10) * (6 / 11) = 70
        val back = estimateMangaFromNovel(NovelPosition(2, 3.0), anchors, novelChapters = novelChapters)!!
        assertEquals(70.0, back.position, 0.001)
    }

    @Test
    fun `volume-based interpolation works monotonically without chapter list`() {
        val anchors = listOf(
            BridgeAnchor(10.0, 1, 1.0),
            BridgeAnchor(110.0, 6, 1.0),
        )
        val mid = estimateNovelFromManga(60.0, anchors)!!
        assertFalse(mid.exact)
        assertEquals(3, mid.position.volume)
        assertEquals(6.0, mid.position.chapter, 0.001)

        val back = estimateMangaFromNovel(mid.position, anchors)!!
        assertEquals(60.0, back.position, 0.001)
    }

    @Test
    fun `empty anchors return null`() {
        assertNull(estimateNovelFromManga(10.0, emptyList()))
        assertNull(estimateMangaFromNovel(NovelPosition(1, 1.0), emptyList()))
    }

    @Test
    fun `chapterNovelPosition parses structured and title-embedded volume and chapter`() {
        val structured = Chapter("1", "Prologue", "/1", number = "3", volume = "9")
        assertEquals(NovelPosition(9, 3.0), chapterNovelPosition(structured))

        val fromTitleEn = Chapter("2", "Vol. 9, Ch. 3 - The Battle", "/2")
        assertEquals(NovelPosition(9, 3.0), chapterNovelPosition(fromTitleEn))

        val fromTitleRu = Chapter("3", "Том 4 Глава 12.5", "/3")
        assertEquals(NovelPosition(4, 12.5), chapterNovelPosition(fromTitleRu))
    }

    @Test
    fun `parseAdaptationHint extracts English and Russian hints`() {
        val en1 = parseAdaptationHint("Great series. Manga adapted up to Vol. 9, Ch. 3 of the light novel.")
        assertEquals(9, en1?.novelVolume)
        assertEquals(3.0, en1?.novelChapter)

        val en2 = parseAdaptationHint("Covers up to chapter 120.")
        assertNull(en2?.novelVolume)
        assertEquals(120.0, en2?.novelChapter)

        val ru1 = parseAdaptationHint("Манга адаптирована до 9 тома 3 главы ранобэ.")
        assertEquals(9, ru1?.novelVolume)
        assertEquals(3.0, ru1?.novelChapter)

        val ru2 = parseAdaptationHint("Адаптация до главы 85.")
        assertNull(ru2?.novelVolume)
        assertEquals(85.0, ru2?.novelChapter)

        assertNull(parseAdaptationHint("A story about a knight who saves the kingdom."))
    }

    @Test
    fun `formatBridgeNumber drops trailing zero`() {
        assertEquals("120", formatBridgeNumber(120.0))
        assertEquals("12.5", formatBridgeNumber(12.5))
    }
}
