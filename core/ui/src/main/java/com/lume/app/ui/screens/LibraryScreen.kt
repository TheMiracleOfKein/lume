package com.lume.app.ui.screens

import androidx.compose.runtime.getValue
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Share
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.lume.app.data.library.ReadingLists
import com.lume.app.ui.components.shareFile
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.IconButton
import com.lume.app.ui.components.ActionSheetDivider
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeBadge
import com.lume.app.ui.components.LumeBottomSheet
import com.lume.app.ui.components.LumeEmptyState
import com.lume.app.ui.components.LumeFloatingActionBar
import com.lume.app.ui.components.LumeFloatingBarItem
import com.lume.app.ui.components.LumeSearchField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.db.CategoryEntity
import com.lume.app.domain.BulkBell
import com.lume.app.domain.LibraryFilter
import androidx.compose.material.icons.outlined.NotificationsActive
import com.lume.app.domain.LibraryItem
import com.lume.app.domain.LibrarySettings
import com.lume.app.domain.TriState
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import com.lume.app.ui.components.SwipeTabPager
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import com.lume.app.ui.components.LocalShellBottomPadding
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.nav.openReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val items by vm.visible.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val categories by vm.categories.collectAsState()
    val settings by vm.settings.collectAsState()
    val shuffleSeed by vm.shuffleSeed.collectAsState()
    val online by vm.online.collectAsState()
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var moreActionsOpen by rememberSaveable { mutableStateOf(false) }
    var categoriesDialog by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteDownloads by rememberSaveable { mutableStateOf(false) }
    // Titles of the reading list being exported, and its name while the file picker is open.
    var exporting by remember { mutableStateOf<List<LibraryItem>?>(null) }
    var savingName by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val saveList = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ReadingLists.MIME)) { uri ->
        val items = exporting
        val name = savingName
        exporting = null
        savingName = null
        if (uri != null && items != null && name != null) {
            vm.saveList(uri, name, items) { ok ->
                Toast.makeText(
                    context,
                    if (ok) R.string.reading_list_saved else R.string.reading_list_save_failed,
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val bottomPadding = LocalShellBottomPadding.current

    BackHandler(enabled = vm.selecting) { vm.clearSelection() }
    BackHandler(enabled = !vm.selecting && vm.searchOpen) { vm.closeSearch() }

    fun open(item: LibraryItem) = nav.navigate(Routes.title(item.sourceId, item.titleId))
    val onClick: (LibraryItem) -> Unit = { if (vm.selecting) vm.toggle(it) else open(it) }
    val onLongClick: (LibraryItem) -> Unit = { if (vm.selecting) vm.selectRange(it) else vm.toggle(it) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            .windowInsetsPadding(LumeInsets.statusBar),
    ) {
        Column(Modifier.fillMaxSize()) {
            LibraryTopBar(
                vm = vm,
                count = items.size,
                filtering = settings.activeFilterCount > 0,
                onOptions = { sheetOpen = true },
                onShare = { exporting = vm.exportItems() },
                onPick = { vm.pickRandom()?.let(::open) },
            )
            if (!online) {
                Text(
                    stringResource(R.string.library_offline_only),
                    color = AppColors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            CategoryRow(
                categories = categories,
                selectedId = vm.categoryId,
                onSelect = { vm.categoryId = it },
                onEdit = { nav.navigate(Routes.Categories) },
            )
            if (settings.filterChips) {
                FilterChipRow(settings = settings, onCycle = { filter -> vm.updateSettings { it.cycled(filter) } })
            }
            // Swipe left / right moves between categories ("All" first), like tapping their chips.
            val selectedPage = categories.indexOfFirst { it.id == vm.categoryId } + 1
            // Each page works out its own list, so a neighbour shown mid-swipe has the right titles.
            // With no categories the VM's list is the page.
            val page: @Composable (Long?, List<LibraryItem>?) -> Unit = { category, baseList ->
                val pageItems = if (baseList == null) {
                    items
                } else {
                    remember(baseList, settings, category, vm.search, shuffleSeed) { vm.visibleIn(baseList, settings, category) }
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        !loaded -> Unit
                        pageItems.isEmpty() -> {
                            val filtered = vm.search.isNotBlank() || settings.activeFilterCount > 0
                            LumeEmptyState(
                                icon = if (filtered) Icons.Outlined.SearchOff else Icons.Outlined.Bookmarks,
                                title = stringResource(
                                    if (filtered) R.string.library_no_results else R.string.library_empty,
                                ),
                                actionLabel = if (!filtered) stringResource(R.string.nav_catalog) else null,
                                onAction = if (!filtered) { { nav.navigate(Routes.Catalog) } } else null,
                            )
                        }
                        else -> LibraryContent(
                            items = pageItems,
                            settings = settings,
                            selected = vm.selected,
                            bottomPadding = bottomPadding + if (vm.selecting) SelectionBarHeight else 0.dp,
                            onClick = onClick,
                            onLongClick = onLongClick,
                            onContinue = if (settings.continueButton && !vm.selecting) {
                                { item ->
                                    vm.continuePoint(item) { p ->
                                        if (p != null) nav.openReader(p.sourceId, p.titleId, p.chapterId) else open(item)
                                    }
                                }
                            } else null,
                        )
                    }
                }
            }
            if (categories.isEmpty()) {
                page(null, null)
            } else {
                val base by vm.base.collectAsState()
                SwipeTabPager(
                    selected = selectedPage,
                    pageCount = categories.size + 1,
                    onSelect = { index -> vm.categoryId = if (index == 0) null else categories.getOrNull(index - 1)?.id },
                    modifier = Modifier.fillMaxSize(),
                    // While titles are being picked a swipe would change what "all" selects.
                    userScrollEnabled = !vm.selecting,
                ) { index ->
                    page(if (index == 0) null else categories.getOrNull(index - 1)?.id, base)
                }
            }
        }

        AnimatedVisibility(
            visible = vm.selecting,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomPadding),
            enter = Motion.barEnterFromBottom,
            exit = Motion.barExitToBottom,
        ) {
            SelectionBar(
                onCategories = { categoriesDialog = true },
                onMarkRead = vm::markRead,
                onDownload = vm::downloadUnread,
                onMore = { moreActionsOpen = true },
                onRemove = { confirmRemove = true },
            )
        }
    }

    if (moreActionsOpen && vm.selecting) {
        LumeActionSheet(
            title = stringResource(R.string.library_more_actions_title),
            subtitle = stringResource(R.string.chapters_ai_selected_subtitle, vm.selected.size),
            onDismissRequest = { moreActionsOpen = false },
        ) {
            ActionSheetRow(
                icon = Icons.Outlined.RemoveDone,
                label = stringResource(R.string.action_mark_unread),
                onClick = {
                    moreActionsOpen = false
                    vm.markUnread()
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.NotificationsActive,
                label = stringResource(R.string.library_bell_action),
                onClick = {
                    moreActionsOpen = false
                    vm.toggleBells { outcome ->
                        val res = resources
                        val text = when (outcome) {
                            is BulkBell.Off -> res.getQuantityString(R.plurals.library_bell_off, outcome.removed, outcome.removed)
                            is BulkBell.On -> {
                                val added = res.getQuantityString(R.plurals.library_bell_on, outcome.added, outcome.added)
                                if (outcome.skipped == 0) added
                                else added + " " + res.getQuantityString(R.plurals.library_bell_full, outcome.skipped, outcome.skipped)
                            }
                        }
                        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                    }
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.Share,
                label = stringResource(R.string.reading_list_share),
                onClick = {
                    moreActionsOpen = false
                    exporting = vm.exportItems()
                },
            )
            ActionSheetDivider()
            ActionSheetRow(
                icon = Icons.Outlined.DeleteSweep,
                label = stringResource(R.string.action_delete_downloads),
                danger = true,
                onClick = {
                    moreActionsOpen = false
                    confirmDeleteDownloads = true
                },
            )
        }
    }

    if (sheetOpen) {
        LumeBottomSheet(onDismissRequest = { sheetOpen = false }, containerColor = AppColors.surface) {
            val genres by vm.genreOptions.collectAsState()
            val sourceOptions by vm.sourceOptions.collectAsState()
            LibrarySheet(
                settings = settings,
                genres = genres,
                sources = sourceOptions,
                onChange = vm::updateSettings,
                onReshuffle = vm::reshuffle,
            )
        }
    }

    if (categoriesDialog) {
        val initial = remember { vm.commonCategories() }
        CategoryAssignDialog(
            initial = initial,
            categories = categories,
            onDismiss = { categoriesDialog = false },
            onSave = { ids ->
                vm.setCategories(ids)
                categoriesDialog = false
            },
        )
    }

    val exportItems = exporting
    if (exportItems != null && savingName == null) {
        val fallback = stringResource(R.string.nav_library)
        ExportListDialog(
            initialName = remember(exportItems) { vm.exportName(fallback) },
            count = exportItems.size,
            onDismiss = { exporting = null },
            onShare = { name ->
                exporting = null
                vm.clearSelection()
                vm.shareList(name, exportItems) { file -> shareFile(context, file, ReadingLists.MIME, name) }
            },
            onSave = { name ->
                savingName = name
                vm.clearSelection()
                saveList.launch(vm.listFileName(name, exportItems))
            },
        )
    }

    if (confirmDeleteDownloads) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_delete_downloads_title),
            text = stringResource(R.string.library_delete_downloads_text, vm.selected.size),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = vm::deleteDownloads,
            onDismiss = { confirmDeleteDownloads = false },
        )
    }

    if (confirmRemove) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_remove_titles_title),
            text = stringResource(R.string.dialog_remove_titles_text, vm.selected.size),
            confirmLabel = stringResource(R.string.action_remove),
            onConfirm = vm::removeFromLibrary,
            onDismiss = { confirmRemove = false },
        )
    }
}

private val SelectionBarHeight = 76.dp

@Composable
private fun LibraryTopBar(
    vm: LibraryViewModel,
    count: Int,
    filtering: Boolean,
    onOptions: () -> Unit,
    onShare: () -> Unit,
    onPick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            vm.selecting -> {
                IconButton(onClick = vm::clearSelection) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.cd_cancel), tint = AppColors.textPrimary)
                }
                Text(
                    stringResource(R.string.library_selected, vm.selected.size),
                    color = AppColors.textPrimary,
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::selectAll) {
                    Icon(Icons.Outlined.SelectAll, stringResource(R.string.cd_select_all), tint = AppColors.textPrimary)
                }
                IconButton(onClick = vm::invertSelection) {
                    Icon(Icons.Outlined.FlipToBack, stringResource(R.string.cd_invert_selection), tint = AppColors.textPrimary)
                }
            }
            vm.searchOpen -> {
                IconButton(onClick = vm::closeSearch) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_close), tint = AppColors.textPrimary)
                }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                LumeSearchField(
                    value = vm.search,
                    onValueChange = { vm.search = it },
                    placeholder = stringResource(R.string.library_search_hint),
                    focusRequester = focus,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                )
            }
            else -> {
                Text(
                    stringResource(R.string.nav_library),
                    color = AppColors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 12.dp),
                )
                if (count > 0) {
                    LumeBadge(
                        text = "$count",
                        containerColor = AppColors.card,
                        contentColor = AppColors.textSecondary,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (count > 0) {
                    IconButton(onClick = onPick) {
                        Icon(Icons.Outlined.Shuffle, stringResource(R.string.library_pick), tint = AppColors.textPrimary)
                    }
                    IconButton(onClick = onShare) {
                        Icon(Icons.Outlined.Share, stringResource(R.string.reading_list_share), tint = AppColors.textPrimary)
                    }
                }
                IconButton(onClick = vm::openSearch) {
                    Icon(Icons.Outlined.Search, stringResource(R.string.action_search), tint = AppColors.textPrimary)
                }
                IconButton(onClick = onOptions) {
                    val filtersOn = stringResource(R.string.cd_filters_active)
                    Box(if (filtering) Modifier.semantics { stateDescription = filtersOn } else Modifier) {
                        Icon(Icons.Outlined.FilterList, stringResource(R.string.cd_library_options), tint = AppColors.textPrimary)
                        if (filtering) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(AppColors.accent),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CategoryRow(
    categories: List<CategoryEntity>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    onEdit: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryChip(stringResource(R.string.category_all), selectedId == null) { onSelect(null) }
        categories.forEach { cat -> CategoryChip(cat.name, selectedId == cat.id) { onSelect(cat.id) } }
        IconButton(onClick = onEdit) {
            Icon(Icons.Outlined.Edit, stringResource(R.string.cd_edit_categories), tint = AppColors.textSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val color by animateColorAsState(
        if (selected) AppColors.textPrimary else AppColors.textSecondary,
        Motion.short(),
        label = "chipText",
    )
    val background by animateColorAsState(
        if (selected) AppColors.selection else AppColors.card,
        Motion.short(),
        label = "chipBackground",
    )
    val border by animateColorAsState(
        if (selected) AppColors.accent.copy(alpha = 0.65f) else AppColors.divider,
        Motion.short(),
        label = "chipBorder",
    )
    val shape = RoundedCornerShape(12.dp)
    // Chosen by a swipe across the categories: scroll the row so the chip is in view.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) inView.bringIntoView() }
    Text(
        text = label,
        color = color,
        // Same weight either way: a bolder label is wider and would shove the chips beside it.
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        modifier = Modifier
            .bringIntoViewRequester(inView)
            .padding(end = 8.dp)
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(background)
            .border(1.dp, border, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/** The sheet's filters as chips: a tap goes off → only these → hide these → off. */
@Composable
internal fun FilterChipRow(settings: LibrarySettings, onCycle: (LibraryFilter) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LibraryFilter.entries.forEach { filter ->
            val state = settings.filter(filter)
            val label = stringResource(filter.labelRes)
            val stateText = stringResource(
                when (state) {
                    TriState.Off -> R.string.library_filter_state_off
                    TriState.Include -> R.string.library_filter_state_include
                    TriState.Exclude -> R.string.library_filter_state_exclude
                },
            )
            val color by animateColorAsState(
                when (state) {
                    TriState.Off -> AppColors.textSecondary
                    TriState.Include -> AppColors.textPrimary
                    TriState.Exclude -> AppColors.danger
                },
                Motion.short(),
                label = "filterChipText",
            )
            val background by animateColorAsState(
                when (state) {
                    TriState.Off -> AppColors.card
                    TriState.Include -> AppColors.selection
                    TriState.Exclude -> AppColors.danger.copy(alpha = 0.14f)
                },
                Motion.short(),
                label = "filterChipBackground",
            )
            val border by animateColorAsState(
                when (state) {
                    TriState.Off -> AppColors.divider
                    TriState.Include -> AppColors.accent.copy(alpha = 0.65f)
                    TriState.Exclude -> AppColors.danger.copy(alpha = 0.55f)
                },
                Motion.short(),
                label = "filterChipBorder",
            )
            val shape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .minimumInteractiveComponentSize()
                    .clip(shape)
                    .background(background)
                    .border(1.dp, border, shape)
                    .clickable(role = Role.Button, onClick = { onCycle(filter) })
                    .semantics(mergeDescendants = true) { stateDescription = stateText }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (state != TriState.Off) {
                    Icon(
                        if (state == TriState.Include) Icons.Outlined.Check else Icons.Outlined.Remove,
                        contentDescription = null,
                        tint = if (state == TriState.Include) AppColors.accentText else AppColors.danger,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = label,
                    color = color,
                    fontWeight = if (state != TriState.Off) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 13.sp,
                    textDecoration = if (state == TriState.Exclude) TextDecoration.LineThrough else null,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SelectionBar(
    onCategories: () -> Unit,
    onMarkRead: () -> Unit,
    onDownload: () -> Unit,
    onMore: () -> Unit,
    onRemove: () -> Unit,
) {
    LumeFloatingActionBar(applyNavigationBarInsets = false) {
        LumeFloatingBarItem(
            icon = Icons.AutoMirrored.Outlined.Label,
            label = stringResource(R.string.dialog_categories),
            onClick = onCategories,
        )
        LumeFloatingBarItem(
            icon = Icons.Outlined.DoneAll,
            label = stringResource(R.string.chapters_bar_read),
            onClick = onMarkRead,
        )
        LumeFloatingBarItem(
            icon = Icons.Outlined.Download,
            label = stringResource(R.string.chapters_bar_download),
            onClick = onDownload,
        )
        LumeFloatingBarItem(
            icon = Icons.Outlined.MoreVert,
            label = stringResource(R.string.action_more_short),
            onClick = onMore,
        )
        LumeFloatingBarItem(
            icon = Icons.Outlined.Delete,
            label = stringResource(R.string.action_remove),
            tint = AppColors.danger,
            onClick = onRemove,
        )
    }
}
