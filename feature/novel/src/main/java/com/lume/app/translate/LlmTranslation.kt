package com.lume.app.translate

import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.llm.AiFeature
import com.lume.app.llm.LlmClient
import com.lume.app.llm.baseName
import com.lume.app.llm.extractJsonObject
import com.lume.app.llm.isBaseName
import com.lume.app.llm.nameKey
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.jsoup.Jsoup
import java.io.IOException

/** Whether [LlmProvider] translates between languages or edits/polishes text in its current language. */
enum class LlmTaskMode { Translate, Polish }

/** A name or term the model rendered that the glossary doesn't have yet. */
data class SuggestedTerm(val source: String, val target: String, val kind: String?)

/**
 * Translates or polishes a chapter with a chat model through [client].
 *
 * Design goals:
 * - Prompt caching: static instructions, title [style], the prioritized core [glossary], and
 *   (in [LlmTaskMode.Polish]) top [codexCharacters] sit in the system prompt so repeated chunks
 *   & chapters reuse cached prefix tokens.
 * - Natural inflections: LLMs receive clean text (`<b>`/`<i>` only, no `<span data-g>` wrappers)
 *   and their grammatical inflections are preserved rather than overwritten.
 * - Low latency & cost: compact `[N]` block format instead of bloated JSON escaping, partial
 *   truncation recovery (only missing/cut blocks are retried), and no heavy codex-notes
 *   piggybacking.
 */
class LlmProvider(
    private val client: LlmClient,
    glossary: List<GlossaryTermEntity>,
    knownSources: Collection<String>,
    private val style: String?,
    private val extractTerms: Boolean = true,
    initialPrevious: List<String> = emptyList(),
    chunkParagraphs: Int = 0,
    private val mode: LlmTaskMode = LlmTaskMode.Translate,
    private val codexCharacters: List<String> = emptyList(),
    private val onTerms: suspend (List<SuggestedTerm>) -> Unit = {},
) : TranslationProvider {
    private val isPolish: Boolean = mode == LlmTaskMode.Polish
    private val effectiveExtractTerms: Boolean = extractTerms && !isPolish
    private val feature: AiFeature = if (isPolish) AiFeature.Polish else AiFeature.Translation
    private val temperature: Double = if (isPolish) POLISH_TEMPERATURE else TRANSLATE_TEMPERATURE

    // The style note and mode shape the whole text, so another note or mode is another cache entry.
    override val cacheId: String = "llm:${client.config.cacheId}:p$PROMPT_VERSION" +
        (if (isPolish) ":polish" else "") +
        (style?.trim()?.takeIf { it.isNotEmpty() }?.let { ":s" + it.hashCode().toUInt().toString(16) } ?: "")
    override val glossaryInCacheKey: Boolean = false
    override val usesGlossaryMarks: Boolean = false

    override val wholeChapter: Boolean = chunkParagraphs <= 0
    override val maxParagraphsPerRun: Int = chunkParagraphs.coerceAtLeast(0)

    // Fallback char budgets when not using whole-chapter or explicit paragraph chunking.
    override val firstRunChars: Int = 1_800
    override val runChars: Int = 10_000

    private val terms = glossary.map { SuggestedTerm(it.source, it.target, it.kind) }.toMutableList()
    private val coreGlossary = terms.take(CORE_GLOSSARY_LIMIT)
    private val coreKeys = coreGlossary.map { nameKey(it.source) }.toSet()
    private val known = (knownSources + glossary.map { it.source }).map(::nameKey).toMutableSet()
    private val previous = ArrayDeque<String>().apply {
        initialPrevious.takeLast(PREVIOUS_PARAGRAPHS).forEach { addLast(it.take(PREVIOUS_CHARS)) }
    }
    private val lock = Mutex()

    /** The service and model. */
    val model: String get() = client.config.cacheId

    /** Last few translated or polished paragraphs (plain text), for cross-chapter continuity. */
    fun lastTranslated(): List<String> = previous.toList()

    private fun buildSystemPrompt(from: String, to: String, includeTerms: Boolean): String =
        if (isPolish) {
            polishSystemPrompt(to, style, coreGlossary, codexCharacters)
        } else {
            systemPrompt(from, to, style, coreGlossary, extractTerms = includeTerms)
        }

    /** Translates or polishes a single chapter title string, reusing the cached system prompt prefix. */
    suspend fun translateTitle(from: String, to: String, title: String): String? = lock.withLock {
        val clean = title.trim()
        if (clean.isEmpty()) return@withLock null
        val answer = client.chat(
            buildSystemPrompt(from, to, includeTerms = false),
            userPrompt(listOf(0 to clean), extraGlossaryFor(clean), previous.toList(), polish = isPolish),
            json = false,
            temperature = temperature,
            maxTokens = 250,
            feature = feature,
        )
        val parsed = parseLlmTranslation(answer.content)
        parsed.paragraphs[0]?.let(::plain)?.takeIf { it.isNotBlank() }
    }

    override suspend fun translate(from: String, to: String, html: List<String>): List<String> = lock.withLock {
        val out = arrayOfNulls<String>(html.size)
        request(from, to, html.indices.toList(), html, out, retried = false)
        out.map { it ?: throw IOException("The AI answer missed a paragraph") }.also { remember(it) }
    }

    /** Extra glossary entries (outside [coreGlossary]) that actually appear in this chunk. */
    private fun extraGlossaryFor(plainText: String): List<SuggestedTerm> =
        terms.filter { nameKey(it.source) !in coreKeys && containsWord(plainText, it.source) }

    /** Translates or polishes the paragraphs [ids] of [html] into [out]; recovers completed blocks on truncation. */
    private suspend fun request(from: String, to: String, ids: List<Int>, html: List<String>, out: Array<String?>, retried: Boolean) {
        val parts = ids.map { html[it] }
        val plainText = parts.joinToString("\n") { plain(it) }
        val answer = client.chat(
            buildSystemPrompt(from, to, includeTerms = effectiveExtractTerms),
            userPrompt(ids.map { it to html[it] }, extraGlossaryFor(plainText), previous.toList(), polish = isPolish),
            json = false,
            temperature = temperature,
            maxTokens = answerTokens(parts.sumOf { it.length }, from, to),
            feature = feature,
        )
        if (answer.truncated) {
            // Recover completed blocks before the cut-off point instead of throwing away the whole chunk.
            val idSet = ids.toSet()
            val partial = parseDelimitedBlocks(answer.content, dropLastBlock = true, allowedIds = idSet)
            for ((id, text) in partial.paragraphs) {
                if (id in idSet && text.isNotBlank()) out[id] = text
            }
            if (effectiveExtractTerms && partial.terms.isNotEmpty()) intake(partial.terms, plainText)
            val remaining = ids.filter { out[it] == null }
            if (remaining.size < ids.size && remaining.isNotEmpty()) {
                request(from, to, remaining, html, out, retried)
                return
            }
            if (ids.size == 1) throw IOException("The paragraph is too long for this model's answer limit")
            request(from, to, ids.take(ids.size / 2), html, out, retried)
            request(from, to, ids.drop(ids.size / 2), html, out, retried)
            return
        }
        val idSet = ids.toSet()
        val parsed = parseLlmTranslation(answer.content, allowedIds = idSet)
        for ((id, text) in parsed.paragraphs) if (id in idSet && text.isNotBlank()) out[id] = text
        if (effectiveExtractTerms) intake(parsed.terms, plainText)
        val missing = ids.filter { out[it] == null }
        if (missing.isEmpty()) return
        if (retried) throw IOException("The AI answered ${ids.size - missing.size} of ${ids.size} paragraphs")
        request(from, to, missing, html, out, retried = true)
    }

    private suspend fun intake(found: List<SuggestedTerm>, original: String) {
        val accepted = filterSuggestions(found, original, known)
        if (accepted.isEmpty()) return
        accepted.forEach { known += nameKey(it.source) }
        terms += accepted
        onTerms(accepted)
    }

    private fun remember(translated: List<String>) {
        for (t in translated.takeLast(PREVIOUS_PARAGRAPHS)) {
            previous.addLast(plain(t).take(PREVIOUS_CHARS))
            while (previous.size > PREVIOUS_PARAGRAPHS) previous.removeFirst()
        }
    }

    companion object {
        /**
         * Version 3: natural literary localization guidance (no calques/transliteration of epithets)
         * and base-form Russian glossary terms.
         */
        const val PROMPT_VERSION = 3
        private const val TRANSLATE_TEMPERATURE = 0.3
        private const val POLISH_TEMPERATURE = 0.2
        private const val PREVIOUS_PARAGRAPHS = 3
        private const val PREVIOUS_CHARS = 400
        private const val CORE_GLOSSARY_LIMIT = 60
        internal const val CODEX_CHARACTERS_LIMIT = 15
        internal const val CODEX_SUMMARY_CHARS = 120
    }
}

/**
 * Sensible output token cap for [inputChars] of HTML from [from] to [to], scaled for script
 * expansion and clamped within common model output limits (`1200..16000`).
 */
internal fun answerTokens(inputChars: Int, from: String = "en", to: String = "ru"): Int {
    val expansion = when {
        from.equals(to, ignoreCase = true) -> 1.15f
        from.lowercase() in setOf("zh", "ja", "ko") -> 2.4f
        to.lowercase() in setOf("ru", "uk", "de", "fr", "es") -> 1.35f
        else -> 1.2f
    }
    val estimated = ((inputChars * expansion) / 2.2f).toInt() + 500
    return estimated.coerceIn(1_200, 16_000)
}

private fun plain(html: String): String = Jsoup.parseBodyFragment(html).text()

private fun promptLanguageName(code: String): String = when (code.lowercase()) {
    "en" -> "English"
    "ru" -> "Russian"
    "uk" -> "Ukrainian"
    "zh" -> "Chinese"
    "ja" -> "Japanese"
    "ko" -> "Korean"
    "es" -> "Spanish"
    "pt" -> "Portuguese"
    "de" -> "German"
    "fr" -> "French"
    else -> code
}

internal fun systemPrompt(
    from: String,
    to: String,
    style: String?,
    coreGlossary: List<SuggestedTerm> = emptyList(),
    extractTerms: Boolean = true,
): String = buildString {
    val targetLang = promptLanguageName(to)
    append("You are an expert literary translator of web novels from ${promptLanguageName(from)} into $targetLang.\n")
    append("Produce natural, idiomatic, expressive $targetLang prose that preserves meaning, tone, pacing, dialogue voice, and character nuance.\n")
    append("Rules:\n")
    append("- Each input paragraph begins with `[id]`. Return one translated paragraph per id in the exact format `[id] translated text`.\n")
    append("- Never merge, split, skip, summarize, or add paragraphs or commentary.\n")
    append("- Keep inline `<b>` and `<i>` tags around the corresponding translated phrases.\n")
    append("- Use glossary renderings consistently, inflecting names/terms grammatically where $targetLang requires it.\n")
    append("- Avoid literal word-for-word calques and awkward transliterations of common adjectives or nouns; translate descriptive epithets, titles, skills, artifacts, and creatures by meaning into natural $targetLang unless the glossary specifies otherwise.\n")
    if (to.equals("ru", ignoreCase = true)) {
        append("- For Russian: write smooth, natural literary Russian customary for Russian web-novel/ranobe translations. Avoid anglicisms, stiff calques, and bureaucratic phrasing; render evocative epithets by sense rather than transliterating (e.g. 'abyssal' -> «глубинный» / «из Бездны», not «абиссальный»; 'void' -> «пустота» / «небытие», not «войд»). Keep personal names cleanly transliterated, use natural Russian word order and lively verbs.\n")
    }
    if (extractTerms) {
        val baseHint = if (to.equals("ru", ignoreCase = true)) {
            "base nominative singular form without honorifics/possessives or case inflections"
        } else {
            "base form without honorifics/possessives"
        }
        append("- If new proper names or key terms (not already in the glossary) appear in these paragraphs, append a trailing `[TERMS]` section with one line per term: `Original = Translation | kind` where kind is character, group, item, place, or term ($baseHint). Omit `[TERMS]` if none.\n")
    }
    if (!style.isNullOrBlank()) append("Style guide: ${style.trim()}\n")
    if (coreGlossary.isNotEmpty()) {
        append("Glossary:\n")
        coreGlossary.forEach { t ->
            append("- ${t.source} -> ${t.target}")
            if (!t.kind.isNullOrBlank()) append(" (${t.kind})")
            append('\n')
        }
    }
}

/** System prompt for same-language literary editing / MTL cleanup in [lang]. */
internal fun polishSystemPrompt(
    lang: String,
    style: String?,
    coreGlossary: List<SuggestedTerm> = emptyList(),
    codexCharacters: List<String> = emptyList(),
): String = buildString {
    val langName = promptLanguageName(lang)
    append("You are an expert literary editor of web novels and light novels in $langName.\n")
    append("Your task is to polish and repair rough or machine-translated $langName prose so it reads smoothly, naturally, and idiomatically while staying strictly faithful to the text.\n")
    append("Rules:\n")
    append("- Keep the text in $langName. Never translate into another language.\n")
    append("- Each input paragraph begins with `[id]`. Return one edited paragraph per id in the exact format `[id] edited text`.\n")
    append("- Never merge, split, skip, summarize, omit plot details, or add invented facts or commentary.\n")
    append("- Keep inline `<b>` and `<i>` tags around the corresponding phrases.\n")
    append("- Fix grammar, word endings, gender/number/case agreement, confused pronouns, literal calques, unnatural word order, awkward phrasing, punctuation, and broken dialogue formatting.\n")
    append("- Preserve meaning, tone, pacing, character voice, and every factual detail. If a paragraph is already natural and error-free, keep it unchanged or make only minimal fixes.\n")
    append("- Use glossary replacements consistently, inflecting names and terms grammatically where $langName requires it.\n")
    if (lang.equals("ru", ignoreCase = true)) {
        append("- For Russian: fix typical machine-translation errors — broken case endings, mismatched grammatical gender/number, confused pronouns («он»/«она»/«они»), clumsy anglicisms/calques, stiff bureaucratic phrasing, and unnatural word order. Keep personal names cleanly declined and consistent, and format dialogue naturally for Russian fiction.\n")
    }
    if (!style.isNullOrBlank()) append("Style guide: ${style.trim()}\n")
    if (codexCharacters.isNotEmpty()) {
        append("Known characters (for consistent names, gender, and relationships):\n")
        codexCharacters.forEach { append("- ").append(it).append('\n') }
    }
    if (coreGlossary.isNotEmpty()) {
        append("Glossary (preferred spellings / replacements):\n")
        coreGlossary.forEach { t ->
            append("- ${t.source} -> ${t.target}")
            if (!t.kind.isNullOrBlank()) append(" (${t.kind})")
            append('\n')
        }
    }
}

/**
 * Formats the top spoiler-safe character entries from the title's codex into concise lines
 * (`Name: short description`) for the cached polish system prompt so gender and names stay consistent.
 */
internal fun codexCharacterLines(codex: List<CodexEntryWithAliases>): List<String> =
    codex.asSequence()
        .filter { it.entry.kind.equals("character", ignoreCase = true) }
        .sortedByDescending { it.entry.importanceScore }
        .take(LlmProvider.CODEX_CHARACTERS_LIMIT)
        .mapNotNull { item ->
            val name = item.entry.name.trim()
            if (name.isEmpty()) return@mapNotNull null
            val desc = (item.entry.note?.trim()?.takeIf { it.isNotEmpty() }
                ?: item.entry.summary?.trim()?.takeIf { it.isNotEmpty() })
                ?.replace(Regex("\\s+"), " ")
                ?.take(LlmProvider.CODEX_SUMMARY_CHARS)
            if (desc != null) "$name: $desc" else name
        }
        .toList()

/** User prompt carrying optional [extraGlossary], rolling [previous] context, and `[id]` paragraphs. */
internal fun userPrompt(
    paragraphs: List<Pair<Int, String>>,
    extraGlossary: List<SuggestedTerm> = emptyList(),
    previous: List<String> = emptyList(),
    polish: Boolean = false,
): String = buildString {
    if (extraGlossary.isNotEmpty()) {
        append("Additional glossary:\n")
        extraGlossary.forEach { t -> append("- ${t.source} -> ${t.target}\n") }
        append('\n')
    }
    if (previous.isNotEmpty()) {
        val label = if (polish) {
            "Previous context (for tone, gender & pronouns, do not rewrite):"
        } else {
            "Previous context (for tone & pronouns, do not re-translate):"
        }
        append(label).append('\n')
        previous.forEach { append("> ").append(it).append('\n') }
        append('\n')
    }
    paragraphs.forEach { (id, html) ->
        append('[').append(id).append("] ").append(html).append('\n')
    }
}.trimEnd()

/** Legacy JSON prompt helper kept only for any callers constructing JSON glossary maps. */
internal fun userPromptJson(paragraphs: List<Pair<Int, String>>, glossary: Map<Int, SuggestedTerm>, previous: List<String>): String = buildJsonObject {
    if (glossary.isNotEmpty()) {
        putJsonObject("glossary") {
            glossary.forEach { (n, t) -> putJsonArray(n.toString()) { add(t.source); add(t.target) } }
        }
    }
    if (previous.isNotEmpty()) putJsonArray("previous_translated") { previous.forEach { add(JsonPrimitive(it)) } }
    putJsonArray("paragraphs") {
        paragraphs.forEach { (id, html) -> addJsonObject { put("id", id); put("html", html) } }
    }
}.toString()

/** What the model answered: translated paragraphs by id and the new terms it listed. */
internal data class LlmTranslation(val paragraphs: Map<Int, String>, val terms: List<SuggestedTerm>)

private val BLOCK_HEADER = Regex("""^\[(\d+)]\s*(.*)$""")
private val TERMS_HEADER = Regex("""^\[TERMS]\s*$""", RegexOption.IGNORE_CASE)
private val TERM_SPLITTERS = listOf(" = ", "=", " → ", "→", " -> ", "->")

internal fun parseLlmTranslation(text: String, allowedIds: Set<Int>? = null): LlmTranslation {
    val trimmed = stripCodeFence(text)
    // Support JSON responses if a model fell back to JSON.
    if (trimmed.startsWith("{")) {
        runCatching { return parseJsonTranslation(trimmed) }
    }
    val parsed = parseDelimitedBlocks(trimmed, dropLastBlock = false, allowedIds = allowedIds)
    if (parsed.paragraphs.isEmpty()) throw IOException("The AI answer had no paragraphs")
    return parsed
}

internal fun parseDelimitedBlocks(text: String, dropLastBlock: Boolean, allowedIds: Set<Int>? = null): LlmTranslation {
    val cleaned = stripCodeFence(text)
    val paragraphs = LinkedHashMap<Int, String>()
    val terms = mutableListOf<SuggestedTerm>()
    var currentId: Int? = null
    val currentBuf = StringBuilder()
    var inTerms = false

    fun flushBlock() {
        val id = currentId ?: return
        val content = currentBuf.toString().trim()
        if (content.isNotEmpty()) paragraphs[id] = content
        currentId = null
        currentBuf.clear()
    }

    for (rawLine in cleaned.lines()) {
        val line = rawLine.trimEnd()
        if (TERMS_HEADER.matches(line.trim())) {
            flushBlock()
            inTerms = true
            continue
        }
        if (inTerms) {
            parseTermLine(line)?.let(terms::add)
            continue
        }
        val match = BLOCK_HEADER.matchEntire(line.trimStart())
        val parsedId = match?.groupValues?.get(1)?.toIntOrNull()
        val isExpectedHeader = match != null && parsedId != null &&
            (allowedIds == null || (parsedId in allowedIds && parsedId !in paragraphs && parsedId != currentId))
        if (isExpectedHeader) {
            flushBlock()
            currentId = parsedId
            currentBuf.append(match!!.groupValues[2])
        } else if (currentId != null) {
            if (currentBuf.isNotEmpty()) currentBuf.append('\n')
            currentBuf.append(line)
        }
    }
    if (!dropLastBlock) flushBlock() else currentBuf.clear()
    return LlmTranslation(paragraphs, terms)
}

private fun parseTermLine(raw: String): SuggestedTerm? {
    val line = raw.trim().removePrefix("-").removePrefix("*").trim()
    if (line.isEmpty()) return null
    val (body, kind) = line.lastIndexOf('|').let { pipe ->
        if (pipe > 0) line.substring(0, pipe).trim() to line.substring(pipe + 1).trim().ifEmpty { null }
        else line to null
    }
    val split = TERM_SPLITTERS.mapNotNull { s -> body.indexOf(s).takeIf { it > 0 }?.let { it to s } }.minByOrNull { it.first }
        ?: return null
    val source = body.substring(0, split.first).trim()
    val target = body.substring(split.first + split.second.length).trim()
    if (source.isEmpty() || target.isEmpty()) return null
    return SuggestedTerm(source, target, kind)
}

private fun parseJsonTranslation(text: String): LlmTranslation {
    val root = extractJsonObject(text)
    val paragraphs = (root["paragraphs"] as? JsonArray)?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = (o["id"] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: return@mapNotNull null
        val html = (o["html"] as? JsonPrimitive)?.contentOrNull ?: (o["text"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        id to html
    }?.toMap() ?: throw IOException("The AI answer had no paragraphs")
    val terms = (root["terms"] as? JsonArray)?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val source = (o["source"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val target = (o["target"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        SuggestedTerm(source, target, (o["kind"] as? JsonPrimitive)?.contentOrNull)
    }.orEmpty()
    return LlmTranslation(paragraphs, terms)
}

private fun stripCodeFence(text: String): String {
    val trimmed = text.trim()
    val fenced = Regex("^```(?:[a-zA-Z0-9_-]+)?\\s*([\\s\\S]*?)```$").find(trimmed)?.groupValues?.get(1)
    return (fenced ?: trimmed).trim()
}

private val SUGGESTION_KINDS = setOf("character", "place", "group", "item", "term")
private const val MAX_TERM_LENGTH = 60
private const val MAX_TERMS_PER_PART = 20

/**
 * The proposals worth keeping: both sides filled and different, not too long, a name (starts
 * with a capital letter or is CJK), found as a whole word in [original], and whose [nameKey] is
 * not one of [known]. Each is taken in its base form ("Yu San A-san" → "Yu San A", the target
 * likewise), so forms of one name become one term; the base still matches inside the longer
 * forms. Kinds outside the codex kinds become null.
 */
internal fun filterSuggestions(found: List<SuggestedTerm>, original: String, known: Set<String>): List<SuggestedTerm> {
    val seen = HashSet<String>()
    return found.asSequence()
        .map { SuggestedTerm(it.source.trim(), it.target.trim(), it.kind?.trim()?.lowercase()?.takeIf { k -> k in SUGGESTION_KINDS }) }
        .map { t -> if (isBaseName(t.source)) t else t.copy(source = baseName(t.source), target = baseName(t.target)) }
        .filter { it.source.isNotEmpty() && it.target.isNotEmpty() && it.source.length <= MAX_TERM_LENGTH && it.target.length <= MAX_TERM_LENGTH }
        .filter { !it.source.equals(it.target, ignoreCase = false) }
        .filter { it.source.first().isUpperCase() || isCjkChar(it.source.first()) }
        .filter { nameKey(it.source) !in known }
        .filter { containsWord(original, it.source) }
        .filter { seen.add(nameKey(it.source)) }
        .take(MAX_TERMS_PER_PART)
        .toList()
}

private fun isCjkChar(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> true
    else -> false
}

private fun containsWord(text: String, term: String): Boolean =
    if (isCjkChar(term.first())) text.contains(term)
    else Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(term) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(text)
