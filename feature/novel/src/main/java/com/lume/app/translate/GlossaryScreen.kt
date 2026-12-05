package com.lume.app.translate

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import com.lume.app.AppContainer
import com.lume.app.data.db.GLOSSARY_CONFIRMED
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.story.saveCodexEntry
import com.lume.app.llm.nameKey
import com.lume.app.ui.screens.CodexScreen
import com.lume.app.ui.screens.CodexTab
import com.lume.app.ui.screens.codexRoute

/** Route of the glossary screen; [glossaryRoute] builds it. */
const val GLOSSARY_ROUTE = "novel_glossary/{sourceId}/{titleId}?name={name}"

fun glossaryRoute(sourceId: String, titleId: String, titleName: String): String =
    codexRoute(sourceId, titleId, titleName, CodexTab.Terms.id)

/**
 * Legacy route delegating directly to the unified Glossary & Codex hub on the Terms tab.
 */
@Composable
fun GlossaryScreen(nav: NavHostController, sourceId: String, titleId: String, titleName: String) {
    CodexScreen(nav, sourceId, titleId, titleName, initialTab = CodexTab.Terms.id)
}

/** The codex kinds a confirmed AI suggestion also becomes a codex entry for. */
private val CODEX_LINKED_KINDS = setOf("character", "place", "group", "item")

/**
 * Accepts AI suggestions (all of one title): they become confirmed terms. A character, place, group
 * or item that the codex doesn't know yet (by any form of its name or other spelling) is added
 * there too, with the translation as another spelling, so story lookup finds it in either language.
 */
internal suspend fun acceptSuggestions(app: AppContainer, terms: List<GlossaryTermEntity>) {
    val first = terms.firstOrNull() ?: return
    val now = System.currentTimeMillis()
    terms.forEach { app.dao.setGlossaryStatus(it.sourceId, it.titleId, it.source, GLOSSARY_CONFIRMED, now) }
    val linked = terms.filter { it.kind in CODEX_LINKED_KINDS }
    if (linked.isEmpty()) return
    val known = app.dao.codexOnce(first.sourceId, first.titleId)
        .flatMap { e -> listOf(e.entry.name) + e.aliases.map { it.alias } }
        .mapTo(HashSet(), ::nameKey)
    for (term in linked) {
        if (!known.add(nameKey(term.source))) continue
        saveCodexEntry(app.dao, term.sourceId, term.titleId, null, term.source, term.kind!!, "", listOf(term.target), displayName = term.target)
    }
}

/**
 * Merges forms of one name: the first of [group] stays, the others are deleted. Their spellings
 * become other spellings of the name's codex entry, if it has one, so lookup still finds them.
 */
internal suspend fun mergeTerms(app: AppContainer, group: List<GlossaryTermEntity>) {
    val keep = group.firstOrNull() ?: return
    val others = group.drop(1)
    others.forEach { app.dao.deleteGlossaryTerm(it.sourceId, it.titleId, it.source) }
    val key = nameKey(keep.source)
    val entry = app.dao.codexOnce(keep.sourceId, keep.titleId).firstOrNull { e ->
        nameKey(e.entry.name) == key || e.aliases.any { nameKey(it.alias) == key }
    } ?: return
    val aliases = (entry.aliases.map { it.alias } + others.map { it.source }).distinctBy { it.lowercase() }
    saveCodexEntry(app.dao, keep.sourceId, keep.titleId, entry.entry, entry.entry.name, entry.entry.kind, entry.entry.note.orEmpty(), aliases)
}

/** Terms whose original or translation contains [query], ignoring case. */
internal fun filterGlossary(terms: List<GlossaryTermEntity>, query: String): List<GlossaryTermEntity> {
    val q = query.trim()
    if (q.isEmpty()) return terms
    return terms.filter { it.source.contains(q, ignoreCase = true) || it.target.contains(q, ignoreCase = true) }
}

private val SEPARATORS = listOf("→", "=>", "->", "=", "\t", " - ", " — ")

/**
 * Lines like `Shirou = Широ`, `mana core → ядро маны` or tab-separated, one term per line. The
 * first separator splits a line; lines without one, or with an empty side, are skipped.
 */
internal fun parseGlossary(text: String): List<Pair<String, String>> = text.lines().mapNotNull { line ->
    val sep = SEPARATORS.mapNotNull { s -> line.indexOf(s).takeIf { it > 0 }?.let { it to s } }.minByOrNull { it.first } ?: return@mapNotNull null
    val source = line.substring(0, sep.first).trim()
    val target = line.substring(sep.first + sep.second.length).trim()
    if (source.isEmpty() || target.isEmpty()) null else source to target
}

/** All terms as `source = target` lines, sorted by name: what [parseGlossary] reads back. */
internal fun formatGlossary(terms: List<GlossaryTermEntity>): String =
    terms.sortedBy { it.source.lowercase() }.joinToString("\n") { "${it.source} = ${it.target}" }
