package com.lume.app.data.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class TextCleanupTest {
    @Test
    fun plainAndRegexRulesTransformBlocksAndPreserveStyles() {
        val blocks = listOf(
            NovelBlock.Paragraph(listOf(Span("Hello -- "), Span("world...", italic = true))),
            NovelBlock.Paragraph(listOf(Span("Read latest chapters at example.com"))),
            NovelBlock.Image("https://example.com/art.png"),
        )
        val rules = TextCleanup.presetRules(TextCleanupPreset.DashesAndEllipsis) +
            TextCleanup.presetRules(TextCleanupPreset.SiteWatermarks)

        val cleaned = TextCleanup.apply(blocks, rules, titleKey = "src:1")
        assertEquals(2, cleaned.size)
        val p = cleaned[0] as NovelBlock.Paragraph
        assertEquals("Hello — ", p.spans[0].text)
        assertEquals("world…", p.spans[1].text)
        assertTrue(p.spans[1].italic)
        assertEquals(NovelBlock.Image("https://example.com/art.png"), cleaned[1])
    }

    @Test
    fun titleScopedAndDisabledRulesAreRespected() {
        val blocks = listOf(NovelBlock.Paragraph(listOf(Span("Foo Bar"))))
        val rules = listOf(
            TextCleanupRule(pattern = "Foo", replacement = "Baz", titleKey = "src:other"),
            TextCleanupRule(pattern = "Bar", replacement = "Qux", enabled = false),
            TextCleanupRule(pattern = "Foo", replacement = "Win", titleKey = "src:mine"),
        )
        val cleaned = TextCleanup.apply(blocks, rules, titleKey = "src:mine")
        assertEquals("Win Bar", (cleaned[0] as NovelBlock.Paragraph).spans.plainText)
    }

    @Test
    fun invalidRegexIsDetectedAndSafelyIgnored() {
        assertFalse(TextCleanup.isValidPattern("[unclosed", isRegex = true))
        assertTrue(TextCleanup.isValidPattern("[unclosed", isRegex = false))
        val blocks = listOf(NovelBlock.Paragraph(listOf(Span("Keep me"))))
        val cleaned = TextCleanup.apply(blocks, listOf(TextCleanupRule(pattern = "[unclosed", replacement = "x", isRegex = true)), "s:t")
        assertEquals("Keep me", (cleaned[0] as NovelBlock.Paragraph).spans.plainText)
    }

    @Test
    fun storePersistsRulesAcrossReloads() {
        val dir = createTempDirectory("cleanup-test").toFile()
        try {
            val file = File(dir, "rules.json")
            val store1 = TextCleanupStore(file)
            val rule = TextCleanupRule(id = "r1", pattern = "MTL", replacement = "TL", isRegex = false, ignoreCase = false, titleKey = "s:1")
            store1.add(rule)
            store1.toggle("r1")

            val store2 = TextCleanupStore(file)
            assertEquals(1, store2.rules.value.size)
            assertEquals("MTL", store2.rules.value[0].pattern)
            assertFalse(store2.rules.value[0].enabled)
            assertEquals("s:1", store2.rules.value[0].titleKey)
        } finally {
            dir.deleteRecursively()
        }
    }
}
