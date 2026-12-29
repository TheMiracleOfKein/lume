package com.lume.app.ui.screens

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.db.CODEX_AI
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
import com.lume.app.ui.components.ActionSheetDivider
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.BackButton
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeBadge
import com.lume.app.ui.components.LoadingBox
import com.lume.app.ui.components.LumeBottomSheet
import com.lume.app.ui.components.LumeEmptyState
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.LumePillChip
import com.lume.app.ui.components.LumeSearchField
import com.lume.app.ui.components.ReaderSettingsCard
import com.lume.app.ui.components.SheetHeader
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

internal fun codexKindIcon(kind: String): ImageVector = when (kind) {
    "character" -> Icons.Outlined.PersonOutline
    "place" -> Icons.Outlined.Place
    "group" -> Icons.Outlined.Groups
    "item" -> Icons.Outlined.Inventory2
    "term" -> Icons.Outlined.Translate
    else -> Icons.Outlined.AutoAwesome
}

private fun codexTabIcon(tab: CodexTab): ImageVector = when (tab) {
    CodexTab.Characters -> Icons.Outlined.PersonOutline
    CodexTab.Items -> Icons.Outlined.Inventory2
    CodexTab.Organizations -> Icons.Outlined.AccountBalance
    CodexTab.Terms -> Icons.Outlined.Translate
}

/** Precomputed codex view state built on [Dispatchers.Default] to keep the main thread jank-free. */
private data class CodexPreparedState(
    val visibleEntries: List<CodexEntryWithAliases> = emptyList(),
    val ranked: List<ScoredEntity> = emptyList(),
    val latestFactPreview: Map<Long, String> = emptyMap(),
    val entryByNameKey: Map<String, CodexEntryWithAliases> = emptyMap(),
    val entryNameKeyById: Map<Long, String> = emptyMap(),
    val ready: Boolean = false,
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
    var horizonLoaded by remember { mutableStateOf(false) }
    var cachedChapters by remember { mutableStateOf<List<Chapter>>(emptyList()) }
    var showSpoilers by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sourceId, titleId, currentChapterId) {
        val loaded = withContext(Dispatchers.Default) {
            val progressChapter = app.dao.getProgress(sourceId, titleId)?.chapterId
            val readIds = app.dao.readChapterIds(sourceId, titleId).toSet()
            val completedIds = app.dao.chapterProgressFor(sourceId, titleId)
                .filter { it.completed }
                .mapTo(HashSet()) { it.chapterId }
            val chapters = app.titles.peek(sourceId, titleId)?.chapters
                ?: app.offlineCache.get(sourceId, titleId)?.chapters.orEmpty()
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
        horizonLoaded = true
        withContext(Dispatchers.IO) { tidyGlossary(app.dao, sourceId, titleId) }
    }

    val effectiveHorizon = if (showSpoilers) null else horizon

    val prepared by produceState(
        initialValue = CodexPreparedState(),
        key1 = allEntries,
        key2 = allFacts,
        key3 = if (horizonLoaded) effectiveHorizon else Unit,
    ) {
        if (!horizonLoaded) return@produceState
        value = withContext(Dispatchers.Default) {
            val h = effectiveHorizon
            val visible = if (h == null) {
                allEntries
            } else {
                allEntries.filter { entryVisible(it.entry, h.order, h.orderIndex) }
            }
            val currentOrder = h?.orderIndex
            val factsByKey = allFacts.groupBy { it.nameKey }
            val keysByEntryId = HashMap<Long, List<String>>(visible.size)
            val nameKeyById = HashMap<Long, String>(visible.size)
            val byKey = HashMap<String, CodexEntryWithAliases>(visible.size * 2)
            for (e in visible) {
                val primaryKey = nameKey(e.entry.name)
                nameKeyById[e.entry.id] = primaryKey
                byKey.putIfAbsent(primaryKey, e)
                val keys = ArrayList<String>(1 + e.aliases.size)
                keys.add(primaryKey)
                for (a in e.aliases) {
                    val aliasKey = nameKey(a.alias)
                    byKey.putIfAbsent(aliasKey, e)
                    if (aliasKey !in keys) keys.add(aliasKey)
                }
                keysByEntryId[e.entry.id] = keys
            }
            val ranked = rankEntities(
                entries = visible,
                allFacts = allFacts,
                currentOrder = currentOrder,
                precomputedFactsByKey = factsByKey,
                precomputedKeysByEntryId = keysByEntryId,
            )
            val latestPreview = HashMap<Long, String>(visible.size)
            for (e in visible) {
                val keys = keysByEntryId[e.entry.id].orEmpty()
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
                entryNameKeyById = nameKeyById,
                ready = true,
            )
        }
    }

    val visibleEntries = prepared.visibleEntries
    val ranked = prepared.ranked
    val glossaryByKey by produceState(initialValue = emptyMap<String, GlossaryTermEntity>(), key1 = terms) {
        value = withContext(Dispatchers.Default) {
            terms.filter { it.status != GLOSSARY_REJECTED }.associateBy { nameKey(it.source) }
        }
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
    var actionsSheetOpen by rememberSaveable { mutableStateOf(false) }
    var confirmClearIndexing by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteEntryId by rememberSaveable { mutableStateOf<Long?>(null) }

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
                    IconButton(onClick = { actionsSheetOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.lookup_more), tint = AppColors.textPrimary)
                    }
                },
                windowInsets = LumeInsets.topBar,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.background),
            )
        },
        floatingActionButton = {
            val showFab = if (activeTab == CodexTab.Terms) {
                terms.isNotEmpty()
            } else {
                tabRanked.isNotEmpty()
            }
            if (showFab) {
                FloatingActionButton(
                    onClick = { if (activeTab == CodexTab.Terms) addingTerm = true else addingCodex = true },
                    containerColor = AppColors.accent,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(
                        Icons.Outlined.Add,
                        stringResource(if (activeTab == CodexTab.Terms) R.string.translate_glossary_add else R.string.codex_add),
                        tint = AppColors.onAccent,
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryScrollableTabRow(
                selectedTabIndex = activeTab.ordinal,
                containerColor = AppColors.background,
                edgePadding = 12.dp,
                divider = { HorizontalDivider(color = AppColors.divider) },
                indicator = {
                    TabRowDefaults.PrimaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(activeTab.ordinal, matchContentSize = true),
                        width = Dp.Unspecified,
                        color = AppColors.accent,
                    )
                },
            ) {
                CodexTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val count = tabCounts[tab] ?: 0
                    Tab(
                        selected = selected,
                        onClick = { activeTab = tab },
                        selectedContentColor = AppColors.accentText,
                        unselectedContentColor = AppColors.textSecondary,
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = codexTabIcon(tab),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(tab.labelRes),
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                                if (count > 0) {
                                    LumeBadge(
                                        text = count.toString(),
                                        containerColor = if (selected) AppColors.accent.copy(alpha = 0.18f) else AppColors.card,
                                        contentColor = if (selected) AppColors.accentText else AppColors.textSecondary,
                                    )
                                }
                            }
                        },
                    )
                }
            }

            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "search-bar") {
                    Column(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LumeSearchField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = stringResource(
                                if (activeTab == CodexTab.Terms) R.string.glossary_search else R.string.codex_search,
                            ),
                        )
                        if (activeTab != CodexTab.Terms) {
                            val h = horizon
                            if (h != null) {
                                val bannerShape = RoundedCornerShape(14.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(bannerShape)
                                        .background(if (showSpoilers) AppColors.danger.copy(alpha = 0.10f) else AppColors.surface)
                                        .border(
                                            1.dp,
                                            if (showSpoilers) AppColors.danger.copy(alpha = 0.35f) else AppColors.divider,
                                            bannerShape,
                                        )
                                        .clickable { showSpoilers = !showSpoilers }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (showSpoilers) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                        contentDescription = null,
                                        tint = if (showSpoilers) AppColors.danger else AppColors.accentText,
                                        modifier = Modifier.size(16.dp),
                                    )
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
                                    Text(
                                        text = stringResource(if (showSpoilers) R.string.codex_hide_spoilers else R.string.codex_show_spoilers),
                                        color = if (showSpoilers) AppColors.danger else AppColors.accentText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            } else if (horizonLoaded && allEntries.isNotEmpty()) {
                                val bannerShape = RoundedCornerShape(14.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(bannerShape)
                                        .background(AppColors.surface)
                                        .border(1.dp, AppColors.divider, bannerShape)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Visibility,
                                        contentDescription = null,
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.codex_spoiler_guard_unavailable),
                                        color = AppColors.textSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            if (tabRanked.isNotEmpty() || activeTab == CodexTab.Organizations) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LumePillChip(
                                        label = stringResource(sortMode.labelRes),
                                        selected = sortMode != CodexSort.Importance,
                                        leadingIcon = Icons.Outlined.SwapVert,
                                        onClick = ::cycleSort,
                                    )
                                    if (hasMinorToggle) {
                                        LumePillChip(
                                            label = stringResource(R.string.codex_show_minor),
                                            selected = showMinor,
                                            onClick = { showMinor = !showMinor },
                                        )
                                    }
                                    if (activeTab == CodexTab.Organizations) {
                                        LumePillChip(
                                            label = stringResource(R.string.codex_include_places),
                                            selected = orgIncludePlaces,
                                            onClick = { orgIncludePlaces = !orgIncludePlaces },
                                        )
                                    }
                                }
                            }
                            if (shownEntities.isNotEmpty()) {
                                Text(
                                    pluralStringResource(R.plurals.codex_count, shownEntities.size, shownEntities.size),
                                    color = AppColors.textTertiary,
                                    fontSize = 12.sp,
                                )
                            }
                        } else {
                            if (terms.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LumePillChip(
                                        label = stringResource(if (termsByName) R.string.glossary_sort_name else R.string.glossary_sort_newest),
                                        selected = !termsByName,
                                        leadingIcon = Icons.Outlined.SortByAlpha,
                                        onClick = { termsByName = !termsByName },
                                    )
                                    Text(
                                        pluralStringResource(R.plurals.glossary_count, terms.size, terms.size),
                                        color = AppColors.textTertiary,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeTab != CodexTab.Terms) {
                    if (!prepared.ready) {
                        item(key = "codex-loading") {
                            LoadingBox(Modifier.fillMaxWidth().height(240.dp))
                        }
                    } else if (shownEntities.isEmpty()) {
                        item(key = "codex-empty") {
                            LumeEmptyState(
                                icon = if (query.isNotBlank()) Icons.Outlined.Search else codexTabIcon(activeTab),
                                title = stringResource(if (tabRanked.isEmpty()) R.string.codex_empty_title else R.string.library_no_results),
                                message = if (tabRanked.isEmpty()) stringResource(R.string.codex_empty) else null,
                                actionLabel = if (tabRanked.isEmpty()) stringResource(R.string.codex_add) else null,
                                onAction = if (tabRanked.isEmpty()) { { addingCodex = true } } else null,
                            )
                        }
                    } else {
                        items(shownEntities, key = { it.entry.entry.id }) { scored ->
                            val e = scored.entry
                            val term = prepared.entryNameKeyById[e.entry.id]?.let { glossaryByKey[it] }
                            val display = e.entry.displayName?.takeIf { it.isNotBlank() } ?: term?.target
                            val summary = effectiveHorizon?.let { h ->
                                e.entry.summary?.takeIf { summaryVisible(e.entry, h.order, h.orderIndex, h.includeCurrent) }
                            } ?: e.entry.summary
                            val preview = e.entry.note ?: summary ?: prepared.latestFactPreview[e.entry.id]
                            CodexEntityCard(
                                entry = e,
                                display = display,
                                preview = preview,
                                mentionCount = scored.mentionCount,
                                showKindBadge = activeTab == CodexTab.Organizations,
                                onClick = {
                                    detailBackStack.clear()
                                    summarizeError = null
                                    detailId = e.entry.id
                                },
                            )
                        }
                    }
                } else {
                    if (terms.isEmpty()) {
                        item(key = "terms-empty") {
                            LumeEmptyState(
                                icon = Icons.Outlined.Translate,
                                title = stringResource(R.string.codex_empty_title),
                                message = stringResource(R.string.glossary_empty),
                                actionLabel = stringResource(R.string.translate_glossary_add),
                                onAction = { addingTerm = true },
                            )
                        }
                    } else {
                        if (suggestedTerms.isNotEmpty()) {
                            item(key = "suggested-head") {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            pluralStringResource(R.plurals.glossary_suggested_title, suggestedTerms.size, suggestedTerms.size).uppercase(),
                                            color = AppColors.accentText,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.7.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = { scope.launch { acceptSuggestions(app, suggestedTerms) } }) {
                                            Text(stringResource(R.string.glossary_accept_all), color = AppColors.accentText)
                                        }
                                    }
                                    Text(stringResource(R.string.glossary_suggested_hint), color = AppColors.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                                }
                            }
                            items(suggestedTerms, key = { "s:" + it.source }) { term ->
                                val cardShape = RoundedCornerShape(14.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                        .clip(cardShape)
                                        .background(AppColors.selection.copy(alpha = 0.55f))
                                        .border(1.dp, AppColors.accent.copy(alpha = 0.25f), cardShape)
                                        .clickable { editingTermSource = term.source }
                                        .heightIn(min = 56.dp)
                                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${term.source} → ${term.target}", color = AppColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        term.kind?.let {
                                            LumeBadge(
                                                text = stringResource(codexKindLabel(it)),
                                                containerColor = AppColors.card,
                                                contentColor = AppColors.textSecondary,
                                            )
                                        }
                                    }
                                    IconButton(onClick = { scope.launch { acceptSuggestions(app, listOf(term)) } }) {
                                        Icon(Icons.Outlined.Check, stringResource(R.string.glossary_accept), tint = AppColors.accentText)
                                    }
                                    IconButton(onClick = {
                                        scope.launch { app.dao.setGlossaryStatus(sourceId, titleId, term.source, GLOSSARY_REJECTED, System.currentTimeMillis()) }
                                    }) {
                                        Icon(Icons.Outlined.Close, stringResource(R.string.glossary_reject), tint = AppColors.textSecondary)
                                    }
                                }
                            }
                            item(key = "suggested-end") { Spacer(Modifier.height(10.dp)) }
                        }
                        if (duplicates.isNotEmpty()) {
                            item(key = "dup-head") {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        stringResource(R.string.glossary_duplicates_title).uppercase(),
                                        color = AppColors.accentText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.7.sp,
                                    )
                                    Text(stringResource(R.string.glossary_duplicates_hint), color = AppColors.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                                }
                            }
                            items(duplicates, key = { "d:" + it.first().source }) { group ->
                                val cardShape = RoundedCornerShape(14.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                        .clip(cardShape)
                                        .background(AppColors.surface)
                                        .border(1.dp, AppColors.divider, cardShape)
                                        .heightIn(min = 54.dp)
                                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        group.forEach { t -> Text("${t.source} → ${t.target}", color = AppColors.textPrimary, fontSize = 14.sp) }
                                    }
                                    TextButton(onClick = { scope.launch { mergeTerms(app, group) } }) {
                                        Text(stringResource(R.string.glossary_merge), color = AppColors.accentText)
                                    }
                                }
                            }
                            item(key = "dup-end") { Spacer(Modifier.height(10.dp)) }
                        }
                        if (confirmedTerms.isEmpty() && query.isNotBlank()) {
                            item(key = "terms-no-match") {
                                LumeEmptyState(
                                    icon = Icons.Outlined.Search,
                                    title = stringResource(R.string.library_no_results),
                                )
                            }
                        } else {
                            items(confirmedTerms, key = { "t:" + it.source }) { term ->
                                val cardShape = RoundedCornerShape(14.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                        .clip(cardShape)
                                        .background(AppColors.surface)
                                        .border(1.dp, AppColors.divider, cardShape)
                                        .clickable { editingTermSource = term.source }
                                        .heightIn(min = 52.dp)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(term.source, color = AppColors.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                    Text("→", color = AppColors.textTertiary, fontSize = 14.sp)
                                    Text(
                                        term.target,
                                        color = AppColors.accentText,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "end") { Spacer(Modifier.height(88.dp)) }
            }
        }
    }

    // ---- Top-bar overflow Action Sheet ----
    if (actionsSheetOpen) {
        if (activeTab == CodexTab.Terms) {
            LumeActionSheet(
                title = stringResource(R.string.glossary_actions_title),
                onDismissRequest = { actionsSheetOpen = false },
            ) {
                ActionSheetRow(
                    icon = Icons.Outlined.SortByAlpha,
                    label = stringResource(if (termsByName) R.string.glossary_sort_newest else R.string.glossary_sort_name),
                    onClick = {
                        actionsSheetOpen = false
                        termsByName = !termsByName
                    },
                )
                ActionSheetRow(
                    icon = Icons.Outlined.ContentPaste,
                    label = stringResource(R.string.glossary_import),
                    accent = true,
                    onClick = {
                        actionsSheetOpen = false
                        importingTerms = true
                    },
                )
                ActionSheetRow(
                    icon = Icons.Outlined.ContentCopy,
                    label = stringResource(R.string.glossary_copy_all),
                    badge = if (terms.isNotEmpty()) terms.size.toString() else null,
                    enabled = terms.isNotEmpty(),
                    onClick = {
                        actionsSheetOpen = false
                        clipboard.setText(AnnotatedString(formatGlossary(terms)))
                        scope.launch { snackbarHostState.showSnackbar(resources.getString(R.string.glossary_copied)) }
                    },
                )
            }
        } else {
            LumeActionSheet(
                title = stringResource(R.string.codex_actions_title),
                onDismissRequest = { actionsSheetOpen = false },
            ) {
                ActionSheetRow(
                    icon = Icons.Outlined.AutoAwesome,
                    label = stringResource(R.string.codex_clean_relations),
                    onClick = {
                        actionsSheetOpen = false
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
                ActionSheetDivider()
                ActionSheetRow(
                    icon = Icons.Outlined.DeleteSweep,
                    label = stringResource(R.string.chapters_clear_indexing),
                    badge = if (indexedChapterCount > 0) indexedChapterCount.toString() else null,
                    enabled = indexedChapterCount > 0,
                    danger = true,
                    onClick = {
                        actionsSheetOpen = false
                        confirmClearIndexing = true
                    },
                )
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
            containerColor = AppColors.surface,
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
                onRequestDelete = {
                    confirmDeleteEntryId = detailEntry.entry.id
                },
                onDeleteRelation = { rel -> scope.launch { app.dao.deleteRelation(rel.id) } },
            )
        }
    }

    // ---- Delete Codex Entry Confirmation ----
    val entryToDelete = visibleEntries.firstOrNull { it.entry.id == confirmDeleteEntryId }
    if (entryToDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.codex_delete_confirm_title),
            text = stringResource(R.string.codex_delete_confirm_text, entryToDelete.entry.displayName ?: entryToDelete.entry.name),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                if (detailId == entryToDelete.entry.id) {
                    detailId = null
                    detailBackStack.clear()
                }
                scope.launch { removeCodexEntry(app.dao, entryToDelete.entry) }
            },
            onDismiss = { confirmDeleteEntryId = null },
        )
    }

    // ---- Codex Add / Edit Sheet ----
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
            onDelete = editingCodex?.let { c ->
                {
                    editingCodexId = null
                    confirmDeleteEntryId = c.entry.id
                }
            },
            onDismiss = {
                addingCodex = false
                editingCodexId = null
            },
        )
    }

    // ---- Glossary Term Add / Edit / Import Sheets ----
    val currentTerm = terms.firstOrNull { it.source == editingTermSource }
    if (addingTerm || currentTerm != null) {
        HubTermSheet(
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
        HubImportSheet(
            onImport = { lines ->
                val pairs = parseGlossary(lines)
                if (pairs.isNotEmpty()) {
                    scope.launch {
                        val now = System.currentTimeMillis()
                        pairs.forEach { (s, t) ->
                            val source = s.trim()
                            val target = t.trim()
                            if (source.isNotEmpty() && target.isNotEmpty()) {
                                app.dao.upsertGlossaryTerm(GlossaryTermEntity(sourceId, titleId, source, target, now))
                            }
                        }
                    }
                }
                importingTerms = false
            },
            onDismiss = { importingTerms = false },
        )
    }
    if (confirmClearIndexing) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_clear_indexing_title),
            text = stringResource(R.string.dialog_clear_indexing_text, indexedChapterCount),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                detailId = null
                detailBackStack.clear()
                scope.launch {
                    withContext(Dispatchers.IO) { app.dao.clearTitleIndexing(sourceId, titleId) }
                    snackbarHostState.showSnackbar(resources.getString(R.string.codex_indexing_cleared))
                }
            },
            onDismiss = { confirmClearIndexing = false },
        )
    }
}

@Composable
private fun CodexEntityCard(
    entry: CodexEntryWithAliases,
    display: String?,
    preview: String?,
    mentionCount: Int,
    showKindBadge: Boolean = false,
    onClick: () -> Unit,
) {
    val primary = display?.takeIf { it.isNotBlank() } ?: entry.entry.name
    val secondary = entry.entry.name.takeIf { !it.equals(primary, ignoreCase = true) }
    val aliasesText = entry.aliases.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.alias }
    val cardShape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(cardShape)
            .background(AppColors.surface)
            .border(1.dp, AppColors.divider, cardShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (entry.entry.pinned) AppColors.selection else AppColors.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = codexKindIcon(entry.entry.kind),
                contentDescription = null,
                tint = if (entry.entry.pinned) AppColors.accentText else AppColors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (entry.entry.pinned) {
                    Icon(
                        Icons.Outlined.PushPin,
                        contentDescription = null,
                        tint = AppColors.accentText,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = primary,
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (entry.entry.origin == CODEX_AI) {
                    LumeBadge(
                        text = stringResource(R.string.codex_ai_badge),
                        containerColor = AppColors.accent.copy(alpha = 0.14f),
                        contentColor = AppColors.accentText,
                    )
                }
                if (showKindBadge) {
                    LumeBadge(
                        text = stringResource(codexKindLabel(entry.entry.kind)),
                        containerColor = AppColors.card,
                        contentColor = AppColors.textSecondary,
                    )
                }
                if (mentionCount > 0) {
                    LumeBadge(
                        text = pluralStringResource(R.plurals.codex_chapters_short, mentionCount, mentionCount),
                        containerColor = AppColors.card,
                        contentColor = AppColors.textSecondary,
                    )
                }
            }
            if (secondary != null) {
                Text(
                    text = secondary,
                    color = AppColors.accentText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!aliasesText.isNullOrBlank()) {
                Text(
                    text = aliasesText,
                    color = AppColors.textTertiary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!preview.isNullOrBlank()) {
                Text(
                    text = preview,
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    onRequestDelete: () -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header: clean title + kind badge without squeezing action buttons into the same row.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canGoBack) {
                IconButton(onClick = onGoBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.cd_back), tint = AppColors.textPrimary)
                }
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.background)
                    .border(1.dp, AppColors.divider, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = codexKindIcon(entry.entry.kind),
                    contentDescription = null,
                    tint = AppColors.accentText,
                    modifier = Modifier.size(21.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(primaryTitle, color = AppColors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                if (secondaryName != null) {
                    Text(secondaryName, color = AppColors.accentText, fontSize = 13.sp)
                }
            }
            LumeBadge(
                text = stringResource(codexKindLabel(entry.entry.kind)),
                containerColor = AppColors.accent.copy(alpha = 0.16f),
                contentColor = AppColors.accentText,
            )
        }

        // Action row: Pin & Edit as tonal pills, destructive Delete clearly separated in danger color.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LumePillChip(
                label = stringResource(if (entry.entry.pinned) R.string.codex_unpin else R.string.codex_pin),
                selected = entry.entry.pinned,
                leadingIcon = Icons.Outlined.PushPin,
                onClick = onTogglePin,
            )
            LumePillChip(
                label = stringResource(R.string.lookup_codex_edit),
                selected = false,
                leadingIcon = Icons.Outlined.Edit,
                onClick = onEdit,
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onRequestDelete,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.danger.copy(alpha = 0.12f)),
            ) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = AppColors.danger,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (entry.aliases.isNotEmpty()) {
            ReaderSettingsCard(title = stringResource(R.string.codex_aliases_label)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    entry.aliases.forEach { alias ->
                        LumeBadge(
                            text = alias.alias,
                            containerColor = AppColors.card,
                            contentColor = AppColors.textSecondary,
                        )
                    }
                }
            }
        }

        entry.entry.note?.takeIf { it.isNotBlank() }?.let { note ->
            ReaderSettingsCard(title = stringResource(R.string.codex_note)) {
                Text(note, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }

        val hasSummaryCard = visibleSummary != null || summaryHidden || summarizing || canSummarize || summarizeError != null
        if (hasSummaryCard) {
            ReaderSettingsCard(title = stringResource(R.string.codex_summary_label)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (visibleSummary != null) {
                        Text(visibleSummary, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                    } else if (summaryHidden) {
                        Text(
                            stringResource(R.string.codex_summary_hidden),
                            color = AppColors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                    }
                    when {
                        summarizing -> {
                            Text(stringResource(R.string.codex_summary_writing), color = AppColors.textSecondary, fontSize = 12.sp)
                            LinearProgressIndicator(
                                color = AppColors.accent,
                                trackColor = AppColors.divider,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            )
                        }
                        canSummarize -> {
                            OutlinedButton(
                                onClick = onSummarize,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(if (visibleSummary == null) R.string.codex_summarize else R.string.codex_summarize_again))
                            }
                        }
                    }
                    summarizeError?.let {
                        Text(stringResource(R.string.codex_summary_failed, it), color = AppColors.danger, fontSize = 12.sp)
                    }
                }
            }
        }

        if (facts.isNotEmpty()) {
            val shown = if (showAllFacts) facts else facts.takeLast(DETAIL_FACTS_COLLAPSED)
            ReaderSettingsCard(title = stringResource(R.string.codex_facts)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shown.size < facts.size) {
                        TextButton(
                            onClick = { showAllFacts = true },
                            modifier = Modifier.align(Alignment.Start),
                        ) {
                            Text(stringResource(R.string.codex_facts_all, facts.size), color = AppColors.accentText, fontSize = 12.sp)
                        }
                    }
                    shown.forEachIndexed { idx, f ->
                        if (idx > 0) HorizontalDivider(color = AppColors.divider.copy(alpha = 0.7f))
                        val label = chapterLabels[f.chapterId] ?: f.chapterId
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LumeBadge(
                                text = label,
                                containerColor = AppColors.card,
                                contentColor = AppColors.textSecondary,
                            )
                            Text(f.text, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }
            }
        }

        if (relations.isNotEmpty()) {
            ReaderSettingsCard(title = stringResource(R.string.codex_relations)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    relations.forEachIndexed { idx, r ->
                        if (idx > 0) HorizontalDivider(color = AppColors.divider.copy(alpha = 0.7f))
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
                                .clip(RoundedCornerShape(10.dp))
                                .then(if (otherEntry != null) Modifier.clickable { onOpenRelated(otherEntry) } else Modifier)
                                .padding(start = 4.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (otherEntry != null) {
                                Icon(
                                    imageVector = codexKindIcon(otherEntry.entry.kind),
                                    contentDescription = null,
                                    tint = AppColors.accentText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = line,
                                color = if (otherEntry != null) AppColors.accentText else AppColors.textPrimary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier.weight(1f),
                            )
                            if (otherEntry != null) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = AppColors.textTertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = { onDeleteRelation(r) }) {
                                Icon(
                                    Icons.Outlined.Close,
                                    stringResource(R.string.codex_relation_remove),
                                    tint = AppColors.textTertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (entry.entry.origin == CODEX_AI) {
            Text(
                text = stringResource(R.string.codex_found_by_ai),
                color = AppColors.textTertiary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

private const val DETAIL_FACTS_COLLAPSED = 6

/**
 * Name, kind, translation spelling, other spellings (comma-separated), and note of a codex entry.
 * Presented as a [LumeBottomSheet] so the form stays spacious and keyboard-friendly.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    LumeBottomSheet(onDismissRequest = onDismiss, containerColor = AppColors.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeader(stringResource(if (initial == null) R.string.codex_new else R.string.codex_edit), onClose = onDismiss)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.codex_name)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = translation,
                onValueChange = { translation = it },
                label = { Text(stringResource(R.string.translate_glossary_target)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.codex_kind), color = AppColors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CODEX_KINDS.forEach { k ->
                    ChoiceChip(label = stringResource(codexKindLabel(k)), selected = k == kind, onClick = { kind = k })
                }
            }
            OutlinedTextField(
                value = aliases,
                onValueChange = { aliases = it },
                label = { Text(stringResource(R.string.codex_aliases)) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.codex_note)) },
                minLines = 2,
                maxLines = 5,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.action_delete), color = AppColors.danger)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = { onSave(name.trim(), kind, note, parseAliases(aliases, name), translation.trim()) },
                    enabled = name.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.accent,
                        contentColor = AppColors.onAccent,
                    ),
                ) {
                    Text(stringResource(R.string.action_save), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubTermSheet(
    initial: GlossaryTermEntity?,
    onSave: (String, String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var source by rememberSaveable { mutableStateOf(initial?.source.orEmpty()) }
    var target by rememberSaveable { mutableStateOf(initial?.target.orEmpty()) }
    LumeBottomSheet(onDismissRequest = onDismiss, containerColor = AppColors.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeader(stringResource(if (initial == null) R.string.glossary_new_term else R.string.glossary_edit_term), onClose = onDismiss)
            OutlinedTextField(
                value = source,
                onValueChange = { source = it },
                label = { Text(stringResource(R.string.translate_glossary_source)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = target,
                onValueChange = { target = it },
                label = { Text(stringResource(R.string.translate_glossary_target)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.action_delete), color = AppColors.danger)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = { onSave(source, target) },
                    enabled = source.isNotBlank() && target.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.accent,
                        contentColor = AppColors.onAccent,
                    ),
                ) {
                    Text(stringResource(R.string.action_save), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubImportSheet(onImport: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val count = parseGlossary(text).size
    LumeBottomSheet(onDismissRequest = onDismiss, containerColor = AppColors.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeader(stringResource(R.string.glossary_import), onClose = onDismiss)
            Text(stringResource(R.string.glossary_import_hint), color = AppColors.textSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 6,
                maxLines = 12,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onImport(text) },
                    enabled = count > 0,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.accent,
                        contentColor = AppColors.onAccent,
                    ),
                ) {
                    Text(pluralStringResource(R.plurals.glossary_import_count, count, count), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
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
