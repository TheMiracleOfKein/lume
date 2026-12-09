package com.lume.app.ui.screens

import com.lume.app.data.db.CodexAliasEntity
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.story.ImportanceTier
import com.lume.app.data.story.ScoredEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class CodexScreenTest {
    private fun entry(id: Long, name: String, kind: String = "character", note: String? = null, vararg aliases: String) = CodexEntryWithAliases(
        CodexEntryEntity(id = id, sourceId = "s", titleId = "t", name = name, kind = kind, note = note),
        aliases.map { CodexAliasEntity(id, it) },
    )

    private val all = listOf(
        entry(1, "Kirito", "character", "Black swordsman", "Kirigaya"),
        entry(2, "Асуна", "character", null, "Асуна Юки"),
        entry(3, "Elucidator", "item"),
        entry(4, "Knights of the Blood", "group"),
        entry(5, "Aincrad", "place"),
        entry(6, "Qi", "term"),
    )

    @Test
    fun filtersByNameAliasAndNoteIgnoringCase() {
        assertEquals(listOf(1L), filterCodex(all, "KIRI").map { it.entry.id })
        assertEquals(listOf(1L), filterCodex(all, "swordsman").map { it.entry.id })
        assertEquals(listOf(2L), filterCodex(all, "юки").map { it.entry.id })
    }

    @Test
    fun blankQueryKeepsEverything() {
        assertEquals(6, filterCodex(all, "  ").size)
    }

    @Test
    fun filterByTabSeparatesCharactersItemsAndOrganizations() {
        val ranked = all.mapIndexed { i, e -> ScoredEntity(e, score = (10 - i).toDouble(), mentionCount = 1, tier = ImportanceTier.Supporting, lastSeenOrder = i) }
        assertEquals(listOf(1L, 2L), filterByTab(ranked, CodexTab.Characters).map { it.entry.entry.id })
        assertEquals(listOf(3L), filterByTab(ranked, CodexTab.Items).map { it.entry.entry.id })
        assertEquals(listOf(4L, 5L, 6L), filterByTab(ranked, CodexTab.Organizations, includePlaces = true).map { it.entry.entry.id })
        assertEquals(listOf(4L, 6L), filterByTab(ranked, CodexTab.Organizations, includePlaces = false).map { it.entry.entry.id })
    }
}
