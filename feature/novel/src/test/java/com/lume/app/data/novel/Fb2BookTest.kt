package com.lume.app.data.novel

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Fb2BookTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // Minimal valid 1x1 PNG header bytes (recognized by ImageBytes.extension as "png").
    private val samplePng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )
    private val samplePngB64 = Base64.getEncoder().encodeToString(samplePng)

    private fun sampleFb2Xml(encoding: String = "utf-8"): String = """<?xml version="1.0" encoding="$encoding"?>
<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
  <description>
    <title-info>
      <genre>sf_fantasy</genre>
      <genre>adventure</genre>
      <author>
        <first-name>Иван</first-name>
        <last-name>Петров</last-name>
      </author>
      <author>
        <nickname>GuestAuthor</nickname>
      </author>
      <book-title>Хроники Севера</book-title>
      <annotation>
        <p>Первая строка аннотации.</p>
        <p>Вторая строка.</p>
      </annotation>
      <lang>ru</lang>
      <coverpage>
        <image l:href="#cover.png"/>
      </coverpage>
    </title-info>
  </description>
  <body>
    <section>
      <title><p>Часть 1</p></title>
      <epigraph><p>В начале была тьма.</p><text-author>Древний</text-author></epigraph>
      <section>
        <title><p>Глава 1</p></title>
        <p>Обычный <strong>жирный</strong> и <emphasis>курсивный</emphasis> текст<a l:href="#n1" type="note">1</a>.</p>
        <empty-line/>
        <empty-line/>
        <p>После разделителя.</p>
        <image l:href="#scene1.png"/>
      </section>
      <section>
        <title><p>Глава 2</p></title>
        <poem>
          <stanza>
            <v>Первая строка</v>
            <v>Вторая строка</v>
          </stanza>
        </poem>
      </section>
    </section>
  </body>
  <body name="notes">
    <section id="n1">
      <title><p>1</p></title>
      <p>Пояснение к термину.</p>
    </section>
  </body>
  <binary id="cover.png" content-type="image/png">$samplePngB64</binary>
  <binary id="scene1.png" content-type="image/png">$samplePngB64</binary>
</FictionBook>"""

    @Test
    fun parsesMetadataNestedSectionsCoverImagesAndFootnotes() {
        val file = File(tmp.root, "chronicles.fb2").apply { writeText(sampleFb2Xml(), Charsets.UTF_8) }
        val book = Fb2Book.open(file)

        assertEquals("Хроники Севера", book.title)
        assertEquals("Иван Петров, GuestAuthor", book.author)
        assertEquals("Первая строка аннотации.\n\nВторая строка.", book.description)
        assertEquals("ru", book.language)
        assertEquals(listOf("sf_fantasy", "adventure"), book.genres)
        assertEquals("cover.png", book.coverId)

        // Intro section for Part 1 epigraph + 2 nested chapters.
        assertEquals(
            listOf("Часть 1", "Часть 1 — Глава 1", "Часть 1 — Глава 2"),
            book.chapters.map { it.title },
        )

        val cover = book.extractCover(tmp.newFolder("covers"))
        assertNotNull(cover)
        assertTrue(cover!!.name.endsWith(".png"))
        assertArrayEquals(samplePng, cover.readBytes())

        val imgRoot = tmp.newFolder("imgs")
        val ch1Html = book.chapterHtml(1, imgRoot)
        val blocks = NovelBlocks.parse(ch1Html)
        assertTrue(blocks.any { it is NovelBlock.Divider })
        val imgBlock = blocks.filterIsInstance<NovelBlock.Image>().single()
        assertTrue(imgBlock.src.startsWith("file://"))
        // Footnote appended at the end of chapter 1.
        assertTrue(ch1Html.contains("Пояснение к термину."))
        assertTrue(ch1Html.contains("[1]"))

        // Chapter 2 poem stanza preserved with line break.
        val ch2Blocks = NovelBlocks.parse(book.chapterHtml(2, imgRoot))
        val poem = ch2Blocks.filterIsInstance<NovelBlock.Paragraph>().single()
        assertTrue(poem.spans.plainText.contains("Первая строка\nВторая строка"))
    }

    @Test
    fun opensZippedFb2AndWindows1251Encoding() {
        val cp1251 = Charset.forName("windows-1251")
        val xmlBytes = sampleFb2Xml(encoding = "windows-1251").toByteArray(cp1251)
        val zipFile = File(tmp.root, "book.fb2.zip")
        ZipOutputStream(zipFile.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("inside/book.fb2"))
            out.write(xmlBytes)
            out.closeEntry()
        }

        val book = Fb2Book.open(zipFile)
        assertEquals("Хроники Севера", book.title)
        assertEquals("Иван Петров, GuestAuthor", book.author)
        assertEquals(3, book.chapters.size)
        val cover = book.extractCover(tmp.newFolder("zip-covers"))
        assertNotNull(cover)
        assertArrayEquals(samplePng, cover!!.readBytes())
    }

    @Test
    fun stripBinariesRemovesPayloadsWithoutTouchingBody() {
        val stripped = Fb2Book.stripBinaries(sampleFb2Xml())
        assertTrue(stripped.contains("Хроники Севера"))
        assertTrue(!stripped.contains(samplePngB64))
    }

    @Test(expected = IllegalStateException::class)
    fun nonFb2Throws() {
        val file = File(tmp.root, "bad.fb2").apply { writeText("<html><body>nope</body></html>") }
        Fb2Book.open(file)
    }
}
