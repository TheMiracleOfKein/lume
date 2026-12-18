package com.lume.app.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URLDecoder

class RoutesTest {
    @Test
    fun encodesSourceIdInTitleChaptersReaderAndBrowse() {
        val sourceId = "custom/source id+1"
        val titleId = "manga/123"
        val chapterId = "ch/45"

        val titleRoute = Routes.title(sourceId, titleId)
        val chaptersRoute = Routes.chapters(sourceId, titleId)
        val readerRoute = Routes.reader(sourceId, titleId, chapterId, page = 3, offset = 0.5f)
        val browseRoute = Routes.browse(sourceId)

        assertEquals("title/custom%2Fsource%20id%2B1/manga%2F123", titleRoute)
        assertEquals("title/custom%2Fsource%20id%2B1/manga%2F123/chapters", chaptersRoute)
        assertEquals("read/custom%2Fsource%20id%2B1/manga%2F123/ch%2F45?page=3&offset=0.5", readerRoute)
        assertEquals("browse/custom%2Fsource%20id%2B1", browseRoute)

        val decodedSource = URLDecoder.decode(titleRoute.split('/')[1], "UTF-8")
        assertEquals(sourceId, decodedSource)
    }
}
