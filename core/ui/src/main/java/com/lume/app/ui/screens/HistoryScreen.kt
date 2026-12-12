package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import com.lume.app.ui.nav.Routes
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.lume.app.ui.components.BackButton
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.LumeEmptyState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.TitleListRow
import com.lume.app.ui.nav.openReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.animatedItem

/** Reading history. Opened from the menu since v0.4 (the Updates tab took its place). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm: HistoryViewModel = viewModel { HistoryViewModel(container) }
    val history by vm.history.collectAsState()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    // The title a long press asked to remove, as "sourceId:titleId" (survives rotation).
    var removeKey by rememberSaveable { mutableStateOf<String?>(null) }
    history.firstOrNull { "${it.sourceId}:${it.titleId}" == removeKey }?.let { item ->
        RemoveFromHistoryDialog(item.titleName, onDismiss = { removeKey = null }) {
            removeKey = null
            vm.remove(item)
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.home_clear_confirm_title),
            text = stringResource(R.string.home_clear_confirm_text),
            confirmLabel = stringResource(R.string.action_clear),
            onConfirm = vm::clearAll,
            onDismiss = { confirmClear = false },
        )
    }

    Scaffold(
        containerColor = AppColors.background,
        contentWindowInsets = LumeInsets.scaffold,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_history), color = AppColors.textPrimary) },
                navigationIcon = {
                    BackButton(onClick = { nav.popBackStack() })
                },
                actions = {
                    IconButton(onClick = { nav.navigate(Routes.Stats) }) {
                        Icon(Icons.Outlined.BarChart, stringResource(R.string.stats_title), tint = AppColors.textPrimary)
                    }
                    if (history.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Outlined.DeleteSweep, stringResource(R.string.history_clear), tint = AppColors.textPrimary)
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
            if (history.isEmpty()) {
                LumeEmptyState(
                    icon = Icons.Outlined.History,
                    title = stringResource(R.string.history_empty),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    items(history, key = { "${it.sourceId}:${it.titleId}" }) { item ->
                        TitleListRow(
                            modifier = animatedItem()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppColors.surface),
                            title = item.titleName,
                            coverUrl = item.coverUrl,
                            subtitle = item.chapterName,
                            typeLabel = item.typeLabel,
                            onLongClick = { removeKey = "${item.sourceId}:${item.titleId}" },
                            onLongClickLabel = stringResource(R.string.history_remove),
                            onCoverClick = { nav.navigate(Routes.title(item.sourceId, item.titleId)) },
                            onClick = {
                                nav.openReader(item.sourceId, item.titleId, item.chapterId, item.pageIndex, item.pageOffset)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Asks before one title leaves Continue reading and the history (Home and History share it). */
@Composable
internal fun RemoveFromHistoryDialog(titleName: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.history_remove_confirm_title),
        text = stringResource(R.string.history_remove_confirm_text, titleName),
        confirmLabel = stringResource(R.string.action_remove),
        dismissOnConfirm = false,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
