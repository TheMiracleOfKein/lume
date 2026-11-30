package com.lume.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordStudyTest {
    @Test
    fun englishPlainForms() {
        val cases = mapOf(
            "Swords" to "sword", "stories" to "story", "carried" to "carry", "running" to "run",
            "stopped" to "stop", "falling" to "fall", "watches" to "watch", "kisses" to "kiss",
            "status" to "status", "Kirito's" to "kirito", "boss" to "boss", "cat" to "cat",
            "walked" to "walk",
        )
        cases.forEach { (word, lemma) -> assertEquals(word, lemma, WordStudy.lemma(word, "en")) }
    }

    @Test
    fun russianStemsGroupForms() {
        assertEquals(WordStudy.lemma("мечами", "ru"), WordStudy.lemma("меч", "ru"))
        assertEquals(WordStudy.lemma("подземелья", "ru"), WordStudy.lemma("подземелье", "ru"))
        assertEquals("красн", WordStudy.lemma("красного", "ru"))
        // Short words stay whole.
        assertEquals("дом", WordStudy.lemma("дом", "ru"))
    }

    @Test
    fun sentenceAroundTheWord() {
        val text = "He woke up. Then he drew both swords at once! The rest ran."
        assertEquals("Then he drew both swords at once!", WordStudy.sentenceAt(text, text.indexOf("swords")))
        assertEquals("He woke up.", WordStudy.sentenceAt(text, 0))
        assertEquals("The rest ran.", WordStudy.sentenceAt(text, text.length - 2))
        assertEquals("Он сказал: «Нет.»", WordStudy.sentenceAt("Он сказал: «Нет.» Потом ушёл.", 3))
    }

    @Test
    fun longSentenceIsCut() {
        val text = "word ".repeat(200) + "target " + "word ".repeat(200)
        val s = WordStudy.sentenceAt(text, text.indexOf("target"), max = 100)
        assertTrue(s, s.contains("target") && s.length <= 102)
    }

    @Test
    fun tsvForAnki() {
        val tsv = WordStudy.tsv(listOf(WordStudy.Card("swords", "мечи", "He drew <two>\tswords.", "Title")))
        val lines = tsv.lines()
        assertEquals("#separator:tab", lines[0])
        assertEquals("swords\tмечи\tHe drew &lt;two&gt; <b>swords</b>.\tTitle", lines[3])
    }

    @Test
    fun csvQuotesWhenNeeded() {
        val csv = WordStudy.csv(listOf(WordStudy.Card("say", null, "He said, \"no\".", "T")))
        assertEquals("say,,\"He said, \"\"no\"\".\",T", csv.lines()[1])
    }
}
