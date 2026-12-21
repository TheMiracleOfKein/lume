package com.lume.app.data.story

import com.lume.app.data.db.CODEX_USER
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.CodexFactEntity
import com.lume.app.llm.nameKey
import kotlin.math.ln

/** Coarse importance tier derived from the hidden score (never shown as raw numbers). */
enum class ImportanceTier { Major, Supporting, Minor }

/** A codex entry paired with its spoiler-safe hidden importance rating and tier. */
data class ScoredEntity(
    val entry: CodexEntryWithAliases,
    val score: Double,
    val mentionCount: Int,
    val tier: ImportanceTier,
    val lastSeenOrder: Int,
)

/**
 * Computes a spoiler-safe hidden importance rating for [entry] at [currentOrder] (null = full
 * title / no chapter cap). Facts from chapters strictly after [currentOrder] are ignored.
 */
fun scoreEntity(
    entry: CodexEntryWithAliases,
    facts: List<CodexFactEntity>,
    currentOrder: Int?,
    ftsChapterCount: Int = 0,
): ScoredEntity {
    val visibleFacts = if (currentOrder == null) facts else facts.filter { it.chapterOrder <= currentOrder }
    val prominenceSum = visibleFacts.sumOf { it.prominence.coerceIn(1, 3) }
    val centralChapters = visibleFacts.count { it.prominence >= 2 }
    val chapters = maxOf(visibleFacts.distinctBy { it.chapterId }.size, ftsChapterCount)
    val lastOrder = visibleFacts.maxOfOrNull { it.chapterOrder } ?: -1

    val recencyBoost = if (currentOrder != null && lastOrder >= 0) {
        val distance = (currentOrder - lastOrder).coerceAtLeast(0)
        when {
            distance <= 5 -> 4.0
            distance <= 15 -> 2.0
            distance <= 30 -> 0.8
            else -> 0.0
        }
    } else {
        0.0
    }

    val score = prominenceSum * 2.0 +
        ln(1.0 + chapters) * 2.5 +
        recencyBoost +
        (if (entry.entry.pinned) 25.0 else 0.0) +
        (if (entry.entry.origin == CODEX_USER) 3.0 else 0.0)

    val tier = when {
        entry.entry.pinned || prominenceSum >= 5 || centralChapters >= 2 || chapters >= 3 -> ImportanceTier.Major
        visibleFacts.isNotEmpty() || entry.entry.origin == CODEX_USER || ftsChapterCount >= 2 -> ImportanceTier.Supporting
        else -> ImportanceTier.Minor
    }

    return ScoredEntity(
        entry = entry,
        score = score,
        mentionCount = chapters,
        tier = tier,
        lastSeenOrder = lastOrder,
    )
}

/** Ranks [entries] by hidden importance descending (ties broken alphabetically by name). */
fun rankEntities(
    entries: List<CodexEntryWithAliases>,
    allFacts: List<CodexFactEntity>,
    currentOrder: Int?,
    precomputedFactsByKey: Map<String, List<CodexFactEntity>>? = null,
    precomputedKeysByEntryId: Map<Long, List<String>>? = null,
): List<ScoredEntity> {
    val factsByKey = precomputedFactsByKey ?: allFacts.groupBy { it.nameKey }
    return entries.map { e ->
        val keys = precomputedKeysByEntryId?.get(e.entry.id)
            ?: (listOf(e.entry.name) + e.aliases.map { it.alias }).map(::nameKey).distinct()
        val facts = keys.flatMap { factsByKey[it].orEmpty() }.distinctBy { it.chapterId to it.text }
        scoreEntity(e, facts, currentOrder)
    }.sortedWith(compareByDescending<ScoredEntity> { it.score }.thenBy { it.entry.entry.name.lowercase() })
}

/** Picks up to [limit] major/supporting entities of [kinds] for Recap prompts and core glossary priority. */
fun topMainEntities(
    ranked: List<ScoredEntity>,
    kinds: Set<String> = setOf("character", "group", "item"),
    limit: Int = 8,
): List<ScoredEntity> =
    ranked.filter { it.entry.entry.kind in kinds && it.tier != ImportanceTier.Minor }
        .ifEmpty { ranked.filter { it.entry.entry.kind in kinds } }
        .take(limit)
