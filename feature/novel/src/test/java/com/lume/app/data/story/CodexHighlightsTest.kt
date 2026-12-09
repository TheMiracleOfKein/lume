package com.lume.app.data.story

import com.lume.app.data.db.CodexAliasEntity
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.GlossaryTermEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexHighlightsTest {
    private fun entry(id: Long, name: String, vararg aliases: String) = CodexEntryWithAliases(
        entry = CodexEntryEntity(
            id = id,
            sourceId = "s",
            titleId = "t",
            name = name,
            kind = "character",
            createdAt = 1L,
            updatedAt = 1L,
        ),
        aliases = aliases.map { CodexAliasEntity(id, it) },
    )

    @Test
    fun matchesNamesAliasesAndLongestFirst() {
        val matcher = CodexMatcher(
            listOf(
                entry(1, "Lin", "Elder Lin"),
                entry(2, "Lin Feng", "Feng"),
            ),
        )
        val text = "Elder Lin nodded to Lin Feng in silence."
        val matches = matcher.findAll(text)
        assertEquals(2, matches.size)
        assertEquals("Elder Lin", text.substring(matches[0].range))
        assertEquals("Lin", matches[0].name)
        assertEquals("Lin Feng", text.substring(matches[1].range))
        assertEquals("Lin Feng", matches[1].name)
    }

    @Test
    fun matchesInflectedRussianAndLinkedGlossaryTarget() {
        val matcher = CodexMatcher(
            entries = listOf(entry(1, "Ivan", "Иван")),
            glossary = listOf(GlossaryTermEntity("s", "t", "Shadow Guild", "Гильдия Теней")),
        )
        val text = "Они встретили Ивана у ворот."
        val hit = matcher.matchAt(text, text.indexOf("Ивана") + 2)
        assertEquals("Ivan", hit?.name)
        assertEquals("Ивана", text.substring(hit!!.range))
        assertNull(matcher.matchAt(text, 0))
    }

    @Test
    fun glossaryLinksTranslatedNameToEnglishCodexEntry() {
        val matcher = CodexMatcher(
            entries = listOf(entry(1, "Shadow Guild")),
            glossary = listOf(GlossaryTermEntity("s", "t", "Shadow Guild", "Гильдия Теней")),
        )
        val text = "Агенты Гильдия Теней прибыли ночью."
        val matches = matcher.findAll(text)
        assertEquals(1, matches.size)
        assertEquals("Shadow Guild", matches[0].name)
    }

    @Test
    fun emptyCodexMatchesNothing() {
        val matcher = CodexMatcher(emptyList())
        assertTrue(matcher.isEmpty)
        assertTrue(matcher.findAll("Anything here").isEmpty())
        assertNull(matcher.matchAt("Anything here", 3))
    }
}
