package com.lume.app.ui.screens.settings

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lume.app.R
import com.lume.app.data.storage.AppStorageAnalyzer
import com.lume.app.data.storage.DatabaseDiagnostics
import com.lume.app.data.storage.StorageBucket
import com.lume.app.data.storage.StorageBucketId
import com.lume.app.data.storage.StorageDetailItem
import com.lume.app.data.storage.StorageReport
import com.lume.app.data.storage.StorageScope
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.screens.SettingsViewModel
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion

/** Detailed app storage breakdown with per-category inspection and safe cleanup actions. */
@Composable
fun StorageSettings(nav: NavHostController, vm: SettingsViewModel) {
    LaunchedEffect(Unit) { vm.refreshStorage() }

    val report = vm.storageReport
    val busy = vm.storageBusy
    var confirmClearAllCache by rememberSaveable { mutableStateOf(false) }

    SettingItem("storage_overview") {
        SettingsGroup {
            StorageOverviewCard(
                report = report,
                busy = busy,
                onRefresh = vm::refreshStorage,
                onClearAllCache = { confirmClearAllCache = true },
            )
        }
    }

    if (confirmClearAllCache) {
        ConfirmDialog(
            title = stringResource(R.string.storage_clear_all_cache),
            text = stringResource(R.string.storage_clear_all_cache_confirm),
            confirmLabel = stringResource(R.string.storage_action_clear),
            onConfirm = vm::clearCache,
            onDismiss = { confirmClearAllCache = false },
        )
    }

    if (report == null) return

    val userBuckets = report.buckets.filter { it.scope == StorageScope.UserData && it.bytes > 0L }
    val cacheBuckets = report.buckets.filter { it.scope == StorageScope.Cache && it.bytes > 0L }

    SettingsSectionTitle(R.string.storage_scope_user_data)
    SettingsGroup {
        if (userBuckets.isEmpty()) {
            EmptyBucketNotice()
        } else {
            userBuckets.forEachIndexed { index, bucket ->
                if (index > 0) {
                    HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(horizontal = 4.dp))
                }
                StorageBucketSection(
                    bucket = bucket,
                    report = report,
                    busy = busy,
                    nav = nav,
                    vm = vm,
                )
            }
        }
    }

    SettingsSectionTitle(R.string.storage_scope_cache)
    SettingsGroup {
        if (cacheBuckets.isEmpty()) {
            EmptyBucketNotice()
        } else {
            cacheBuckets.forEachIndexed { index, bucket ->
                if (index > 0) {
                    HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(horizontal = 4.dp))
                }
                StorageBucketSection(
                    bucket = bucket,
                    report = report,
                    busy = busy,
                    nav = nav,
                    vm = vm,
                )
            }
        }
    }
}

@Composable
private fun StorageOverviewCard(
    report: StorageReport?,
    busy: Boolean,
    onRefresh: () -> Unit,
    onClearAllCache: () -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.storage_total_title),
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (report != null) {
                        Formatter.formatShortFileSize(context, report.totalBytes)
                    } else {
                        stringResource(R.string.storage_scanning)
                    },
                    color = AppColors.textPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp,
                    color = AppColors.accent,
                )
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.storage_refresh),
                        tint = AppColors.textSecondary,
                    )
                }
            }
        }

        if (report != null) {
            Spacer(Modifier.height(12.dp))
            StorageProportionBar(
                userDataBytes = report.userDataBytes,
                cacheBytes = report.cacheBytes,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScopePill(
                    label = stringResource(R.string.storage_scope_user_data),
                    size = Formatter.formatShortFileSize(context, report.userDataBytes),
                    dotColor = AppColors.accent,
                    modifier = Modifier.weight(1f),
                )
                ScopePill(
                    label = stringResource(R.string.storage_scope_cache),
                    size = Formatter.formatShortFileSize(context, report.cacheBytes),
                    dotColor = AppColors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.storage_android_note),
                color = AppColors.textTertiary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onClearAllCache,
                enabled = !busy && (report.cacheBytes > 0L || report.buckets.any { it.id == StorageBucketId.WebViewData && it.bytes > 0L }),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent,
                    contentColor = AppColors.onAccent,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.storage_clear_all_cache), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StorageProportionBar(userDataBytes: Long, cacheBytes: Long) {
    val total = (userDataBytes + cacheBytes).coerceAtLeast(1L)
    val userWeight = (userDataBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val cacheWeight = (cacheBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.cardHigh),
    ) {
        if (userWeight > 0.005f) {
            Box(
                modifier = Modifier
                    .weight(userWeight)
                    .fillMaxHeight()
                    .background(AppColors.accent),
            )
        }
        if (cacheWeight > 0.005f) {
            Box(
                modifier = Modifier
                    .weight(cacheWeight)
                    .fillMaxHeight()
                    .background(AppColors.textSecondary.copy(alpha = 0.55f)),
            )
        }
    }
}

@Composable
private fun ScopePill(
    label: String,
    size: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.card)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, color = AppColors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(size, color = AppColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageBucketSection(
    bucket: StorageBucket,
    report: StorageReport,
    busy: Boolean,
    nav: NavHostController,
    vm: SettingsViewModel,
) {
    val context = LocalContext.current
    var expanded by rememberSaveable(bucket.id.name) { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<PendingStorageConfirm?>(null) }

    val meta = bucketMeta(bucket.id)
    val subtitle = buildString {
        append(stringResource(meta.hintRes))
        if (bucket.fileCount > 0) {
            append(" · ")
            append(pluralStringResource(R.plurals.storage_files_count, bucket.fileCount, bucket.fileCount))
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.cardHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(meta.icon, contentDescription = null, tint = AppColors.accentText, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(meta.titleRes),
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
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
            Spacer(Modifier.width(8.dp))
            Text(
                text = Formatter.formatShortFileSize(context, bucket.bytes),
                color = AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = stringResource(if (expanded) R.string.action_collapse else R.string.action_expand),
                tint = AppColors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(Motion.medium()) + fadeIn(Motion.short()),
            exit = shrinkVertically(Motion.medium()) + fadeOut(Motion.short()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, bottom = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.card)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                bucket.details.forEach { detail ->
                    StorageDetailRow(detail)
                }

                // Contextual cleanup & maintenance actions for this bucket
                val actions = bucketActions(
                    bucket = bucket,
                    report = report,
                    nav = nav,
                    vm = vm,
                    onRequestConfirm = { confirmAction = it },
                )
                if (actions.isNotEmpty()) {
                    if (bucket.details.isNotEmpty()) {
                        HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        actions.forEach { action ->
                            TextButton(
                                onClick = action.onClick,
                                enabled = !busy,
                            ) {
                                Text(
                                    text = action.label,
                                    color = if (action.destructive) AppColors.danger else AppColors.accentText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    confirmAction?.let { pending ->
        ConfirmDialog(
            title = pending.title,
            text = pending.message,
            confirmLabel = pending.confirmLabel,
            onConfirm = pending.onConfirm,
            onDismiss = { confirmAction = null },
        )
    }
}

@Composable
private fun StorageDetailRow(detail: StorageDetailItem) {
    val context = LocalContext.current
    val title = localizedDetailLabel(detail)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = AppColors.textPrimary,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val pathHint = detail.pathHint
            if (!pathHint.isNullOrBlank() && pathHint != title) {
                Text(
                    text = pathHint,
                    color = AppColors.textTertiary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = Formatter.formatShortFileSize(context, detail.bytes),
            color = AppColors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun localizedDetailLabel(detail: StorageDetailItem): String = when (detail.label) {
    AppStorageAnalyzer.DETAIL_KEY_DB_FREE -> stringResource(R.string.storage_db_free)
    AppStorageAnalyzer.DETAIL_KEY_OFFLINE_CACHE -> stringResource(R.string.storage_db_offline_cache, detail.count ?: 0)
    AppStorageAnalyzer.DETAIL_KEY_TEXT_INDEX -> stringResource(R.string.storage_db_text_index, detail.count ?: 0)
    AppStorageAnalyzer.DETAIL_KEY_LIBRARY_CHAPTERS -> stringResource(R.string.storage_db_library_chapters, detail.count ?: 0)
    AppStorageAnalyzer.DETAIL_KEY_CHAPTER_PROGRESS -> stringResource(R.string.storage_db_chapter_progress, detail.count ?: 0)
    AppStorageAnalyzer.DETAIL_KEY_DIGESTS -> stringResource(R.string.storage_db_digests, detail.count ?: 0)
    AppStorageAnalyzer.DETAIL_KEY_CODEX -> stringResource(R.string.storage_db_codex, detail.count ?: 0)
    else -> detail.label
}

private data class StorageAction(
    val label: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

private data class PendingStorageConfirm(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit,
)

@Composable
private fun bucketActions(
    bucket: StorageBucket,
    report: StorageReport,
    nav: NavHostController,
    vm: SettingsViewModel,
    onRequestConfirm: (PendingStorageConfirm) -> Unit,
): List<StorageAction> {
    val clearLabel = stringResource(R.string.storage_action_clear)
    val meta = bucketMeta(bucket.id)
    val bucketTitle = stringResource(meta.titleRes)
    val bucketHint = stringResource(meta.hintRes)

    return when (bucket.id) {
        StorageBucketId.Database -> databaseActions(report.dbDiagnostics, vm, onRequestConfirm)
        StorageBucketId.WebViewData -> {
            val title = stringResource(R.string.storage_action_clear_webview_cache)
            val hint = stringResource(R.string.storage_action_clear_webview_hint)
            listOf(
                StorageAction(title) {
                    onRequestConfirm(PendingStorageConfirm(title, hint, clearLabel) { vm.clearStorageBucket(bucket.id) })
                },
            )
        }
        StorageBucketId.Downloads -> buildList {
            if (report.hasDownloadStaging) {
                add(StorageAction(stringResource(R.string.storage_action_clean_staging)) { vm.clearDownloadStaging() })
            }
            add(StorageAction(stringResource(R.string.storage_action_manage_downloads)) { nav.navigate(Routes.Downloads) })
        }
        StorageBucketId.Backups -> {
            val keepLatestLabel = stringResource(R.string.storage_action_keep_latest_backup)
            val deleteAllTitle = stringResource(R.string.storage_action_delete_backups)
            val deleteAllHint = stringResource(R.string.storage_action_delete_backups_hint)
            buildList {
                if (report.backupFileCount > 1) {
                    add(StorageAction(keepLatestLabel) { vm.keepOnlyLatestBackup() })
                }
                add(
                    StorageAction(deleteAllTitle, destructive = true) {
                        onRequestConfirm(PendingStorageConfirm(deleteAllTitle, deleteAllHint, clearLabel) { vm.clearStorageBucket(bucket.id) })
                    },
                )
            }
        }
        StorageBucketId.AiTranslations -> {
            val title = stringResource(R.string.storage_action_delete_ai_translations)
            val hint = stringResource(R.string.storage_action_delete_ai_translations_hint)
            listOf(
                StorageAction(title, destructive = true) {
                    onRequestConfirm(PendingStorageConfirm(title, hint, clearLabel) { vm.clearStorageBucket(bucket.id) })
                },
            )
        }
        else -> if (bucket.clearable) {
            listOf(
                StorageAction(clearLabel) {
                    onRequestConfirm(PendingStorageConfirm(bucketTitle, bucketHint, clearLabel) { vm.clearStorageBucket(bucket.id) })
                },
            )
        } else {
            emptyList()
        }
    }
}

@Composable
private fun databaseActions(
    diag: DatabaseDiagnostics?,
    vm: SettingsViewModel,
    onRequestConfirm: (PendingStorageConfirm) -> Unit,
): List<StorageAction> {
    val clearLabel = stringResource(R.string.storage_action_clear)
    val pruneLabel = diag?.takeIf { it.offlineCacheStaleRows > 0 }?.let {
        stringResource(R.string.storage_action_prune_offline, it.offlineCacheStaleRows)
    }
    val clearOfflineTitle = stringResource(R.string.storage_action_clear_offline)
    val clearOfflineHint = stringResource(R.string.storage_action_clear_offline_hint)
    val clearTextTitle = stringResource(R.string.storage_action_clear_text_index)
    val clearTextHint = stringResource(R.string.storage_action_clear_text_index_hint)
    val compactLabel = stringResource(R.string.storage_action_compact_db)

    return buildList {
        if (pruneLabel != null) {
            add(StorageAction(pruneLabel) { vm.pruneStaleOfflineCache() })
        }
        if ((diag?.offlineCacheRows ?: 0) > 0) {
            add(
                StorageAction(clearOfflineTitle) {
                    onRequestConfirm(PendingStorageConfirm(clearOfflineTitle, clearOfflineHint, clearLabel) { vm.clearAllOfflineCache() })
                },
            )
        }
        if ((diag?.textIndexBlocks ?: 0) > 0) {
            add(
                StorageAction(clearTextTitle, destructive = true) {
                    onRequestConfirm(PendingStorageConfirm(clearTextTitle, clearTextHint, clearLabel) { vm.clearNovelTextIndexFromStorage() })
                },
            )
        }
        add(StorageAction(compactLabel) { vm.compactDatabase() })
    }
}

@Composable
private fun EmptyBucketNotice() {
    Text(
        text = stringResource(R.string.storage_empty_section),
        color = AppColors.textSecondary,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
    )
}

private data class BucketMeta(
    val titleRes: Int,
    val hintRes: Int,
    val icon: ImageVector,
)

private fun bucketMeta(id: StorageBucketId): BucketMeta = when (id) {
    StorageBucketId.Downloads -> BucketMeta(R.string.storage_bucket_downloads, R.string.storage_bucket_downloads_hint, Icons.Outlined.Download)
    StorageBucketId.LocalLibrary -> BucketMeta(R.string.storage_bucket_local, R.string.storage_bucket_local_hint, Icons.AutoMirrored.Outlined.LibraryBooks)
    StorageBucketId.Database -> BucketMeta(R.string.storage_bucket_database, R.string.storage_bucket_database_hint, Icons.Outlined.Storage)
    StorageBucketId.WebViewData -> BucketMeta(R.string.storage_bucket_webview, R.string.storage_bucket_webview_hint, Icons.Outlined.Language)
    StorageBucketId.AiTranslations -> BucketMeta(R.string.storage_bucket_ai_translations, R.string.storage_bucket_ai_translations_hint, Icons.Outlined.AutoAwesome)
    StorageBucketId.Backups -> BucketMeta(R.string.storage_bucket_backups, R.string.storage_bucket_backups_hint, Icons.Outlined.Backup)
    StorageBucketId.SettingsAndLogs -> BucketMeta(R.string.storage_bucket_settings, R.string.storage_bucket_settings_hint, Icons.Outlined.Tune)
    StorageBucketId.OtherUserData -> BucketMeta(R.string.storage_bucket_other, R.string.storage_bucket_other_hint, Icons.Outlined.Folder)
    StorageBucketId.ImageCache -> BucketMeta(R.string.storage_bucket_images, R.string.storage_bucket_images_hint, Icons.Outlined.Image)
    StorageBucketId.EnhancedPages -> BucketMeta(R.string.storage_bucket_enhanced, R.string.storage_bucket_enhanced_hint, Icons.Outlined.AutoFixHigh)
    StorageBucketId.ArchiveCache -> BucketMeta(R.string.storage_bucket_archives, R.string.storage_bucket_archives_hint, Icons.Outlined.FolderZip)
    StorageBucketId.LocalThumbsAndMedia -> BucketMeta(R.string.storage_bucket_media, R.string.storage_bucket_media_hint, Icons.Outlined.PhotoLibrary)
    StorageBucketId.TranslationCache -> BucketMeta(R.string.storage_bucket_translate_cache, R.string.storage_bucket_translate_cache_hint, Icons.Outlined.Translate)
    StorageBucketId.TempAndUpdates -> BucketMeta(R.string.storage_bucket_temp, R.string.storage_bucket_temp_hint, Icons.Outlined.CleaningServices)
    StorageBucketId.WebViewAndSystemCache -> BucketMeta(R.string.storage_bucket_system_cache, R.string.storage_bucket_system_cache_hint, Icons.Outlined.CleaningServices)
}
