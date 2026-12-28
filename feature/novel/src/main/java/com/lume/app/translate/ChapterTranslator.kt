package com.lume.app.translate

import android.content.Context
import com.lume.app.data.novel.NovelBlock
import com.lume.app.data.novel.plainText

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Translates a chapter's blocks one for one (same count and order, so positions, progress and
 * read aloud keep working) through the add-on, and caches the engine's output per chapter.
 *
 * The cache keeps the engine HTML with its glossary marks, keyed by the original text, the provider, the languages
 * and the glossary's source terms. Changing only a term's target re-renders from the cache; a
 * new term or an edited chapter translates again.
 */
class ChapterTranslator(private val context: Context) {
    private val cacheDir = File(context.cacheDir, "translate").apply { mkdirs() }
    private val json = Json
    private val listSerializer = ListSerializer(String.serializer().nullable)

    /** The translated blocks, from the cache only; null when this chapter wasn't translated yet. */
    suspend fun cached(blocks: List<NovelBlock>, route: TranslationRoute, glossary: List<GlossaryEntry>): List<NovelBlock>? =
        withContext(Dispatchers.IO) {
            val file = cacheFile(blocks, route, glossary)
            val stored = runCatching { json.decodeFromString(listSerializer, file.readText()) }.getOrNull() ?: return@withContext null
            if (stored.size != blocks.size) return@withContext null
            file.setLastModified(System.currentTimeMillis())
            val effectiveGlossary = if (route.provider.usesGlossaryMarks) glossary else emptyList()
            val raw = if (route.provider.glossaryInCacheKey || !route.provider.usesGlossaryMarks) stored else stored.map { it?.let { h -> TranslationMarkup.sourcesToMarks(h, glossary) } }
            render(blocks, raw, effectiveGlossary)
        }

    /** Drops this chapter's cached translation, so the next [translate] asks the engine again. */
    suspend fun forget(blocks: List<NovelBlock>, route: TranslationRoute, glossary: List<GlossaryEntry>) {
        withContext(Dispatchers.IO) {
            val file = cacheFile(blocks, route, glossary)
            file.delete()
            File(cacheDir, file.name.removeSuffix(".json") + PART_SUFFIX).delete()
        }
    }

    /**
     * Translates [blocks], nearest [start] first so the screen fills before the rest (or in natural
     * order when [TranslationProvider.wholeChapter] is true). [onPartial] gets the blocks so far
     * (untranslated ones still in the original) after every batch.
     */
    suspend fun translate(
        blocks: List<NovelBlock>,
        route: TranslationRoute,
        glossary: List<GlossaryEntry>,
        start: Int = 0,
        onPartial: suspend (blocks: List<NovelBlock>, done: Int, total: Int) -> Unit = { _, _, _ -> },
    ): List<NovelBlock> = translateWithRaw(blocks, route, glossary, start, onPartial = onPartial).blocks

    /** Like [translate], also returning the JSON-encoded raw HTML per block for persistent storage. */
    suspend fun translateWithRaw(
        blocks: List<NovelBlock>,
        route: TranslationRoute,
        glossary: List<GlossaryEntry>,
        start: Int = 0,
        skipCache: Boolean = false,
        onPartial: suspend (blocks: List<NovelBlock>, done: Int, total: Int) -> Unit = { _, _, _ -> },
    ): TranslatedChapter {
        if (!skipCache) cachedWithRaw(blocks, route, glossary)?.let { return it }
        val markGlossary = if (route.provider.usesGlossaryMarks) glossary else emptyList()
        val inputs = withContext(Dispatchers.Default) {
            val matcher = GlossaryMatcher(markGlossary)
            blocks.map { TranslationMarkup.toHtml(it, matcher) }
        }
        val file = cacheFile(blocks, route, glossary)
        val partFile = File(cacheDir, file.name.removeSuffix(".json") + PART_SUFFIX)
        if (skipCache) withContext(Dispatchers.IO) { partFile.delete() }
        val raw = arrayOfNulls<String>(blocks.size)
        val current = blocks.toMutableList()
        // Parts that came back before an error (a timeout, a closed reader) aren't asked for again.
        readStored(partFile, blocks.size, route, markGlossary)?.forEachIndexed { i, h ->
            if (h != null && inputs[i] != null) {
                raw[i] = h
                current[i] = TranslationMarkup.fromHtml(blocks[i], h, markGlossary)
            }
        }
        val total = inputs.count { it != null }
        val baseOrder = if (route.provider.wholeChapter) {
            blocks.indices.toList()
        } else {
            readingOrderFrom(start.coerceIn(0, (blocks.size - 1).coerceAtLeast(0)), blocks.size)
        }
        val order = baseOrder.filter { inputs[it] != null && raw[it] == null }
        var done = total - order.size
        if (done > 0) onPartial(current.toList(), done, total)
        val batches = planRuns(
            order = order,
            inputs = inputs,
            wholeChapter = route.provider.wholeChapter,
            maxParagraphs = route.provider.maxParagraphsPerRun,
            firstChars = route.provider.firstRunChars,
            runChars = route.provider.runChars,
        )
        for (run in batches) {
            val out = route.provider.translate(route.from, route.to, run.map { inputs[it]!! })
            run.forEachIndexed { k, i ->
                raw[i] = out[k]
                current[i] = TranslationMarkup.fromHtml(blocks[i], out[k], markGlossary)
            }
            done += run.size
            if (done < total) writeStored(partFile, raw, route, markGlossary)
            onPartial(current.toList(), done, total)
        }
        withContext(Dispatchers.IO) {
            writeStored(file, raw, route, markGlossary)
            partFile.delete()
            runCatching { trimCache() }
        }
        val rawJson = encodeRaw(raw.toList())
        return TranslatedChapter(current, rawJson)
    }

    private suspend fun cachedWithRaw(
        blocks: List<NovelBlock>,
        route: TranslationRoute,
        glossary: List<GlossaryEntry>,
    ): TranslatedChapter? = withContext(Dispatchers.IO) {
        val file = cacheFile(blocks, route, glossary)
        val rawText = runCatching { file.readText() }.getOrNull() ?: return@withContext null
        val stored = runCatching { json.decodeFromString(listSerializer, rawText) }.getOrNull() ?: return@withContext null
        if (stored.size != blocks.size) return@withContext null
        file.setLastModified(System.currentTimeMillis())
        val effectiveGlossary = if (route.provider.usesGlossaryMarks) glossary else emptyList()
        val raw = if (route.provider.glossaryInCacheKey || !route.provider.usesGlossaryMarks) stored else stored.map { it?.let { h -> TranslationMarkup.sourcesToMarks(h, glossary) } }
        TranslatedChapter(render(blocks, raw, effectiveGlossary), rawText)
    }

    /** Encodes raw translated HTML blocks to JSON for persistent storage. */
    fun encodeRaw(raw: List<String?>): String = json.encodeToString(listSerializer, raw)

    /** Renders persistently saved AI translation JSON back onto [blocks]; null if invalid or size mismatch. */
    fun renderSaved(blocks: List<NovelBlock>, blocksJson: String): List<NovelBlock>? {
        val stored = runCatching { json.decodeFromString(listSerializer, blocksJson) }.getOrNull() ?: return null
        if (stored.size != blocks.size) return null
        return render(blocks, stored, emptyList())
    }

    /** Translates and caches a chapter title string for providers that support it. */
    suspend fun translateTitle(title: String, route: TranslationRoute, skipCache: Boolean = false): String? {
        val clean = title.trim()
        if (clean.isEmpty()) return null
        val file = titleCacheFile(clean, route)
        if (!skipCache) {
            withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() }?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val provider = route.provider
        val translated = if (provider is LlmProvider) {
            provider.translateTitle(route.from, route.to, clean)
        } else {
            val escaped = clean.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            runCatching { provider.translate(route.from, route.to, listOf(escaped)).firstOrNull() }.getOrNull()
                ?.let { org.jsoup.parser.Parser.unescapeEntities(it.replace(Regex("<[^>]+>"), ""), false).trim() }
        }?.takeIf { it.isNotBlank() } ?: return null
        withContext(Dispatchers.IO) { runCatching { file.writeText(translated) } }
        return translated
    }

    /** Returns cached translated title if already present, without network calls. */
    suspend fun cachedTitle(title: String, route: TranslationRoute): String? = withContext(Dispatchers.IO) {
        val clean = title.trim()
        if (clean.isEmpty()) return@withContext null
        runCatching { titleCacheFile(clean, route).readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Engine output saved in [file] for [size] blocks, with glossary marks for the current [glossary]; null when missing or stale. */
    private suspend fun readStored(file: File, size: Int, route: TranslationRoute, glossary: List<GlossaryEntry>): List<String?>? =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val stored = runCatching { json.decodeFromString(listSerializer, file.readText()) }.getOrNull() ?: return@withContext null
            if (stored.size != size) return@withContext null
            if (route.provider.glossaryInCacheKey || !route.provider.usesGlossaryMarks) stored else stored.map { it?.let { h -> TranslationMarkup.sourcesToMarks(h, glossary) } }
        }

    /** Saves engine output [raw] to [file] atomically via a `.tmp` file + rename. */
    private suspend fun writeStored(file: File, raw: Array<String?>, route: TranslationRoute, glossary: List<GlossaryEntry>) {
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val tmp = File.createTempFile("tr_", ".tmp", file.parentFile)
            runCatching {
                val stored = if (route.provider.glossaryInCacheKey || !route.provider.usesGlossaryMarks) raw.toList() else raw.map { it?.let { h -> TranslationMarkup.marksToSources(h, glossary) } }
                tmp.writeText(json.encodeToString(listSerializer, stored))
                if (!tmp.renameTo(file)) {
                    val backup = File(file.parentFile, file.name + ".bak")
                    backup.delete()
                    val backedUp = file.exists() && file.renameTo(backup)
                    try {
                        if (!tmp.renameTo(file)) tmp.copyTo(file, overwrite = true)
                        if (backedUp) backup.delete()
                    } catch (e: Throwable) {
                        if (backedUp && !file.exists()) backup.renameTo(file)
                        throw e
                    }
                }
            }.also {
                if (tmp.exists()) tmp.delete()
            }
        }
    }

    /** Re-renders cached engine output with the current glossary targets. */
    private fun render(blocks: List<NovelBlock>, raw: List<String?>, glossary: List<GlossaryEntry>): List<NovelBlock> =
        blocks.mapIndexed { i, block -> raw[i]?.let { TranslationMarkup.fromHtml(block, it, glossary) } ?: block }

    private fun cacheFile(blocks: List<NovelBlock>, route: TranslationRoute, glossary: List<GlossaryEntry>): File {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(s: String) = digest.update((s + "\u0000").toByteArray())
        add("v1")
        add(route.provider.cacheId)
        add("${route.from}>${route.to}")
        // Engines that add terms themselves keep their cache when the glossary grows.
        if (route.provider.glossaryInCacheKey) glossary.forEach { add(it.source.trim().lowercase()) }
        add("|")
        blocks.forEach { b ->
            when (b) {
                is NovelBlock.Paragraph -> b.spans.forEach { add("${it.bold}${it.italic}${it.text}") }
                is NovelBlock.Heading -> add("h" + b.spans.plainText)
                else -> add("-")
            }
            add("/")
        }
        val name = digest.digest().joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$name.json")
    }

    private fun titleCacheFile(title: String, route: TranslationRoute): File {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(s: String) = digest.update((s + "\u0000").toByteArray())
        add("title-v1")
        add(route.provider.cacheId)
        add("${route.from}>${route.to}")
        add(title)
        val name = digest.digest().joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$name.title.txt")
    }

    /** Keeps the newest [MAX_CACHED] chapters. */
    private fun trimCache() {
        val files = cacheDir.listFiles { f ->
            f.isFile && !f.name.endsWith(".tmp") && !f.name.endsWith(".bak") && !f.name.endsWith(PART_SUFFIX)
        }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_CACHED).forEach { it.delete() }
    }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    private companion object {
        const val MAX_CACHED = 300

        /** A chapter translated part way: the parts done so far, the rest null. */
        const val PART_SUFFIX = ".part.json"
    }

    /** Consecutive pieces of [order]: a short first one ([firstChars]), then about [runChars] characters each. */
    private fun runs(order: List<Int>, inputs: List<String?>, firstChars: Int, runChars: Int): List<List<Int>> =
        planRuns(order, inputs, wholeChapter = false, maxParagraphs = 0, firstChars = firstChars, runChars = runChars)
}

/** Translated blocks along with the JSON-encoded raw HTML per block for persistent storage. */
data class TranslatedChapter(val blocks: List<NovelBlock>, val rawBlocksJson: String)

/**
 * Splits [order] into translation batches:
 * - [wholeChapter]: one single batch with every paragraph in [order].
 * - [maxParagraphs] > 0: consecutive batches of at most [maxParagraphs] paragraphs.
 * - otherwise: character-budget batches ([firstChars] for the first batch, [runChars] for the rest).
 */
internal fun planRuns(
    order: List<Int>,
    inputs: List<String?>,
    wholeChapter: Boolean,
    maxParagraphs: Int,
    firstChars: Int,
    runChars: Int,
): List<List<Int>> {
    if (order.isEmpty()) return emptyList()
    if (wholeChapter) return listOf(order)
    if (maxParagraphs > 0) return order.chunked(maxParagraphs)
    val out = mutableListOf<List<Int>>()
    var current = mutableListOf<Int>()
    var size = 0
    for (i in order) {
        val len = inputs[i]?.length ?: 0
        val limit = if (out.isEmpty()) firstChars else runChars
        if (current.isNotEmpty() && size + len > limit) {
            out += current
            current = mutableListOf()
            size = 0
        }
        current += i
        size += len
    }
    if (current.isNotEmpty()) out += current
    return out
}

/** A provider and the languages it translates between, for one title. */
data class TranslationRoute(val provider: TranslationProvider, val from: String, val to: String)

/** Indices [start] to the end, then the ones before [start] nearest first. */
internal fun readingOrderFrom(start: Int, count: Int): List<Int> =
    if (count <= 0) emptyList() else (start until count).toList() + (start - 1 downTo 0).toList()
