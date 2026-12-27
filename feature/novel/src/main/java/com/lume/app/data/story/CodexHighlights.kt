package com.lume.app.data.story

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.ui.screens.NovelPalette

/** One matched codex term in a text block: its inclusive character [range] and canonical codex [name]. */
data class CodexTermMatch(val range: IntRange, val name: String)

/**
 * Matches visible codex entries (names, display names, aliases, and linked glossary renderings)
 * inside a chapter's text in a single regex pass.
 *
 * - Longest spellings win.
 * - Multi-word Cyrillic phrases stem each inflectable word independently (handling Russian case,
 *   gender, and number inflections across adjectives and nouns, plus `е`/`ё` equivalence).
 * - Multi-word non-CJK phrases tolerate varying whitespace (` `, NBSP) and hyphens.
 * - Uses full Unicode case-insensitive matching (`(?iu)`).
 */
class CodexMatcher(
    entries: List<CodexEntryWithAliases>,
    glossary: List<GlossaryTermEntity> = emptyList(),
) {
    private val exactToCanonical: Map<String, String>
    private val bucketedMatchers: Map<String, List<Pair<Regex, String>>>
    private val termMatchers: List<Pair<Regex, String>>
    private val regex: Regex?

    val isEmpty: Boolean get() = regex == null

    init {
        val pairs = LinkedHashMap<String, String>() // normalized spelling -> canonical name
        fun addSpelling(raw: String?, canonical: String) {
            val norm = normalizeSpellingKey(raw.orEmpty())
            if (norm.isEmpty()) return
            val minLen = if (norm.any(::isCjkChar)) 1 else 2
            if (norm.length < minLen) return
            pairs.putIfAbsent(norm, canonical)
        }

        for (e in entries) {
            val canonical = e.entry.name.trim()
            if (canonical.isEmpty()) continue
            addSpelling(canonical, canonical)
            addSpelling(e.entry.displayName, canonical)
            for (a in e.aliases) addSpelling(a.alias, canonical)
        }

        // Link glossary source <-> target spellings so translated chapters highlight codex entries too.
        if (pairs.isNotEmpty() && glossary.isNotEmpty()) {
            for (g in glossary) {
                val srcKey = normalizeSpellingKey(g.source)
                val tgtKey = normalizeSpellingKey(g.target)
                val canonical = pairs[srcKey] ?: pairs[tgtKey] ?: continue
                addSpelling(g.source, canonical)
                addSpelling(g.target, canonical)
            }
        }

        exactToCanonical = pairs
        val sortedSpellings = pairs.keys.sortedByDescending { it.length }

        if (sortedSpellings.isEmpty()) {
            regex = null
            bucketedMatchers = emptyMap()
            termMatchers = emptyList()
        } else {
            val cjkTerms = mutableListOf<String>()
            val wordTerms = mutableListOf<String>()
            val fallbacks = mutableListOf<Pair<Regex, String>>()
            val buckets = HashMap<String, MutableList<Pair<Regex, String>>>()
            for (s in sortedSpellings) {
                val canonical = pairs.getValue(s)
                if (s.any(::isCjkChar)) {
                    cjkTerms += escapeRegexChars(s)
                } else {
                    val pattern = buildNonCjkPattern(s)
                    wordTerms += pattern
                    val matcher = Regex("(?iu)^(?:$pattern)$") to canonical
                    fallbacks += matcher
                    buckets.getOrPut(prefixBucket(s)) { mutableListOf() } += matcher
                }
            }
            val parts = buildList {
                if (wordTerms.isNotEmpty()) {
                    add("(?<![\\p{L}\\p{N}])(?:${wordTerms.joinToString("|")})(?![\\p{L}\\p{N}])")
                }
                if (cjkTerms.isNotEmpty()) {
                    add("(?:${cjkTerms.joinToString("|")})")
                }
            }
            regex = Regex("(?iu)" + parts.joinToString("|"))
            bucketedMatchers = buckets
            termMatchers = fallbacks
        }
    }

    /** Every non-overlapping codex mention in [text], in order. */
    fun findAll(text: String): List<CodexTermMatch> {
        val r = regex ?: return emptyList()
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<CodexTermMatch>()
        for (m in r.findAll(text)) {
            val canonical = resolveCanonical(m.value) ?: continue
            out += CodexTermMatch(m.range, canonical)
        }
        return out
    }

    /** The codex mention covering character [offset] in [text], or null if none. */
    fun matchAt(text: String, offset: Int): CodexTermMatch? {
        if (offset !in text.indices) return null
        return findAll(text).firstOrNull { offset in it.range }
    }

    private fun resolveCanonical(matched: String): String? {
        val norm = normalizeSpellingKey(matched)
        exactToCanonical[norm]?.let { return it }
        bucketedMatchers[prefixBucket(norm)]?.firstOrNull { (r, _) -> r.matches(matched) }?.let { return it.second }
        return termMatchers.firstOrNull { (r, _) -> r.matches(matched) }?.second
    }

    private companion object {
        fun prefixBucket(normalized: String): String = normalized.take(2)
        const val INFLECT_MIN_LEN = 4
        val TOKEN_SPLIT = Regex("""[\s\u00A0\u200B\-–—]+""")
        const val TOKEN_JOIN_PATTERN = """(?:[\s\u00A0\u200B]+|[-–—])"""

        val RU_ENDINGS_3 = listOf("ого", "его", "ому", "ему", "ыми", "ими", "ами", "ями", "оей", "ией", "иям", "иях")
        val RU_ENDINGS_2 = listOf(
            "ый", "ий", "ой", "ая", "яя", "ое", "ее", "ые", "ие",
            "ым", "им", "ом", "ем", "ую", "юю", "ей", "ам", "ям",
            "ах", "ях", "ов", "ев", "ия", "ию", "ии", "ья", "ье", "ью", "ьи",
        )
        val RU_ENDINGS_1 = listOf("а", "я", "о", "е", "у", "ю", "ы", "и", "ь", "й")

        fun normalizeSpellingKey(raw: String): String =
            raw.trim().lowercase().replace('ё', 'е').replace(TOKEN_SPLIT, " ").trim()

        fun buildNonCjkPattern(normalized: String): String {
            val tokens = normalized.split(' ').filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return escapeRegexChars(normalized)
            return tokens.mapIndexed { idx, tok ->
                if (tok.any(::isCyrillicChar)) {
                    cyrillicTokenPattern(tok, multiWord = tokens.size > 1)
                } else {
                    val escaped = escapeRegexChars(tok)
                    if (idx == tokens.lastIndex && tok.length >= INFLECT_MIN_LEN) "$escaped\\p{L}{0,3}" else escaped
                }
            }.joinToString(TOKEN_JOIN_PATTERN)
        }

        fun cyrillicTokenPattern(token: String, multiWord: Boolean): String {
            if (token.length >= 6) {
                for (end in RU_ENDINGS_3) {
                    if (token.endsWith(end)) {
                        return escapeWithYo(token.dropLast(3)) + "\\p{L}{0,4}"
                    }
                }
            }
            if (token.length >= 5) {
                for (end in RU_ENDINGS_2) {
                    if (token.endsWith(end)) {
                        return escapeWithYo(token.dropLast(2)) + "\\p{L}{0,4}"
                    }
                }
            }
            if (token.length >= 4) {
                for (end in RU_ENDINGS_1) {
                    if (token.endsWith(end)) {
                        return escapeWithYo(token.dropLast(1)) + "\\p{L}{0,3}"
                    }
                }
                return escapeWithYo(token) + "\\p{L}{0,3}"
            }
            if (multiWord && token.length == 3) {
                return escapeWithYo(token) + "\\p{L}{0,2}"
            }
            return escapeWithYo(token)
        }

        fun escapeWithYo(s: String): String = buildString(s.length + 8) {
            for (c in s) {
                when (c) {
                    'е', 'ё' -> append("[её]")
                    '\\', '.', '+', '*', '?', '^', '$', '(', ')', '[', ']', '{', '}', '|' -> {
                        append('\\')
                        append(c)
                    }
                    else -> append(c)
                }
            }
        }

        fun escapeRegexChars(s: String): String = buildString(s.length + 4) {
            for (c in s) {
                when (c) {
                    '\\', '.', '+', '*', '?', '^', '$', '(', ')', '[', ']', '{', '}', '|' -> {
                        append('\\')
                        append(c)
                    }
                    else -> append(c)
                }
            }
        }
    }
}

private fun isCyrillicChar(c: Char): Boolean =
    Character.UnicodeScript.of(c.code) == Character.UnicodeScript.CYRILLIC

private fun isCjkChar(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL,
    -> true
    else -> false
}

/**
 * Applies a subtle, unobtrusive highlight to codex terms in this [AnnotatedString].
 * Only adds background tint and slight color shift, so text layout and pagination are unaffected.
 */
internal fun AnnotatedString.withCodexHighlights(
    matcher: CodexMatcher?,
    palette: NovelPalette,
): AnnotatedString {
    if (matcher == null || matcher.isEmpty || text.isEmpty()) return this
    val matches = matcher.findAll(text)
    if (matches.isEmpty()) return this
    val style = SpanStyle(
        color = lerp(palette.text, palette.accent, 0.16f),
        background = palette.accent.copy(alpha = if (palette.dark) 0.11f else 0.08f),
    )
    return buildAnnotatedString {
        append(this@withCodexHighlights)
        for (m in matches) {
            val start = m.range.first.coerceIn(0, text.length)
            val end = (m.range.last + 1).coerceIn(start, text.length)
            if (end > start) addStyle(style, start, end)
        }
    }
}
