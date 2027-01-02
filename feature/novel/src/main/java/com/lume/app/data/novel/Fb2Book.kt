package com.lume.app.data.novel

import com.lume.app.data.backup.readCapped
import com.lume.app.data.local.BookFiles
import com.lume.app.domain.ImageBytes
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Base64
import java.util.zip.ZipFile

/** One chapter of an FB2 book, with its pre-rendered HTML and any referenced `<binary>` image ids. */
data class Fb2Chapter(
    val index: Int,
    val title: String,
    internal val html: String,
    internal val binaryIds: Set<String> = emptySet(),
)

/**
 * A FictionBook 2 (`.fb2` or `.fb2.zip`) book parsed with jsoup's XML parser.
 *
 * `<binary>` image payloads are stripped before building the DOM so opening an illustrated book
 * stays fast and lightweight in memory; cover and inline chapter images are decoded on demand
 * from the source file and cached on disk.
 */
class Fb2Book private constructor(
    val file: File,
    val title: String?,
    val author: String?,
    val description: String?,
    val language: String?,
    val genres: List<String>,
    val coverId: String?,
    val chapters: List<Fb2Chapter>,
) {
    /**
     * The chapter's HTML. When the chapter contains inline `<image>` elements, their `<binary>`
     * payloads are decoded into [imageRoot] and pointed at via `file://` URIs.
     */
    fun chapterHtml(index: Int, imageRoot: File): String {
        val chapter = chapters.getOrNull(index) ?: error("No chapter $index in ${file.name}")
        if (chapter.binaryIds.isEmpty()) return chapter.html

        val dir = File(imageRoot, bookKey(file))
        val resolved = HashMap<String, File>()
        val missing = LinkedHashSet<String>()
        for (id in chapter.binaryIds) {
            val cached = findCachedBinary(dir, id)
            if (cached != null) resolved[id] = cached else missing += id
        }
        if (missing.isNotEmpty()) {
            val extracted = extractBinaries(file, missing)
            if (extracted.isNotEmpty()) {
                dir.mkdirs()
                for ((id, bin) in extracted) {
                    val target = File(dir, "%08x_%s.%s".format(id.hashCode(), safeFileName(id.substringBeforeLast('.')), bin.ext))
                    if (writeAtomically(dir, target, bin.bytes, "fb2img_")) {
                        resolved[id] = target
                    }
                }
            }
        }
        val doc = Jsoup.parseBodyFragment(chapter.html)
        doc.outputSettings().prettyPrint(false)
        for (img in doc.select("img[src]")) {
            val src = img.attr("src")
            if (!src.startsWith(BIN_PREFIX)) continue
            val id = src.removePrefix(BIN_PREFIX)
            val target = resolved[id]
            if (target != null && target.isFile) {
                img.attr("src", EpubBook.fileUri(target))
            } else {
                img.remove()
            }
        }
        return doc.body().html()
    }

    /** Decodes the cover `<binary>` into [dir] (as `cover.<ext>`) and returns it, or null without a cover. */
    fun extractCover(dir: File): File? {
        val id = coverId ?: return null
        dir.listFiles()?.firstOrNull { it.isFile && it.name.startsWith("cover.") && it.length() > 0L }?.let { return it }
        return runCatching {
            val bin = extractBinaries(file, setOf(id))[id] ?: return@runCatching null
            dir.mkdirs()
            val target = File(dir, "cover.${bin.ext}")
            if (writeAtomically(dir, target, bin.bytes, "fb2cover_")) target else null
        }.getOrNull()
    }

    private data class DecodedBinary(val bytes: ByteArray, val ext: String)
    private data class Footnote(val label: String?, val html: String)

    companion object {
        private const val MAX_FB2_BYTES = 48L * 1024 * 1024
        private const val MAX_IMAGE_BYTES = 16L * 1024 * 1024
        private const val BIN_PREFIX = "fb2bin://"
        private val HREF_ATTRS = listOf("l:href", "xlink:href", "href")
        private val XML_ENCODING = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val BINARY_TAG = Regex("""<binary\b([^>]*)>([\s\S]*?)</binary>""", RegexOption.IGNORE_CASE)
        private val ATTR_ID = Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val ATTR_CONTENT_TYPE = Regex("""\bcontent-type\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        /** Reads metadata and chapters from a `.fb2` or `.fb2.zip` file; throws when unreadable. */
        fun open(file: File): Fb2Book {
            val rawXml = decodeXml(readRawBytes(file))
            val stripped = stripBinaries(rawXml)
            val doc = Jsoup.parse(stripped.trimStart(Char(0xFEFF)), "", Parser.xmlParser())
            val root = doc.localFirst("FictionBook") ?: error("Not an FB2 file: ${file.name}")

            val titleInfo = root.localFirst("description")?.localFirst("title-info")
            val title = titleInfo?.localFirst("book-title")?.text()?.clean()?.ifEmpty { null }
            val author = titleInfo?.localChildren("author")
                ?.mapNotNull { authorName(it) }
                ?.distinct()
                ?.joinToString(", ")
                ?.ifEmpty { null }
            val description = titleInfo?.localFirst("annotation")?.let { annotationText(it) }?.ifEmpty { null }
            val language = titleInfo?.localFirst("lang")?.text()?.clean()?.ifEmpty { null }
            val genres = titleInfo?.localChildren("genre")
                ?.mapNotNull { it.text().clean().ifEmpty { null } }
                ?.distinct()
                .orEmpty()
            val coverId = titleInfo?.localFirst("coverpage")
                ?.localFirst("image")
                ?.let { imageRef(it) }

            val bodies = root.localChildren("body")
            val notes = parseFootnotes(bodies)
            val mainBodies = bodies.filterNot { isNotesBody(it) }.ifEmpty { bodies }

            val chapters = mutableListOf<Fb2Chapter>()
            for (body in mainBodies) {
                val topSections = body.localChildren("section")
                if (topSections.isEmpty()) {
                    val bodyTitle = titleOf(body) ?: title ?: "Section ${chapters.size + 1}"
                    val rendered = renderContainer(body, skipFirstTitle = true, notes = notes)
                    if (rendered.html.isNotBlank()) {
                        chapters += Fb2Chapter(chapters.size, bodyTitle, rendered.html, rendered.binaryIds)
                    }
                } else {
                    for (section in topSections) {
                        collectSections(section, parentPrefix = null, notes = notes, out = chapters)
                    }
                }
            }
            if (chapters.isEmpty()) {
                val fallbackText = root.localFirst("body")?.text()?.clean().orEmpty()
                chapters += Fb2Chapter(
                    index = 0,
                    title = title ?: "Section 1",
                    html = if (fallbackText.isNotEmpty()) "<p>${escape(fallbackText)}</p>" else "",
                )
            }

            return Fb2Book(
                file = file,
                title = title,
                author = author,
                description = description,
                language = language,
                genres = genres,
                coverId = coverId,
                chapters = chapters,
            )
        }

        private fun isNotesBody(body: Element): Boolean {
            val name = body.attr("name").trim().lowercase()
            return name == "notes" || name == "comments" || name == "footnotes"
        }

        private fun parseFootnotes(bodies: List<Element>): Map<String, Footnote> {
            val out = LinkedHashMap<String, Footnote>()
            for (body in bodies) {
                if (!isNotesBody(body)) continue
                for (section in body.localAll("section")) {
                    val id = section.attr("id").trim()
                    if (id.isEmpty()) continue
                    val label = titleOf(section)
                    val rendered = renderContainer(section, skipFirstTitle = true, notes = emptyMap())
                    val text = Jsoup.parseBodyFragment(rendered.html).text().clean()
                    if (text.isNotEmpty()) {
                        out[id] = Footnote(label = label, html = escape(text))
                    }
                }
            }
            return out
        }

        private fun collectSections(
            section: Element,
            parentPrefix: String?,
            notes: Map<String, Footnote>,
            out: MutableList<Fb2Chapter>,
        ) {
            val ownTitle = titleOf(section)
            val nested = section.localChildren("section")
            if (nested.isNotEmpty()) {
                val nextPrefix = combineTitles(parentPrefix, ownTitle)
                // If this wrapper section has intro content before its nested sections, keep it as a chapter.
                val introNodes = section.children().filter { !it.normalName().equals("section", ignoreCase = true) }
                val intro = renderElements(introNodes, skipFirstTitle = true, notes = notes)
                if (intro.html.isNotBlank()) {
                    out += Fb2Chapter(
                        index = out.size,
                        title = nextPrefix ?: "Section ${out.size + 1}",
                        html = intro.html,
                        binaryIds = intro.binaryIds,
                    )
                }
                for (child in nested) {
                    collectSections(child, parentPrefix = nextPrefix, notes = notes, out = out)
                }
                return
            }

            val rendered = renderContainer(section, skipFirstTitle = true, notes = notes)
            val chapterTitle = combineTitles(parentPrefix, ownTitle)
                ?: ownTitle
                ?: "Section ${out.size + 1}"
            if (rendered.html.isNotBlank() || ownTitle != null) {
                val finalHtml = rendered.html.ifBlank { "<p>${escape(chapterTitle)}</p>" }
                out += Fb2Chapter(out.size, chapterTitle, finalHtml, rendered.binaryIds)
            }
        }

        private fun combineTitles(prefix: String?, own: String?): String? = when {
            prefix.isNullOrBlank() -> own?.takeIf { it.isNotBlank() }
            own.isNullOrBlank() -> prefix
            own.startsWith(prefix, ignoreCase = true) -> own
            else -> "$prefix — $own"
        }

        private class Rendered(val html: String, val binaryIds: Set<String>)

        private fun renderContainer(container: Element, skipFirstTitle: Boolean, notes: Map<String, Footnote>): Rendered =
            renderElements(container.children(), skipFirstTitle, notes)

        private fun renderElements(elements: List<Element>, skipFirstTitle: Boolean, notes: Map<String, Footnote>): Rendered {
            val sb = StringBuilder()
            val bins = LinkedHashSet<String>()
            val usedNotes = LinkedHashSet<String>()
            var skippedTitle = !skipFirstTitle
            var lastWasDivider = true // suppress leading dividers

            fun emitDivider() {
                if (!lastWasDivider && sb.isNotEmpty()) {
                    sb.append("<hr/>\n")
                    lastWasDivider = true
                }
            }

            fun renderBlock(el: Element) {
                when (el.localName()) {
                    "title" -> {
                        if (!skippedTitle) {
                            skippedTitle = true
                            return
                        }
                        val text = titleOf(el) ?: return
                        sb.append("<h3>").append(escape(text)).append("</h3>\n")
                        lastWasDivider = false
                    }
                    "subtitle" -> {
                        val inner = renderInline(el, bins, usedNotes).trim()
                        if (inner.isNotEmpty()) {
                            sb.append("<h3>").append(inner).append("</h3>\n")
                            lastWasDivider = false
                        }
                    }
                    "p" -> {
                        val inner = renderInline(el, bins, usedNotes).trim()
                        if (inner.isNotEmpty()) {
                            sb.append("<p>").append(inner).append("</p>\n")
                            lastWasDivider = false
                        }
                    }
                    "empty-line" -> emitDivider()
                    "image" -> {
                        val id = imageRef(el) ?: return
                        bins += id
                        sb.append("<img src=\"").append(BIN_PREFIX).append(escapeAttr(id)).append("\"/>\n")
                        lastWasDivider = false
                    }
                    "epigraph", "cite" -> {
                        for (child in el.children()) {
                            when (child.localName()) {
                                "p", "text-author" -> {
                                    val inner = renderInline(child, bins, usedNotes).trim()
                                    if (inner.isNotEmpty()) {
                                        sb.append("<p><em>").append(inner).append("</em></p>\n")
                                        lastWasDivider = false
                                    }
                                }
                                "poem" -> renderBlock(child)
                                "empty-line" -> emitDivider()
                            }
                        }
                    }
                    "poem" -> {
                        val poemTitle = titleOf(el)
                        if (!poemTitle.isNullOrBlank()) {
                            sb.append("<h3>").append(escape(poemTitle)).append("</h3>\n")
                            lastWasDivider = false
                        }
                        for (child in el.children()) {
                            when (child.localName()) {
                                "stanza" -> {
                                    val lines = child.localChildren("v")
                                        .map { renderInline(it, bins, usedNotes).trim() }
                                        .filter { it.isNotEmpty() }
                                    if (lines.isNotEmpty()) {
                                        sb.append("<p><em>").append(lines.joinToString("<br/>")).append("</em></p>\n")
                                        lastWasDivider = false
                                    }
                                }
                                "text-author" -> {
                                    val inner = renderInline(child, bins, usedNotes).trim()
                                    if (inner.isNotEmpty()) {
                                        sb.append("<p><em>").append(inner).append("</em></p>\n")
                                        lastWasDivider = false
                                    }
                                }
                                "epigraph" -> renderBlock(child)
                            }
                        }
                    }
                    "table" -> {
                        for (tr in el.localChildren("tr")) {
                            val cells = tr.children()
                                .map { renderInline(it, bins, usedNotes).trim() }
                                .filter { it.isNotEmpty() }
                            if (cells.isNotEmpty()) {
                                sb.append("<p>").append(cells.joinToString(" · ")).append("</p>\n")
                                lastWasDivider = false
                            }
                        }
                    }
                    "annotation" -> {
                        for (child in el.children()) renderBlock(child)
                    }
                    else -> {
                        val inner = renderInline(el, bins, usedNotes).trim()
                        if (inner.isNotEmpty()) {
                            sb.append("<p>").append(inner).append("</p>\n")
                            lastWasDivider = false
                        }
                    }
                }
            }

            for (el in elements) renderBlock(el)

            // Strip trailing divider if any.
            val bodyHtml = sb.toString().trimEnd().removeSuffix("<hr/>").trimEnd()
            val finalSb = StringBuilder(bodyHtml)
            if (usedNotes.isNotEmpty() && notes.isNotEmpty()) {
                val resolvedNotes = usedNotes.mapNotNull { id -> notes[id]?.let { id to it } }
                if (resolvedNotes.isNotEmpty()) {
                    if (finalSb.isNotEmpty()) finalSb.append("\n<hr/>\n")
                    for ((index, pair) in resolvedNotes.withIndex()) {
                        val (_, note) = pair
                        val tag = note.label?.takeIf { it.isNotBlank() } ?: (index + 1).toString()
                        finalSb.append("<p><strong>[").append(escape(tag)).append("]</strong> ")
                            .append(note.html).append("</p>\n")
                    }
                }
            }
            return Rendered(finalSb.toString().trim(), bins)
        }

        private fun renderInline(
            parent: Element,
            bins: MutableSet<String>,
            usedNotes: MutableSet<String>,
        ): String {
            val sb = StringBuilder()
            fun walk(node: Node) {
                when (node) {
                    is TextNode -> sb.append(escape(node.wholeText))
                    is Element -> {
                        when (node.localName()) {
                            "strong", "b" -> {
                                sb.append("<strong>")
                                node.childNodes().forEach(::walk)
                                sb.append("</strong>")
                            }
                            "emphasis", "i", "em" -> {
                                sb.append("<em>")
                                node.childNodes().forEach(::walk)
                                sb.append("</em>")
                            }
                            "a" -> {
                                val isNote = node.attr("type").equals("note", ignoreCase = true)
                                val ref = hrefOf(node)?.removePrefix("#")?.trim()
                                if (isNote && !ref.isNullOrEmpty()) usedNotes += ref
                                val inner = StringBuilder()
                                node.childNodes().forEach { child ->
                                    if (child is TextNode) inner.append(child.wholeText)
                                    else if (child is Element) inner.append(child.text())
                                }
                                val label = inner.toString().clean()
                                if (isNote && label.isNotEmpty() && !label.startsWith("[")) {
                                    sb.append("[").append(escape(label)).append("]")
                                } else {
                                    sb.append(escape(label))
                                }
                            }
                            "image" -> {
                                val id = imageRef(node)
                                if (id != null) {
                                    bins += id
                                    sb.append("<img src=\"").append(BIN_PREFIX).append(escapeAttr(id)).append("\"/>")
                                }
                            }
                            "empty-line" -> sb.append("<br/>")
                            else -> node.childNodes().forEach(::walk)
                        }
                    }
                }
            }
            parent.childNodes().forEach(::walk)
            return sb.toString()
        }

        private fun authorName(author: Element): String? {
            val parts = listOf("first-name", "middle-name", "last-name")
                .mapNotNull { author.localFirst(it)?.text()?.clean()?.ifEmpty { null } }
            if (parts.isNotEmpty()) return parts.joinToString(" ")
            return author.localFirst("nickname")?.text()?.clean()?.ifEmpty { null }
        }

        private fun annotationText(annotation: Element): String {
            val paragraphs = annotation.localChildren("p")
                .map { it.text().clean() }
                .filter { it.isNotEmpty() }
            return if (paragraphs.isNotEmpty()) paragraphs.joinToString("\n\n") else annotation.text().clean()
        }

        private fun titleOf(el: Element): String? {
            val titleEl = el.localFirst("title") ?: return null
            val parts = titleEl.localChildren("p").map { it.text().clean() }.filter { it.isNotEmpty() }
            return (if (parts.isNotEmpty()) parts.joinToString(" — ") else titleEl.text().clean()).ifEmpty { null }
        }

        private fun imageRef(el: Element): String? =
            hrefOf(el)?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() }

        private fun hrefOf(el: Element): String? {
            for (attr in HREF_ATTRS) {
                val value = el.attr(attr)
                if (value.isNotBlank()) return value
            }
            // Namespace-prefixed href (e.g. fb2:href, ns0:href)
            return el.attributes().firstOrNull { it.key.substringAfter(':').equals("href", ignoreCase = true) }
                ?.value?.takeIf { it.isNotBlank() }
        }

        private fun readRawBytes(file: File): ByteArray {
            if (BookFiles.isFb2Zip(file.name) || startsWithZipMagic(file)) {
                ZipFile(file).use { zip ->
                    val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
                    val entry = entries.firstOrNull { it.name.endsWith(".fb2", ignoreCase = true) }
                        ?: entries.firstOrNull { it.name.endsWith(".xml", ignoreCase = true) }
                        ?: error("No .fb2 entry in ${file.name}")
                    return zip.getInputStream(entry).use { it.readCapped(MAX_FB2_BYTES) }
                }
            }
            return file.inputStream().use { it.readCapped(MAX_FB2_BYTES) }
        }

        private fun startsWithZipMagic(file: File): Boolean = runCatching {
            file.inputStream().use { input ->
                val head = ByteArray(4)
                val n = input.read(head)
                n >= 2 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)

        /** Detects the XML charset from BOM or `<?xml ... encoding="..."?>`, falling back to UTF-8 / Windows-1251. */
        internal fun detectCharset(bytes: ByteArray): Pair<Charset, Int> {
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return Charsets.UTF_8 to 3
            }
            if (bytes.size >= 2) {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                if (b0 == 0xFE && b1 == 0xFF) return Charsets.UTF_16BE to 2
                if (b0 == 0xFF && b1 == 0xFE) return Charsets.UTF_16LE to 2
            }
            val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
            val declared = XML_ENCODING.find(head)?.groupValues?.getOrNull(1)?.trim()
            if (!declared.isNullOrEmpty()) {
                runCatching { Charset.forName(declared) }.getOrNull()?.let { return it to 0 }
            }
            // No valid encoding declaration: prefer UTF-8 if valid, otherwise Windows-1251 for legacy Russian FB2s.
            val sampleLen = minOf(bytes.size, 32 * 1024)
            val utf8Ok = runCatching {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, sampleLen))
            }.isSuccess
            return (if (utf8Ok) Charsets.UTF_8 else Charset.forName("windows-1251")) to 0
        }

        private fun decodeXml(bytes: ByteArray): String {
            val (charset, bom) = detectCharset(bytes)
            return String(bytes, bom, bytes.size - bom, charset)
        }

        /** Drops `<binary>...</binary>` payloads so jsoup does not allocate megabytes of base64 text nodes. */
        internal fun stripBinaries(xml: String): String {
            val lower = xml.lowercase()
            var pos = 0
            val first = lower.indexOf("<binary")
            if (first < 0) return xml
            val out = StringBuilder(first + 1024)
            while (pos < xml.length) {
                val start = lower.indexOf("<binary", pos)
                if (start < 0) {
                    out.append(xml, pos, xml.length)
                    break
                }
                val afterTag = start + 7
                if (afterTag < xml.length && !xml[afterTag].isWhitespace() && xml[afterTag] != '>' && xml[afterTag] != '/') {
                    out.append(xml, pos, afterTag)
                    pos = afterTag
                    continue
                }
                out.append(xml, pos, start)
                val end = lower.indexOf("</binary>", afterTag)
                if (end < 0) break
                pos = end + 9
            }
            return out.toString()
        }

        private fun extractBinaries(file: File, wantedIds: Set<String>): Map<String, DecodedBinary> {
            if (wantedIds.isEmpty()) return emptyMap()
            val xml = decodeXml(readRawBytes(file))
            val wantedLower = wantedIds.associateBy { it.lowercase() }
            val result = LinkedHashMap<String, DecodedBinary>()
            for (match in BINARY_TAG.findAll(xml)) {
                val attrs = match.groupValues[1]
                val rawId = ATTR_ID.find(attrs)?.groupValues?.getOrNull(1)?.trim() ?: continue
                val key = when {
                    rawId in wantedIds -> rawId
                    rawId.lowercase() in wantedLower -> wantedLower[rawId.lowercase()]!!
                    else -> continue
                }
                if (key in result) continue
                val base64 = match.groupValues[2]
                // Rough pre-check before decoding so huge corrupt payloads are skipped safely.
                if (base64.length > MAX_IMAGE_BYTES * 2) continue
                val decoded = runCatching { Base64.getMimeDecoder().decode(base64) }.getOrNull() ?: continue
                if (decoded.isEmpty() || decoded.size > MAX_IMAGE_BYTES) continue
                val contentType = ATTR_CONTENT_TYPE.find(attrs)?.groupValues?.getOrNull(1)
                val ext = extensionFor(contentType, decoded, rawId)
                result[key] = DecodedBinary(decoded, ext)
                if (result.size == wantedIds.size) break
            }
            return result
        }

        private fun extensionFor(contentType: String?, bytes: ByteArray, id: String): String {
            ImageBytes.extension(bytes)?.let { return it }
            val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
            return when (mime) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "image/jpeg", "image/jpg" -> "jpg"
                else -> id.substringAfterLast('.', "jpg").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
            }
        }

        private fun findCachedBinary(dir: File, id: String): File? {
            if (!dir.isDirectory) return null
            val prefix = "%08x_%s.".format(id.hashCode(), safeFileName(id.substringBeforeLast('.')))
            return dir.listFiles()?.firstOrNull { it.isFile && it.name.startsWith(prefix) && it.length() > 0L }
        }

        private fun writeAtomically(dir: File, target: File, bytes: ByteArray, prefix: String): Boolean {
            val partial = File.createTempFile(prefix, ".part", dir)
            return try {
                partial.writeBytes(bytes)
                if (!partial.renameTo(target) && !target.isFile) {
                    partial.copyTo(target, overwrite = true)
                }
                target.isFile && target.length() > 0L
            } finally {
                if (partial.exists()) partial.delete()
            }
        }

        private fun Element.localName(): String = normalName().substringAfter(':').lowercase()

        private fun Element.localChildren(name: String): List<Element> =
            children().filter { it.localName() == name.lowercase() }

        private fun Element.localFirst(name: String): Element? =
            children().firstOrNull { it.localName() == name.lowercase() }
                ?: getAllElements().firstOrNull { it !== this && it.localName() == name.lowercase() }

        private fun Element.localAll(name: String): List<Element> =
            getAllElements().filter { it !== this && it.localName() == name.lowercase() }

        private fun String.clean(): String = replace(Regex("""\s+"""), " ").trim()

        private fun escape(text: String): String =
            text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        private fun escapeAttr(text: String): String =
            escape(text).replace("\"", "&quot;")

        private fun bookKey(file: File): String =
            "fb2_%08x".format((file.absolutePath + file.lastModified()).hashCode())

        private fun safeFileName(name: String): String =
            name.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(40).ifEmpty { "img" }
    }
}
