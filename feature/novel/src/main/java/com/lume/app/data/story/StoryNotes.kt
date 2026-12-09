package com.lume.app.data.story

import com.lume.app.data.db.CODEX_AI
import com.lume.app.data.db.CODEX_IGNORED
import com.lume.app.data.db.ChapterDigestEntity
import com.lume.app.data.db.CodexAliasEntity
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.CodexFactEntity
import com.lume.app.data.db.CodexRelationEntity
import com.lume.app.data.db.GLOSSARY_SUGGESTED
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.db.LibraryDao
import com.lume.app.llm.baseName
import com.lume.app.llm.nameKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** A named character's concrete action in an indexed chapter. */
@Serializable
data class CharacterAction(val name: String, val action: String)

/**
 * Structured per-chapter index produced once per chapter and stored in `chapter_digests.structuredJson`.
 * Lets AI Recap synthesize 5+ chapters cleanly without sending raw chapter text again.
 */
@Serializable
data class StructuredChapterIndex(
    val keyPoints: List<String> = emptyList(),
    val characterActions: List<CharacterAction> = emptyList(),
    val openThreads: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = keyPoints.isEmpty() && characterActions.isEmpty() && openThreads.isEmpty()

    fun encode(): String = json.encodeToString(this)

    /** Concise plain-text digest derived from the structured points. */
    fun toPlainDigest(): String = buildString {
        if (keyPoints.isNotEmpty()) append(keyPoints.joinToString(" "))
        if (characterActions.isNotEmpty()) {
            if (isNotEmpty()) append(' ')
            append(characterActions.joinToString("; ") { "${it.name}: ${it.action}" })
        }
        if (openThreads.isNotEmpty()) {
            if (isNotEmpty()) append(' ')
            append(openThreads.joinToString(" "))
        }
    }.trim()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(raw: String?): StructuredChapterIndex? =
            raw?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString<StructuredChapterIndex>(it) }.getOrNull() }
    }
}

/** A name the AI met in a text: its base form, other forms, display name/translation, kind, prominence, and a fact. */
data class NoteName(
    val name: String,
    val variants: List<String> = emptyList(),
    val target: String? = null,
    val kind: String? = null,
    val fact: String? = null,
    val prominence: Int = 2,
)

/** How [b] relates to [a] ("sister", "member of"), as a text shows it. */
data class NoteRelation(val a: String, val b: String, val label: String)

/**
 * What the AI indexed about a chapter: structured key points / actions / threads, a plain [summary],
 * the [names] (characters, important items, organizations, places) with prominence & facts, and [relations].
 */
data class ChapterNotes(
    val summary: String? = null,
    val names: List<NoteName> = emptyList(),
    val relations: List<NoteRelation> = emptyList(),
    val structured: StructuredChapterIndex? = null,
) {
    val isEmpty: Boolean get() = summary.isNullOrBlank() && names.isEmpty() && relations.isEmpty() && (structured?.isEmpty != false)

    companion object {
        /** Notes of a chapter's parts, in reading order, as one: summaries joined, names and relations together. */
        fun join(parts: List<ChapterNotes>): ChapterNotes = ChapterNotes(
            summary = parts.mapNotNull { it.summary?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" ").ifEmpty { null },
            names = parts.flatMap { it.names },
            relations = parts.flatMap { it.relations },
        )
    }
}

private val NOTE_KINDS = setOf("character", "place", "group", "item")
private const val MAX_NAME_LENGTH = 60
private const val MAX_FACT_CHARS = 300
private const val MAX_LABEL_LENGTH = 80

/** Notes from the model's structured JSON object; supports both new structured fields and legacy `summary`/`names`. */
internal fun parseNotes(o: JsonObject?): ChapterNotes {
    o ?: return ChapterNotes()
    fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    fun strList(key: String): List<String> = (o[key] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
        .orEmpty()

    val keyPoints = strList("key_points")
    val characterActions = (o["character_actions"] as? JsonArray)?.mapNotNull { el ->
        val a = el as? JsonObject ?: return@mapNotNull null
        val name = a.str("name") ?: return@mapNotNull null
        val action = a.str("action") ?: return@mapNotNull null
        CharacterAction(name, action)
    }.orEmpty()
    val openThreads = strList("open_threads")
    val structured = StructuredChapterIndex(keyPoints, characterActions, openThreads).takeUnless { it.isEmpty }

    val entityArray = (o["entities"] as? JsonArray) ?: (o["names"] as? JsonArray)
    val names = entityArray?.mapNotNull { el ->
        val n = el as? JsonObject ?: return@mapNotNull null
        val name = n.str("name") ?: return@mapNotNull null
        val variants = ((n["aliases"] as? JsonArray) ?: (n["variants"] as? JsonArray))
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()
        val display = n.str("display_name") ?: n.str("target")
        val prominence = (n["prominence"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, 3) ?: 2
        val kind = when (val rawKind = n.str("kind")?.lowercase()) {
            "organization", "org", "faction", "sect", "guild" -> "group"
            else -> rawKind
        }
        NoteName(name, variants, display, kind, n.str("fact"), prominence)
    }.orEmpty()

    val relations = (o["relations"] as? JsonArray)?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        NoteRelation(r.str("a") ?: return@mapNotNull null, r.str("b") ?: return@mapNotNull null, (r.str("label") ?: r.str("relation")) ?: return@mapNotNull null)
    }.orEmpty()

    val summary = o.str("summary") ?: o.str("digest") ?: structured?.toPlainDigest()?.takeIf { it.isNotEmpty() }
    return ChapterNotes(summary, names, relations, structured)
}

/**
 * Prompt instructions for structured chapter indexing in [langName].
 */
internal fun notesInstructions(langName: String, summary: String): String =
    "\"key_points\": 2 to 4 concise plot bullet strings in $langName ($summary). " +
        "\"character_actions\": up to 5 main character actions {\"name\": canonical name, \"action\": one short phrase in $langName}. " +
        "\"open_threads\": 0 to 2 unresolved cliffhangers or goals in $langName. " +
        "\"entities\": up to 8 characters, important items, organizations/groups, or key places that matter here, each " +
        "{\"name\": base name as the original text writes it without honorifics or possessives, " +
        "\"display_name\": how the name should read in $langName, " +
        "\"aliases\": other forms in the text, \"kind\": character, group, item, or place, " +
        "\"prominence\": 3 (central/active here), 2 (supporting), or 1 (briefly mentioned), " +
        "\"fact\": one sentence in $langName on what this text shows about it}. " +
        "\"relations\": 0 to 3 ONLY lasting, structurally important relationships newly revealed here " +
        "(family, mentor/student, ally/friend, enemy/rival, romantic, leader/member of a group, home/ruler of a place, or wielder/creator of a major artifact). " +
        "NEVER include one-off scene actions, fleeting emotions, or trivial remarks (e.g. glared at, thanked, spoke to, met, helped once, gave an item). " +
        "Return [] if no lasting relationship is established in this chapter. " +
        "Each item: {\"a\": name, \"b\": name, \"label\": 1 to 3 words in $langName naming b's role to a (e.g. sister, mentor, rival, member)}. " +
        "Use only this text; never guess what comes later."

/**
 * Stores AI chapter index data of a title: structured digest, entities into the codex (with
 * prominence & hidden importance score), facts, relations, and optional glossary suggestions.
 */
class StoryNotes(private val dao: LibraryDao, private val sourceId: String, private val titleId: String) {
    /**
     * Saves [notes] of [chapterId], written in [lang] by [model].
     * [saveCodex] controls whether entities/facts/relations update the codex (per-title `aiGlossaryAuto`).
     * [syncGlossary] controls whether `display_name` pairs are proposed to `glossary_terms`.
     */
    suspend fun save(
        chapterId: String,
        lang: String,
        model: String,
        notes: ChapterNotes,
        order: Map<String, Int>,
        digest: Boolean = true,
        original: String? = null,
        saveCodex: Boolean = true,
        syncGlossary: Boolean = true,
    ) {
        val now = System.currentTimeMillis()
        if (digest) {
            val digestText = notes.summary?.trim()?.takeIf { it.isNotEmpty() }
                ?: notes.structured?.toPlainDigest()?.takeIf { it.isNotEmpty() }
            if (digestText != null) {
                dao.upsertDigest(
                    ChapterDigestEntity(
                        sourceId = sourceId,
                        titleId = titleId,
                        chapterId = chapterId,
                        lang = lang,
                        text = digestText.take(MAX_DIGEST_CHARS),
                        model = model,
                        createdAt = now,
                        structuredJson = notes.structured?.encode().orEmpty(),
                    ),
                )
            }
        }
        if (!saveCodex) return

        val codex = dao.codexWithIgnored(sourceId, titleId).toMutableList()
        val knownKeys = codex.flatMap { e -> listOf(e.entry.name) + e.aliases.map { it.alias } }.map(::nameKey).toSet()
        val names = intakeNames(notes.names, original, knownKeys)
        val chapterOrd = order[chapterId] ?: 0
        val factsByKey = LinkedHashMap<String, MutableList<Pair<String, Int>>>()
        val affectedEntries = LinkedHashSet<Long>()
        val glossaryProposals = mutableListOf<GlossaryTermEntity>()

        for (n in names) {
            val entry = upsertEntry(codex, n, chapterId, order, now) ?: continue
            affectedEntries += entry.id
            n.fact?.let { fact ->
                factsByKey.getOrPut(nameKey(entry.name)) { mutableListOf() } += fact to n.prominence
            }
            val display = n.target?.trim()
            if (syncGlossary && !display.isNullOrEmpty() && !display.equals(n.name, ignoreCase = false)) {
                glossaryProposals += GlossaryTermEntity(
                    sourceId = sourceId,
                    titleId = titleId,
                    source = n.name,
                    target = display,
                    updatedAt = now,
                    status = GLOSSARY_SUGGESTED,
                    kind = n.kind,
                )
            }
        }
        if (factsByKey.isNotEmpty()) {
            dao.upsertFacts(
                factsByKey.map { (key, list) ->
                    val combinedText = list.map { it.first }.distinct().joinToString(" ").take(MAX_FACT_CHARS)
                    val maxProm = list.maxOf { it.second }.coerceIn(1, 3)
                    CodexFactEntity(
                        sourceId = sourceId,
                        titleId = titleId,
                        nameKey = key,
                        chapterId = chapterId,
                        lang = lang,
                        text = combinedText,
                        origin = model,
                        createdAt = now,
                        prominence = maxProm,
                        chapterOrder = chapterOrd,
                    )
                },
            )
        }
        if (glossaryProposals.isNotEmpty()) {
            dao.insertGlossaryTermsIfNew(glossaryProposals)
        }
        saveRelations(notes.relations, codex, chapterId, model, now)
        recomputeImportance(affectedEntries, codex)
    }

    /** Recomputes and stores hidden importance ratings for [entryIds]. */
    private suspend fun recomputeImportance(entryIds: Set<Long>, codex: List<CodexEntryWithAliases>) {
        if (entryIds.isEmpty()) return
        val allFacts = dao.titleFacts(sourceId, titleId)
        val factsByKey = allFacts.groupBy { it.nameKey }
        for (entryWithAliases in codex) {
            if (entryWithAliases.entry.id !in entryIds) continue
            val keys = (listOf(entryWithAliases.entry.name) + entryWithAliases.aliases.map { it.alias }).map(::nameKey).distinct()
            val facts = keys.flatMap { factsByKey[it].orEmpty() }.distinctBy { it.chapterId to it.text }
            val scored = scoreEntity(entryWithAliases, facts, currentOrder = null)
            dao.updateCodexImportance(entryWithAliases.entry.id, scored.score, scored.mentionCount)
        }
    }

    /** The entry for [n]: an existing one (with its new spellings added) or a new AI entry; null for a removed name. */
    private suspend fun upsertEntry(
        codex: MutableList<CodexEntryWithAliases>,
        n: NoteName,
        chapterId: String,
        order: Map<String, Int>,
        now: Long,
    ): CodexEntryEntity? {
        val keys = (listOf(n.name) + n.variants + listOfNotNull(n.target)).map(::nameKey).toSet()
        val spellings = (n.variants + listOfNotNull(n.target)).map { it.trim() }.filter { it.isNotEmpty() && it.length <= MAX_NAME_LENGTH }
        val found = codex.indexOfFirst { e -> (listOf(e.entry.name) + e.aliases.map { it.alias }).any { nameKey(it) in keys } }
        if (found < 0) {
            val entry = CodexEntryEntity(
                sourceId = sourceId, titleId = titleId, name = n.name, kind = n.kind ?: "other",
                createdAt = now, updatedAt = now, origin = CODEX_AI, firstChapterId = chapterId,
                displayName = n.target,
            )
            val aliases = spellings.filter { !it.equals(n.name, ignoreCase = true) }.distinctBy { it.lowercase() }
            val id = dao.saveCodexEntry(entry, aliases)
            val saved = entry.copy(id = id)
            codex += CodexEntryWithAliases(saved, aliases.map { CodexAliasEntity(id, it) })
            return saved
        }
        val e = codex[found]
        if (e.entry.origin == CODEX_IGNORED) return null
        val known = (listOf(e.entry.name) + e.aliases.map { it.alias }).map { it.lowercase() }.toMutableSet()
        val added = spellings.filter { known.add(it.lowercase()) }
        val earlier = e.entry.origin == CODEX_AI && e.entry.firstChapterId != chapterId &&
            (order[chapterId] ?: Int.MAX_VALUE) < (order[e.entry.firstChapterId] ?: Int.MAX_VALUE)
        val fillDisplay = e.entry.displayName == null && n.target != null
        val upgradeKind = e.entry.kind == "other" && n.kind != null
        if (added.isEmpty() && !earlier && !fillDisplay && !upgradeKind) return e.entry
        val entry = e.entry.copy(
            firstChapterId = if (earlier) chapterId else e.entry.firstChapterId,
            displayName = e.entry.displayName ?: n.target,
            kind = if (upgradeKind) n.kind!! else e.entry.kind,
            updatedAt = now,
        )
        val aliases = e.aliases.map { it.alias } + added
        dao.saveCodexEntry(entry, aliases)
        codex[found] = CodexEntryWithAliases(entry, aliases.map { CodexAliasEntity(entry.id, it) })
        return entry
    }

    private suspend fun saveRelations(
        relations: List<NoteRelation>,
        codex: List<CodexEntryWithAliases>,
        chapterId: String,
        model: String,
        now: Long,
    ) {
        if (relations.isEmpty()) return
        val activeCodex = codex.filter { it.entry.origin != CODEX_IGNORED }
        fun findEntry(name: String): CodexEntryWithAliases? {
            val key = nameKey(name)
            return activeCodex.firstOrNull { e ->
                (listOf(e.entry.name) + e.aliases.map { it.alias }).any { nameKey(it) == key }
            }
        }
        val existing = dao.titleRelations(sourceId, titleId)
        val seenPairsWithLabel = existing
            .mapTo(HashSet()) { relationPairKey(it.fromName, it.toName) to it.label.trim().lowercase() }
        val pairCounts = HashMap<Pair<String, String>, Int>()
        existing.forEach {
            val pk = relationPairKey(it.fromName, it.toName)
            pairCounts[pk] = (pairCounts[pk] ?: 0) + 1
        }
        val fresh = relations.mapNotNull { r ->
            val fromEntry = findEntry(r.a) ?: return@mapNotNull null
            val toEntry = findEntry(r.b) ?: return@mapNotNull null
            val from = fromEntry.entry.name
            val to = toEntry.entry.name
            val label = r.label.trim().take(MAX_RELATION_LABEL_LENGTH)
            if (nameKey(from) == nameKey(to) || label.isEmpty() || from.length > MAX_NAME_LENGTH || to.length > MAX_NAME_LENGTH) {
                return@mapNotNull null
            }
            if (isNoisyRelationLabel(label)) return@mapNotNull null
            val pairKey = relationPairKey(from, to)
            if (!seenPairsWithLabel.add(pairKey to label.lowercase())) return@mapNotNull null
            val count = pairCounts[pairKey] ?: 0
            if (count >= MAX_RELATIONS_PER_PAIR) return@mapNotNull null
            pairCounts[pairKey] = count + 1
            CodexRelationEntity(
                sourceId = sourceId, titleId = titleId, fromName = from, toName = to, label = label,
                upToChapterId = chapterId, origin = "$NOTES_ORIGIN$model", createdAt = now,
            )
        }
        if (fresh.isNotEmpty()) dao.insertRelations(fresh)
    }

    companion object {
        /** Origin prefix of relations from story notes; a summary only replaces its own. */
        const val NOTES_ORIGIN = "notes:"
        private const val MAX_DIGEST_CHARS = 1_500
        private const val MAX_RELATION_LABEL_LENGTH = 48
        private const val MAX_RELATIONS_PER_PAIR = 2
    }
}

/** Order-independent canonical key for a pair of entity names. */
internal fun relationPairKey(a: String, b: String): Pair<String, String> {
    val ka = nameKey(a)
    val kb = nameKey(b)
    return if (ka <= kb) ka to kb else kb to ka
}

private val NOISY_RELATION_PATTERNS = listOf(
    // Russian transient actions / fleeting emotions
    "благодарен", "благодарна", "благодарны", "благодарность",
    "смотрел", "смотрела", "посмотрел", "посмотрела", "глядел", "взглянул",
    "разговаривал", "разговаривала", "поговорил", "говорил с", "сказал",
    "встретил", "встретила", "встретился", "пересёкся",
    "помог ", "помогла ", "помогал", "выручил",
    "ударил", "напал", "атаковал", "ранил",
    "увидел", "заметил", "подслушал",
    "передал", "отдал", "взял у", "купил у", "продал",
    "злится", "злился", "рассердился", "испугался", "удивился", "подозревает",
    // English transient actions / fleeting emotions
    "grateful", "thanked", "thanks ",
    "glared", "stared", "looked at",
    "spoke to", "talked to", "chatted",
    "met ", "ran into", "bumped into",
    "helped ", "attacked", "hit ", "struck ",
    "saw ", "noticed", "gave ", "handed ",
)

/**
 * Returns true for verbose sentence-like labels or ephemeral scene actions/emotions
 * that do not represent a lasting relationship (e.g. "зло смотрел на X", "благодарен за помощь").
 */
internal fun isNoisyRelationLabel(raw: String): Boolean {
    val label = raw.trim()
    if (label.isEmpty() || label.length > 48) return true
    val words = label.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.size > 4) return true
    val lower = label.lowercase()
    return NOISY_RELATION_PATTERNS.any { lower.contains(it) }
}

/**
 * Removes noisy, orphan, and duplicate relations for a title. Returns how many rows were removed.
 */
suspend fun cleanupNoisyRelations(dao: LibraryDao, sourceId: String, titleId: String): Int {
    val activeKeys = dao.codexOnce(sourceId, titleId)
        .flatMap { e -> listOf(e.entry.name) + e.aliases.map { it.alias } }
        .map(::nameKey)
        .toSet()
    val all = dao.titleRelations(sourceId, titleId)
    val seen = HashSet<Pair<Pair<String, String>, String>>()
    val pairCounts = HashMap<Pair<String, String>, Int>()
    val toDelete = mutableListOf<Long>()
    for (r in all) {
        val fromKey = nameKey(r.fromName)
        val toKey = nameKey(r.toName)
        val pair = relationPairKey(r.fromName, r.toName)
        val normLabel = r.label.trim().lowercase()
        val drop = fromKey == toKey ||
            (activeKeys.isNotEmpty() && (fromKey !in activeKeys || toKey !in activeKeys)) ||
            isNoisyRelationLabel(r.label) ||
            !seen.add(pair to normLabel) ||
            (pairCounts[pair] ?: 0) >= 2
        if (drop) {
            toDelete += r.id
        } else {
            pairCounts[pair] = (pairCounts[pair] ?: 0) + 1
        }
    }
    if (toDelete.isNotEmpty()) dao.deleteRelations(toDelete)
    return toDelete.size
}

/**
 * The names worth keeping from [found]: in the codex kinds, a name (capital letter or CJK) of
 * sane length in its base form, matched against [original] (including variants or inflected stems)
 * or already present in [knownKeys], one per [nameKey].
 */
internal fun intakeNames(found: List<NoteName>, original: String?, knownKeys: Set<String> = emptySet()): List<NoteName> {
    val byKey = LinkedHashMap<String, NoteName>()
    for (raw in found) {
        val name = baseName(raw.name)
        if (name.isEmpty() || name.length > MAX_NAME_LENGTH) continue
        val first = name.first()
        if (!first.isUpperCase() && !isCjk(first)) continue
        val key = nameKey(name)
        if (original != null && key !in knownKeys && !appearsInOriginal(name, raw.variants, original)) continue
        val kind = raw.kind?.takeIf { it in NOTE_KINDS }
        val variants = (raw.variants + raw.name).map { it.trim() }.filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) && it.length <= MAX_NAME_LENGTH }
        val target = raw.target?.let(::baseName)?.takeIf { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }
        val prev = byKey[key]
        byKey[key] = if (prev == null) {
            NoteName(name, variants.distinctBy { it.lowercase() }, target, kind, raw.fact?.trim()?.takeIf { it.isNotEmpty() }, raw.prominence.coerceIn(1, 3))
        } else {
            prev.copy(
                variants = (prev.variants + variants).distinctBy { it.lowercase() },
                target = prev.target ?: target,
                kind = prev.kind ?: kind,
                prominence = maxOf(prev.prominence, raw.prominence.coerceIn(1, 3)),
                fact = listOfNotNull(prev.fact, raw.fact?.trim()?.takeIf { it.isNotEmpty() }).distinct().joinToString(" ").ifEmpty { null },
            )
        }
    }
    return byKey.values.toList()
}

/**
 * Checks whether [name] or any of [variants] appears in [original], supporting inflected forms
 * (e.g., "Иван" matching "Ивана" in Russian) by checking a stem prefix of >=4 characters.
 */
internal fun appearsInOriginal(name: String, variants: List<String>, original: String): Boolean {
    if (original.contains(name, ignoreCase = true)) return true
    if (variants.any { it.length >= 2 && original.contains(it, ignoreCase = true) }) return true
    val parts = name.split(' ').map { it.trim() }.filter { it.length >= 4 && !isCjk(it.first()) }
    return parts.any { word ->
        val stemLen = (word.length * 3 / 4).coerceAtLeast(4)
        val stem = word.take(stemLen)
        original.contains(stem, ignoreCase = true)
    }
}

private fun isCjk(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> true
    else -> false
}
