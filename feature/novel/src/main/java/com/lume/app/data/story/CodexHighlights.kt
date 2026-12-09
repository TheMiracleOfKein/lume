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
 * inside a chapter's text in a single regex pass. Longest spellings win; non-CJK names of 4+
 * letters allow short grammatical endings (e.g. Russian case inflections).
 */
class CodexMatcher(
    entries: List<CodexEntryWithAliases>,
    glossary: List<GlossaryTermEntity> = emptyList(),
) {
    private val exactToCanonical: Map<String, String>
    private val inflectedPrefixes: List<Pair<String, String>>
    private val regex: Regex?

    val isEmpty: Boolean get() = regex == null

    init {
        val pairs = LinkedHashMap<String, String>() // lowercase spelling -> canonical name
        fun addSpelling(raw: String?, canonical: String) {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return
            val minLen = if (s.any(::isCjkChar)) 1 else 2
            if (s.length < minLen) return
            pairs.putIfAbsent(s.lowercase(), canonical)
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
                val srcKey = g.source.trim().lowercase()
                val tgtKey = g.target.trim().lowercase()
                val canonical = pairs[srcKey] ?: pairs[tgtKey] ?: continue
                addSpelling(g.source, canonical)
                addSpelling(g.target, canonical)
            }
        }

        exactToCanonical = pairs
        val sortedSpellings = pairs.keys.sortedByDescending { it.length }
        inflectedPrefixes = sortedSpellings
            .filter { it.length >= INFLECT_MIN_LEN && it.none(::isCjkChar) }
            .map { it to pairs.getValue(it) }

        if (sortedSpellings.isEmpty()) {
            regex = null
        } else {
            val cjkTerms = mutableListOf<String>()
            val wordTerms = mutableListOf<String>()
            for (s in sortedSpellings) {
                if (s.any(::isCjkChar)) {
                    cjkTerms += Regex.escape(s)
                } else {
                    val escaped = Regex.escape(s)
                    wordTerms += if (s.length >= INFLECT_MIN_LEN) "$escaped\\p{L}{0,3}" else escaped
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
            regex = Regex(parts.joinToString("|"), RegexOption.IGNORE_CASE)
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
        val lower = matched.lowercase()
        exactToCanonical[lower]?.let { return it }
        // Strip up to 3 trailing letters to match the inflected base spelling.
        for (trim in 1..3) {
            if (lower.length - trim < INFLECT_MIN_LEN) break
            exactToCanonical[lower.substring(0, lower.length - trim)]?.let { return it }
        }
        return inflectedPrefixes.firstOrNull { (prefix, _) -> lower.startsWith(prefix) }?.second
    }

    private companion object {
        const val INFLECT_MIN_LEN = 4
    }
}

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
