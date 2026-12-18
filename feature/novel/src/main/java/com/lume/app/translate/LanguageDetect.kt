package com.lume.app.translate

import com.lume.app.data.novel.NovelBlock
import com.lume.app.data.novel.plainText

/**
 * Lightweight script-based language guess from chapter [blocks] (first ~3,000 letters), used
 * mainly for imported local EPUB/TXT books whose source manifest only reports `"local"`.
 * Returns an ISO 639-1 code (`"ru"`, `"ja"`, `"ko"`, `"zh"`, `"en"`), or null when no letters exist.
 */
internal fun detectChapterLanguage(blocks: List<NovelBlock>): String? {
    var cyrillic = 0
    var latin = 0
    var kana = 0
    var hangul = 0
    var han = 0
    var total = 0

    outer@ for (block in blocks) {
        val text = when (block) {
            is NovelBlock.Paragraph -> block.spans.plainText
            is NovelBlock.Heading -> block.spans.plainText
            else -> continue
        }
        for (ch in text) {
            if (!ch.isLetter()) continue
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.CYRILLIC -> cyrillic++
                Character.UnicodeScript.LATIN -> latin++
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana++
                Character.UnicodeScript.HANGUL -> hangul++
                Character.UnicodeScript.HAN -> han++
                else -> Unit
            }
            total++
            if (total >= SAMPLE_LIMIT) break@outer
        }
    }

    if (total == 0) return null
    val cjk = kana + hangul + han
    return when {
        cyrillic >= latin && cyrillic >= cjk && cyrillic > 0 -> "ru"
        cjk >= latin && cjk > 0 -> when {
            kana > 0 && kana * 8 >= cjk -> "ja"
            hangul > 0 && hangul >= han -> "ko"
            else -> "zh"
        }
        latin > 0 -> "en"
        else -> null
    }
}

private const val SAMPLE_LIMIT = 3_000
