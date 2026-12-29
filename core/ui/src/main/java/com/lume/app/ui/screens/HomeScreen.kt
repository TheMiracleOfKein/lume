package com.lume.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.LocalShellBottomPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.db.ProgressEntity
import com.lume.app.domain.HomeFeed
import com.lume.app.ui.components.AnimatedLoadState
import com.lume.app.ui.components.CoverCard
import com.lume.app.ui.components.CoverImage
import com.lume.app.ui.components.ErrorRetryBox
import com.lume.app.ui.components.LoadState
import com.lume.app.ui.components.LumeEmptyState
import com.lume.app.ui.components.LumeRefreshIndicator
import com.lume.app.ui.components.LoadingBox
import com.lume.app.ui.components.QuickSearchBar
import com.lume.app.ui.components.SectionHeader
import com.lume.app.ui.components.TitleListRow
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.nav.openReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.animatedItem
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm: HomeViewModel = viewModel { HomeViewModel(container) }
    val feed = vm.feed
    val sourceId = vm.sourceId
    val loading = vm.loading
    val error = vm.error
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    val history by vm.history.collectAsState()
    // The card a long press asked to remove, as "sourceId:titleId" (survives rotation).
    var removeKey by rememberSaveable { mutableStateOf<String?>(null) }
    val online by container.network.online.collectAsState()
    val activeMode by container.prefs.activeMode.collectAsState()
    val sources by container.sources.sources.collectAsState()
    val downloads by container.dao.observeDownloads().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val offlineTitles = remember(downloads, activeMode, sources) {
        downloads
            .filter { (container.titles.kindOf(it.sourceId) ?: com.lume.app.domain.MediaKind.Comics) == activeMode }
            .groupBy { it.sourceId to it.titleId }
            .map { (key, items) ->
                val first = items.first()
                OfflineTitle(key.first, key.second, first.titleName, first.coverUrl, items.size)
            }
            .sortedBy { it.titleName.lowercase() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            .windowInsetsPadding(LumeInsets.statusBar),
    ) {
        QuickSearchBar(
            value = searchText,
            onValueChange = { searchText = it },
            onSubmit = {
                val query = searchText.trim()
                searchText = ""
                nav.navigate(if (query.isEmpty()) Routes.Search else Routes.searchAll(query))
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )

        AnimatedLoadState(
            state = homeLoadState(online, loading, feed != null, error != null, history.isNotEmpty()),
            modifier = Modifier.fillMaxSize(),
        ) { pane ->
            when (pane) {
                LoadState.Empty -> Column(Modifier.fillMaxSize()) {
                    Text(
                        stringResource(R.string.home_offline_downloaded),
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    if (offlineTitles.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            LumeEmptyState(
                                icon = Icons.Outlined.DownloadForOffline,
                                title = stringResource(R.string.home_no_downloaded),
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = LocalShellBottomPadding.current)) {
                            items(
                                offlineTitles,
                                key = { "${it.sourceId}:${it.titleId}" },
                                contentType = { "offline-title" },
                            ) { item ->
                                TitleListRow(
                                    modifier = animatedItem(),
                                    title = item.titleName,
                                    coverUrl = item.coverUrl,
                                    subtitle = stringResource(R.string.chapters_count_short, item.chapterCount),
                                    onClick = { nav.navigate(Routes.title(item.sourceId, item.titleId)) },
                                )
                            }
                        }
                    }
                }
                LoadState.Loading -> LoadingBox()
                LoadState.Error -> ErrorRetryBox(
                    message = error.orEmpty(),
                    onRetry = vm::refresh,
                    onCloudflare = vm.cloudflareUri?.let { { vm.solveChallenge() } },
                )
                else -> {
                    val ptrState = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = loading,
                        onRefresh = vm::refresh,
                        state = ptrState,
                        modifier = Modifier.fillMaxSize(),
                        indicator = {
                            LumeRefreshIndicator(ptrState, loading, Modifier.align(Alignment.TopCenter))
                        },
                    ) {
                    HomeFeedList(
                        feed = feed,
                        history = history,
                        error = error,
                        onSolve = vm.cloudflareUri?.let { { vm.solveChallenge() } },
                        sourceId = sourceId,
                        onClearHistory = { confirmClear = true },
                        onOpenCatalog = { nav.navigate(Routes.Catalog) },
                        onOpenTitle = { id -> nav.navigate(Routes.title(sourceId, id)) },
                        onRetry = vm::refresh,
                        onRemoveContinue = { item -> removeKey = "${item.sourceId}:${item.titleId}" },
                        onContinue = { item ->
                            nav.openReader(item.sourceId, item.titleId, item.chapterId, item.pageIndex, item.pageOffset)
                        },
                        // History mixes sources: the item's own source, not the feed's.
                        onOpenContinueTitle = { item -> nav.navigate(Routes.title(item.sourceId, item.titleId)) },
                    )
                    }
                }
            }
        }
    }

    history.firstOrNull { "${it.sourceId}:${it.titleId}" == removeKey }?.let { item ->
        RemoveFromHistoryDialog(item.titleName, onDismiss = { removeKey = null }) {
            removeKey = null
            scope.launch { container.dao.clearProgress(item.sourceId, item.titleId) }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.home_clear_confirm_title),
            text = stringResource(R.string.home_clear_confirm_text),
            confirmLabel = stringResource(R.string.action_clear),
            onConfirm = { scope.launch { container.dao.clearAllProgress() } },
            onDismiss = { confirmClear = false },
        )
    }
}

private data class OfflineTitle(
    val sourceId: String,
    val titleId: String,
    val titleName: String,
    val coverUrl: String?,
    val chapterCount: Int,
)

/** The cover opens the title page; the rest of the card goes on reading. A long press anywhere removes it. */
@Composable
private fun ContinueCard(item: ProgressEntity, onLongClick: () -> Unit, onOpenTitle: () -> Unit, onClick: () -> Unit) {
    val progress = if (item.pageCount > 0) {
        (item.pageIndex + 1).toFloat() / item.pageCount
    } else {
        0f
    }
    val removeLabel = stringResource(R.string.history_remove)
    Column(Modifier.width(110.dp)) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.cd_open_title),
                    onLongClickLabel = removeLabel,
                    onLongClick = onLongClick,
                    onClick = onOpenTitle,
                ),
        ) {
            CoverImage(url = item.coverUrl, width = 110.dp, height = 150.dp, radius = 8.dp)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = removeLabel,
                    onLongClick = onLongClick,
                    onClick = onClick,
                ),
        ) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = AppColors.accentText,
                trackColor = AppColors.card,
            )
            Text(
                text = item.titleName,
                color = AppColors.textPrimary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = item.chapterName,
                color = AppColors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The home feed: spotlight, Continue reading and the latest releases. */
@Composable
internal fun HomeFeedList(
    feed: HomeFeed?,
    history: List<ProgressEntity>,
    error: String?,
    sourceId: String,
    onClearHistory: () -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenTitle: (String) -> Unit,
    onRetry: () -> Unit,
    onRemoveContinue: (ProgressEntity) -> Unit,
    onContinue: (ProgressEntity) -> Unit,
    onOpenContinueTitle: (ProgressEntity) -> Unit = {},
    onSolve: (() -> Unit)? = null,
) {
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalShellBottomPadding.current)) {
                        item(key = "spotlight") {
                            val spotlight = feed?.spotlight.orEmpty()
                            if (spotlight.isNotEmpty()) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(spotlight, key = { it.id }, contentType = { "spotlight" }) { item ->
                                        CoverCard(
                                            title = item.title,
                                            coverUrl = item.coverUrl,
                                            badge = item.latestChapter,
                                            onClick = { onOpenTitle(item.id) },
                                        )
                                    }
                                }
                            }
                        }

                        if (history.isNotEmpty()) {
                            item(key = "continue-header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.home_continue_reading),
                                        color = AppColors.textPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { onClearHistory() }) {
                                        Text(stringResource(R.string.action_clear), color = AppColors.accentText)
                                    }
                                }
                            }
                            item(key = "continue-row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(history, key = { "${it.sourceId}:${it.titleId}" }, contentType = { "continue" }) { item ->
                                        ContinueCard(
                                            item,
                                            onLongClick = { onRemoveContinue(item) },
                                            onOpenTitle = { onOpenContinueTitle(item) },
                                        ) {
                                            onContinue(item)
                                        }
                                    }
                                }
                            }
                        }

                        if (feed == null || feed.latest.isNotEmpty() || error != null) {
                            item(key = "now-reading-header", contentType = "header") {
                                SectionHeader(
                                    title = stringResource(R.string.home_now_reading),
                                    onTap = { onOpenCatalog() },
                                )
                                Text(
                                    text = stringResource(R.string.home_new_releases),
                                    color = AppColors.textSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                        }

                        if (error != null) {
                            item(key = "refresh-error") {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.home_refresh_failed),
                                        color = AppColors.danger,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (onSolve != null) {
                                        TextButton(onClick = onSolve) {
                                            Text("Cloudflare", color = AppColors.accentText)
                                        }
                                    }
                                    TextButton(onClick = onRetry) {
                                        Text(stringResource(R.string.action_retry), color = AppColors.accentText)
                                    }
                                }
                            }
                        }
                        if (feed != null && feed.latest.isEmpty() && error == null) {
                            item(key = "latest-empty") {
                                Text(
                                    stringResource(R.string.home_latest_empty),
                                    color = AppColors.textSecondary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                                )
                            }
                        }

                        items(feed?.latest.orEmpty(), key = { it.id }, contentType = { "latest" }) { item ->
                            TitleListRow(
                                modifier = animatedItem(),
                                title = item.title,
                                coverUrl = item.coverUrl,
                                subtitle = item.latestChapter ?: item.updatedLabel,
                                typeLabel = item.typeLabel,
                                sourceId = sourceId,
                                onClick = { onOpenTitle(item.id) },
                            )
                        }

                        item(key = "bottom-spacer") { Spacer(Modifier.height(24.dp)) }
                    }
}
