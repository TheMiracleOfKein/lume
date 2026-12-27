package com.lume.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.BackButton
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeEmptyState
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.SendToMobile
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import android.text.format.Formatter
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.lume.app.data.db.DownloadQueueEntity
import com.lume.app.ui.components.CoverImage
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.nav.openReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion
import com.lume.app.ui.theme.fadingItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm: DownloadsViewModel = viewModel { DownloadsViewModel(container) }
    val groups by vm.groups.collectAsState()
    val activeQueue by vm.activeQueue.collectAsState()
    val failedQueue by vm.failedQueue.collectAsState()
    val paused by vm.paused.collectAsState()
    val expanded = vm.expanded
    val context = LocalContext.current
    val (usageByTitle, usageTotal) = vm.usage
    var pending by rememberSaveable(stateSaver = PendingDeleteSaver) { mutableStateOf(null) }

    pending?.let { p ->
        ConfirmDialog(
            title = stringResource(R.string.dialog_delete_downloads_title),
            text = stringResource(
                if (p.chapterId == null) R.string.dialog_delete_title_downloads_text else R.string.dialog_delete_chapter_download_text,
                p.name,
            ),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                if (p.chapterId == null) vm.deleteTitle(p.sourceId, p.titleId) else vm.deleteChapter(p.sourceId, p.titleId, p.chapterId)
            },
            onDismiss = { pending = null },
        )
    }

    Scaffold(
        containerColor = AppColors.background,
        contentWindowInsets = LumeInsets.scaffold,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.downloads_title), color = AppColors.textPrimary) },
                navigationIcon = {
                    BackButton(onClick = { nav.popBackStack() })
                },
                actions = {
                    if (groups.isNotEmpty()) {
                        IconButton(onClick = { nav.navigate(Routes.NearbySend) }) {
                            Icon(Icons.Outlined.SendToMobile, stringResource(R.string.nearby_send_title), tint = AppColors.textPrimary)
                        }
                    }
                    IconButton(onClick = { nav.navigate(Routes.NearbyReceive) }) {
                        Icon(Icons.Outlined.InstallMobile, stringResource(R.string.nearby_receive_title), tint = AppColors.textPrimary)
                    }
                    if (activeQueue.isNotEmpty() || paused) {
                        IconButton(onClick = { if (paused) vm.resume() else vm.pause() }) {
                            Icon(
                                if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                stringResource(if (paused) R.string.downloads_resume else R.string.downloads_pause),
                                tint = AppColors.textPrimary,
                            )
                        }
                    }
                },
                windowInsets = LumeInsets.topBar,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.background),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(AppColors.background),
            contentAlignment = Alignment.Center,
        ) {
            if (groups.isEmpty() && activeQueue.isEmpty() && failedQueue.isEmpty()) {
                LumeEmptyState(
                    icon = Icons.Outlined.DownloadForOffline,
                    title = stringResource(R.string.downloads_empty),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (usageTotal > 0) {
                        item(key = "usage") {
                            Text(
                                stringResource(R.string.downloads_usage, Formatter.formatShortFileSize(context, usageTotal)),
                                color = AppColors.textTertiary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
                    if (activeQueue.isNotEmpty()) {
                        item(key = "queue-header") {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (paused) stringResource(R.string.downloads_paused) else stringResource(R.string.downloads_queued),
                                    color = if (paused) AppColors.accentText else AppColors.textSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                                )
                                TextButton(onClick = vm::cancelAll) {
                                    Text(stringResource(R.string.downloads_cancel_all), color = AppColors.textSecondary, fontSize = 13.sp)
                                }
                            }
                        }
                        items(activeQueue, key = { "q-${it.id}" }, contentType = { "queue" }) { item ->
                            Row(
                                modifier = fadingItem()
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AppColors.surface)
                                    .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.titleName, color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(item.chapterName, color = AppColors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (item.status == DownloadQueueEntity.STATUS_RUNNING) {
                                        val progress by animateFloatAsState(item.progress, Motion.medium(), label = "dl")
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 6.dp),
                                            color = AppColors.accentText,
                                            trackColor = AppColors.card,
                                        )
                                    } else {
                                        Text(stringResource(R.string.downloads_waiting), color = AppColors.textTertiary, fontSize = 11.sp)
                                    }
                                }
                                if (item.status == DownloadQueueEntity.STATUS_PENDING) {
                                    QueueOrderMenu(
                                        title = item.chapterName,
                                        onTop = { vm.moveToTop(item.id) },
                                        onUp = { vm.move(item.id, -1) },
                                        onDown = { vm.move(item.id, 1) },
                                    )
                                }
                                IconButton(onClick = { vm.cancel(item.id) }) {
                                    Icon(Icons.Outlined.Close, stringResource(R.string.action_cancel), tint = AppColors.textSecondary)
                                }
                            }
                        }
                    }
                    if (failedQueue.isNotEmpty()) {
                        item(key = "failed-header") {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.downloads_failed),
                                    color = AppColors.danger,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                                )
                                if (failedQueue.size > 1) {
                                    TextButton(onClick = vm::retryAll) {
                                        Text(stringResource(R.string.downloads_retry_all), color = AppColors.accentText, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        items(failedQueue, key = { "f-${it.id}" }, contentType = { "failed" }) { item ->
                            Row(
                                modifier = fadingItem()
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AppColors.surface)
                                    .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.titleName, color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(item.chapterName, color = AppColors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        stringResource(R.string.downloads_failed_hint),
                                        color = AppColors.textTertiary,
                                        fontSize = 11.sp,
                                    )
                                }
                                TextButton(onClick = { vm.retry(item.id) }) {
                                    Text(stringResource(R.string.action_retry), color = AppColors.accentText)
                                }
                                IconButton(onClick = { vm.cancel(item.id) }) {
                                    Icon(Icons.Outlined.Close, stringResource(R.string.action_cancel), tint = AppColors.textSecondary)
                                }
                            }
                        }
                    }
                    items(groups, key = { "${it.sourceId}:${it.titleId}" }, contentType = { "group" }) { group ->
                        val key = "${group.sourceId}|${group.titleId}"
                        val isOpen = key in expanded
                        Column(
                            modifier = fadingItem()
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppColors.surface),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier.clickable {
                                        nav.navigate(Routes.title(group.sourceId, group.titleId))
                                    },
                                ) {
                                    CoverImage(
                                        url = group.coverUrl,
                                        width = 48.dp,
                                        height = 64.dp,
                                        radius = 8.dp,
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 12.dp)
                                        .clickable {
                                            nav.navigate(Routes.title(group.sourceId, group.titleId))
                                        },
                                ) {
                                    Text(group.titleName, color = AppColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val bytes = usageByTitle[key] ?: 0L
                                    Text(
                                        stringResource(R.string.chapters_count_short, group.chapters.size) +
                                            if (bytes > 0) " · " + Formatter.formatShortFileSize(context, bytes) else "",
                                        color = AppColors.textSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        pending = PendingDelete(group.sourceId, group.titleId, null, group.titleName)
                                    },
                                ) {
                                    Icon(Icons.Outlined.Delete, stringResource(R.string.cd_delete_title_downloads), tint = AppColors.danger)
                                }
                                IconButton(
                                    onClick = {
                                        vm.toggle(key)
                                    },
                                ) {
                                    Icon(
                                        if (isOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        if (isOpen) stringResource(R.string.action_collapse) else stringResource(R.string.action_expand),
                                        tint = AppColors.textSecondary,
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = isOpen,
                                enter = expandVertically(Motion.medium()) + fadeIn(Motion.medium()),
                                exit = shrinkVertically(Motion.medium()) + fadeOut(Motion.short()),
                            ) {
                                Column {
                                    HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(horizontal = 12.dp))
                                    group.chapters.forEach { item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    nav.openReader(item.sourceId, item.titleId, item.chapterId)
                                                }
                                                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(item.chapterName, color = AppColors.textPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    if (container.titles.kindOf(item.sourceId) == com.lume.app.domain.MediaKind.Novel) {
                                                        stringResource(R.string.download_text_chapter)
                                                    } else {
                                                        stringResource(R.string.pages_count_short, item.pageCount)
                                                    },
                                                    color = AppColors.textTertiary,
                                                    fontSize = 11.sp,
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    pending = PendingDelete(item.sourceId, item.titleId, item.chapterId, item.chapterName)
                                                },
                                            ) {
                                                Icon(
                                                    Icons.Outlined.Delete,
                                                    stringResource(R.string.cd_delete_download),
                                                    tint = AppColors.danger,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A delete waiting for confirmation: a whole title (chapterId null) or one chapter. */
private data class PendingDelete(val sourceId: String, val titleId: String, val chapterId: String?, val name: String)

private val PendingDeleteSaver = listSaver<PendingDelete?, String>(
    save = { p -> if (p == null) emptyList() else listOf(p.sourceId, p.titleId, p.chapterId.orEmpty(), p.name) },
    restore = { list ->
        if (list.size == 4) PendingDelete(list[0], list[1], list[2].ifEmpty { null }, list[3]) else null
    },
)

/** Move a waiting download: first, up or down. */
@Composable
private fun QueueOrderMenu(title: String, onTop: () -> Unit, onUp: () -> Unit, onDown: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Outlined.SwapVert, stringResource(R.string.downloads_reorder), tint = AppColors.textSecondary)
    }
    if (open) {
        LumeActionSheet(
            title = stringResource(R.string.downloads_reorder),
            subtitle = title,
            onDismissRequest = { open = false },
        ) {
            ActionSheetRow(
                icon = Icons.Outlined.VerticalAlignTop,
                label = stringResource(R.string.downloads_move_top),
                accent = true,
                onClick = { open = false; onTop() },
            )
            ActionSheetRow(
                icon = Icons.Outlined.ArrowUpward,
                label = stringResource(R.string.downloads_move_up),
                onClick = { open = false; onUp() },
            )
            ActionSheetRow(
                icon = Icons.Outlined.ArrowDownward,
                label = stringResource(R.string.downloads_move_down),
                onClick = { open = false; onDown() },
            )
        }
    }
}
