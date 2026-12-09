package com.lume.app.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterRunsTest {
    @Test
    fun wholeChapterSendsSingleRun() {
        val inputs = List(50) { "Paragraph $it with some text" }
        val runs = planRuns(
            order = inputs.indices.toList(),
            inputs = inputs,
            wholeChapter = true,
            maxParagraphs = 0,
            firstChars = 100,
            runChars = 200,
        )
        assertEquals(1, runs.size)
        assertEquals(50, runs[0].size)
        assertEquals(0, runs[0].first())
        assertEquals(49, runs[0].last())
    }

    @Test
    fun fixedParagraphsSplitsEvenly() {
        val inputs = List(25) { "P$it" }
        val runs = planRuns(
            order = inputs.indices.toList(),
            inputs = inputs,
            wholeChapter = false,
            maxParagraphs = 10,
            firstChars = 1000,
            runChars = 1000,
        )
        assertEquals(3, runs.size)
        assertEquals(10, runs[0].size)
        assertEquals(10, runs[1].size)
        assertEquals(5, runs[2].size)
    }

    @Test
    fun charBudgetUsedWhenWholeChapterOffAndParagraphsZero() {
        val inputs = List(6) { "a".repeat(60) }
        val runs = planRuns(
            order = inputs.indices.toList(),
            inputs = inputs,
            wholeChapter = false,
            maxParagraphs = 0,
            firstChars = 100,
            runChars = 150,
        )
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), runs)
    }

    @Test
    fun answerTokensAllowsLargeWholeChapters() {
        val tokens = answerTokens(inputChars = 30_000, from = "en", to = "ru")
        assertTrue("Expected > 7500 for large whole chapter, got $tokens", tokens > 7_500)
        assertTrue(tokens <= 16_000)
    }
}
