package com.lume.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.lume.app.ui.components.ActionSheetDivider
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.EpubExportSheet
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeBadge
import com.lume.app.ui.components.LumeBottomSheet
import com.lume.app.ui.components.LumeEmptyState
import com.lume.app.ui.components.LumeFloatingActionBar
import com.lume.app.ui.components.LumeFloatingBarItem
import com.lume.app.ui.components.LumePillChip
import com.lume.app.ui.components.LumeSearchField
import com.lume.app.ui.components.SheetHeader
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.domain.MediaKind
import com.lume.app.R
import com.lume.app.data.ai.NovelAiBatchPhase
import com.lume.app.data.ai.NovelAiBatchState
import com.lume.app.data.db.ChapterProgressEntity
import com.lume.app.data.db.DownloadQueueEntity
import com.lume.app.data.downloads.DownloadQueue
import com.lume.app.domain.Chapter
import com.lume.app.domain.ChapterBranch
import com.lume.app.domain.ChapterFilter
import com.lume.app.domain.ChapterGroup
import com.lume.app.domain.ChapterListOptions
import com.lume.app.domain.ChapterReadState
import com.lume.app.domain.LinkedChapterId
import com.lume.app.domain.chapterBranches
import com.lume.app.domain.chapterFastScrollLabel
import com.lume.app.domain.chapterListView
import com.lume.app.domain.chapterSubtitle
import com.lume.app.domain.chapterVolumeSections
import com.lume.app.domain.filterChaptersByQuery
import com.lume.app.domain.groupChapters
import com.lume.app.domain.lastReadGroupIndex
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.lume.app.ui.components.AnimatedLoadState
import com.lume.app.ui.components.ErrorRetryBox
import com.lume.app.ui.components.LoadState
import com.lume.app.ui.components.LoadingBox
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.loadStateOf
import com.lume.app.ui.nav.openReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersScreen(
    nav: NavHostController,
    sourceId: String,
    titleId: String,
    /** Beside the title details on a wide screen: no Back arrow (the details pane has it). */
    embedded: Boolean = false,
) {
    val container = LocalAppContainer.current
    val vm: ChaptersViewModel = viewModel { ChaptersViewModel(container, sourceId, titleId) }
    val canDownload = DownloadQueue.canDownload(sourceId, container.titles.kindOf(sourceId))
    val chapters = vm.chapters
    val meta by vm.meta.collectAsState()
    val readIds = meta.readIds
    val currentChapterId = meta.currentChapterId
    val options = meta.options
    val downloadedIds by vm.downloadedIds.collectAsState()
    val bookmarkedIds by vm.bookmarkedIds.collectAsState()
    val aiTranslatedIds by vm.aiTranslatedIds.collectAsState()
    val aiPolishedIds by vm.aiPolishedIds.collectAsState()
    val aiIndexedIds by vm.aiIndexedIds.collectAsState()
    val locallyAvailableIds = remember(downloadedIds, aiTranslatedIds) { downloadedIds + aiTranslatedIds }
    val aiBatchState by vm.aiBatchState.collectAsState()
    val partialProgress by vm.partialProgress.collectAsState()
    val queueItems by container.downloadQueue.items.collectAsState()
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var downloadSheetOpen by rememberSaveable { mutableStateOf(false) }
    var aiSheetOpen by rememberSaveable { mutableStateOf(false) }
    var selectionAiSheetOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteAllAi by rememberSaveable { mutableStateOf(false) }
    var confirmClearIndexing by rememberSaveable { mutableStateOf(false) }
    var exportChapters by remember { mutableStateOf<List<Chapter>?>(null) }
    val canExportEpub = vm.isNovel && container.novelEpubExporter != null
    val isLocalNovel = sourceId == com.lume.app.data.source.SourceEngines.LOCAL_NOVEL
    val exportableAll = remember(chapters, downloadedIds, canExportEpub, isLocalNovel) {
        if (!canExportEpub) emptyList()
        else {
            val deduped = com.lume.app.domain.dedupeChapters(chapters)
            if (isLocalNovel) deduped.reversed() else deduped.filter { it.id in downloadedIds }.reversed()
        }
    }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var collapsedVolumes by rememberSaveable(sourceId, titleId) { mutableStateOf(emptyList<String>()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var didInitialScroll by rememberSaveable(sourceId, titleId) { mutableStateOf(false) }
    var lastScrolledChapterId by rememberSaveable(sourceId, titleId) { mutableStateOf<String?>(null) }

    val readState = remember(chapters, readIds) { ChapterReadState(chapters, readIds) }
    val branches = remember(chapters) { chapterBranches(chapters) }
    // Linked sources: each row says where its chapter comes from.
    val multiSource = remember(chapters) { chapters.any { LinkedChapterId.isLinked(it.id) } }
    val sourceNames = remember(chapters, multiSource) {
        if (!multiSource) emptyMap() else chapters.map { LinkedChapterId.sourceOf(it.id, sourceId) }.distinct()
            .associateWith { container.sources.sourceById(it)?.manifest?.name ?: it }
    }
    val displayed = remember(chapters, options, readState, locallyAvailableIds, bookmarkedIds, searchQuery) {
        val base = chapterListView(chapters, options, readState, locallyAvailableIds, bookmarkedIds)
        filterChaptersByQuery(base, searchQuery)
    }
    val branchOrder = remember(branches) {
        branches.withIndex().associate { (i, b) -> b.id to i }
    }
    val groups = remember(displayed, options.showDuplicates, branchOrder) {
        if (options.showDuplicates) groupChapters(displayed, branchOrder)
        else displayed.map { ChapterGroup(it.id, listOf(it)) }
    }
    val volumeSections = remember(groups) { chapterVolumeSections(groups) }
    val entries = remember(groups, volumeSections, collapsedVolumes) {
        buildChapterEntries(groups, volumeSections, collapsedVolumes.toSet())
    }
    val visualOrder = remember(groups) { groups.flatMap { it.chapters } }
    val queueByChapter = remember(queueItems, sourceId, titleId) {
        queueItems
            .filter { it.sourceId == sourceId && it.titleId == titleId }
            .associateBy { it.chapterId }
    }
    val hasHeader = branches.isNotEmpty() || multiSource
    // TeamChips sits pinned above the LazyColumn rather than inside it.
    val headerOffset = 0
    val listVisible = !vm.loading && vm.error == null && chapters.isNotEmpty()

    val lastReadGroupIdx = remember(groups, chapters, currentChapterId, readState, options.ascending) {
        lastReadGroupIndex(groups, chapters, currentChapterId, readState, options.ascending)
    }
    val lastReadLazyIndex = remember(entries, lastReadGroupIdx, headerOffset) {
        if (lastReadGroupIdx == null) null
        else entries.indexOfFirst { it is ChapterListEntry.Group && it.groupIndex == lastReadGroupIdx }
            .takeIf { it >= 0 }
            ?.let { it + headerOffset }
    }
    val isLastReadVisible by remember(listState, lastReadLazyIndex) {
        derivedStateOf {
            val target = lastReadLazyIndex ?: return@derivedStateOf false
            listState.layoutInfo.visibleItemsInfo.any { it.index == target }
        }
    }

    LaunchedEffect(meta.loaded, listVisible, entries.isNotEmpty(), currentChapterId) {
        if (!meta.loaded || !listVisible || entries.isEmpty()) return@LaunchedEffect
        val shouldScroll = !didInitialScroll ||
            (currentChapterId != null && currentChapterId != lastScrolledChapterId)
        if (!shouldScroll) return@LaunchedEffect
        didInitialScroll = true
        lastScrolledChapterId = currentChapterId
        if (lastReadLazyIndex != null) {
            listState.scrollToItem((lastReadLazyIndex - 2).coerceAtLeast(0))
        }
    }

    BackHandler(enabled = vm.selecting || searchOpen) {
        if (vm.selecting) vm.clearSelection() else {
            searchOpen = false
            searchQuery = ""
        }
    }

    Scaffold(
        containerColor = AppColors.background,
        contentWindowInsets = LumeInsets.scaffold,
        topBar = {
            TopAppBar(
                title = {
                    if (searchOpen && !vm.selecting) {
                        LumeSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = stringResource(R.string.chapters_search_hint),
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    } else {
                        Text(
                            if (vm.selecting) stringResource(R.string.chapters_selected, vm.selected.size)
                            else stringResource(R.string.chapters_title),
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    if (vm.selecting || searchOpen || !embedded) {
                        IconButton(onClick = {
                            when {
                                vm.selecting -> vm.clearSelection()
                                searchOpen -> {
                                    searchOpen = false
                                    searchQuery = ""
                                }
                                else -> nav.popBackStack()
                            }
                        }) {
                            Icon(
                                if (vm.selecting) Icons.Outlined.Close else Icons.AutoMirrored.Outlined.ArrowBack,
                                stringResource(if (vm.selecting) R.string.action_close else R.string.cd_back),
                                tint = AppColors.textPrimary,
                            )
                        }
                    }
                },
                actions = {
                    if (vm.selecting) {
                        IconButton(onClick = { vm.selectAll(visualOrder) }) {
                            Icon(Icons.Outlined.SelectAll, stringResource(R.string.cd_select_all), tint = AppColors.textPrimary)
                        }
                    } else if (!searchOpen) {
                        IconButton(onClick = { searchOpen = true }) {
                            Icon(Icons.Outlined.Search, stringResource(R.string.cd_search_chapters), tint = AppColors.textPrimary)
                        }
                        if (vm.isNovel) {
                            IconButton(onClick = { aiSheetOpen = true }) {
                                Icon(Icons.Outlined.AutoAwesome, stringResource(R.string.cd_ai_menu), tint = AppColors.accentText)
                            }
                        }
                        if (canDownload) {
                            IconButton(onClick = { downloadSheetOpen = true }) {
                                Icon(Icons.Outlined.Download, stringResource(R.string.cd_download_menu), tint = AppColors.textPrimary)
                            }
                        }
                        IconButton(onClick = { sheetOpen = true }) {
                            BadgedBox(
                                badge = {
                                    if (options.filter != 0) Badge(containerColor = AppColors.accent)
                                },
                            ) {
                                Icon(Icons.Outlined.FilterList, stringResource(R.string.cd_chapter_filters), tint = AppColors.textPrimary)
                            }
                        }
                    }
                },
                windowInsets = LumeInsets.topBar,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.background),
            )
        },
    ) { padding ->
        AnimatedLoadState(
            state = loadStateOf(vm.loading || !meta.loaded, vm.error),
            modifier = Modifier.fillMaxSize(),
        ) { pane ->
            when (pane) {
                LoadState.Loading -> LoadingBox(Modifier.padding(padding))
                LoadState.Error -> ErrorRetryBox(
                    message = vm.error.orEmpty(),
                    onRetry = vm::refresh,
                    onCloudflare = vm.cloudflareUri?.let { { vm.solveChallenge() } },
                    modifier = Modifier.padding(padding),
                )
                else -> if (chapters.isEmpty()) {
                    ErrorRetryBox(
                        message = stringResource(R.string.chapters_none_yet),
                        onRetry = vm::refresh,
                        modifier = Modifier.padding(padding),
                    )
                } else Column(
                    modifier = Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .background(AppColors.background),
                ) {
                    aiBatchState?.let { batch ->
                        AiBatchBanner(
                            state = batch,
                            onCancel = vm::cancelAiBatch,
                            onDismissError = vm::dismissAiBatchError,
                        )
                    }
                    if (hasHeader) {
                        TeamChips(
                            branches = branches,
                            options = options,
                            autoLabel = stringResource(if (branches.isEmpty()) R.string.chapters_source_auto else R.string.chapters_team_auto),
                            onPrefer = vm::preferBranch,
                            onShowAll = vm::showDuplicates,
                        )
                        HorizontalDivider(color = AppColors.divider)
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        // Fixed room for the overlaid selection bar, so the list never resizes.
                        contentPadding = PaddingValues(bottom = 16.dp + SelectionBarHeight),
                    ) {
                        if (displayed.isEmpty()) {
                            item(key = "empty") {
                                LumeEmptyState(
                                    icon = Icons.Outlined.FilterList,
                                    title = stringResource(R.string.chapters_none_match),
                                )
                            }
                        }
                        items(entries, key = { it.key }, contentType = { it::class.simpleName }) { entry ->
                            when (entry) {
                                is ChapterListEntry.VolumeHeader -> VolumeSectionHeader(
                                    volume = entry.volume,
                                    count = entry.count,
                                    collapsed = entry.collapsed,
                                    onToggle = {
                                        collapsedVolumes = if (entry.sectionKey in collapsedVolumes) {
                                            collapsedVolumes - entry.sectionKey
                                        } else {
                                            collapsedVolumes + entry.sectionKey
                                        }
                                    },
                                )
                                is ChapterListEntry.Group -> {
                                    val group = entry.group
                                    if (group.chapters.size == 1) {
                                        val chapter = group.chapters[0]
                                        ChapterRow(
                                            chapter = chapter,
                                            showTeam = branches.isNotEmpty(),
                                            sourceLabel = sourceNames[LinkedChapterId.sourceOf(chapter.id, sourceId)],
                                            isRead = readState.isRead(chapter),
                                            isCurrent = chapter.id == currentChapterId,
                                            isDownloaded = chapter.id in locallyAvailableIds,
                                            isAiTranslated = chapter.id in aiTranslatedIds && chapter.id !in aiPolishedIds,
                                            isAiPolished = chapter.id in aiPolishedIds,
                                            isAiIndexed = chapter.id in aiIndexedIds,
                                            queueItem = queueByChapter[chapter.id],
                                            partial = partialProgress[chapter.id]?.let { it.pageIndex + 1 to it.pageCount },
                                            selected = chapter.id in vm.selected,
                                            selecting = vm.selecting,
                                            onClick = {
                                                if (vm.selecting) vm.toggle(chapter) else nav.openReader(sourceId, titleId, chapter.id)
                                            },
                                            onLongClick = { if (vm.selecting) vm.selectRange(chapter, visualOrder) else vm.toggle(chapter) },
                                            canDownload = canDownload,
                                            onDownload = { vm.enqueue(listOf(chapter)) },
                                            onCancel = { vm.cancelDownload(chapter.id) },
                                        )
                                    } else {
                                        ChapterGroupRow(
                                            chapters = group.chapters,
                                            sourceLabelOf = { sourceNames[LinkedChapterId.sourceOf(it.id, sourceId)] },
                                            isRead = readState.isRead(group.chapters[0]),
                                            currentChapterId = currentChapterId,
                                            downloadedIds = locallyAvailableIds,
                                            aiTranslatedIds = aiTranslatedIds,
                                            aiPolishedIds = aiPolishedIds,
                                            aiIndexedIds = aiIndexedIds,
                                            queueByChapter = queueByChapter,
                                            partialProgress = partialProgress,
                                            selectedIds = vm.selected,
                                            selecting = vm.selecting,
                                            onClick = { chapter ->
                                                if (vm.selecting) vm.toggle(chapter) else nav.openReader(sourceId, titleId, chapter.id)
                                            },
                                            onLongClick = { chapter ->
                                                if (vm.selecting) vm.selectRange(chapter, visualOrder) else vm.toggle(chapter)
                                            },
                                            canDownload = canDownload,
                                            onDownload = { chapter -> vm.enqueue(listOf(chapter)) },
                                            onCancel = { chapter -> vm.cancelDownload(chapter.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (entries.size >= FAST_SCROLL_MIN_ITEMS) {
                        val otherLabel = stringResource(R.string.chapters_volume_other)
                        ChapterFastScroller(
                            listState = listState,
                            totalItems = entries.size + headerOffset,
                            labelAt = { idx ->
                                val entryIdx = (idx - headerOffset).coerceIn(0, entries.lastIndex)
                                when (val e = entries[entryIdx]) {
                                    is ChapterListEntry.VolumeHeader -> e.volume?.let { "V$it" } ?: otherLabel
                                    is ChapterListEntry.Group -> chapterFastScrollLabel(e.group.chapters.first())
                                }
                            },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = lastReadGroupIdx != null && !isLastReadVisible && !vm.selecting,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 24.dp, bottom = 16.dp),
                    ) {
                        Surface(
                            onClick = {
                                if (collapsedVolumes.isNotEmpty()) collapsedVolumes = emptyList()
                                val targetIdx = lastReadLazyIndex
                                    ?: (lastReadGroupIdx?.let { it + headerOffset } ?: 0)
                                scope.launch {
                                    listState.animateScrollToItem((targetIdx - 2).coerceAtLeast(0))
                                }
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = AppColors.cardHigh,
                            shadowElevation = 4.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.MyLocation,
                                    contentDescription = stringResource(R.string.cd_jump_current),
                                    tint = AppColors.accentText,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    stringResource(R.string.chapters_jump_current),
                                    color = AppColors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
        // The selection bar overlays the list instead of being the Scaffold bottom bar, so the
        // content padding (and the list) stays put when it appears.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(
                visible = vm.selecting,
                enter = Motion.barEnterFromBottom,
                exit = Motion.barExitToBottom,
            ) {
                ChapterSelectionBar(
                    single = vm.selected.size == 1,
                    onRead = { vm.markSelected(read = true) },
                    onUnread = { vm.markSelected(read = false) },
                    onPreviousRead = vm::markPreviousRead,
                    canDownload = canDownload,
                    onDownload = vm::downloadSelected,
                    onDelete = vm::deleteSelectedDownloads,
                    isNovel = vm.isNovel,
                    onAiMenu = { selectionAiSheetOpen = true },
                )
            }
        }
    }

    if (aiSheetOpen) {
        LumeActionSheet(
            title = stringResource(R.string.chapters_ai_sheet_title),
            onDismissRequest = { aiSheetOpen = false },
        ) {
            if (container.installedModules.any { it.kind == MediaKind.Novel }) {
                ActionSheetRow(
                    icon = Icons.Outlined.AutoStories,
                    label = stringResource(R.string.codex_hub_title),
                    accent = true,
                    onClick = {
                        aiSheetOpen = false
                        val titleParam = android.net.Uri.encode(vm.details?.title.orEmpty())
                        nav.navigate(
                            "novel_codex/${android.net.Uri.encode(sourceId)}/${android.net.Uri.encode(titleId)}?name=$titleParam&tab=characters",
                        )
                    },
                )
                ActionSheetDivider()
            }
            ActionSheetRow(
                icon = Icons.Outlined.AutoFixHigh,
                label = stringResource(R.string.chapters_ai_polish_downloaded, downloadedIds.size),
                enabled = downloadedIds.isNotEmpty() && aiBatchState == null,
                onClick = {
                    aiSheetOpen = false
                    vm.aiPolishDownloaded()
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.Translate,
                label = stringResource(R.string.chapters_ai_translate_downloaded, downloadedIds.size),
                enabled = downloadedIds.isNotEmpty() && aiBatchState == null,
                onClick = {
                    aiSheetOpen = false
                    vm.aiTranslateDownloaded()
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.AutoAwesome,
                label = stringResource(R.string.chapters_ai_index_downloaded, downloadedIds.size),
                enabled = downloadedIds.isNotEmpty() && aiBatchState == null,
                onClick = {
                    aiSheetOpen = false
                    vm.aiIndexDownloaded()
                },
            )
            if (canExportEpub) {
                ActionSheetDivider()
                ActionSheetRow(
                    icon = Icons.Outlined.IosShare,
                    label = stringResource(if (isLocalNovel) R.string.epub_export_title else R.string.epub_export_downloaded),
                    badge = if (exportableAll.isNotEmpty()) exportableAll.size.toString() else null,
                    enabled = exportableAll.isNotEmpty(),
                    onClick = {
                        aiSheetOpen = false
                        exportChapters = exportableAll
                    },
                )
            }
            ActionSheetDivider()
            ActionSheetRow(
                icon = Icons.Outlined.Delete,
                label = stringResource(R.string.chapters_delete_ai_translations),
                badge = if (aiTranslatedIds.isNotEmpty()) aiTranslatedIds.size.toString() else null,
                enabled = aiTranslatedIds.isNotEmpty(),
                danger = true,
                onClick = {
                    aiSheetOpen = false
                    confirmDeleteAllAi = true
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.DeleteSweep,
                label = stringResource(R.string.chapters_clear_indexing),
                badge = if (aiIndexedIds.isNotEmpty()) aiIndexedIds.size.toString() else null,
                enabled = aiIndexedIds.isNotEmpty() && aiBatchState == null,
                danger = true,
                onClick = {
                    aiSheetOpen = false
                    confirmClearIndexing = true
                },
            )
        }
    }

    if (downloadSheetOpen) {
        LumeActionSheet(
            title = stringResource(R.string.chapters_download_sheet_title),
            onDismissRequest = { downloadSheetOpen = false },
        ) {
            listOf(1, 5, 10).forEach { n ->
                ActionSheetRow(
                    icon = Icons.Outlined.Download,
                    label = pluralStringResource(R.plurals.chapters_download_next, n, n),
                    onClick = {
                        downloadSheetOpen = false
                        vm.downloadNext(n, visualOrder)
                    },
                )
            }
            ActionSheetRow(
                icon = Icons.Outlined.Download,
                label = stringResource(R.string.action_download_unread),
                accent = true,
                onClick = {
                    downloadSheetOpen = false
                    vm.downloadNext(null, visualOrder)
                },
            )
            if (canExportEpub) {
                ActionSheetDivider()
                ActionSheetRow(
                    icon = Icons.Outlined.IosShare,
                    label = stringResource(R.string.epub_export_downloaded),
                    badge = if (exportableAll.isNotEmpty()) exportableAll.size.toString() else null,
                    enabled = exportableAll.isNotEmpty(),
                    onClick = {
                        downloadSheetOpen = false
                        exportChapters = exportableAll
                    },
                )
            }
            ActionSheetDivider()
            ActionSheetRow(
                icon = Icons.Outlined.DeleteSweep,
                label = stringResource(R.string.chapters_delete_downloads),
                badge = if (downloadedIds.isNotEmpty()) downloadedIds.size.toString() else null,
                enabled = downloadedIds.isNotEmpty(),
                danger = true,
                onClick = {
                    downloadSheetOpen = false
                    confirmDeleteAll = true
                },
            )
        }
    }

    if (selectionAiSheetOpen && vm.selecting) {
        val hasSelectedAi = vm.selected.any { it in aiTranslatedIds }
        LumeActionSheet(
            title = stringResource(R.string.chapters_ai_sheet_title),
            subtitle = stringResource(R.string.chapters_ai_selected_subtitle, vm.selected.size),
            onDismissRequest = { selectionAiSheetOpen = false },
        ) {
            ActionSheetRow(
                icon = Icons.Outlined.AutoFixHigh,
                label = stringResource(R.string.chapters_ai_polish_selected),
                accent = true,
                onClick = {
                    selectionAiSheetOpen = false
                    vm.aiPolishSelected()
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.Translate,
                label = stringResource(R.string.chapters_ai_translate_selected),
                onClick = {
                    selectionAiSheetOpen = false
                    vm.aiTranslateSelected()
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.AutoAwesome,
                label = stringResource(R.string.chapters_ai_index_selected),
                onClick = {
                    selectionAiSheetOpen = false
                    vm.aiIndexSelected()
                },
            )
            if (canExportEpub) {
                val selectedExportable = remember(chapters, vm.selected, downloadedIds, isLocalNovel) {
                    val picked = chapters.filter { it.id in vm.selected }
                    val avail = if (isLocalNovel) picked else picked.filter { it.id in downloadedIds }
                    avail.reversed()
                }
                ActionSheetDivider()
                ActionSheetRow(
                    icon = Icons.Outlined.IosShare,
                    label = stringResource(R.string.epub_export_selected),
                    badge = if (selectedExportable.isNotEmpty()) selectedExportable.size.toString() else null,
                    enabled = selectedExportable.isNotEmpty(),
                    onClick = {
                        selectionAiSheetOpen = false
                        vm.clearSelection()
                        exportChapters = selectedExportable
                    },
                )
            }
            if (hasSelectedAi) {
                ActionSheetDivider()
                ActionSheetRow(
                    icon = Icons.Outlined.Delete,
                    label = stringResource(R.string.chapters_delete_selected_ai),
                    danger = true,
                    onClick = {
                        selectionAiSheetOpen = false
                        vm.deleteSelectedAiTranslations()
                    },
                )
            }
        }
    }

    exportChapters?.let { toExport ->
        EpubExportSheet(
            sourceId = sourceId,
            titleId = titleId,
            details = vm.details,
            chapters = toExport,
            translatedIds = aiTranslatedIds,
            onDismiss = { exportChapters = null },
        )
    }

    if (sheetOpen) {
        LumeBottomSheet(onDismissRequest = { sheetOpen = false }, containerColor = AppColors.surface) {
            ChapterFilterSheet(options = options, onToggle = vm::toggleFilter, onSort = vm::toggleSort, onClose = { sheetOpen = false })
        }
    }

    if (confirmDeleteAll) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_delete_downloads_title),
            text = stringResource(R.string.dialog_delete_downloads_text, downloadedIds.size),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = vm::deleteAllDownloads,
            onDismiss = { confirmDeleteAll = false },
        )
    }

    if (confirmDeleteAllAi) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_delete_ai_title),
            text = stringResource(R.string.dialog_delete_ai_text, aiTranslatedIds.size),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = vm::deleteAllAiTranslations,
            onDismiss = { confirmDeleteAllAi = false },
        )
    }

    if (confirmClearIndexing) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_clear_indexing_title),
            text = stringResource(R.string.dialog_clear_indexing_text, aiIndexedIds.size),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = vm::clearTitleIndexing,
            onDismiss = { confirmClearIndexing = false },
        )
    }
}

@Composable
private fun TeamChips(
    branches: List<ChapterBranch>,
    options: ChapterListOptions,
    autoLabel: String,
    onPrefer: (String?) -> Unit,
    onShowAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TeamChip(autoLabel, !options.showDuplicates && options.branch == null) { onPrefer(null) }
        branches.forEach { b ->
            TeamChip("${b.name} · ${b.chapterCount}", !options.showDuplicates && options.branch == b.id) { onPrefer(b.id) }
        }
        TeamChip(stringResource(R.string.chapters_team_all), options.showDuplicates, onShowAll)
    }
}

@Composable
private fun TeamChip(label: String, selected: Boolean, onClick: () -> Unit) {
    LumePillChip(label = label, selected = selected, onClick = onClick)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChapterRow(
    chapter: Chapter,
    showTeam: Boolean,
    /** The chapter's source, for titles with linked sources. */
    sourceLabel: String?,
    isRead: Boolean,
    isCurrent: Boolean,
    isDownloaded: Boolean,
    queueItem: DownloadQueueEntity?,
    partial: Pair<Int, Int>?,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    canDownload: Boolean = true,
    isAiTranslated: Boolean = false,
    isAiPolished: Boolean = false,
    isAiIndexed: Boolean = false,
) {
    val background by animateColorAsState(
        if (selected) AppColors.selection else Color.Transparent,
        Motion.short(),
        label = "chapterSelected",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onClick = onClick, onLongClickLabel = stringResource(R.string.cd_long_press_select), onLongClick = onLongClick)
            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    chapter.title,
                    color = if (isRead && !isCurrent && !selected) AppColors.textTertiary else AppColors.textPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isAiPolished) AiPolishedBadge() else if (isAiTranslated) AiTranslatedBadge()
                if (isAiIndexed) AiIndexedBadge()
            }
            val meta = listOfNotNull(
                chapter.dateLabel,
                sourceLabel,
                chapter.branchName?.takeIf { showTeam },
                partial?.let { (page, count) -> stringResource(R.string.chapter_progress_pages, page, count) },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, color = if (selected) AppColors.textSecondary else AppColors.textTertiary,fontSize = 11.sp)
            }
        }
        ChapterRowActions(
            isRead = isRead,
            isCurrent = isCurrent,
            isDownloaded = isDownloaded,
            queueItem = queueItem,
            selecting = selecting,
            canDownload = canDownload,
            onDownload = onDownload,
            onCancel = onCancel,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterGroupRow(
    chapters: List<Chapter>,
    sourceLabelOf: (Chapter) -> String?,
    isRead: Boolean,
    currentChapterId: String?,
    downloadedIds: Set<String>,
    aiTranslatedIds: Set<String>,
    aiPolishedIds: Set<String>,
    aiIndexedIds: Set<String>,
    queueByChapter: Map<String, DownloadQueueEntity>,
    partialProgress: Map<String, ChapterProgressEntity>,
    selectedIds: Set<String>,
    selecting: Boolean,
    onClick: (Chapter) -> Unit,
    onLongClick: (Chapter) -> Unit,
    canDownload: Boolean,
    onDownload: (Chapter) -> Unit,
    onCancel: (Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = chapters.first()
    val vol = first.volume?.trim()?.takeIf { it.isNotEmpty() }
    val num = first.number?.trim()?.takeIf { it.isNotEmpty() }
    val headerLabel = listOfNotNull(
        vol?.let { stringResource(R.string.chapter_volume, it) },
        num?.let { stringResource(R.string.chapter_number, it) },
    ).joinToString(" ").ifBlank { first.title }
    val hasCurrent = chapters.any { it.id == currentChapterId }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                headerLabel,
                color = if (isRead && !hasCurrent) AppColors.textTertiary else AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                chapters.size.toString(),
                color = AppColors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.card)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.card),
        ) {
            chapters.forEachIndexed { index, chapter ->
                if (index > 0) {
                    HorizontalDivider(
                        color = AppColors.divider,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                val selected = chapter.id in selectedIds
                val isCurrent = chapter.id == currentChapterId
                val sourceLabel = sourceLabelOf(chapter)
                val teamLabel = chapter.branchName?.takeIf { it.isNotBlank() }
                val primaryLabel = teamLabel ?: sourceLabel ?: chapter.title
                val subtitle = chapterSubtitle(chapter.title, headerLabel)
                    ?.takeUnless { it.equals(primaryLabel, ignoreCase = true) }
                val partial = partialProgress[chapter.id]?.let { it.pageIndex + 1 to it.pageCount }
                val meta = listOfNotNull(
                    subtitle,
                    chapter.dateLabel,
                    sourceLabel?.takeIf { teamLabel != null },
                    partial?.let { (page, count) -> stringResource(R.string.chapter_progress_pages, page, count) },
                ).joinToString(" · ")
                val rowBg by animateColorAsState(
                    if (selected) AppColors.selection else Color.Transparent,
                    Motion.short(),
                    label = "chapterGroupVariantSelected",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(rowBg)
                        .combinedClickable(
                            onClick = { onClick(chapter) },
                            onLongClickLabel = stringResource(R.string.cd_long_press_select),
                            onLongClick = { onLongClick(chapter) },
                        )
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                primaryLabel,
                                color = if (isRead && !isCurrent && !selected) AppColors.textTertiary else AppColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (chapter.id in aiPolishedIds) AiPolishedBadge()
                            else if (chapter.id in aiTranslatedIds) AiTranslatedBadge()
                            if (chapter.id in aiIndexedIds) AiIndexedBadge()
                        }
                        if (meta.isNotEmpty()) {
                            Text(
                                meta,
                                color = if (selected) AppColors.textSecondary else AppColors.textTertiary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    ChapterRowActions(
                        isRead = isRead,
                        isCurrent = isCurrent,
                        isDownloaded = chapter.id in downloadedIds,
                        queueItem = queueByChapter[chapter.id],
                        selecting = selecting,
                        canDownload = canDownload,
                        onDownload = { onDownload(chapter) },
                        onCancel = { onCancel(chapter) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterRowActions(
    isRead: Boolean,
    isCurrent: Boolean,
    isDownloaded: Boolean,
    queueItem: DownloadQueueEntity?,
    selecting: Boolean,
    canDownload: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    // Fixed-width slots: a row never changes width as its status or download state changes,
    // so titles don't re-wrap and the list doesn't twitch.
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        when {
            isCurrent -> Icon(
                Icons.Outlined.PlayArrow,
                contentDescription = stringResource(R.string.cd_current),
                tint = AppColors.accentText,
                modifier = Modifier.size(20.dp),
            )
            isRead -> Icon(
                Icons.Outlined.CheckCircle,
                contentDescription = stringResource(R.string.cd_read),
                tint = AppColors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when {
            queueItem != null &&
                (queueItem.status == DownloadQueueEntity.STATUS_PENDING ||
                    queueItem.status == DownloadQueueEntity.STATUS_RUNNING) -> {
                IconButton(onClick = onCancel, enabled = !selecting) {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        if (queueItem.status == DownloadQueueEntity.STATUS_RUNNING) {
                            CircularProgressIndicator(
                                progress = { queueItem.progress },
                                color = AppColors.accentText,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cd_cancel),
                            tint = AppColors.danger,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
            isDownloaded -> Icon(
                Icons.Outlined.DownloadDone,
                contentDescription = stringResource(R.string.cd_downloaded),
                tint = AppColors.accentText,
                modifier = Modifier.size(24.dp),
            )
            !selecting && canDownload -> IconButton(onClick = onDownload) {
                Icon(Icons.Outlined.Download, stringResource(R.string.action_download), tint = AppColors.textSecondary)
            }
        }
    }
}

@Composable
private fun AiTranslatedBadge() {
    LumeBadge(
        text = stringResource(R.string.chapter_ai_badge),
        containerColor = AppColors.accent.copy(alpha = 0.16f),
        contentColor = AppColors.accentText,
    )
}

@Composable
private fun AiPolishedBadge() {
    LumeBadge(
        text = stringResource(R.string.chapter_ai_polish_badge),
        containerColor = AppColors.accent.copy(alpha = 0.16f),
        contentColor = AppColors.accentText,
    )
}

@Composable
private fun AiIndexedBadge() {
    LumeBadge(
        text = stringResource(R.string.chapter_indexed_badge),
        containerColor = AppColors.textSecondary.copy(alpha = 0.14f),
        contentColor = AppColors.textSecondary,
    )
}

@Composable
private fun AiBatchBanner(
    state: NovelAiBatchState,
    onCancel: () -> Unit,
    onDismissError: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.card)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                val err = state.error
                if (err != null) {
                    Text(err, color = AppColors.danger, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else {
                    val phaseLabel = stringResource(
                        when (state.phase) {
                            NovelAiBatchPhase.Translating -> R.string.chapters_ai_translating_progress
                            NovelAiBatchPhase.Polishing -> R.string.chapters_ai_polishing_progress
                            NovelAiBatchPhase.Indexing -> R.string.chapters_ai_indexing_progress
                        },
                        state.done,
                        state.total,
                    )
                    Text(phaseLabel, color = AppColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    state.currentChapterTitle?.takeIf { it.isNotBlank() }?.let { title ->
                        Text(title, color = AppColors.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            IconButton(onClick = if (state.error != null) onDismissError else onCancel) {
                Icon(Icons.Outlined.Close, stringResource(R.string.cd_cancel), tint = AppColors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        if (state.error == null) {
            val fraction = if (state.total > 0) (state.done.toFloat() / state.total).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { fraction },
                color = AppColors.accent,
                trackColor = AppColors.divider,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(4.dp)),
            )
        }
    }
}

private val SelectionBarHeight = 76.dp

@Composable
private fun ChapterSelectionBar(
    single: Boolean,
    onRead: () -> Unit,
    onUnread: () -> Unit,
    onPreviousRead: () -> Unit,
    canDownload: Boolean = true,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    isNovel: Boolean = false,
    onAiMenu: () -> Unit = {},
) {
    LumeFloatingActionBar {
        LumeFloatingBarItem(Icons.Outlined.DoneAll, stringResource(R.string.chapters_bar_read), onRead)
        LumeFloatingBarItem(Icons.Outlined.RemoveDone, stringResource(R.string.chapters_bar_unread), onUnread)
        if (single) LumeFloatingBarItem(Icons.Outlined.VerticalAlignBottom, stringResource(R.string.chapters_bar_previous), onPreviousRead)
        if (canDownload) LumeFloatingBarItem(Icons.Outlined.Download, stringResource(R.string.chapters_bar_download), onDownload)
        if (isNovel) LumeFloatingBarItem(Icons.Outlined.AutoAwesome, stringResource(R.string.chapters_bar_ai), onAiMenu, AppColors.accentText)
        LumeFloatingBarItem(Icons.Outlined.Delete, stringResource(R.string.chapters_bar_delete), onDelete, AppColors.danger)
    }
}

@Composable
private fun ChapterFilterSheet(
    options: ChapterListOptions,
    onToggle: (Int) -> Unit,
    onSort: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
    ) {
        SheetHeader(stringResource(R.string.library_tab_filter), onClose = onClose)
        ChapterFilter.all.forEach { bit ->
            val on = (options.filter and bit) != 0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle(bit) })
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (on) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (on) AppColors.accentText else AppColors.textSecondary,
                )
                Spacer(Modifier.width(14.dp))
                Text(stringResource(chapterFilterLabel(bit)), color = AppColors.textPrimary, fontSize = 15.sp)
            }
        }
        HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(vertical = 8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onSort)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.SwapVert, contentDescription = null, tint = AppColors.accentText)
            Spacer(Modifier.width(14.dp))
            Text(
                stringResource(if (options.ascending) R.string.chapters_sort_oldest else R.string.chapters_sort_newest),
                color = AppColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun chapterFilterLabel(bit: Int): Int = when (bit) {
    ChapterFilter.UNREAD -> R.string.chapters_filter_unread
    ChapterFilter.READ -> R.string.chapters_filter_read
    ChapterFilter.DOWNLOADED -> R.string.library_filter_downloaded
    else -> R.string.chapters_filter_bookmarked
}

private const val FAST_SCROLL_MIN_ITEMS = 30

private sealed interface ChapterListEntry {
    val key: String
    data class VolumeHeader(
        val volume: String?,
        val count: Int,
        val collapsed: Boolean,
        val sectionKey: String,
    ) : ChapterListEntry {
        override val key: String = "vol:$sectionKey"
    }

    data class Group(
        val group: ChapterGroup,
        val groupIndex: Int,
    ) : ChapterListEntry {
        override val key: String = group.key
    }
}

private fun buildChapterEntries(
    groups: List<ChapterGroup>,
    sections: List<com.lume.app.domain.ChapterVolumeSection>?,
    collapsed: Set<String>,
): List<ChapterListEntry> {
    if (sections == null) {
        return groups.mapIndexed { i, g -> ChapterListEntry.Group(g, i) }
    }
    val out = ArrayList<ChapterListEntry>(groups.size + sections.size)
    var groupIdx = 0
    sections.forEachIndexed { sIdx, section ->
        val sectionKey = "${section.volume ?: "other"}:$sIdx"
        val isCollapsed = sectionKey in collapsed
        out += ChapterListEntry.VolumeHeader(section.volume, section.groups.size, isCollapsed, sectionKey)
        for (g in section.groups) {
            if (!isCollapsed) out += ChapterListEntry.Group(g, groupIdx)
            groupIdx++
        }
    }
    return out
}

@Composable
private fun VolumeSectionHeader(
    volume: String?,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
) {
    val label = volume?.let { stringResource(R.string.chapter_volume, it) }
        ?: stringResource(R.string.chapters_volume_other)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .background(AppColors.surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = AppColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            color = AppColors.textSecondary,
            fontSize = 11.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(AppColors.card)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ChapterFastScroller(
    listState: LazyListState,
    totalItems: Int,
    labelAt: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    if (totalItems <= 1) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var trackHeightPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val scrollFraction by remember(listState, totalItems) {
        derivedStateOf {
            val maxFirst = (totalItems - listState.layoutInfo.visibleItemsInfo.size).coerceAtLeast(1)
            (listState.firstVisibleItemIndex.toFloat() / maxFirst).coerceIn(0f, 1f)
        }
    }
    val fraction = if (dragging) dragFraction else scrollFraction
    val thumbHeightDp = 44.dp
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
    val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbOffsetY = (fraction * travelPx).roundToInt()
    val currentIndex = (fraction * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 8.dp)
            .onSizeChanged { trackHeightPx = it.height.coerceAtLeast(1) },
    ) {
        if (dragging) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AppColors.cardHigh,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-with(density) { 30.dp.roundToPx() }, thumbOffsetY) },
            ) {
                Text(
                    text = labelAt(currentIndex),
                    color = AppColors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .width(24.dp)
                .pointerInput(totalItems, trackHeightPx) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            val f = ((offset.y - thumbHeightPx / 2f) / travelPx).coerceIn(0f, 1f)
                            dragFraction = f
                            val idx = (f * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
                            scope.launch { listState.scrollToItem(idx) }
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val f = ((change.position.y - thumbHeightPx / 2f) / travelPx).coerceIn(0f, 1f)
                            dragFraction = f
                            val idx = (f * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
                            scope.launch { listState.scrollToItem(idx) }
                        },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 4.dp)
                    .offset { IntOffset(0, thumbOffsetY) }
                    .width(if (dragging) 6.dp else 4.dp)
                    .height(thumbHeightDp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (dragging) AppColors.accent else AppColors.textTertiary.copy(alpha = 0.55f)),
            )
        }
    }
}
