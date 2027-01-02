package com.lume.app.data.novel

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class EpubWriterTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val pngA = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52, 0x01,
    )
    private val pngB = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52, 0x02,
    )

    @Test
    fun writesValidEpub3ThatRoundTripsThroughEpubBook() {
        val out = File(tmp.root, "export.epub")
        val spec = EpubBookSpec(
            identifier = "urn:lume:novelfull:super-gene",
            title = "Super Gene & <Beyond>\u0007",
            authors = listOf("Twelve-Winged Dark Seraphim", "Translator"),
            description = "A sci-fi progression novel.",
            language = "ru",
            cover = EpubImage(pngA, "image/png", "png"),
            chapters = listOf(
                EpubExportChapter(
                    title = "Глава 1: Начало",
                    blocks = listOf(
                        NovelBlock.Heading(2, listOf(Span("Пролог", bold = true))),
                        NovelBlock.Paragraph(
                            listOf(
                                Span("Обычный "),
                                Span("жирный", bold = true),
                                Span(" и "),
                                Span("курсив\nперенос", italic = true),
                            ),
                        ),
                        NovelBlock.Divider,
                        NovelBlock.Image("local://img1"),
                    ),
                    images = mapOf("local://img1" to EpubImage(pngB, "image/png", "png")),
                ),
                EpubExportChapter(
                    title = "Глава 2: Продолжение",
                    blocks = listOf(
                        NovelBlock.Paragraph(listOf(Span("Текст второй главы & <тег>."))),
                        // Same bytes as chapter 1 image -> must be deduplicated in the zip.
                        NovelBlock.Image("local://img1-dup"),
                    ),
                    images = mapOf("local://img1-dup" to EpubImage(pngB, "image/png", "png")),
                ),
            ),
        )

        val uniqueImages = EpubWriter.write(out, spec)
        assertEquals(1, uniqueImages)
        assertTrue(out.isFile && out.length() > 0L)

        // Verify OCF structure: mimetype first and STORED uncompressed.
        ZipFile(out).use { zip ->
            val entries = zip.entries().toList()
            val first = entries.first()
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertEquals("application/epub+zip", zip.getInputStream(first).readBytes().toString(Charsets.US_ASCII))

            val names = entries.map { it.name }.toSet()
            assertTrue("META-INF/container.xml" in names)
            assertTrue("OEBPS/content.opf" in names)
            assertTrue("OEBPS/nav.xhtml" in names)
            assertTrue("OEBPS/toc.ncx" in names)
            assertTrue("OEBPS/style.css" in names)
            assertTrue("OEBPS/images/cover.png" in names)
            assertEquals(1, names.count { it.startsWith("OEBPS/images/img-") })
        }

        // Round-trip through Lume's own EpubBook reader!
        val opened = EpubBook.open(out)
        assertEquals("Super Gene & <Beyond>", opened.title)
        assertEquals("Twelve-Winged Dark Seraphim, Translator", opened.author)
        assertEquals("A sci-fi progression novel.", opened.description)
        assertEquals("ru", opened.language)
        assertEquals(listOf("Глава 1: Начало", "Глава 2: Продолжение"), opened.chapters.map { it.title })

        val extractedCover = opened.extractCover(tmp.newFolder("rt-cover"))
        assertNotNull(extractedCover)
        assertArrayEquals(pngA, extractedCover!!.readBytes())

        val imgRoot = tmp.newFolder("rt-imgs")
        val ch1Blocks = NovelBlocks.parse(opened.chapterHtml(0, imgRoot))
        assertTrue(ch1Blocks.any { it is NovelBlock.Divider })
        assertTrue(ch1Blocks.any { it is NovelBlock.Paragraph && it.spans.any { s -> s.bold && s.text.contains("жирный") } })
        val img = ch1Blocks.filterIsInstance<NovelBlock.Image>().single()
        assertTrue(img.src.startsWith("file://"))

        val ch2Blocks = NovelBlocks.parse(opened.chapterHtml(1, imgRoot))
        assertTrue(ch2Blocks.any { it is NovelBlock.Paragraph && it.spans.plainText.contains("Текст второй главы & <тег>.") })
    }

    @Test
    fun suggestedFileNameSanitizesUnsafeCharacters() {
        assertEquals("My Book Vol 1.epub", EpubWriter.suggestedFileName("My: Book / Vol? 1"))
        assertEquals("book.epub", EpubWriter.suggestedFileName("..."))
    }
}
