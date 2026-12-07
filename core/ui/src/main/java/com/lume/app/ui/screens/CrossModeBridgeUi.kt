package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.bridge.BridgeSearchRow
import com.lume.app.data.bridge.RelatedTitleCandidate
import com.lume.app.data.db.CrossModeLinkEntity
import com.lume.app.domain.AdaptationHint
import com.lume.app.domain.BridgeAnchor
import com.lume.app.domain.BridgeEstimate
import com.lume.app.domain.MediaKind
import com.lume.app.domain.NovelPosition
import com.lume.app.domain.formatBridgeNumber
import com.lume.app.domain.parseBridgeAnchors
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.CoverImage
import com.lume.app.ui.components.LumeBottomSheet
import com.lume.app.ui.components.SectionLabel
import com.lume.app.ui.theme.AppColors

/** Computed display & jump data for one manga ↔ novel link on [TitleScreen]. */
data class BridgeCardData(
    val link: CrossModeLinkEntity,
    val targetKind: MediaKind,
    val targetSourceId: String,
    val targetTitleId: String,
    val targetTitleName: String,
    val targetCoverUrl: String?,
    val targetSourceName: String,
    val anchors: List<BridgeAnchor>,
    val novelEstimate: BridgeEstimate<NovelPosition>? = null,
    val mangaEstimate: BridgeEstimate<Double>? = null,
    val adaptedUpToManga: Double? = null,
    val linkedProgressChapterName: String? = null,
)

/** One-shot navigation request after switching reading mode from the bridge card. */
data class BridgeNavigation(
    val sourceId: String,
    val titleId: String,
    val chapterId: String? = null,
)

/**
 * Compact card on [TitleScreen] for a linked novel or manga adaptation.
 * Tapping the main action switches mode and opens the estimated place in one tap.
 */
@Composable
internal fun CrossModeBridgeCard(
    data: BridgeCardData,
    jumping: Boolean,
    onJump: () -> Unit,
    onOpenTitle: () -> Unit,
    onEdit: () -> Unit,
) {
    val isToNovel = data.targetKind == MediaKind.Novel
    val modeLabel = stringResource(
        if (isToNovel) R.string.bridge_card_novel_label else R.string.bridge_card_manga_label,
    )
    val subtitle = bridgeSubtitle(data)
    val hasDirectSpot = data.novelEstimate != null || data.mangaEstimate != null || data.linkedProgressChapterName != null

    Column(
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.card)
            .clickable(enabled = !jumping, onClick = onOpenTitle)
            .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (isToNovel) Icons.AutoMirrored.Outlined.MenuBook else Icons.Outlined.AutoStories,
                contentDescription = null,
                tint = AppColors.accentText,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "$modeLabel · ${data.targetSourceName}",
                    color = AppColors.accentText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = data.targetTitleName,
                    color = AppColors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = AppColors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onEdit, enabled = !jumping) {
                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.bridge_mapping))
            }
            TextButton(
                onClick = if (hasDirectSpot) onJump else onOpenTitle,
                enabled = !jumping,
            ) {
                if (jumping) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = AppColors.accentText,
                    )
                    Spacer(Modifier.width(6.dp))
                } else {
                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = stringResource(
                        when {
                            hasDirectSpot && isToNovel -> R.string.bridge_open_novel
                            hasDirectSpot && !isToNovel -> R.string.bridge_open_manga
                            else -> R.string.bridge_open_title
                        },
                    ),
                    color = AppColors.accentText,
                )
            }
        }
    }
}

@Composable
private fun bridgeSubtitle(data: BridgeCardData): String {
    if (data.targetKind == MediaKind.Novel) {
        data.novelEstimate?.let { est ->
            val ch = formatBridgeNumber(est.position.chapter)
            val vol = est.position.volume
            return when {
                vol != null && est.exact -> stringResource(R.string.bridge_continue_vol_ch, vol, ch)
                vol != null -> stringResource(R.string.bridge_continue_vol_ch_approx, vol, ch)
                est.exact -> stringResource(R.string.bridge_continue_ch, ch)
                else -> stringResource(R.string.bridge_continue_ch_approx, ch)
            }
        }
        data.anchors.lastOrNull()?.let { a ->
            val m = formatBridgeNumber(a.mangaChapter)
            val nc = formatBridgeNumber(a.novelChapter)
            val vol = a.novelVolume
            return if (vol != null) {
                stringResource(R.string.bridge_anchor_pair_vol, m, vol, nc)
            } else {
                stringResource(R.string.bridge_anchor_pair_ch, m, nc)
            }
        }
    } else {
        data.mangaEstimate?.let { est ->
            val ch = formatBridgeNumber(est.position)
            return if (est.exact) {
                stringResource(R.string.bridge_continue_ch, ch)
            } else {
                stringResource(R.string.bridge_continue_ch_approx, ch)
            }
        }
        data.adaptedUpToManga?.let { upTo ->
            return stringResource(R.string.bridge_manga_up_to, formatBridgeNumber(upTo))
        }
    }
    data.linkedProgressChapterName?.let { name ->
        return stringResource(R.string.bridge_linked_progress, name)
    }
    return stringResource(R.string.bridge_no_anchors_hint)
}

/**
 * Bottom sheet for linking a manga with its novel (or vice versa), discovering relations via
 * AniList/Shikimori, searching the other mode's library and sources, and editing chapter anchors.
 * Uses [LumeBottomSheet] (never Material's ModalBottomSheet directly).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CrossModeBridgeSheet(
    vm: TitleViewModel,
    onOpenLinked: (CrossModeLinkEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val container = LocalAppContainer.current
    val links by vm.bridgeLinks.collectAsState()
    val targetKind = vm.bridgeTargetKind ?: return
    val isToNovel = targetKind == MediaKind.Novel
    var pickingNew by remember { mutableStateOf(links.isEmpty()) }
    var confirmUnlink by remember { mutableStateOf<CrossModeLinkEntity?>(null) }

    LaunchedEffect(pickingNew, links.isEmpty()) {
        if (pickingNew || links.isEmpty()) {
            vm.startBridgeDiscovery()
        }
    }

    LumeBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(
                    if (isToNovel) R.string.bridge_sheet_title_novel else R.string.bridge_sheet_title_manga,
                ),
                color = AppColors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )

            if (links.isNotEmpty() && !pickingNew) {
                Spacer(Modifier.height(12.dp))
                links.forEachIndexed { idx, link ->
                    if (idx > 0) {
                        HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(vertical = 12.dp))
                    }
                    LinkedBridgeEditor(
                        link = link,
                        isToNovel = isToNovel,
                        targetSourceName = container.sources.sourceById(
                            if (isToNovel) link.novelSourceId else link.mangaSourceId,
                        )?.manifest?.name ?: if (isToNovel) link.novelSourceId else link.mangaSourceId,
                        defaultMangaCh = vm.currentMangaChapterForAnchor(),
                        defaultNovelPos = vm.currentNovelPositionForAnchor(),
                        hint = vm.bridgeHint,
                        onOpen = {
                            onDismiss()
                            onOpenLinked(link)
                        },
                        onUnlink = { confirmUnlink = link },
                        onSaveAnchors = { updated -> vm.saveBridgeAnchors(link, updated) },
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { pickingNew = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.bridge_link_another), color = AppColors.textPrimary)
                }
            } else {
                Spacer(Modifier.height(12.dp))
                BridgePickerSection(
                    vm = vm,
                    isToNovel = isToNovel,
                    onPick = { sourceId, titleId, titleName, coverUrl ->
                        vm.linkCrossMode(sourceId, titleId, titleName, coverUrl)
                        pickingNew = false
                    },
                    onCancelPick = if (links.isNotEmpty()) {
                        { pickingNew = false }
                    } else null,
                )
            }
        }
    }

    confirmUnlink?.let { link ->
        ConfirmDialog(
            title = stringResource(R.string.bridge_unlink_title),
            text = stringResource(R.string.bridge_unlink_text),
            confirmLabel = stringResource(R.string.action_unlink),
            confirmColor = AppColors.danger,
            onConfirm = {
                vm.unlinkCrossMode(link)
                confirmUnlink = null
            },
            onDismiss = { confirmUnlink = null },
        )
    }
}

@Composable
private fun LinkedBridgeEditor(
    link: CrossModeLinkEntity,
    isToNovel: Boolean,
    targetSourceName: String,
    defaultMangaCh: Double?,
    defaultNovelPos: NovelPosition?,
    hint: AdaptationHint?,
    onOpen: () -> Unit,
    onUnlink: () -> Unit,
    onSaveAnchors: (List<BridgeAnchor>) -> Unit,
) {
    val targetTitle = if (isToNovel) link.novelTitleName else link.mangaTitleName
    val targetCover = if (isToNovel) link.novelCoverUrl else link.mangaCoverUrl
    val anchors = remember(link.anchorsJson) { parseBridgeAnchors(link.anchorsJson) }

    var mangaText by remember(link.mangaTitleId, defaultMangaCh) {
        mutableStateOf(defaultMangaCh?.let(::formatBridgeNumber).orEmpty())
    }
    var novelVolText by remember(link.novelTitleId, defaultNovelPos) {
        mutableStateOf(defaultNovelPos?.volume?.toString().orEmpty())
    }
    var novelChText by remember(link.novelTitleId, defaultNovelPos) {
        mutableStateOf(defaultNovelPos?.chapter?.let(::formatBridgeNumber).orEmpty())
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.card)
            .clickable(onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!targetCover.isNullOrBlank()) {
            CoverImage(
                url = targetCover,
                width = 40.dp,
                height = 56.dp,
                radius = 6.dp,
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = targetTitle,
                color = AppColors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = targetSourceName,
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onUnlink) {
            Icon(
                Icons.Outlined.LinkOff,
                contentDescription = stringResource(R.string.action_unlink),
                tint = AppColors.danger,
            )
        }
    }

    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.bridge_anchors_title))
    Text(
        text = stringResource(R.string.bridge_anchors_hint),
        color = AppColors.textTertiary,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 2.dp),
    )

    if (hint != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.card)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.bridge_hint_found, hint.rawSnippet),
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    hint.mangaChapter?.let { mangaText = formatBridgeNumber(it) }
                    hint.novelVolume?.let { novelVolText = it.toString() }
                    hint.novelChapter?.let { novelChText = formatBridgeNumber(it) }
                },
            ) {
                Text(stringResource(R.string.bridge_hint_use), color = AppColors.accentText)
            }
        }
    }

    if (anchors.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        anchors.forEach { anchor ->
            val vol = anchor.novelVolume
            val label = if (vol != null) {
                stringResource(
                    R.string.bridge_anchor_pair_vol,
                    formatBridgeNumber(anchor.mangaChapter),
                    vol,
                    formatBridgeNumber(anchor.novelChapter),
                )
            } else {
                stringResource(
                    R.string.bridge_anchor_pair_ch,
                    formatBridgeNumber(anchor.mangaChapter),
                    formatBridgeNumber(anchor.novelChapter),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.card)
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    color = AppColors.textPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onSaveAnchors(anchors.filterNot { it == anchor }) },
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.bridge_remove_anchor),
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = mangaText,
            onValueChange = { mangaText = it },
            label = { Text(stringResource(R.string.bridge_manga_ch_label), fontSize = 11.sp, maxLines = 1) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = novelVolText,
            onValueChange = { novelVolText = it },
            label = { Text(stringResource(R.string.bridge_novel_vol_label), fontSize = 11.sp, maxLines = 1) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = novelChText,
            onValueChange = { novelChText = it },
            label = { Text(stringResource(R.string.bridge_novel_ch_label), fontSize = 11.sp, maxLines = 1) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            modifier = Modifier.weight(1f),
        )
    }

    val parsedManga = mangaText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
    val parsedVol = novelVolText.trim().toIntOrNull()?.takeIf { it > 0 }
    val parsedNovelCh = novelChText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
    val volValid = novelVolText.isBlank() || parsedVol != null
    val canAdd = parsedManga != null && parsedNovelCh != null && volValid

    Spacer(Modifier.height(8.dp))
    Button(
        onClick = {
            if (parsedManga != null && parsedNovelCh != null) {
                val added = BridgeAnchor(
                    mangaChapter = parsedManga,
                    novelVolume = parsedVol,
                    novelChapter = parsedNovelCh,
                )
                onSaveAnchors(anchors + added)
                mangaText = ""
                novelVolText = ""
                novelChText = ""
            }
        },
        enabled = canAdd,
        colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.bridge_add_anchor))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.BridgePickerSection(
    vm: TitleViewModel,
    isToNovel: Boolean,
    onPick: (sourceId: String, titleId: String, titleName: String, coverUrl: String?) -> Unit,
    onCancelPick: (() -> Unit)?,
) {
    val container = LocalAppContainer.current
    val query = vm.bridgeQuery

    if (vm.bridgeDiscovering) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AppColors.accentText)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.bridge_discovering),
                color = AppColors.textSecondary,
                fontSize = 12.sp,
            )
        }
    } else if (vm.bridgeRelated.isNotEmpty()) {
        vm.bridgeRelated.take(2).forEach { rel: RelatedTitleCandidate ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.card)
                    .clickable {
                        vm.searchBridge(rel.title)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.bridge_discovered, rel.from, rel.title),
                    color = AppColors.accentText,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = stringResource(R.string.bridge_search_action),
                    tint = AppColors.accentText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.updateBridgeQuery(it) },
            placeholder = {
                Text(
                    stringResource(
                        if (isToNovel) R.string.bridge_search_hint_novel else R.string.bridge_search_hint_manga,
                    ),
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.searchBridge(query) }),
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = { vm.searchBridge(query) },
            enabled = query.isNotBlank() && !vm.bridgeSearching,
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
        ) {
            Text(stringResource(R.string.bridge_search_action))
        }
    }

    if (vm.bridgeLibraryMatches.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        SectionLabel(
            stringResource(
                if (isToNovel) R.string.bridge_section_library_novel else R.string.bridge_section_library_manga,
            ),
        )
        vm.bridgeLibraryMatches.take(8).forEach { b ->
            val srcName = container.sources.sourceById(b.sourceId)?.manifest?.name ?: b.sourceId
            BridgeCandidateRow(
                title = b.titleName,
                subtitle = srcName,
                coverUrl = b.coverUrl,
                onPick = { onPick(b.sourceId, b.titleId, b.titleName, b.coverUrl) },
            )
        }
    }

    val rows = vm.bridgeSearchRows
    if (rows.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        SectionLabel(
            stringResource(
                if (isToNovel) R.string.bridge_section_sources_novel else R.string.bridge_section_sources_manga,
            ),
        )
        val foundItems = rows.filterIsInstance<BridgeSearchRow.Found>().flatMap { r ->
            r.items.map { item -> Triple(r.sourceId, r.sourceName, item) }
        }
        foundItems.forEach { (sid, sName, item) ->
            BridgeCandidateRow(
                title = item.title,
                subtitle = sName,
                coverUrl = item.coverUrl,
                onPick = { onPick(sid, item.id, item.title, item.coverUrl) },
            )
        }
        val searching = rows.filterIsInstance<BridgeSearchRow.Searching>().map { it.sourceName }
        if (searching.isNotEmpty()) {
            Text(
                stringResource(R.string.sources_searching_list, searching.joinToString()),
                color = AppColors.textTertiary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        val failed = rows.filterIsInstance<BridgeSearchRow.Failed>()
        failed.forEach { f ->
            Text(
                "${f.sourceName} · ${f.message}",
                color = AppColors.textTertiary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (searching.isEmpty() && foundItems.isEmpty() && vm.bridgeLibraryMatches.isEmpty()) {
            Text(
                stringResource(R.string.bridge_no_results),
                color = AppColors.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }

    if (onCancelPick != null) {
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onCancelPick, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.action_cancel), color = AppColors.textSecondary)
        }
    }
}

@Composable
private fun BridgeCandidateRow(
    title: String,
    subtitle: String,
    coverUrl: String?,
    onPick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onPick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!coverUrl.isNullOrBlank()) {
            CoverImage(
                url = coverUrl,
                width = 34.dp,
                height = 48.dp,
                radius = 4.dp,
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.Outlined.AddLink,
            contentDescription = stringResource(R.string.action_link),
            tint = AppColors.accentText,
            modifier = Modifier
                .padding(start = 8.dp)
                .size(20.dp),
        )
    }
}
