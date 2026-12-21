package com.lume.app.data.story

import com.lume.app.data.db.CODEX_AI
import com.lume.app.data.db.CODEX_USER
import com.lume.app.data.db.CodexAliasEntity
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.CodexFactEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityImportanceTest {
    private fun entry(id: Long, name: String, kind: String = "character", origin: String = CODEX_AI, pinned: Boolean = false) =
        CodexEntryWithAliases(
            CodexEntryEntity(id = id, sourceId = "s", titleId = "t", name = name, kind = kind, origin = origin, pinned = pinned),
            listOf(CodexAliasEntity(id, "$name alias")),
        )

    private fun fact(key: String, ch: String, order: Int, prominence: Int) =
        CodexFactEntity("s", "t", key, ch, "ru", "Did something in $ch", "m", 0L, prominence = prominence, chapterOrder = order)

    @Test
    fun ranksMainAndPinnedEntitiesAboveMinorOnes() {
        val hero = entry(1, "Hero")
        val npc = entry(2, "Bartender")
        val pinnedItem = entry(3, "Keyblade", kind = "item", pinned = true)
        val facts = listOf(
            fact("hero", "c1", 0, 3),
            fact("hero", "c2", 1, 3),
            fact("hero", "c3", 2, 2),
            fact("bartender", "c1", 0, 1),
        )

        val ranked = rankEntities(listOf(npc, hero, pinnedItem), facts, currentOrder = 2)
        assertEquals(listOf("Keyblade", "Hero", "Bartender"), ranked.map { it.entry.entry.name })
        assertEquals(ImportanceTier.Major, ranked[0].tier)
        assertEquals(ImportanceTier.Major, ranked[1].tier)
        assertEquals(ImportanceTier.Supporting, ranked[2].tier)
    }

    @Test
    fun spoilerSafeScoringIgnoresFutureChapters() {
        val villain = entry(1, "Villain")
        val userFriend = entry(2, "Friend", origin = CODEX_USER)
        val facts = listOf(
            fact("villain", "c10", 9, 3),
            fact("villain", "c11", 10, 3),
            fact("friend", "c1", 0, 2),
        )

        val atStart = rankEntities(listOf(villain, userFriend), facts, currentOrder = 2)
        assertEquals(listOf("Friend", "Villain"), atStart.map { it.entry.entry.name })
        assertEquals(ImportanceTier.Minor, atStart[1].tier)
        assertEquals(0, atStart[1].mentionCount)

        val later = rankEntities(listOf(villain, userFriend), facts, currentOrder = 10)
        assertEquals(listOf("Villain", "Friend"), later.map { it.entry.entry.name })
        assertEquals(ImportanceTier.Major, later[0].tier)
    }

    @Test
    fun topMainEntitiesFiltersMinorNoise() {
        val major = ScoredEntity(entry(1, "Main"), score = 20.0, mentionCount = 5, tier = ImportanceTier.Major, lastSeenOrder = 4)
        val minor = ScoredEntity(entry(2, "Mob"), score = 1.0, mentionCount = 0, tier = ImportanceTier.Minor, lastSeenOrder = 0)
        val place = ScoredEntity(entry(3, "City", kind = "place"), score = 15.0, mentionCount = 3, tier = ImportanceTier.Major, lastSeenOrder = 3)
        val picked = topMainEntities(listOf(major, minor, place))
        assertEquals(listOf("Main"), picked.map { it.entry.entry.name })
        assertTrue(picked.none { it.tier == ImportanceTier.Minor })
    }

    @Test
    fun rankEntitiesMatchesWithPrecomputedMaps() {
        val hero = entry(1, "Hero")
        val npc = entry(2, "Bartender")
        val facts = listOf(
            fact("hero", "c1", 0, 3),
            fact("hero alias", "c2", 1, 2),
            fact("bartender", "c1", 0, 1),
        )
        val entries = listOf(npc, hero)
        val expected = rankEntities(entries, facts, currentOrder = 2)
        val factsByKey = facts.groupBy { it.nameKey }
        val keysById = mapOf(
            1L to listOf("hero", "hero alias"),
            2L to listOf("bartender", "bartender alias"),
        )
        val actual = rankEntities(entries, facts, currentOrder = 2, precomputedFactsByKey = factsByKey, precomputedKeysByEntryId = keysById)
        assertEquals(expected, actual)
    }
}
