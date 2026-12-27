package com.lume.app.data.story

import com.lume.app.AppContainer
import com.lume.app.domain.Chapter
import com.lume.app.domain.inReadingOrder
import com.lume.app.llm.AiFeature
import com.lume.app.llm.AiQueue
import com.lume.app.llm.LlmClient
import com.lume.app.llm.extractJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.security.MessageDigest

/** Structured AI recap payload shown in the reader's recap sheet. */
@Serializable
data class RecapResult(
    val keyPoints: List<String> = emptyList(),
    val characterActions: List<CharacterAction> = emptyList(),
    val currentSituation: String = "",
    val chaptersCovered: Int = 0,
    val rawText: String = "",
) {
    /** Plain-text fallback when structured sections are empty. */
    val summaryText: String
        get() = rawText.ifBlank {
            buildString {
                if (keyPoints.isNotEmpty()) append(keyPoints.joinToString("\n• ", prefix = "• "))
                if (currentSituation.isNotBlank()) {
                    if (isNotEmpty()) append("\n\n")
                    append(currentSituation)
                }
            }
        }

    fun encode(): String = json.encodeToString(this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): RecapResult? =
            runCatching { json.decodeFromString<RecapResult>(text) }.getOrNull()
    }
}

/** The AI "Previously…" state: loading, structured result, or failed with a message. */
sealed interface AiRecapState {
    data object Loading : AiRecapState
    data class Ready(val result: RecapResult) : AiRecapState
    data class Failed(val message: String) : AiRecapState
}

/**
 * AI chapter indexer and recap generator.
 *
 * Each chapter is indexed once into a compact [StructuredChapterIndex] (key plot points, main
 * character actions, open threads, entities with prominence). "Previously…" synthesizes ONLY the
 * indexed summaries of the last N chapters plus the top-ranked main entities—never dumping N raw
 * chapters into the LLM prompt.
 */
class AiRecap(app: AppContainer, private val sourceId: String, private val titleId: String) {
    private val dao = app.dao
    private val cacheDir = File(app.app.cacheDir, "ai-recap")
    private val notes = StoryNotes(app.dao, sourceId, titleId)

    /**
     * Indexes [chapter] once (or returns its stored digest) using [client].
     */
    suspend fun digest(
        client: LlmClient,
        chapter: Chapter,
        lang: String,
        order: Map<String, Int> = emptyMap(),
        saveCodex: Boolean = true,
        syncGlossary: Boolean = true,
        text: suspend () -> List<String>?,
    ): String? = digests(client, listOf(chapter), lang, order, saveCodex, syncGlossary) { text() }[chapter.id]

    /**
     * Indexes [chapters] in batches up to [BATCH_CHARS], returning digests by chapter id.
     * Already-indexed chapters are reused at zero API cost.
     */
    suspend fun digests(
        client: LlmClient,
        chapters: List<Chapter>,
        lang: String,
        order: Map<String, Int> = emptyMap(),
        saveCodex: Boolean = true,
        syncGlossary: Boolean = true,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        text: suspend (Chapter) -> List<String>?,
    ): Map<String, String> {
        if (chapters.isEmpty()) return emptyMap()
        val stored = storedDigests(chapters.map { it.id }, lang)
        val missing = chapters.filter { it.id !in stored }
        if (missing.isEmpty()) return stored
        val made = AiQueue.serial("digest|$sourceId|$titleId") {
            val again = storedDigests(missing.map { it.id }, lang)
            val todo = missing.filter { it.id !in again }
            val inputs = todo.mapNotNull { ch ->
                text(ch)?.let(::digestInput)?.takeIf { it.isNotBlank() }?.let { ch to it }
            }
            again + writeNotes(client, inputs, lang, order, saveCodex, syncGlossary, onProgress)
        }
        return stored + made
    }

    /** Stored digests of [ids], preferring [lang]. */
    private suspend fun storedDigests(ids: List<String>, lang: String): Map<String, String> =
        dao.digestsAnyLang(sourceId, titleId, ids)
            .groupBy { it.chapterId }
            .mapValues { (_, list) -> (list.firstOrNull { it.lang == lang } ?: list.maxBy { it.createdAt }).text }

    /** Stored structured indexes + plain fallback of [ids], preferring [lang]. */
    private suspend fun storedIndexEntries(ids: List<String>, lang: String): Map<String, IndexedChapterInput> =
        dao.digestsAnyLang(sourceId, titleId, ids)
            .groupBy { it.chapterId }
            .mapValues { (chId, list) ->
                val best = list.firstOrNull { it.lang == lang } ?: list.maxBy { it.createdAt }
                val structured = StructuredChapterIndex.decode(best.structuredJson)
                IndexedChapterInput(chId, best.text, structured)
            }

    /** Story notes of [inputs] in batches; falls back to single-chapter requests on batch error instead of silent drops. */
    private suspend fun writeNotes(
        client: LlmClient,
        inputs: List<Pair<Chapter, String>>,
        lang: String,
        order: Map<String, Int>,
        saveCodex: Boolean,
        syncGlossary: Boolean,
        onProgress: ((done: Int, total: Int) -> Unit)?,
    ): Map<String, String> {
        val out = HashMap<String, String>()
        var done = 0
        val total = inputs.size
        onProgress?.invoke(0, total)
        for (batch in digestBatches(inputs.map { it.second.length }, BATCH_CHARS)) {
            val part = batch.map { inputs[it] }
            try {
                writeBatch(client, part, lang, order, saveCodex, syncGlossary, out)
                done += part.size
                onProgress?.invoke(done, total)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (part.size == 1) {
                    if (inputs.size == 1 || out.isEmpty()) throw e
                    done++
                    onProgress?.invoke(done, total)
                } else {
                    // Retry each chapter individually so one oversized/bad response doesn't drop the whole batch.
                    for (single in part) {
                        try {
                            writeBatch(client, listOf(single), lang, order, saveCodex, syncGlossary, out)
                        } catch (inner: CancellationException) {
                            throw inner
                        } catch (inner: Exception) {
                            if (out.isEmpty() && single == part.last()) throw inner
                        }
                        done++
                        onProgress?.invoke(done, total)
                    }
                }
            }
        }
        return out
    }

    private suspend fun writeBatch(
        client: LlmClient,
        part: List<Pair<Chapter, String>>,
        lang: String,
        order: Map<String, Int>,
        saveCodex: Boolean,
        syncGlossary: Boolean,
        out: MutableMap<String, String>,
    ) {
        val answer = client.chat(
            digestSystemPrompt(lang),
            digestUserPrompt(part.mapIndexed { i, (_, t) -> (i + 1).toString() to t }),
            maxTokens = NOTES_TOKENS * part.size + 250,
            feature = AiFeature.Notes,
        )
        val parsed = parseChapterNotes(answer.content)
        part.forEachIndexed { i, (ch, text) ->
            val chapterNotes = parsed[(i + 1).toString()] ?: return@forEachIndexed
            val digest = chapterNotes.summary?.trim()?.take(MAX_DIGEST_CHARS)?.takeIf { it.isNotEmpty() }
                ?: chapterNotes.structured?.toPlainDigest()?.take(MAX_DIGEST_CHARS)?.takeIf { it.isNotEmpty() }
                ?: return@forEachIndexed
            notes.save(
                chapterId = ch.id,
                lang = lang,
                model = client.config.cacheId,
                notes = chapterNotes.copy(summary = digest),
                order = order,
                digest = true,
                original = text,
                saveCodex = saveCodex,
                syncGlossary = syncGlossary,
            )
            out[ch.id] = digest
        }
    }

    /**
     * Synthesizes a structured AI recap from the indexed summaries of up to [lookbackChapters]
     * chapters before [current] plus the top-ranked main entities up to [current].
     * Missing chapter indexes in that window are indexed in compact batches first.
     */
    suspend fun recap(
        client: LlmClient,
        chapters: List<Chapter>,
        current: Chapter,
        lang: String,
        lookbackChapters: Int = DEFAULT_RECAP_CHAPTERS,
        saveCodex: Boolean = true,
        syncGlossary: Boolean = true,
        forceRefresh: Boolean = false,
        text: suspend (Chapter) -> List<String>?,
    ): RecapResult? {
        val ordered = chapters.inReadingOrder()
        val order = ordered.withIndex().associate { (i, c) -> c.id to i }
        val at = ordered.indexOfFirst { it.id == current.id }
        val window = lookbackChapters.coerceIn(1, 20)
        val before = if (at <= 0) emptyList() else ordered.subList((at - window).coerceAtLeast(0), at)
        if (before.isEmpty()) return null

        digests(client, before, lang, order, saveCodex, syncGlossary, text = text)
        val indexMap = storedIndexEntries(before.map { it.id }, lang)
        val chapterInputs = before.mapNotNull { ch ->
            indexMap[ch.id]?.let { entry -> chapterLabel(ch) to entry }
        }
        if (chapterInputs.isEmpty()) return null

        val codex = dao.codexOnce(sourceId, titleId)
            .filter { entryVisible(it.entry, order, at) }
            .map { e ->
                if (summaryVisible(e.entry, order, at)) e
                else e.copy(entry = e.entry.copy(summary = null))
            }
        val allFacts = dao.titleFacts(sourceId, titleId)
        val ranked = rankEntities(codex, allFacts, currentOrder = at)
        val mainEntities = topMainEntities(ranked, kinds = setOf("character", "group", "item"), limit = 8)

        val file = recapFile(
            current.id,
            window,
            lang,
            client.config.cacheId,
            chapterInputs.map { it.first to it.second.plainDigest },
            mainEntities.map { it.entry.entry.name to it.entry.entry.summary.orEmpty() },
        )
        if (!forceRefresh) {
            withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() }
                ?.let { RecapResult.decode(it) }
                ?.let { return it }
        }

        val answer = client.chat(
            recapSystemPrompt(lang),
            recapUserPrompt(chapterInputs, mainEntities, chapterLabel(current)),
            json = true,
            temperature = 0.3,
            maxTokens = RECAP_TOKENS,
            feature = AiFeature.Recap,
        )
        val parsed = parseRecapResult(answer.content, chapterInputs.size) ?: return null
        withContext(Dispatchers.IO) {
            runCatching {
                cacheDir.mkdirs()
                file.writeText(parsed.encode())
                cacheDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_CACHED_RECAPS)?.forEach { it.delete() }
            }
        }
        return parsed
    }

    private fun recapFile(
        chapterId: String,
        window: Int,
        lang: String,
        model: String,
        digests: List<Pair<String, String>>,
        entities: List<Pair<String, String>> = emptyList(),
    ): File {
        val md = MessageDigest.getInstance("SHA-256")
        listOf("v3", sourceId, titleId, chapterId, window.toString(), lang, model).forEach { md.update((it + "\u0000").toByteArray()) }
        digests.forEach { (c, d) -> md.update((c + "\u0001" + d + "\u0000").toByteArray()) }
        entities.forEach { (n, s) -> md.update((n + "\u0002" + s + "\u0000").toByteArray()) }
        return File(cacheDir, md.digest().joinToString("") { "%02x".format(it) } + ".json")
    }

    companion object {
        /** Default lookback window for AI recaps and indexing. */
        const val RECAP_CHAPTERS = 5
        const val DEFAULT_RECAP_CHAPTERS = 5
        private const val MAX_DIGEST_CHARS = 1_500

        /** Chapter text per digest request; a longer single chapter still goes alone. */
        internal const val BATCH_CHARS = 40_000

        private const val NOTES_TOKENS = 1_200
        private const val RECAP_TOKENS = 700
        private const val MAX_CACHED_RECAPS = 50
    }
}

internal data class IndexedChapterInput(
    val chapterId: String,
    val plainDigest: String,
    val structured: StructuredChapterIndex?,
)

private fun chapterLabel(c: Chapter): String = c.title.ifBlank { c.number?.let { "Chapter $it" } ?: c.id }

/** A chapter's text for its digest: whole when short, else its start and end around a "…". */
internal fun digestInput(paragraphs: List<String>, maxChars: Int = 24_000): String {
    val text = paragraphs.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    if (text.length <= maxChars) return text
    val head = maxChars * 2 / 3
    return text.take(head) + "\n…\n" + text.takeLast(maxChars - head)
}

/** Indices of texts of [lengths] in consecutive groups of at most [maxChars] each; a longer text goes alone. */
internal fun digestBatches(lengths: List<Int>, maxChars: Int): List<List<Int>> {
    val out = mutableListOf<List<Int>>()
    var current = mutableListOf<Int>()
    var size = 0
    lengths.forEachIndexed { i, len ->
        if (current.isNotEmpty() && size + len > maxChars) {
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

private fun langName(code: String): String = when (code.lowercase()) {
    "ru" -> "Russian"
    "en" -> "English"
    "uk" -> "Ukrainian"
    "es" -> "Spanish"
    "pt" -> "Portuguese"
    "de" -> "German"
    "fr" -> "French"
    else -> code
}

internal fun digestSystemPrompt(lang: String): String =
    "You index chapters of a novel for a reader who has already read them. For each chapter, by its id, extract: " +
        notesInstructions(
            langName(lang),
            "only key plot events, no filler",
        ) +
        " Each chapter's index uses only that chapter. Write display_name and text in ${langName(lang)}. " +
        "Answer with only this JSON object: {\"chapters\":[{\"id\":\"1\",\"key_points\":[],\"character_actions\":[],\"open_threads\":[],\"entities\":[],\"relations\":[]}]}"

internal fun digestUserPrompt(chapters: List<Pair<String, String>>): String = buildJsonObject {
    putJsonArray("chapters") { chapters.forEach { (id, text) -> addJsonObject { put("id", id); put("text", text) } } }
}.toString()

/** Story notes by chapter id from the model's answer. */
internal fun parseChapterNotes(text: String): Map<String, ChapterNotes> {
    val root = extractJsonObject(text)
    return (root["chapters"] as? JsonArray)?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        id to parseNotes(o)
    }?.toMap().orEmpty()
}

internal fun recapSystemPrompt(lang: String): String {
    val l = langName(lang)
    return "You help a reader catch up on a novel from indexed chapter summaries and main character profiles. " +
        "Write in $l, concisely and clearly, focusing ONLY on key plot developments, main character actions, and the current situation. " +
        "Use only what is given; never guess what happens next. " +
        "Answer with only this JSON object: " +
        "{\"key_points\":[\"3 to 5 short bullet strings\"],\"character_actions\":[{\"name\":\"Main character\",\"action\":\"what they did / current goal\"}],\"current_situation\":\"1 to 2 sentences on where the story stands now\"}"
}

internal fun recapUserPrompt(
    chapters: List<Pair<String, IndexedChapterInput>>,
    mainEntities: List<ScoredEntity>,
    currentChapter: String,
): String = buildJsonObject {
    if (mainEntities.isNotEmpty()) {
        putJsonArray("main_entities") {
            mainEntities.forEach { s ->
                addJsonObject {
                    put("name", s.entry.entry.displayName ?: s.entry.entry.name)
                    put("kind", s.entry.entry.kind)
                    s.entry.entry.summary?.take(220)?.let { put("known_role", it) }
                }
            }
        }
    }
    putJsonArray("recent_chapters") {
        chapters.forEach { (label, input) ->
            addJsonObject {
                put("chapter", label)
                val st = input.structured
                if (st != null && !st.isEmpty) {
                    if (st.keyPoints.isNotEmpty()) {
                        putJsonArray("key_points") { st.keyPoints.forEach { add(JsonPrimitive(it)) } }
                    }
                    if (st.characterActions.isNotEmpty()) {
                        putJsonArray("character_actions") {
                            st.characterActions.forEach { a -> addJsonObject { put("name", a.name); put("action", a.action) } }
                        }
                    }
                    if (st.openThreads.isNotEmpty()) {
                        putJsonArray("open_threads") { st.openThreads.forEach { add(JsonPrimitive(it)) } }
                    }
                } else {
                    put("summary", input.plainDigest)
                }
            }
        }
    }
    put("next_chapter", currentChapter)
}.toString()

internal fun parseRecapResult(text: String, chaptersCovered: Int): RecapResult? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val obj = runCatching { extractJsonObject(trimmed) }.getOrNull()
    if (obj != null) {
        val keyPoints = (obj["key_points"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()
        val actions = (obj["character_actions"] as? JsonArray)?.mapNotNull { el ->
            val a = el as? JsonObject ?: return@mapNotNull null
            val name = (a["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val action = (a["action"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            CharacterAction(name, action)
        }.orEmpty()
        val situation = (obj["current_situation"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (keyPoints.isNotEmpty() || actions.isNotEmpty() || situation.isNotEmpty()) {
            return RecapResult(keyPoints, actions, situation, chaptersCovered)
        }
    }
    return RecapResult(chaptersCovered = chaptersCovered, rawText = trimmed)
}
