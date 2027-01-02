package com.lume.app.data.novel

import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** An embedded cover or chapter illustration for [EpubWriter]. */
data class EpubImage(
    val bytes: ByteArray,
    val mediaType: String,
    val ext: String,
)

/** One chapter to write into an EPUB file, in reading order. */
data class EpubExportChapter(
    val title: String,
    val blocks: List<NovelBlock>,
    /** Local image map keyed by [NovelBlock.Image.src]. */
    val images: Map<String, EpubImage> = emptyMap(),
)

/** Complete book specification for [EpubWriter.write]. */
data class EpubBookSpec(
    val identifier: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val description: String? = null,
    val language: String = "en",
    val cover: EpubImage? = null,
    val chapters: List<EpubExportChapter>,
)

/**
 * Pure JVM EPUB 3.0 (+ EPUB 2 NCX compatibility) writer using [ZipOutputStream].
 *
 * Writes `mimetype` uncompressed as the first zip entry per the OCF specification, followed by
 * `META-INF/container.xml`, `OEBPS/content.opf`, `OEBPS/nav.xhtml`, `OEBPS/toc.ncx`, CSS,
 * optional cover, embedded images, and clean XHTML chapter files rendered from [NovelBlock].
 */
object EpubWriter {
    private const val MIMETYPE = "application/epub+zip"
    private val MODIFIED_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    /** Builds a clean `.epub` file name for [title]. */
    fun suggestedFileName(title: String): String {
        val cleaned = title
            .replace(Regex("""[<>:"/\\|?*\u0000-\u001f]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
            .take(80)
            .ifEmpty { "book" }
        return "$cleaned.epub"
    }

    /** Writes [spec] atomically to [targetFile] and returns the number of unique embedded chapter images. */
    fun write(targetFile: File, spec: EpubBookSpec): Int {
        require(spec.chapters.isNotEmpty()) { "Cannot write an EPUB without chapters" }
        targetFile.parentFile?.mkdirs()
        val partial = File(targetFile.parentFile, "${targetFile.name}.part")
        try {
            val imageCount = writeZip(partial, spec)
            if (!partial.renameTo(targetFile)) {
                partial.copyTo(targetFile, overwrite = true)
                partial.delete()
            }
            return imageCount
        } catch (t: Throwable) {
            partial.delete()
            throw t
        }
    }

    private data class PackedImage(
        val id: String,
        val href: String,
        val image: EpubImage,
    )

    private fun writeZip(file: File, spec: EpubBookSpec): Int {
        val safeTitle = cleanXml(spec.title).ifBlank { "Untitled" }
        val lang = spec.language.trim().lowercase().ifEmpty { "en" }
        val modified = MODIFIED_FORMAT.format(Instant.now())

        // Deduplicate chapter images by content hash so repeated illustrations are stored once.
        val imageByHash = LinkedHashMap<String, PackedImage>()
        val chapterImageHref = ArrayList<Map<String, String>>(spec.chapters.size)
        for (chapter in spec.chapters) {
            val map = HashMap<String, String>()
            for ((src, img) in chapter.images) {
                if (img.bytes.isEmpty()) continue
                val hash = sha256(img.bytes)
                val packed = imageByHash.getOrPut(hash) {
                    val idx = imageByHash.size + 1
                    val ext = img.ext.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
                    PackedImage(
                        id = "img-%04d".format(idx),
                        href = "images/img-%04d.%s".format(idx, ext),
                        image = img,
                    )
                }
                map[src] = packed.href
            }
            chapterImageHref += map
        }

        val coverExt = spec.cover?.ext?.lowercase()?.filter { it.isLetterOrDigit() }?.ifEmpty { "jpg" }
        val coverHref = coverExt?.let { "images/cover.$it" }

        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            // 1. Uncompressed mimetype MUST be first per EPUB OCF spec.
            putStored(zip, "mimetype", MIMETYPE.toByteArray(Charsets.US_ASCII))
            // 2. Container pointer.
            putText(zip, "META-INF/container.xml", containerXml())
            // 3. Minimal readable stylesheet.
            putText(zip, "OEBPS/style.css", stylesheet())
            // 4. Package OPF.
            putText(
                zip,
                "OEBPS/content.opf",
                contentOpf(
                    spec = spec,
                    safeTitle = safeTitle,
                    lang = lang,
                    modified = modified,
                    coverHref = coverHref,
                    images = imageByHash.values.toList(),
                ),
            )
            // 5. EPUB 3 Nav & EPUB 2 NCX.
            putText(zip, "OEBPS/nav.xhtml", navXhtml(safeTitle, lang, spec.chapters))
            putText(zip, "OEBPS/toc.ncx", tocNcx(spec.identifier, safeTitle, spec.chapters))

            // 6. Optional cover image.
            if (spec.cover != null && coverHref != null) {
                putBytes(zip, "OEBPS/$coverHref", spec.cover.bytes)
            }

            // 7. Embedded chapter images.
            for (packed in imageByHash.values) {
                putBytes(zip, "OEBPS/${packed.href}", packed.image.bytes)
            }

            // 8. Chapter XHTML documents.
            spec.chapters.forEachIndexed { index, chapter ->
                val fileName = chapterHref(index)
                val html = chapterXhtml(
                    title = cleanXml(chapter.title).ifBlank { "Chapter ${index + 1}" },
                    lang = lang,
                    blocks = chapter.blocks,
                    imageHrefs = chapterImageHref[index],
                )
                putText(zip, "OEBPS/$fileName", html)
            }
        }
        return imageByHash.size
    }

    private fun chapterId(index: Int): String = "ch-%04d".format(index + 1)
    private fun chapterHref(index: Int): String = "${chapterId(index)}.xhtml"

    private fun containerXml(): String = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>
"""

    private fun stylesheet(): String = """body {
  font-family: serif;
  line-height: 1.6;
  margin: 1em;
}
h1, h2, h3, h4, h5, h6 {
  line-height: 1.25;
  margin: 1.2em 0 0.6em;
  page-break-after: avoid;
}
h1.chapter-title {
  font-size: 1.35em;
  margin-top: 0.4em;
  margin-bottom: 1em;
}
p {
  margin: 0.4em 0;
  text-indent: 1.2em;
}
hr {
  border: 0;
  border-top: 1px solid #888;
  margin: 1.4em auto;
  width: 35%;
}
figure.illustration {
  margin: 1em 0;
  text-align: center;
}
figure.illustration img, .cover img {
  max-width: 100%;
  height: auto;
}
.cover {
  text-align: center;
  margin: 0;
}
"""

    private fun contentOpf(
        spec: EpubBookSpec,
        safeTitle: String,
        lang: String,
        modified: String,
        coverHref: String?,
        images: List<PackedImage>,
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">""").append('\n')
        append("""  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">""").append('\n')
        append("    <dc:identifier id=\"bookid\">").append(escapeXml(cleanXml(spec.identifier))).append("</dc:identifier>\n")
        append("    <dc:title>").append(escapeXml(safeTitle)).append("</dc:title>\n")
        append("    <dc:language>").append(escapeXml(lang)).append("</dc:language>\n")
        spec.authors.map { cleanXml(it) }.filter { it.isNotBlank() }.forEach { author ->
            append("    <dc:creator>").append(escapeXml(author)).append("</dc:creator>\n")
        }
        spec.description?.let { cleanXml(it) }?.takeIf { it.isNotBlank() }?.let { desc ->
            append("    <dc:description>").append(escapeXml(desc)).append("</dc:description>\n")
        }
        append("    <meta property=\"dcterms:modified\">").append(modified).append("</meta>\n")
        if (spec.cover != null && coverHref != null) {
            append("    <meta name=\"cover\" content=\"cover-img\"/>\n")
        }
        append("  </metadata>\n")

        append("  <manifest>\n")
        append("    <item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
        append("    <item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\n")
        append("    <item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>\n")
        if (spec.cover != null && coverHref != null) {
            append("    <item id=\"cover-img\" href=\"").append(escapeXml(coverHref))
                .append("\" media-type=\"").append(escapeXml(spec.cover.mediaType))
                .append("\" properties=\"cover-image\"/>\n")
        }
        for (img in images) {
            append("    <item id=\"").append(img.id)
                .append("\" href=\"").append(escapeXml(img.href))
                .append("\" media-type=\"").append(escapeXml(img.image.mediaType)).append("\"/>\n")
        }
        spec.chapters.indices.forEach { i ->
            append("    <item id=\"").append(chapterId(i))
                .append("\" href=\"").append(chapterHref(i))
                .append("\" media-type=\"application/xhtml+xml\"/>\n")
        }
        append("  </manifest>\n")

        append("  <spine toc=\"ncx\">\n")
        spec.chapters.indices.forEach { i ->
            append("    <itemref idref=\"").append(chapterId(i)).append("\"/>\n")
        }
        append("  </spine>\n")
        append("</package>\n")
    }

    private fun navXhtml(safeTitle: String, lang: String, chapters: List<EpubExportChapter>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<!DOCTYPE html>""").append('\n')
        append("""<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="${escapeXml(lang)}" lang="${escapeXml(lang)}">""").append('\n')
        append("<head>\n  <meta charset=\"UTF-8\"/>\n  <title>").append(escapeXml(safeTitle)).append("</title>\n")
        append("  <link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/>\n</head>\n")
        append("<body>\n  <nav epub:type=\"toc\" id=\"toc\">\n    <h1>").append(escapeXml(safeTitle)).append("</h1>\n    <ol>\n")
        chapters.forEachIndexed { i, ch ->
            val label = cleanXml(ch.title).ifBlank { "Chapter ${i + 1}" }
            append("      <li><a href=\"").append(chapterHref(i)).append("\">").append(escapeXml(label)).append("</a></li>\n")
        }
        append("    </ol>\n  </nav>\n</body>\n</html>\n")
    }

    private fun tocNcx(identifier: String, safeTitle: String, chapters: List<EpubExportChapter>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">""").append('\n')
        append("  <head>\n")
        append("    <meta name=\"dtb:uid\" content=\"").append(escapeXml(cleanXml(identifier))).append("\"/>\n")
        append("    <meta name=\"dtb:depth\" content=\"1\"/>\n")
        append("    <meta name=\"dtb:totalPageCount\" content=\"0\"/>\n")
        append("    <meta name=\"dtb:maxPageNumber\" content=\"0\"/>\n")
        append("  </head>\n")
        append("  <docTitle><text>").append(escapeXml(safeTitle)).append("</text></docTitle>\n")
        append("  <navMap>\n")
        chapters.forEachIndexed { i, ch ->
            val label = cleanXml(ch.title).ifBlank { "Chapter ${i + 1}" }
            val order = i + 1
            append("    <navPoint id=\"navPoint-$order\" playOrder=\"$order\">\n")
            append("      <navLabel><text>").append(escapeXml(label)).append("</text></navLabel>\n")
            append("      <content src=\"").append(chapterHref(i)).append("\"/>\n")
            append("    </navPoint>\n")
        }
        append("  </navMap>\n</ncx>\n")
    }

    private fun coverXhtml(safeTitle: String, lang: String, coverHref: String): String = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${escapeXml(lang)}" lang="${escapeXml(lang)}">
<head>
  <meta charset="UTF-8"/>
  <title>${escapeXml(safeTitle)}</title>
  <link rel="stylesheet" type="text/css" href="style.css"/>
</head>
<body class="cover">
  <img src="${escapeXml(coverHref)}" alt="${escapeXml(safeTitle)}"/>
</body>
</html>
"""

    private fun chapterXhtml(
        title: String,
        lang: String,
        blocks: List<NovelBlock>,
        imageHrefs: Map<String, String>,
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<!DOCTYPE html>""").append('\n')
        append("""<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${escapeXml(lang)}" lang="${escapeXml(lang)}">""").append('\n')
        append("<head>\n  <meta charset=\"UTF-8\"/>\n  <title>").append(escapeXml(title)).append("</title>\n")
        append("  <link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/>\n</head>\n")
        append("<body>\n")
        append("  <h1 class=\"chapter-title\">").append(escapeXml(title)).append("</h1>\n")
        for (block in blocks) {
            when (block) {
                is NovelBlock.Heading -> {
                    val level = block.level.coerceIn(2, 6)
                    append("  <h").append(level).append(">")
                    appendSpans(block.spans)
                    append("</h").append(level).append(">\n")
                }
                is NovelBlock.Paragraph -> {
                    append("  <p>")
                    appendSpans(block.spans)
                    append("</p>\n")
                }
                NovelBlock.Divider -> append("  <hr/>\n")
                is NovelBlock.Image -> {
                    val href = imageHrefs[block.src] ?: continue
                    append("  <figure class=\"illustration\"><img src=\"")
                        .append(escapeXml(href))
                        .append("\" alt=\"\"/></figure>\n")
                }
            }
        }
        append("</body>\n</html>\n")
    }

    private fun StringBuilder.appendSpans(spans: List<Span>) {
        for (span in spans) {
            val cleaned = cleanXml(span.text)
            if (cleaned.isEmpty()) continue
            if (span.bold) append("<strong>")
            if (span.italic) append("<em>")
            val lines = cleaned.split('\n')
            lines.forEachIndexed { i, line ->
                if (i > 0) append("<br/>")
                append(escapeXml(line))
            }
            if (span.italic) append("</em>")
            if (span.bold) append("</strong>")
        }
    }

    private fun putStored(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val crc = CRC32().apply { update(bytes) }.value
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = bytes.size.toLong()
            compressedSize = bytes.size.toLong()
            this.crc = crc
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun putText(zip: ZipOutputStream, name: String, text: String) =
        putBytes(zip, name, text.toByteArray(Charsets.UTF_8))

    private fun putBytes(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    /** Strips XML 1.0 illegal control characters while preserving tabs, newlines and carriage returns. */
    private fun cleanXml(text: String): String {
        var dirty = false
        for (c in text) {
            if (isIllegalXmlChar(c)) {
                dirty = true
                break
            }
        }
        if (!dirty) return text
        return buildString(text.length) {
            for (c in text) {
                if (!isIllegalXmlChar(c)) append(c)
            }
        }
    }

    private fun isIllegalXmlChar(c: Char): Boolean {
        val code = c.code
        return (code < 0x20 && code != 0x09 && code != 0x0A && code != 0x0D) || code == 0xFFFE || code == 0xFFFF
    }

    private fun escapeXml(text: String): String = buildString(text.length) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
