package com.lume.app.ui.screens

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.CodexFactEntity
import com.lume.app.data.db.CodexRelationEntity
import com.lume.app.data.db.GLOSSARY_CONFIRMED
import com.lume.app.data.db.GLOSSARY_REJECTED
import com.lume.app.data.db.GLOSSARY_SUGGESTED
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.story.CODEX_KINDS
import com.lume.app.data.story.CodexHorizon
import com.lume.app.data.story.ImportanceTier
import com.lume.app.data.story.ScoredEntity
import com.lume.app.data.story.StoryKnowledge
import com.lume.app.data.story.cleanupNoisyRelations
import com.lume.app.data.story.entryKeys
import com.lume.app.data.story.entryVisible
import com.lume.app.data.story.factsUpTo
import com.lume.app.data.story.parseAliases
import com.lume.app.data.story.rankEntities
import com.lume.app.data.story.relationVisible
import com.lume.app.data.story.removeCodexEntry
import com.lume.app.data.story.resolveCodexHorizon
import com.lume.app.data.story.saveCodexEntry
import com.lume.app.data.story.summaryVisible
import com.lume.app.domain.Chapter
import com.lume.app.llm.AiServices
import com.lume.app.llm.nameKey
import com.lume.app.translate.acceptSuggestions
import com.lume.app.translate.confirmedDuplicates
import com.lume.app.translate.filterGlossary
import com.lume.app.translate.formatGlossary
import com.lume.app.translate.mergeTerms
import com.lume.app.translate.parseGlossary
import com.lume.app.translate.saveTerm
import com.lume.app.translate.tidyGlossary
import com.lume.app.ui.components.BackButton
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.LumeBottomSheet
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.rememberEasyDismissSheetState
import com.lume.app.ui.theme.AppColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Route of the unified Glossary & Codex hub; [codexRoute] builds it. */
const val CODEX_ROUTE = "novel_codex/{sourceId}/{titleId}?name={name}&tab={tab}&chapterId={chapterId}"

fun codexRoute(
    sourceId: String,
    titleId: String,
    titleName: String,
    tab: String = "characters",
    chapterId: String = "",
): String = buildString {
    append("novel_codex/${Uri.encode(sourceId)}/${Uri.encode(titleId)}?name=${Uri.encode(titleName)}&tab=${Uri.encode(tab)}")
    if (chapterId.isNotEmpty()) append("&chapterId=${Uri.encode(chapterId)}")
}

/** Tabs inside the unified Glossary & Codex hub. */
enum class CodexTab(val id: String, @StringRes val labelRes: Int) {
    Characters("characters", R.string.codex_tab_characters),
    Items("items", R.string.codex_tab_items),
    Organizations("orgs", R.string.codex_tab_orgs),
    Terms("terms", R.string.codex_tab_terms),
    ;

    companion object {
        fun fromId(id: String?): CodexTab = entries.firstOrNull { it.id == id } ?: Characters
    }
}

/** Sort modes for codex entity tabs. */
enum class CodexSort(@StringRes val labelRes: Int) {
    Importance(R.string.codex_sort_importance),
    Recent(R.string.codex_sort_recent),
    Name(R.string.codex_sort_name),
}

/** The label of a codex entry kind; an unknown kind reads as "Other". */
@StringRes
internal fun codexKindLabel(kind: String): Int = when (kind) {
    "character" -> R.string.codex_kind_character
    "place" -> R.string.codex_kind_place
    "group" -> R.string.codex_kind_group
    "item" -> R.string.codex_kind_item
    "term" -> R.string.codex_kind_term
    else -> R.string.codex_kind_other
}

/** Precomputed codex view state built on [Dispatchers.Default] to keep the main thread jank-free. */
private data class CodexPreparedState(
    val visibleEntries: List<CodexEntryWithAliases> = emptyList(),
    val ranked: List<ScoredEntity> = emptyList(),
    val latestFactPreview: Map<Long, String> = emptyMap(),
    val entryByNameKey: Map<String, CodexEntryWithAliases> = emptyMap(),
)

/**
 * Unified Glossary & Codex hub for one title:
 * - Characters, Items, Organizations (& Places), ranked by hidden importance/frequency score
 *   with rich detail sheets (summary, chapter facts, relations, translation spelling, pin).
 * - Terms (translation glossary): AI suggestions, duplicate merge, paste/import, copy all.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CodexScreen(
    nav: NavHostController,
    sourceId: String,
    titleId: String,
    titleName: String,
    initialTab: String = CodexTab.Characters.id,
    currentChapterId: String? = null,
) {
    val app = LocalAppContainer.current
    val resources = LocalResources.current
    val allEntries by remember(sourceId, titleId) { app.dao.codexFor(sourceId, titleId) }.collectAsStateWithLifecycle(emptyList())
    val allFacts by remember(sourceId, titleId) { app.dao.observeTitleFacts(sourceId, titleId) }.collectAsStateWithLifecycle(emptyList())
    val allRelations by remember(sourceId, titleId) { app.dao.observeTitleRelations(sourceId, titleId) }.collectAsStateWithLifecycle(emptyList())
    val terms by remember(sourceId, titleId) { app.dao.glossary(sourceId, titleId) }.collectAsStateWithLifecycle(emptyList())
    val indexedChapterCount by remember(sourceId, titleId) { app.dao.observeDigestedChapterCount(sourceId, titleId) }.collectAsStateWithLifecycle(0)

    var horizon by remember { mutableStateOf<CodexHorizon?>(null) }
    var cachedChapters by remember { mutableStateOf<List<Chapter>>(emptyList()) }
    var showSpoilers by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sourceId, titleId, currentChapterId) {
        val loaded = withContext(Dispatchers.Default) {
            val progressChapter = app.dao.getProgress(sourceId, titleId)?.chapterId
            val readIds = app.dao.readChapterIds(sourceId, titleId).toSet()
            val completedIds = app.dao.chapterProgressFor(sourceId, titleId)
                .filter { it.completed }
                .mapTo(HashSet()) { it.chapterId }
            val chapters = app.offlineCache.get(sourceId, titleId)?.chapters.orEmpty()
            val resolved = resolveCodexHorizon(
                chapters = chapters,
                liveChapterId = currentChapterId,
                progressChapterId = progressChapter,
                readChapterIds = readIds,
                completedChapterIds = completedIds,
            )
            chapters to resolved
        }
        cachedChapters = loaded.first
        horizon = loaded.second
        withContext(Dispatchers.IO) { tidyGlossary(app.dao, sourceId, titleId) }
    }

    val effectiveHorizon = if (showSpoilers) null else horizon

    val prepared by produceState(
        initialValue = CodexPreparedState(),
        key1 = allEntries,
        key2 = allFacts,
        key3 = effectiveHorizon,
    ) {
        value = withContext(Dispatchers.Default) {
            val h = effectiveHorizon
            val visible = if (h == null) {
                allEntries
            } else {
                allEntries.filter { entryVisible(it.entry, h.order, h.orderIndex) }
            }
            val currentOrder = h?.orderIndex
            val ranked = rankEntities(visible, allFacts, currentOrder)
            val factsByKey = allFacts.groupBy { it.nameKey }
            val latestPreview = HashMap<Long, String>(visible.size)
            val byKey = HashMap<String, CodexEntryWithAliases>(visible.size * 2)
            for (e in visible) {
                byKey.putIfAbsent(nameKey(e.entry.name), e)
                for (a in e.aliases) byKey.putIfAbsent(nameKey(a.alias), e)
                val keys = entryKeys(e)
                val matchedFacts = keys.flatMap { factsByKey[it].orEmpty() }
                val visibleFacts = if (h != null) {
                    factsUpTo(matchedFacts, h.order, h.orderIndex, h.includeCurrent)
                } else {
                    matchedFacts.distinctBy { it.chapterId to it.text }.sortedBy { it.chapterOrder }
                }
                visibleFacts.lastOrNull()?.text?.let { latestPreview[e.entry.id] = it }
            }
            CodexPreparedState(
                visibleEntries = visible,
                ranked = ranked,
                latestFactPreview = latestPreview,
                entryByNameKey = byKey,
            )
        }
    }

    val visibleEntries = prepared.visibleEntries
    val ranked = prepared.ranked
    val glossaryByKey = remember(terms) {
        terms.filter { it.status != GLOSSARY_REJECTED }.associateBy { nameKey(it.source) }
    }

    var activeTab by rememberSaveable { mutableStateOf(CodexTab.fromId(initialTab)) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortMode by rememberSaveable { mutableStateOf(CodexSort.Importance) }
    var showMinor by rememberSaveable { mutableStateOf(false) }
    var orgIncludePlaces by rememberSaveable { mutableStateOf(true) }
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    val detailBackStack = remember { mutableStateListOf<Long>() }
    var editingCodexId by rememberSaveable { mutableStateOf<Long?>(null) }
    var addingCodex by rememberSaveable { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var confirmClearIndexing by rememberSaveable { mutableStateOf(false) }

    // Detail sheet AI summary state
    var summarizingId by remember { mutableStateOf<Long?>(null) }
    var summarizeError by remember { mutableStateOf<String?>(null) }

    // Terms-tab state
    var termsByName by rememberSaveable { mutableStateOf(true) }
    var editingTermSource by rememberSaveable { mutableStateOf<String?>(null) }
    var addingTerm by rememberSaveable { mutableStateOf(false) }
    var importingTerms by rememberSaveable { mutableStateOf(false) }

    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val tabCounts = remember(ranked, orgIncludePlaces, terms) {
        mapOf(
            CodexTab.Characters to filterByTab(ranked, CodexTab.Characters, orgIncludePlaces).size,
            CodexTab.Items to filterByTab(ranked, CodexTab.Items, orgIncludePlaces).size,
            CodexTab.Organizations to filterByTab(ranked, CodexTab.Organizations, orgIncludePlaces).size,
            CodexTab.Terms to terms.size,
        )
    }

    val tabRanked = remember(ranked, activeTab, orgIncludePlaces) {
        filterByTab(ranked, activeTab, orgIncludePlaces)
    }
    val hasMinorToggle = remember(tabRanked) {
        tabRanked.any { it.tier != ImportanceTier.Minor } && tabRanked.any { it.tier == ImportanceTier.Minor }
    }
    val shownEntities = remember(tabRanked, query, sortMode, showMinor, hasMinorToggle) {
        val searchFiltered = filterScoredCodex(tabRanked, query)
        val tierFiltered = if (query.isNotBlank() || showMinor || !hasMinorToggle) {
            searchFiltered
        } else {
            searchFiltered.filter { it.tier != ImportanceTier.Minor }
        }
        when (sortMode) {
            CodexSort.Importance -> tierFiltered
            CodexSort.Recent -> tierFiltered.sortedWith(compareByDescending<ScoredEntity> { it.lastSeenOrder }.thenByDescending { it.score })
            CodexSort.Name -> tierFiltered.sortedBy { (it.entry.entry.displayName ?: it.entry.entry.name).lowercase() }
        }
    }

    val suggestedTerms = remember(terms) {
        terms.filter { it.status == GLOSSARY_SUGGESTED }.sortedBy { it.source.lowercase() }
    }
    val duplicates = remember(terms, query) {
        if (query.isBlank()) confirmedDuplicates(terms) else emptyList()
    }
    val confirmedTerms = remember(terms, query, termsByName) {
        filterGlossary(terms.filter { it.status != GLOSSARY_SUGGESTED }, query).let { list ->
            if (termsByName) list.sortedBy { it.source.lowercase() } else list.sortedByDescending { it.updatedAt }
        }
    }

    fun cycleSort() {
        sortMode = when (sortMode) {
            CodexSort.Importance -> CodexSort.Recent
            CodexSort.Recent -> CodexSort.Name
            CodexSort.Name -> CodexSort.Importance
        }
    }

    Scaffold(
        containerColor = AppColors.background,
        contentWindowInsets = LumeInsets.scaffold,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.codex_hub_title), color = AppColors.textPrimary)
                        if (titleName.isNotBlank()) {
                            Text(titleName, color = AppColors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                navigationIcon = { BackButton(onClick = { nav.popBackStack() }) },
                actions = {
                    if (activeTab == CodexTab.Terms) {
                        IconButton(onClick = { termsByName = !termsByName }) {
                            Icon(
                                Icons.Outlined.SortByAlpha,
                                stringResource(if (termsByName) R.string.glossary_sort_newest else R.string.glossary_sort_name),
                                tint = if (termsByName) AppColors.accent else AppColors.textSecondary,
                            )
                        }
                        IconButton(onClick = { importingTerms = true }) {
                            Icon(Icons.Outlined.ContentPaste, stringResource(R.string.glossary_import), tint = AppColors.textSecondary)
                        }
                        IconButton(onClick = { clipboard.setText(AnnotatedString(formatGlossary(terms))) }, enabled = terms.isNotEmpty()) {
                            Icon(Icons.Outlined.ContentCopy, stringResource(R.string.glossary_copy_all), tint = AppColors.textSecondary)
                        }
                    } else {
                        IconButton(onClick = ::cycleSort) {
                            Icon(
                                Icons.Outlined.SortByAlpha,
                                stringResource(R.string.codex_sort_cycle),
                                tint = if (sortMode != CodexSort.Importance) AppColors.accent else AppColors.textSecondary,
                            )
                        }
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, stringResource(R.string.lookup_more), tint = AppColors.textSecondary)
                            }
                            DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.codex_clean_relations)) },
                                    onClick = {
                                        overflowOpen = false
                                        scope.launch {
                                            val removed = withContext(Dispatchers.IO) {
                                                cleanupNoisyRelations(app.dao, sourceId, titleId)
                                            }
                                            val msg = if (removed > 0) {
                                                resources.getQuantityString(R.plurals.codex_cleaned_relations, removed, removed)
                                            } else {
                                                resources.getString(R.string.codex_cleaned_relations_none)
                                            }
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chapters_clear_indexing), color = AppColors.danger) },
                                    onClick = {
                                        overflowOpen = false
                                        confirmClearIndexing = true
                                    },
                                )
                            }
                        }
                    }
                },
                windowInsets = LumeInsets.topBar,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.background),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { if (activeTab == CodexTab.Terms) addingTerm = true else addingCodex = true },
                containerColor = AppColors.accent,
            ) {
                Icon(
                    Icons.Outlined.Add,
                    stringResource(if (activeTab == CodexTab.Terms) R.string.translate_glossary_add else R.string.codex_add),
                    tint = AppColors.onAccent,
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = activeTab.ordinal, containerColor = AppColors.background) {
                CodexTab.entries.forEach { tab ->
                    val count = tabCounts[tab] ?: 0
                    val label = stringResource(tab.labelRes)
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        text = {
                            Text(
                                text = if (count > 0) "$label ($count)" else label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "search-bar") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            placeholder = {
                                Text(
                                    stringResource(
                                        if (activeTab == CodexTab.Terms) R.string.glossary_search else R.string.codex_search,
                                    ),
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (activeTab != CodexTab.Terms) {
                            horizon?.let { h ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(AppColors.surface)
                                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (showSpoilers) {
                                            stringResource(R.string.codex_horizon_all)
                                        } else {
                                            stringResource(R.string.codex_horizon_upto, h.chapterLabel)
                                        },
                                        color = if (showSpoilers) AppColors.danger else AppColors.textSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { showSpoilers = !showSpoilers }) {
                                        Text(
                                            stringResource(if (showSpoilers) R.string.codex_hide_spoilers else R.string.codex_show_spoilers),
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = sortMode != CodexSort.Importance,
                                    onClick = ::cycleSort,
                                    label = { Text(stringResource(sortMode.labelRes)) },
                                )
                                if (hasMinorToggle) {
                                    FilterChip(
                                        selected = showMinor,
                                        onClick = { showMinor = !showMinor },
                                        label = { Text(stringResource(R.string.codex_show_minor)) },
                                    )
                                }
                                if (activeTab == CodexTab.Organizations) {
                                    FilterChip(
                                        selected = orgIncludePlaces,
                                        onClick = { orgIncludePlaces = !orgIncludePlaces },
                                        label = { Text(stringResource(R.string.codex_include_places)) },
                                    )
                                }
                            }
                            Text(
                                when {
                                    tabRanked.isEmpty() -> stringResource(R.string.codex_empty)
                                    shownEntities.isEmpty() -> stringResource(R.string.library_no_results)
                                    else -> pluralStringResource(R.plurals.codex_count, shownEntities.size, shownEntities.size)
                                },
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                            )
                        } else {
                            Text(
                                if (terms.isEmpty()) stringResource(R.string.glossary_empty)
                                else pluralStringResource(R.plurals.glossary_count, terms.size, terms.size),
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                            )
                            Text(stringResource(R.string.translate_glossary_hint), color = AppColors.textSecondary, fontSize = 12.sp)
                        }
                    }
                }

                if (activeTab != CodexTab.Terms) {
                    items(shownEntities, key = { it.entry.entry.id }) { scored ->
                        val e = scored.entry
                        val term = glossaryByKey[nameKey(e.entry.name)]
                        val display = e.entry.displayName?.takeIf { it.isNotBlank() } ?: term?.target
                        val summary = effectiveHorizon?.let { h ->
                            e.entry.summary?.takeIf { summaryVisible(e.entry, h.order, h.orderIndex, h.includeCurrent) }
                        } ?: e.entry.summary
                        val preview = e.entry.note ?: summary ?: prepared.latestFactPreview[e.entry.id]
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.surface)
                                .clickable {
                                    detailBackStack.clear()
                                    summarizeError = null
                                    detailId = e.entry.id
                                }
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (e.entry.pinned) {
                                    Icon(Icons.Outlined.PushPin, null, tint = AppColors.accent, modifier = Modifier.size(15.dp))
                                }
                                Text(
                                    text = if (!display.isNullOrBlank() && !display.equals(e.entry.name, true)) {
                                        "$display (${e.entry.name})"
                                    } else {
                                        e.entry.name
                                    },
                                    color = AppColors.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Text(stringResource(codexKindLabel(e.entry.kind)), color = AppColors.accentText, fontSize = 12.sp)
                                if (scored.mentionCount > 0) {
                                    Text(
                                        pluralStringResource(R.plurals.codex_chapters_short, scored.mentionCount, scored.mentionCount),
                                        color = AppColors.textTertiary,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            if (e.aliases.isNotEmpty()) {
                                Text(
                                    e.aliases.joinToString(", ") { it.alias },
                                    color = AppColors.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!preview.isNullOrBlank()) {
                                Text(preview, color = AppColors.textSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    if (suggestedTerms.isNotEmpty()) {
                        item(key = "suggested-head") {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        pluralStringResource(R.plurals.glossary_suggested_title, suggestedTerms.size, suggestedTerms.size),
                                        color = AppColors.textPrimary,
                                        fontSize = 15.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { scope.launch { acceptSuggestions(app, suggestedTerms) } }) {
                                        Text(stringResource(R.string.glossary_accept_all))
                                    }
                                }
                                Text(stringResource(R.string.glossary_suggested_hint), color = AppColors.textSecondary, fontSize = 12.sp)
                            }
                        }
                        items(suggestedTerms, key = { "s:" + it.source }) { term ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AppColors.surface)
                                    .clickable { editingTermSource = term.source }
                                    .heightIn(min = 52.dp)
                                    .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${term.source} → ${term.target}", color = AppColors.textPrimary, fontSize = 15.sp)
                                    term.kind?.let { Text(stringResource(codexKindLabel(it)), color = AppColors.textSecondary, fontSize = 12.sp) }
                                }
                                IconButton(onClick = { scope.launch { acceptSuggestions(app, listOf(term)) } }) {
                                    Icon(Icons.Outlined.Check, stringResource(R.string.glossary_accept), tint = AppColors.accent)
                                }
                                IconButton(onClick = {
                                    scope.launch { app.dao.setGlossaryStatus(sourceId, titleId, term.source, GLOSSARY_REJECTED, System.currentTimeMillis()) }
                                }) {
                                    Icon(Icons.Outlined.Close, stringResource(R.string.glossary_reject), tint = AppColors.textSecondary)
                                }
                            }
                        }
                        item(key = "suggested-end") { Spacer(Modifier.padding(bottom = 12.dp)) }
                    }
                    if (duplicates.isNotEmpty()) {
                        item(key = "dup-head") {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                Text(stringResource(R.string.glossary_duplicates_title), color = AppColors.textPrimary, fontSize = 15.sp)
                                Text(stringResource(R.string.glossary_duplicates_hint), color = AppColors.textSecondary, fontSize = 12.sp)
                            }
                        }
                        items(duplicates, key = { "d:" + it.first().source }) { group ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AppColors.surface)
                                    .heightIn(min = 52.dp)
                                    .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    group.forEach { t -> Text("${t.source} → ${t.target}", color = AppColors.textPrimary, fontSize = 14.sp) }
                                }
                                TextButton(onClick = { scope.launch { mergeTerms(app, group) } }) { Text(stringResource(R.string.glossary_merge)) }
                            }
                        }
                        item(key = "dup-end") { Spacer(Modifier.padding(bottom = 12.dp)) }
                    }
                    items(confirmedTerms, key = { "t:" + it.source }) { term ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.surface)
                                .clickable { editingTermSource = term.source }
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(term.source, color = AppColors.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Text("→", color = AppColors.textSecondary, fontSize = 15.sp)
                            Text(term.target, color = AppColors.accentText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
                item(key = "end") { Spacer(Modifier.padding(bottom = 88.dp)) }
            }
        }
    }

    // ---- Entity Detail Sheet (uses LumeBottomSheet) ----
    val detailEntry = visibleEntries.firstOrNull { it.entry.id == detailId }
    if (detailEntry != null) {
        val sheetState = rememberEasyDismissSheetState()
        val facts = remember(detailEntry, allFacts, effectiveHorizon) {
            val keys = entryKeys(detailEntry).toSet()
            val matching = allFacts.filter { it.nameKey in keys }
            val h = effectiveHorizon
            if (h != null) {
                factsUpTo(matching, h.order, h.orderIndex, h.includeCurrent)
            } else {
                matching.distinctBy { it.chapterId to it.text }.sortedBy { it.chapterOrder }
            }
        }
        val chapterLabels = horizon?.chapterLabels.orEmpty()
        val relations = remember(detailEntry, allRelations, effectiveHorizon) {
            val h = effectiveHorizon
            allRelations.filter {
                (it.fromName.equals(detailEntry.entry.name, true) || it.toName.equals(detailEntry.entry.name, true)) &&
                    (h == null || relationVisible(it, h.order, h.orderIndex, h.includeCurrent))
            }
        }
        val visibleSummary = remember(detailEntry, effectiveHorizon) {
            val h = effectiveHorizon
            detailEntry.entry.summary?.takeIf {
                h == null || summaryVisible(detailEntry.entry, h.order, h.orderIndex, h.includeCurrent)
            }
        }
        val summaryHidden = detailEntry.entry.summary != null && visibleSummary == null
        val glossaryTarget = glossaryByKey[nameKey(detailEntry.entry.name)]?.target ?: detailEntry.entry.displayName
        val canSummarize = remember(horizon, cachedChapters) {
            AiServices.utilityConfig(app) != null && !app.prefs.incognito.value && horizon != null && cachedChapters.isNotEmpty()
        }

        LumeBottomSheet(
            onDismissRequest = {
                detailId = null
                detailBackStack.clear()
                summarizeError = null
            },
            sheetState = sheetState,
        ) {
            EntityDetailSheet(
                entry = detailEntry,
                glossaryTarget = glossaryTarget,
                visibleSummary = visibleSummary,
                summaryHidden = summaryHidden,
                facts = facts,
                chapterLabels = chapterLabels,
                relations = relations,
                entryByNameKey = prepared.entryByNameKey,
                glossaryByKey = glossaryByKey,
                canGoBack = detailBackStack.isNotEmpty(),
                onGoBack = {
                    if (detailBackStack.isNotEmpty()) {
                        summarizeError = null
                        detailId = detailBackStack.removeAt(detailBackStack.lastIndex)
                    }
                },
                onOpenRelated = { target ->
                    detailBackStack.add(detailEntry.entry.id)
                    summarizeError = null
                    detailId = target.entry.id
                },
                canSummarize = canSummarize,
                summarizing = summarizingId == detailEntry.entry.id,
                summarizeError = if (summarizingId == null) summarizeError else null,
                onSummarize = {
                    val config = AiServices.utilityConfig(app) ?: return@EntityDetailSheet
                    val h = horizon ?: return@EntityDetailSheet
                    val currentCh = cachedChapters.firstOrNull { it.id == h.chapterId } ?: return@EntityDetailSheet
                    val targetEntry = detailEntry
                    summarizingId = targetEntry.entry.id
                    summarizeError = null
                    scope.launch {
                        try {
                            val prefs = app.dao.getTitlePrefs(sourceId, titleId)
                            val lang = prefs?.novelTranslateTo ?: Locale.getDefault().language.ifBlank { "en" }
                            StoryKnowledge(app, sourceId, titleId).summarize(
                                client = AiServices.client(app, config),
                                entry = targetEntry,
                                codex = app.dao.codexOnce(sourceId, titleId),
                                chapters = cachedChapters,
                                current = currentCh,
                                mentions = emptyList(),
                                lang = lang,
                                fill = 0,
                                text = { ch -> app.dao.chapterBlocks(sourceId, titleId, ch.id).map { it.text }.takeIf { it.isNotEmpty() } },
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            summarizeError = e.message ?: e.toString()
                        } finally {
                            if (summarizingId == targetEntry.entry.id) summarizingId = null
                        }
                    }
                },
                onTogglePin = {
                    scope.launch {
                        app.dao.setCodexPinned(detailEntry.entry.id, !detailEntry.entry.pinned, System.currentTimeMillis())
                    }
                },
                onEdit = {
                    detailId = null
                    detailBackStack.clear()
                    editingCodexId = detailEntry.entry.id
                },
                onDelete = {
                    detailId = null
                    detailBackStack.clear()
                    scope.launch { removeCodexEntry(app.dao, detailEntry.entry) }
                },
                onDeleteRelation = { rel -> scope.launch { app.dao.deleteRelation(rel.id) } },
            )
        }
    }

    // ---- Codex Add / Edit Dialog ----
    val editingCodex = visibleEntries.firstOrNull { it.entry.id == editingCodexId }
    if (addingCodex || editingCodex != null) {
        val initialTranslation = editingCodex?.let {
            it.entry.displayName ?: glossaryByKey[nameKey(it.entry.name)]?.target
        }.orEmpty()
        CodexEditDialog(
            initial = editingCodex,
            initialName = "",
            initialTranslation = initialTranslation,
            defaultKind = when (activeTab) {
                CodexTab.Characters -> "character"
                CodexTab.Items -> "item"
                CodexTab.Organizations -> "group"
                CodexTab.Terms -> "other"
            },
            onSave = { name, kind, note, aliases, translation ->
                scope.launch {
                    saveCodexEntry(app.dao, sourceId, titleId, editingCodex?.entry, name, kind, note, aliases, displayName = translation)
                    if (translation.isNotBlank()) {
                        app.dao.upsertGlossaryTerm(
                            GlossaryTermEntity(sourceId, titleId, name, translation.trim(), System.currentTimeMillis(), GLOSSARY_CONFIRMED, kind),
                        )
                    }
                }
                addingCodex = false
                editingCodexId = null
            },
            onDelete = editingCodex?.let { c -> { scope.launch { removeCodexEntry(app.dao, c.entry) }; editingCodexId = null } },
            onDismiss = {
                addingCodex = false
                editingCodexId = null
            },
        )
    }

    // ---- Glossary Term Add / Edit / Import Dialogs ----
    val currentTerm = terms.firstOrNull { it.source == editingTermSource }
    if (addingTerm || currentTerm != null) {
        HubTermDialog(
            initial = currentTerm,
            onSave = { source, target ->
                scope.launch {
                    if (currentTerm != null && currentTerm.source != source.trim()) {
                        app.dao.deleteGlossaryTerm(sourceId, titleId, currentTerm.source)
                    }
                    saveTerm(app, sourceId, titleId, source, target)
                }
                addingTerm = false
                editingTermSource = null
            },
            onDelete = currentTerm?.let { t ->
                { scope.launch { app.dao.deleteGlossaryTerm(sourceId, titleId, t.source) }; editingTermSource = null }
            },
            onDismiss = {
                addingTerm = false
                editingTermSource = null
            },
        )
    }
    if (importingTerms) {
        HubImportDialog(
            onImport = { lines ->
                parseGlossary(lines).forEach { (s, t) -> saveTerm(app, sourceId, titleId, s, t) }
                importingTerms = false
            },
            onDismiss = { importingTerms = false },
        )
    }
    if (confirmClearIndexing) {
        AlertDialog(
            onDismissRequest = { confirmClearIndexing = false },
            title = { Text(stringResource(R.string.dialog_clear_indexing_title)) },
            text = { Text(stringResource(R.string.dialog_clear_indexing_text, indexedChapterCount)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearIndexing = false
                        detailId = null
                        detailBackStack.clear()
                        scope.launch {
                            withContext(Dispatchers.IO) { app.dao.clearTitleIndexing(sourceId, titleId) }
                            snackbarHostState.showSnackbar(resources.getString(R.string.codex_indexing_cleared))
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_delete), color = AppColors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearIndexing = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun EntityDetailSheet(
    entry: CodexEntryWithAliases,
    glossaryTarget: String?,
    visibleSummary: String?,
    summaryHidden: Boolean,
    facts: List<CodexFactEntity>,
    chapterLabels: Map<String, String>,
    relations: List<CodexRelationEntity>,
    entryByNameKey: Map<String, CodexEntryWithAliases>,
    glossaryByKey: Map<String, GlossaryTermEntity>,
    canGoBack: Boolean,
    onGoBack: () -> Unit,
    onOpenRelated: (CodexEntryWithAliases) -> Unit,
    canSummarize: Boolean,
    summarizing: Boolean,
    summarizeError: String?,
    onSummarize: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDeleteRelation: (CodexRelationEntity) -> Unit,
) {
    var showAllFacts by remember(entry.entry.id) { mutableStateOf(false) }
    val primaryTitle = glossaryTarget?.takeIf { it.isNotBlank() } ?: entry.entry.name
    val secondaryName = entry.entry.name.takeIf { !it.equals(primaryTitle, ignoreCase = true) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canGoBack) {
                IconButton(onClick = onGoBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.cd_back), tint = AppColors.textSecondary)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(primaryTitle, color = AppColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                if (secondaryName != null) {
                    Text(secondaryName, color = AppColors.accentText, fontSize = 13.sp)
                }
            }
            Text(
                stringResource(codexKindLabel(entry.entry.kind)),
                color = AppColors.accentText,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.accentMuted)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            IconButton(onClick = onTogglePin) {
                Icon(
                    Icons.Outlined.PushPin,
                    stringResource(if (entry.entry.pinned) R.string.codex_unpin else R.string.codex_pin),
                    tint = if (entry.entry.pinned) AppColors.accent else AppColors.textSecondary,
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Outlined.Edit, stringResource(R.string.lookup_codex_edit), tint = AppColors.textSecondary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.action_delete), tint = AppColors.danger)
            }
        }
        if (entry.aliases.isNotEmpty()) {
            Text(entry.aliases.joinToString(", ") { it.alias }, color = AppColors.textSecondary, fontSize = 13.sp)
        }
        entry.entry.note?.let {
            Text(it, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
        }
        if (visibleSummary != null) {
            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))
            Text(stringResource(R.string.codex_summary_label), color = AppColors.textTertiary, fontSize = 12.sp)
            Text(visibleSummary, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
        } else if (summaryHidden) {
            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))
            Text(stringResource(R.string.codex_summary_hidden), color = AppColors.textTertiary, fontSize = 12.sp)
        }
        when {
            summarizing -> {
                Text(stringResource(R.string.codex_summary_writing), color = AppColors.textTertiary, fontSize = 12.sp)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            canSummarize -> {
                TextButton(onClick = onSummarize) {
                    Text(stringResource(if (visibleSummary == null) R.string.codex_summarize else R.string.codex_summarize_again))
                }
            }
        }
        summarizeError?.let {
            Text(stringResource(R.string.codex_summary_failed, it), color = AppColors.danger, fontSize = 12.sp)
        }
        if (facts.isNotEmpty()) {
            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))
            Text(stringResource(R.string.codex_facts), color = AppColors.textTertiary, fontSize = 12.sp)
            val shown = if (showAllFacts) facts else facts.takeLast(DETAIL_FACTS_COLLAPSED)
            if (shown.size < facts.size) {
                TextButton(onClick = { showAllFacts = true }) {
                    Text(stringResource(R.string.codex_facts_all, facts.size))
                }
            }
            shown.forEach { f ->
                val label = chapterLabels[f.chapterId] ?: f.chapterId
                Text(stringResource(R.string.codex_fact, label, f.text), color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        if (relations.isNotEmpty()) {
            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))
            Text(stringResource(R.string.codex_relations), color = AppColors.textTertiary, fontSize = 12.sp)
            relations.forEach { r ->
                val isForward = r.fromName.equals(entry.entry.name, true)
                val otherRaw = if (isForward) r.toName else r.fromName
                val otherEntry = entryByNameKey[nameKey(otherRaw)]
                val otherDisplay = otherEntry?.entry?.displayName?.takeIf { it.isNotBlank() }
                    ?: glossaryByKey[nameKey(otherRaw)]?.target
                    ?: otherRaw
                val line = if (isForward) {
                    stringResource(R.string.codex_relation, otherDisplay, r.label)
                } else {
                    stringResource(R.string.codex_relation_reverse, otherDisplay, r.label)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .then(if (otherEntry != null) Modifier.clickable { onOpenRelated(otherEntry) } else Modifier)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = line,
                        color = if (otherEntry != null) AppColors.accentText else AppColors.textPrimary,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onDeleteRelation(r) }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.codex_relation_remove), tint = AppColors.textTertiary)
                    }
                }
            }
        }
    }
}

private const val DETAIL_FACTS_COLLAPSED = 6

/**
 * Name, kind, translation spelling, other spellings (comma-separated), and note of a codex entry.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexEditDialog(
    initial: CodexEntryWithAliases?,
    initialName: String,
    initialTranslation: String = "",
    defaultKind: String = "other",
    onSave: (name: String, kind: String, note: String, aliases: List<String>, translation: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.entry?.name ?: initialName) }
    var translation by rememberSaveable { mutableStateOf(initialTranslation) }
    var kind by rememberSaveable { mutableStateOf(initial?.entry?.kind ?: defaultKind) }
    var aliases by rememberSaveable { mutableStateOf(initial?.aliases?.joinToString(", ") { it.alias }.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(initial?.entry?.note.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.codex_new else R.string.codex_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.codex_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(translation, { translation = it }, label = { Text(stringResource(R.string.translate_glossary_target)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.codex_kind), color = AppColors.textSecondary, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CODEX_KINDS.forEach { k ->
                        ChoiceChip(label = stringResource(codexKindLabel(k)), selected = k == kind, onClick = { kind = k })
                    }
                }
                OutlinedTextField(aliases, { aliases = it }, label = { Text(stringResource(R.string.codex_aliases)) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.codex_note)) }, minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim(), kind, note, parseAliases(aliases, name), translation.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete), color = AppColors.danger) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

@Composable
private fun HubTermDialog(
    initial: GlossaryTermEntity?,
    onSave: (String, String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var source by rememberSaveable { mutableStateOf(initial?.source.orEmpty()) }
    var target by rememberSaveable { mutableStateOf(initial?.target.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.glossary_new_term else R.string.glossary_edit_term)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(source, { source = it }, label = { Text(stringResource(R.string.translate_glossary_source)) }, singleLine = true)
                OutlinedTextField(target, { target = it }, label = { Text(stringResource(R.string.translate_glossary_target)) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(source, target) }, enabled = source.isNotBlank() && target.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete), color = AppColors.danger) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

@Composable
private fun HubImportDialog(onImport: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val count = parseGlossary(text).size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.glossary_import)) },
        text = {
            Column {
                Text(stringResource(R.string.glossary_import_hint), color = AppColors.textSecondary, fontSize = 13.sp)
                OutlinedTextField(text, { text = it }, minLines = 6, maxLines = 12, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(text) }, enabled = count > 0) {
                Text(pluralStringResource(R.plurals.glossary_import_count, count, count))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Filters ranked entries to the selected [CodexTab]. */
internal fun filterByTab(ranked: List<ScoredEntity>, tab: CodexTab, includePlaces: Boolean = true): List<ScoredEntity> =
    when (tab) {
        CodexTab.Characters -> ranked.filter { it.entry.entry.kind == "character" }
        CodexTab.Items -> ranked.filter { it.entry.entry.kind == "item" }
        CodexTab.Organizations -> ranked.filter {
            val k = it.entry.entry.kind
            k == "group" || (includePlaces && k == "place") || k == "term" || k == "other"
        }
        CodexTab.Terms -> ranked
    }

/** Scored entries whose name, display name, aliases, or note contain [query], ignoring case. */
internal fun filterScoredCodex(entries: List<ScoredEntity>, query: String): List<ScoredEntity> {
    val q = query.trim()
    if (q.isEmpty()) return entries
    return entries.filter { s ->
        val e = s.entry
        e.entry.name.contains(q, ignoreCase = true) ||
            e.entry.displayName.orEmpty().contains(q, ignoreCase = true) ||
            e.entry.note.orEmpty().contains(q, ignoreCase = true) ||
            e.aliases.any { it.alias.contains(q, ignoreCase = true) }
    }
}

/** Entries whose name, aliases or note contain [query], ignoring case. */
internal fun filterCodex(entries: List<CodexEntryWithAliases>, query: String): List<CodexEntryWithAliases> {
    val q = query.trim()
    if (q.isEmpty()) return entries
    return entries.filter { e ->
        e.entry.name.contains(q, ignoreCase = true) ||
            e.entry.displayName.orEmpty().contains(q, ignoreCase = true) ||
            e.entry.note.orEmpty().contains(q, ignoreCase = true) ||
            e.aliases.any { it.alias.contains(q, ignoreCase = true) }
    }
}
