package com.lume.app.domain

import java.util.Locale

/**
 * Helpers for saving words from the novel reader: a rough plain form of a word, the sentence it
 * stands in, and export files Anki (and spreadsheets) can import.
 */
object WordStudy {
    /**
     * A rough dictionary form by suffix stripping: good enough to group "swords" with "sword" or
     * "мечами" with "меч". Not a real lemmatiser; unknown languages only get lower case.
     */
    fun lemma(word: String, lang: String?): String {
        val w = word.trim().lowercase(Locale.ROOT).removeSuffix("'s").removeSuffix("’s")
        return when {
            w.any { it in 'а'..'я' || it == 'ё' } -> russian(w)
            lang == null || lang == "en" || w.all { it in 'a'..'z' || it == '-' || it == '\'' } -> english(w)
            else -> w
        }
    }

    private val vowels = setOf('a', 'e', 'i', 'o', 'u')

    private fun english(w: String): String {
        if (w.length <= 3) return w
        return when {
            w.endsWith("ies") && w.length > 4 -> w.dropLast(3) + "y"
            w.endsWith("ied") && w.length > 4 -> w.dropLast(3) + "y"
            w.endsWith("sses") -> w.dropLast(2)
            w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") || w.endsWith("zes") -> w.dropLast(2)
            w.endsWith("ing") && w.length > 5 -> undouble(w.dropLast(3))
            w.endsWith("ed") && w.length > 4 -> undouble(w.dropLast(2))
            w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") -> w.dropLast(1)
            else -> w
        }
    }

    /** "runn" → "run", "stopp" → "stop"; "fall" and "kiss" keep their pair. */
    private fun undouble(stem: String): String {
        if (stem.length < 3) return stem
        val last = stem.last()
        return if (last == stem[stem.length - 2] && last !in vowels && last !in "lsz") stem.dropLast(1) else stem
    }

    private val russianEndings = listOf(
        "иями", "ями", "ами", "ого", "его", "ому", "ему", "ыми", "ими", "ешь", "ете", "ить", "ать", "ять",
        "ая", "яя", "ое", "ее", "ые", "ие", "ый", "ий", "ой", "ую", "юю", "ах", "ях", "ов", "ев", "ей", "ом",
        "ем", "ам", "ям", "ию", "ия", "ть", "ла", "ли", "ло",
        "а", "я", "ы", "и", "у", "ю", "е", "о", "ь", "й",
    )

    private fun russian(w: String): String {
        val base = w.replace('ё', 'е').removeSuffix("ся").removeSuffix("сь")
        val ending = russianEndings.firstOrNull { base.endsWith(it) && base.length - it.length >= 3 } ?: return base
        return base.dropLast(ending.length)
    }

    private val sentenceEnd = Regex("""[.!?…]+["»”’)]*\s+|\n+""")

    /** The sentence of [text] around [offset], trimmed and at most [max] characters. */
    fun sentenceAt(text: String, offset: Int, max: Int = 400): String {
        if (text.isEmpty()) return ""
        val at = offset.coerceIn(0, text.length - 1)
        var start = 0
        var end = text.length
        for (m in sentenceEnd.findAll(text)) {
            if (m.range.last < at) start = m.range.last + 1 else if (m.range.first >= at) {
                end = m.range.first + m.value.trimEnd().length
                break
            }
        }
        val s = text.substring(start, end).trim()
        if (s.length <= max) return s
        // Too long (no punctuation): a window around the word.
        val from = (at - start - max / 2).coerceIn(0, s.length - max)
        return "…" + s.substring(from, from + max).trim() + "…"
    }

    /** One exported word. */
    data class Card(val word: String, val translation: String?, val sentence: String, val title: String)

    /**
     * Tab-separated, one card per line: word, translation, sentence (word in bold), title. Anki
     * reads it with "Import file"; the header lines set the separator and allow the HTML.
     */
    fun tsv(cards: List<Card>): String = buildString {
        append("#separator:tab\n#html:true\n#columns:Word\tTranslation\tSentence\tTitle\n")
        cards.forEach { c ->
            append(listOf(c.word, c.translation.orEmpty(), boldWord(c.sentence, c.word), c.title).joinToString("\t") { tsvField(it) })
            append('\n')
        }
    }

    /** Comma-separated with a header row, for spreadsheets. */
    fun csv(cards: List<Card>): String = buildString {
        append("word,translation,sentence,title\n")
        cards.forEach { c ->
            append(listOf(c.word, c.translation.orEmpty(), c.sentence, c.title).joinToString(",") { csvField(it) })
            append("\r\n")
        }
    }

    private fun tsvField(s: String) = s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')

    private fun csvField(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** [sentence] with the first [word] (any case) in `<b>`; other markup characters escaped. */
    internal fun boldWord(sentence: String, word: String): String {
        val i = if (word.isBlank()) -1 else sentence.indexOf(word, ignoreCase = true)
        if (i < 0) return escape(sentence)
        return escape(sentence.substring(0, i)) + "<b>" + escape(sentence.substring(i, i + word.length)) + "</b>" +
            escape(sentence.substring(i + word.length))
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
