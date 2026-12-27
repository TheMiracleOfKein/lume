package com.lume.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeEmptyState
import com.lume.app.ui.components.LumeRefreshIndicator
import androidx.compose.material.icons.outlined.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.downloads.DownloadQueue
import com.lume.app.data.db.UpdateRow
import com.lume.app.domain.LinkedChapterId
import com.lume.app.domain.ReleaseForecast
import com.lume.app.ui.components.CoverImage
import com.lume.app.ui.components.releaseForecastText
import com.lume.app.ui.components.LocalShellBottomPadding
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.nav.openReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.animatedItem
import java.util.Calendar

/** Which titles a check looks at: the ones with the bell, or the last read ones when none has it. */
@Composable
private fun WatchedHint(watched: Int, modifier: Modifier = Modifier) {
    Text(
        if (watched > 0) stringResource(R.string.updates_watched_hint, watched) else stringResource(R.string.updates_watched_none),
        color = AppColors.textTertiary,
        fontSize = 12.sp,
        modifier = modifier.fillMaxWidth(),
    )
}

/** New chapters across the whole library, newest first, grouped by the day they were found. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm: UpdatesViewModel = viewModel { UpdatesViewModel(container) }
    val updates by vm.updates.collectAsState()
    val checking by vm.checking.collectAsState()
    val lastChecked by vm.lastCheckedAt.collectAsState()
    val lastCheck by vm.lastCheck.collectAsState()
    val downloaded by vm.downloaded.collectAsState()
    val queued by vm.queued.collectAsState()
    val watched by vm.watchedCount.collectAsState()
    val forecasts by vm.forecasts.collectAsState()
    val groups = remember(updates) { updates.groupBy { startOfDay(it.discoveredAt) }.toList() }
    // The forecast shows once per title, on its newest row.
    val newestRows = remember(updates) {
        updates.distinctBy { it.sourceId to it.titleId }.mapTo(HashSet()) { "${it.sourceId}\u0000${it.titleId}\u0000${it.chapterId}" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            .windowInsetsPadding(LumeInsets.statusBar),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.nav_updates),
                    color = AppColors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (lastChecked > 0) {
                    val ago = DateUtils.getRelativeTimeSpanString(lastChecked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    Text(
                        when {
                            lastCheck.allFailed -> stringResource(R.string.updates_last_check_failed)
                            lastCheck.someFailed -> pluralStringResource(
                                R.plurals.updates_last_checked_errors,
                                lastCheck.failed,
                                ago,
                                lastCheck.failed,
                            )
                            else -> stringResource(R.string.updates_last_checked, ago)
                        },
                        color = if (lastCheck.allFailed || lastCheck.someFailed) AppColors.danger else AppColors.textTertiary,
                        fontSize = 12.sp,
                    )
                }
            }
            IconButton(onClick = vm::updateNow, enabled = checking == null) {
                Icon(Icons.Outlined.Refresh, stringResource(R.string.action_update_now), tint = AppColors.textPrimary)
            }
        }
        // Fixed height either way, so the list doesn't shift when a check starts or ends.
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            checking?.let { (done, total) ->
                if (total > 0) {
                    LinearProgressIndicator(
                        progress = { done.toFloat() / total },
                        color = AppColors.accent,
                        trackColor = AppColors.card,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    LinearProgressIndicator(color = AppColors.accent, trackColor = AppColors.card, modifier = Modifier.fillMaxSize())
                }
            }
        }
        val refreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = checking != null,
            onRefresh = vm::updateNow,
            state = refreshState,
            indicator = {
                LumeRefreshIndicator(refreshState, checking != null, Modifier.align(Alignment.TopCenter))
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            if (updates.isEmpty()) {
                // Scrollable, so pull to refresh works on the empty screen too.
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 64.dp, bottom = LocalShellBottomPadding.current + 24.dp),
                ) {
                    item {
                        LumeEmptyState(
                            icon = Icons.Outlined.NotificationsNone,
                            title = stringResource(R.string.updates_empty),
                            message = if (watched > 0) stringResource(R.string.updates_watched_hint, watched) else stringResource(R.string.updates_watched_none),
                            actionLabel = if (checking == null) stringResource(R.string.action_update_now) else null,
                            onAction = if (checking == null) vm::updateNow else null,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = LocalShellBottomPadding.current),
                ) {
                    item(key = "watched") { WatchedHint(watched, Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) }
                    groups.forEach { (day, rows) ->
                        item(key = "day-$day") {
                            Text(
                                dayLabel(day),
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = animatedItem().padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                            )
                        }
                        items(rows, key = { "${it.sourceId}\u0000${it.titleId}\u0000${it.chapterId}" }, contentType = { "update" }) { row ->
                            val key = "${row.sourceId}\u0000${row.titleId}\u0000${row.chapterId}"
                            UpdateRowItem(
                                row = row,
                                // With linked sources: which one had the chapter first.
                                firstOn = LinkedChapterId.decode(row.chapterId)?.sourceId?.let { id ->
                                    container.sources.sourceById(id)?.manifest?.name ?: id
                                },
                                forecast = if (key in newestRows) forecasts["${row.sourceId}\u0000${row.titleId}"] else null,
                                downloaded = key in downloaded,
                                queued = key in queued,
                                onOpen = { nav.openReader(row.sourceId, row.titleId, row.chapterId) },
                                onOpenTitle = { nav.navigate(Routes.title(row.sourceId, row.titleId)) },
                                canDownload = DownloadQueue.canDownload(row.sourceId, container.titles.kindOf(row.sourceId)),
                                onDownload = { vm.download(row) },
                                onSetRead = { vm.setRead(row, it) },
                                modifier = animatedItem(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpdateRowItem(
    row: UpdateRow,
    firstOn: String?,
    forecast: ReleaseForecast?,
    downloaded: Boolean,
    queued: Boolean,
    onOpen: () -> Unit,
    onOpenTitle: () -> Unit,
    canDownload: Boolean,
    onDownload: () -> Unit,
    onSetRead: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val readDescription = stringResource(R.string.cd_read)
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.surface)
                .semantics { if (row.read) stateDescription = readDescription }
                .combinedClickable(onClick = onOpen, onLongClickLabel = stringResource(R.string.source_action_more), onLongClick = { menu = true })
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.alpha(if (row.read) 0.6f else 1f)) {
                CoverImage(url = row.coverUrl, width = 48.dp, height = 64.dp, radius = 8.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier
                    .weight(1f)
                    .alpha(if (row.read) 0.6f else 1f),
            ) {
                Text(row.titleName, color = AppColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (firstOn == null) row.chapterName else stringResource(R.string.updates_first_on, row.chapterName, firstOn),
                    color = AppColors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                forecast?.let {
                    Text(
                        releaseForecastText(it),
                        color = AppColors.textTertiary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (row.read) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                when {
                    downloaded -> Icon(
                        Icons.Outlined.DownloadDone,
                        contentDescription = stringResource(R.string.cd_downloaded),
                        tint = AppColors.accentText,
                    )
                    queued -> CircularProgressIndicator(color = AppColors.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    !canDownload -> Unit
                    else -> IconButton(onClick = onDownload) {
                        Icon(Icons.Outlined.Download, stringResource(R.string.action_download), tint = AppColors.textSecondary)
                    }
                }
            }
        }
        if (menu) {
            LumeActionSheet(
                title = row.titleName,
                subtitle = row.chapterName,
                onDismissRequest = { menu = false },
            ) {
                ActionSheetRow(
                    icon = if (row.read) Icons.Outlined.RemoveDone else Icons.Outlined.DoneAll,
                    label = stringResource(if (row.read) R.string.action_mark_unread else R.string.action_mark_read),
                    onClick = {
                        menu = false
                        onSetRead(!row.read)
                    },
                )
                ActionSheetRow(
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    label = stringResource(R.string.action_open_title),
                    onClick = {
                        menu = false
                        onOpenTitle()
                    },
                )
                if (!downloaded && !queued && canDownload) {
                    ActionSheetRow(
                        icon = Icons.Outlined.Download,
                        label = stringResource(R.string.action_download),
                        accent = true,
                        onClick = {
                            menu = false
                            onDownload()
                        },
                    )
                }
            }
        }
    }
}

private fun startOfDay(time: Long): Long = Calendar.getInstance().run {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

@Composable
private fun dayLabel(day: Long): String {
    val today = startOfDay(System.currentTimeMillis())
    return when {
        day == today -> stringResource(R.string.updates_today)
        today - day in 1..DateUtils.DAY_IN_MILLIS + DateUtils.HOUR_IN_MILLIS -> stringResource(R.string.updates_yesterday)
        else -> DateUtils.formatDateTime(
            LocalContext.current,
            day,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR.takeIf { Calendar.getInstance().get(Calendar.YEAR) == yearOf(day) }.let { it ?: 0 },
        )
    }
}

private fun yearOf(time: Long): Int = Calendar.getInstance().run {
    timeInMillis = time
    get(Calendar.YEAR)
}
