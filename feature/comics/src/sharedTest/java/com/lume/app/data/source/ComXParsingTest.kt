package com.lume.app.data.source

import com.lume.app.data.network.AppHttp
import com.lume.app.domain.FilterList
import com.lume.app.domain.SourceFetchException
import com.lume.app.domain.SourceFilter
import com.lume.app.domain.SourceManifest
import com.lume.app.testing.Fixtures
import com.lume.app.testing.assertHttpUrls
import com.lume.app.testing.assertSequentialIndexes
import com.lume.app.testing.assertUniqueIds
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CookieJar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Com-X.life pages (fixtures/comx): copies of live home, catalogue, title and reader pages.
 */
class ComXParsingTest {
    private fun engine(
        config: Map<String, String> = emptyMap(),
        timeZoneId: () -> String = { "UTC" },
    ) = ComXEngine(
        manifest = SourceManifest(
            id = "comx",
            name = "Com-X",
            engine = "comx",
            baseUrl = "https://com-x.life",
            engineConfig = JsonObject(config.mapValues { JsonPrimitive(it.value) }),
        ),
        http = AppHttp(CookieJar.NO_COOKIES),
        timeZoneId = timeZoneId,
    )

    @Test
    fun homeFeedParsesSpotlightAndLatest() {
        val feed = engine().parseHome(Fixtures.text("comx/home.html"))
        assertEquals(12, feed.spotlight.size)
        assertUniqueIds(feed.spotlight.map { it.id })
        assertEquals("11604-bolshe-chem-para-menshe-chem-ljubovniki.html", feed.spotlight.first().id)
        assertEquals("Больше чем пара, меньше чем любовники", feed.spotlight.first().title)
        assertHttpUrls(feed.spotlight.mapNotNull { it.coverUrl })

        assertTrue(feed.latest.size >= 15)
        assertUniqueIds(feed.latest.map { it.id })
        assertEquals("31402-korporacija-goblinov.html", feed.latest.first().id)
        assertEquals("Корпорация Гоблинов", feed.latest.first().title)
        assertEquals("1 - 24", feed.latest.first().latestChapter)
        assertTrue(feed.latest.first().coverUrl!!.contains("/uploads/mini/mid/"))
        assertHttpUrls(feed.latest.mapNotNull { it.coverUrl })
    }

    @Test
    fun latestListFromHomePage() {
        val page = engine().parseLatest(Fixtures.text("comx/home.html"), 1)
        assertTrue(page.items.size >= 15)
        assertTrue(page.hasNext)
        assertEquals("31402-korporacija-goblinov.html", page.items.first().id)
    }

    @Test
    fun catalogListAndPagination() {
        val page = engine().parseCatalog(Fixtures.text("comx/catalog.html"), 1)
        assertTrue(page.items.size >= 10)
        assertUniqueIds(page.items.map { it.id })
        val first = page.items.first()
        assertEquals("34820-ja-soderzhanec-treh-samyh-krasivyh-devochek-v-shkole.html", first.id)
        assertEquals("Я - содержанец трех самых красивых девочек в школе", first.title)
        assertEquals("1 - 6", first.latestChapter)
        assertNotNull(first.typeLabel)
        // Bilingual "English / Russian" titles keep the Russian part.
        val third = page.items[2]
        assertEquals(
            "Я стал повелителем монстров после того, как меня изгнали в лабиринт смерти.",
            third.title,
        )
        assertHttpUrls(page.items.mapNotNull { it.coverUrl })
        assertTrue(page.hasNext)
    }

    @Test
    fun filtersParsedFromXFilter() {
        val filters = engine().parseFilters(Fixtures.text("comx/catalog.html"))
        val groups = filters.filters.filterIsInstance<SourceFilter.Group>().associateBy { it.id }
        val sections = groups[ComXEngine.FILTER_SECTION]
        val genres = groups[ComXEngine.FILTER_GENRES]
        val status = groups[ComXEngine.FILTER_STATUS]
        val age = groups[ComXEngine.FILTER_AGE]
        assertNotNull(sections)
        assertNotNull(genres)
        assertNotNull(status)
        assertNotNull(age)
        assertTrue(sections!!.filters.any { it.id == "section:3" && it.name == "Манга" })
        assertTrue(genres!!.filters.size > 100)
        assertTrue(status!!.filters.any { it.id == "status:34" })
        // Empty option values (e.g. adult id=6) are skipped.
        assertFalse(age!!.filters.any { it.name.isBlank() })
    }

    @Test
    fun catalogPathBuildsSelectedFiltersAndPaging() {
        val e = engine()
        assertEquals("/ComicList/", e.catalogPath(1, FilterList()))
        assertEquals("/ComicList/page/2/", e.catalogPath(2, FilterList()))
        val filters = FilterList(
            listOf(
                SourceFilter.Group(
                    ComXEngine.FILTER_SECTION,
                    "Section",
                    listOf(SourceFilter.Check("section:3", "Манга", state = true)),
                ),
                SourceFilter.Group(
                    ComXEngine.FILTER_GENRES,
                    "Genres",
                    listOf(
                        SourceFilter.Check("genres:17", "Боевик", state = true),
                        SourceFilter.Check("genres:106", "Фэнтези", state = true),
                    ),
                ),
                SourceFilter.Group(
                    ComXEngine.FILTER_STATUS,
                    "Status",
                    listOf(SourceFilter.Check("status:34", "Продолжается", state = true)),
                ),
            ),
        )
        assertEquals("/ComicList/p.cat=3/g=17,106/st=34/", e.catalogPath(1, filters))
        assertEquals("/ComicList/p.cat=3/g=17,106/st=34/page/3/", e.catalogPath(3, filters))
    }

    @Test
    fun detailsParsedFromTitlePage() {
        val details = engine().parseDetails(
            Fixtures.text("comx/details.html"),
            "34820-ja-soderzhanec-treh-samyh-krasivyh-devochek-v-shkole.html",
        )
        assertEquals("34820-ja-soderzhanec-treh-samyh-krasivyh-devochek-v-shkole.html", details.id)
        assertEquals("Я - содержанец трех самых красивых девочек в школе", details.title)
        assertEquals("I’m a Kept Man for the Three Most Beautiful Girls in School", details.altTitle)
        assertTrue(details.otherNames.any { it.contains("校内三大美女") })
        assertEquals(listOf("Akatsuki Takaka"), details.authors)
        assertEquals(2026, details.year)
        assertNotNull(details.status)
        assertNotNull(details.typeLabel)
        assertTrue(details.description!!.startsWith("В школе все восхищаются"))
        assertTrue("романтика" in details.genres)
        assertTrue("школа" in details.genres)
        assertHttpUrls(listOfNotNull(details.coverUrl))
    }

    @Test
    fun chaptersParsedFromWindowData() {
        val chapters = engine().parseChapters(Fixtures.text("comx/details.html"))
        assertEquals(6, chapters.size)
        assertUniqueIds(chapters.map { it.id })
        val newest = chapters.first()
        assertEquals("34820/1131677", newest.id)
        assertEquals("/reader/34820/1131677", newest.url)
        assertEquals("Том 1 Глава 6", newest.title)
        assertEquals("1", newest.volume)
        assertEquals("6", newest.number)
        assertEquals("5.12.2026", newest.dateLabel)
        assertEquals("34820/1131672", chapters.last().id)
        assertEquals("1", chapters.last().number)
    }

    @Test
    fun pagesParsedAndRespectsTimezoneAndSetting() {
        val html = Fixtures.text("comx/pages.html")

        val globalPages = engine(timeZoneId = { "America/New_York" }).parsePages(html)
        assertEquals(37, globalPages.size)
        assertSequentialIndexes(globalPages.map { it.index })
        assertHttpUrls(globalPages.map { it.imageUrl })
        assertTrue(globalPages.first().imageUrl.startsWith("https://img.com-x.life/comix/34820/1131672/"))

        val ruPages = engine(timeZoneId = { "Europe/Moscow" }).parsePages(html)
        assertEquals(37, ruPages.size)
        assertTrue(ruPages.first().imageUrl.startsWith("https://rus.com-x.life/comix/34820/1131672/"))

        val forced = engine(
            config = mapOf(ComXEngine.SETTING_IMAGE_HOST to ComXEngine.DEFAULT_IMG_HOST),
            timeZoneId = { "Europe/Moscow" },
        ).parsePages(html)
        assertTrue(forced.first().imageUrl.startsWith("https://img.com-x.life/comix/34820/1131672/"))
    }

    @Test
    fun adultGateThrowsClearError() {
        try {
            engine().parsePages("""<div class="adult__header">18+</div>""")
            fail("Expected SourceFetchException")
        } catch (_: SourceFetchException) {
            // expected
        }
    }

    @Test
    fun extractAssignedJsonHandlesSemicolonsAndBracesInStrings() {
        val html = """<script>window.__DATA__ = {"title":"A; B {c}","n":1}; var x = 2;</script>"""
        assertEquals("""{"title":"A; B {c}","n":1}""", ComXEngine.extractAssignedJson(html, "window.__DATA__"))
    }
}
