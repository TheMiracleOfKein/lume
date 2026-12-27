package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import com.lume.app.ui.components.BackButton
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import com.lume.app.ui.components.LumeBottomSheet
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import com.lume.app.ui.components.FilterPanel
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.lume.app.ui.components.LumeInsets
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.ui.components.AnimatedLoadState
import com.lume.app.ui.components.CoverCard
import com.lume.app.ui.components.EmptyBox
import com.lume.app.ui.components.ErrorRetryBox
import com.lume.app.ui.components.LoadState
import com.lume.app.ui.components.LoadingBox
import com.lume.app.ui.components.QuickSearchBar
import com.lume.app.ui.components.SwipeTabPager
import com.lume.app.ui.components.SwipeTabRow
import com.lume.app.ui.components.rememberSwipeTabState
import com.lume.app.ui.components.SourceProblemLine
import com.lume.app.ui.components.TitleListRow
import com.lume.app.ui.components.libraryStatusColor
import com.lume.app.ui.components.libraryStatusLabel
import com.lume.app.ui.components.rememberLibraryMarks
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.screens.SearchViewModel.Mode
import com.lume.app.ui.screens.SearchViewModel.SourceRow
import com.lume.app.ui.screens.SearchViewModel.SourceState
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.animatedItem
import com.lume.app.ui.theme.fadingItem
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(nav: NavHostController, globalQuery: String? = null) {
    val container = LocalAppContainer.current
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val networkEpoch by container.http.networkEpoch.collectAsState()
    val history by vm.history.collectAsState()
    var filtersOpen by rememberSaveable { mutableStateOf(false) }

    // Opened for a title ("Similar titles"): search every source once; coming back keeps the results.
    LaunchedEffect(globalQuery) {
        if (!globalQuery.isNullOrBlank() && !vm.searched) {
            vm.query = globalQuery
            vm.mode = Mode.Global
            vm.search()
        }
    }

    // A solved Cloudflare check bumps the epoch: refill the sources it was blocking.
    LaunchedEffect(networkEpoch) { if (networkEpoch > 0) vm.retryChallenged() }

    if (filtersOpen) {
        LumeBottomSheet(onDismissRequest = { filtersOpen = false }, containerColor = AppColors.surface) {
            FilterPanel(
                initial = vm.filters,
                defaults = vm.defaultFilters,
                loading = vm.filtersLoading,
                sourceId = vm.filtersSourceId,
                note = stringResource(R.string.filters_no_query).takeIf { vm.filtersNeedEmptyQuery && vm.query.isNotBlank() },
                onApply = { next ->
                    filtersOpen = false
                    keyboard?.hide()
                    focusManager.clearFocus()
                    vm.applyFilters(next)
                },
            )
        }
    }

    Scaffold(
        containerColor = AppColors.background,
        contentWindowInsets = LumeInsets.scaffold,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.search_title), color = AppColors.textPrimary) },
                navigationIcon = {
                    BackButton(onClick = { nav.popBackStack() })
                },
                windowInsets = LumeInsets.topBar,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .fillMaxSize()
                .background(AppColors.background),
        ) {
            val selectMode = { mode: Mode ->
                if (vm.mode != mode) {
                    vm.mode = mode
                    vm.search()
                }
            }
            val modePage = if (vm.mode == Mode.Current) 0 else 1
            val pagerState = rememberSwipeTabState(modePage, 2)
            SwipeTabRow(
                labels = listOf(stringResource(R.string.search_mode_current), stringResource(R.string.search_mode_all)),
                state = pagerState,
                selected = modePage,
                onTap = { page -> selectMode(if (page == 0) Mode.Current else Mode.Global) },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuickSearchBar(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    onSubmit = {
                        // Give the results the whole screen.
                        keyboard?.hide()
                        focusManager.clearFocus()
                        vm.search()
                    },
                    hint = stringResource(R.string.search_hint_title),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    vm.prepareFilters()
                    filtersOpen = true
                }) {
                    val filtersOn = stringResource(R.string.cd_filters_active)
                    Box(if (vm.filtersActive) Modifier.semantics { stateDescription = filtersOn } else Modifier) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.filters_title),
                            tint = if (vm.filtersActive) AppColors.accentText else AppColors.textSecondary,
                        )
                        if (vm.filtersActive) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.accent),
                            )
                        }
                    }
                }
            }
            val showHistory = vm.query.isBlank() && history.isNotEmpty() &&
                !(vm.searched && vm.mode == Mode.Current && vm.filtersActive)
            Box(Modifier.fillMaxSize()) {
                SwipeTabPager(
                    selected = modePage,
                    state = pagerState,
                    onSelect = { page -> selectMode(if (page == 0) Mode.Current else Mode.Global) },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    if (page == 0) {
                        CurrentSourceResults(vm, nav, onChallenge = { uri ->
                            scope.launch { container.http.requestChallenge(uri) }
                        })
                    } else {
                        GlobalResults(vm, nav, onChallenge = { uri ->
                            scope.launch { container.http.requestChallenge(uri) }
                        })
                    }
                }
                if (showHistory) {
                    Box(Modifier.fillMaxSize().background(AppColors.background)) {
                        SearchHistory(
                            items = history,
                            onPick = { q ->
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.searchFromHistory(q)
                            },
                            onRemove = vm::forget,
                            onClear = vm::clearHistory,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentSourceResults(
    vm: SearchViewModel,
    nav: NavHostController,
    onChallenge: (java.net.URI) -> Unit,
) {
    val state = vm.currentState
    val loadState = when (state) {
        null -> LoadState.Empty
        SourceState.Loading -> LoadState.Loading
        is SourceState.Failed -> LoadState.Error
        is SourceState.Done -> if (state.items.isEmpty()) LoadState.Empty else LoadState.Content
    }
    AnimatedLoadState(loadState, Modifier.fillMaxSize()) { target ->
        when (target) {
            LoadState.Loading -> LoadingBox()
            LoadState.Error -> {
                val failed = state as? SourceState.Failed
                ErrorRetryBox(
                    message = failed?.message.orEmpty(),
                    onRetry = { vm.search() },
                    onCloudflare = failed?.challenge?.let { uri -> { onChallenge(uri) } },
                )
            }
            LoadState.Empty -> if (vm.searched) EmptyBox(stringResource(R.string.search_empty)) else EmptyBox(stringResource(R.string.search_start_hint))
            LoadState.Content -> {
                val items = (state as? SourceState.Done)?.items.orEmpty()
                val listState = rememberLazyListState()
                val nearEnd by remember(listState) {
                    derivedStateOf {
                        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        last >= listState.layoutInfo.totalItemsCount - 4
                    }
                }
                LaunchedEffect(nearEnd, items.size, vm.currentHasNext) {
                    if (nearEnd && vm.currentHasNext) vm.loadMore()
                }
                val marks = rememberLibraryMarks()
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(items, key = { it.id }) { item ->
                        TitleListRow(
                            title = item.title,
                            coverUrl = item.coverUrl,
                            subtitle = item.latestChapter,
                            typeLabel = item.typeLabel,
                            marker = marks.statusOf(vm.currentSourceId, item.id, item.title)?.let { libraryStatusColor(it) },
                            markerLabel = marks.statusOf(vm.currentSourceId, item.id, item.title)?.let { libraryStatusLabel(it) },
                            modifier = animatedItem(),
                            onClick = { nav.navigate(Routes.title(vm.currentSourceId, item.id)) },
                        )
                    }
                    if (vm.loadingMore) {
                        item(key = "loading-more") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = AppColors.accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHistory(
    items: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "history-header") {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.search_history),
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClear) {
                    Text(stringResource(R.string.search_history_clear), color = AppColors.accentText, fontSize = 13.sp)
                }
            }
        }
        items(items, key = { "h-$it" }) { q ->
            Row(
                modifier = animatedItem()
                    .fillMaxWidth()
                    .clickable { onPick(q) }
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.History, null, tint = AppColors.textTertiary, modifier = Modifier.size(18.dp))
                Text(
                    q,
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp),
                )
                IconButton(onClick = { onRemove(q) }) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.search_history_remove),
                        tint = AppColors.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GlobalResults(
    vm: SearchViewModel,
    nav: NavHostController,
    onChallenge: (java.net.URI) -> Unit,
) {
    if (!vm.searched) {
        EmptyBox(stringResource(R.string.search_start_hint))
        return
    }
    val rows = vm.globalRows
    val problems by vm.problems.collectAsState()
    val finished = vm.globalPending == 0
    // An empty source with a known problem stays a row of its own, so its error line shows.
    fun SourceRow.foldsAway() = (state as? SourceState.Done)?.items?.isEmpty() == true && sourceId !in problems
    // Rows stay in one fixed order (active source first) while results stream in, so nothing
    // jumps around under your finger. Once every source answered, the best name matches move up
    // (SearchViewModel.rankSourceRows) and the empty ones fold into a one-line footer.
    val emptyNames = remember(rows, finished, problems) {
        if (!finished) emptyList()
        else rows.filter { it.foldsAway() }.map { it.sourceName }
    }
    val shown = remember(rows, finished, problems) {
        if (!finished) rows else rows.filterNot { it.foldsAway() }
    }
    val total = rows.size
    val done = total - vm.globalPending
    Column(Modifier.fillMaxSize()) {
        // Overall progress stays visible while any source is still answering.
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (vm.globalPending > 0 && total > 0) {
                LinearProgressIndicator(
                    progress = { done.toFloat() / total },
                    modifier = Modifier.fillMaxWidth(),
                    color = AppColors.accent,
                    trackColor = AppColors.card,
                )
            }
        }
        if (vm.globalPending == 0 && shown.none { (it.state as? SourceState.Done)?.items?.isNotEmpty() == true || it.sourceId in problems }) {
            EmptyBox(stringResource(R.string.search_empty))
            return@Column
        }
        val listState = rememberLazyListState()
        // When the rows are re-sorted, a lazy list keeps the row that was first in view, so the
        // best matches would land above the screen. At the top of the list, stay at the top.
        // A side effect runs before this frame's layout, while the list still has its old place.
        val rankings = vm.globalRankings
        val followed = remember { intArrayOf(rankings) }
        SideEffect {
            if (followed[0] != rankings) {
                followed[0] = rankings
                if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                    listState.requestScrollToItem(0)
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(shown, key = { it.sourceId }) { row ->
                SourceResultRow(
                    row = row,
                    problem = problems[row.sourceId],
                    modifier = fadingItem(),
                    onOpen = { titleId -> nav.navigate(Routes.title(row.sourceId, titleId)) },
                    onRetry = {
                        (row.state as? SourceState.Failed)?.challenge?.let(onChallenge)
                        vm.retrySource(row.sourceId)
                    },
                )
            }
            if (emptyNames.isNotEmpty()) {
                item(key = "empty-sources") {
                    Text(
                        stringResource(R.string.search_no_results_in, emptyNames.joinToString()),
                        color = AppColors.textTertiary,
                        fontSize = 12.sp,
                        modifier = fadingItem().padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceResultRow(
    row: SourceRow,
    problem: com.lume.app.data.source.SourceProblem?,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val marks = rememberLibraryMarks()
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = row.sourceName,
                color = AppColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            when (val s = row.state) {
                SourceState.Loading -> CircularProgressIndicator(
                    color = AppColors.accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.padding(end = 8.dp).size(16.dp),
                )
                is SourceState.Done -> Text(
                    text = if (s.items.isEmpty()) {
                        stringResource(R.string.search_source_empty)
                    } else {
                        pluralStringResource(R.plurals.search_source_count, s.items.size, s.items.size)
                    },
                    color = AppColors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(end = 8.dp),
                )
                is SourceState.Failed -> TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.action_retry), color = AppColors.accentText, fontSize = 12.sp)
                }
            }
        }
        // A source that failed before and has not answered yet (or answered nothing) shows why.
        val showProblem = problem != null && when (val s = row.state) {
            SourceState.Loading -> true
            is SourceState.Done -> s.items.isEmpty()
            is SourceState.Failed -> false
        }
        if (showProblem && problem != null) {
            SourceProblemLine(problem, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp))
        }
        when (val s = row.state) {
            is SourceState.Done -> if (s.items.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(s.items, key = { it.id }) { item ->
                        CoverCard(
                            title = item.title,
                            coverUrl = item.coverUrl,
                            badge = item.latestChapter,
                            width = 104.dp,
                            marker = marks.statusOf(row.sourceId, item.id, item.title)?.let { libraryStatusColor(it) },
                            markerLabel = marks.statusOf(row.sourceId, item.id, item.title)?.let { libraryStatusLabel(it) },
                            onClick = { onOpen(item.id) },
                        )
                    }
                }
            }
            is SourceState.Failed -> Text(
                text = s.message,
                color = AppColors.textTertiary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            SourceState.Loading -> Unit
        }
    }
}
