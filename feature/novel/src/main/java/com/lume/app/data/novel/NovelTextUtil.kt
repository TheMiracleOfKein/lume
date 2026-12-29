package com.lume.app.data.novel

/** True when [this] is a Han, Hiragana, Katakana, or Hangul character. */
internal fun Char.isCjk(): Boolean = when (Character.UnicodeScript.of(code)) {
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL,
    -> true
    else -> false
}

/** English language name for prompt instructions given an ISO 639-1 [code]. */
internal fun novelLanguageName(code: String): String = when (code.lowercase()) {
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
