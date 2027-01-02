package com.lume.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.export.EpubExportOptions
import com.lume.app.data.export.EpubExportResult
import com.lume.app.domain.Chapter
import com.lume.app.domain.TitleDetails
import com.lume.app.ui.theme.AppColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EPUB_MIME = "application/epub+zip"

/**
 * Bottom sheet for packing downloaded (or local) novel chapters into an EPUB 3 file and either
 * saving it through the system picker or sharing it directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubExportSheet(
    sourceId: String,
    titleId: String,
    details: TitleDetails?,
    chapters: List<Chapter>,
    translatedIds: Set<String>,
    onDismiss: () -> Unit,
) {
    val container = LocalAppContainer.current
    val exporter = container.novelEpubExporter ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val translatedCount = remember(chapters, translatedIds) {
        chapters.count { it.id in translatedIds }
    }
    var useSavedTranslations by rememberSaveable(translatedCount > 0) { mutableStateOf(translatedCount > 0) }
    var includeImages by rememberSaveable { mutableStateOf(true) }
    var includeCover by rememberSaveable { mutableStateOf(true) }

    var runningJob by remember { mutableStateOf<Job?>(null) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(chapters.size) }
    var error by remember { mutableStateOf<String?>(null) }
    var cachedResult by remember { mutableStateOf<Pair<EpubExportOptions, EpubExportResult>?>(null) }
    var pendingSave by remember { mutableStateOf<EpubExportResult?>(null) }

    val savedMessage = stringResource(R.string.epub_export_saved)
    val saveFailedPrefix = stringResource(R.string.epub_export_failed)
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(EPUB_MIME)) { uri ->
        val ready = pendingSave
        pendingSave = null
        if (uri == null || ready == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        ready.file.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("Cannot open output stream")
                }
            }
            if (ok.isSuccess) {
                Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
                onDismiss()
            } else {
                error = "$saveFailedPrefix: ${ok.exceptionOrNull()?.message.orEmpty()}"
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { runningJob?.cancel() }
    }

    fun startExport(saveToDevice: Boolean) {
        if (runningJob != null || chapters.isEmpty()) return
        val opts = EpubExportOptions(
            useSavedTranslations = useSavedTranslations && translatedCount > 0,
            includeImages = includeImages,
            includeCover = includeCover,
        )
        error = null
        val cached = cachedResult?.takeIf { it.first == opts && it.second.file.isFile }?.second
        if (cached != null) {
            if (saveToDevice) {
                pendingSave = cached
                saveLauncher.launch(cached.suggestedFileName)
            } else {
                shareFile(context, cached.file, EPUB_MIME, details?.title ?: titleId)
                onDismiss()
            }
            return
        }
        progressDone = 0
        progressTotal = chapters.size
        runningJob = scope.launch {
            try {
                val result = exporter.export(
                    sourceId = sourceId,
                    titleId = titleId,
                    details = details,
                    chapters = chapters,
                    options = opts,
                    onProgress = { done, total ->
                        progressDone = done
                        progressTotal = total
                    },
                )
                cachedResult = opts to result
                if (saveToDevice) {
                    pendingSave = result
                    saveLauncher.launch(result.suggestedFileName)
                } else {
                    shareFile(context, result.file, EPUB_MIME, details?.title ?: titleId)
                    onDismiss()
                }
            } catch (_: CancellationException) {
                // Cancelled by user or sheet dismissal.
            } catch (t: Throwable) {
                error = "$saveFailedPrefix: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                runningJob = null
            }
        }
    }

    val busy = runningJob != null

    LumeBottomSheet(
        onDismissRequest = {
            runningJob?.cancel()
            onDismiss()
        },
        containerColor = AppColors.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            SheetHeader(
                title = stringResource(R.string.epub_export_title),
                onClose = {
                    runningJob?.cancel()
                    onDismiss()
                },
            )
            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.card)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = pluralStringResource(R.plurals.epub_export_chapters_summary, chapters.size, chapters.size),
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (translatedCount > 0) {
                    Text(
                        text = pluralStringResource(R.plurals.epub_export_translated_summary, translatedCount, translatedCount),
                        color = AppColors.accentText,
                        fontSize = 13.sp,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.epub_export_offline_note),
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.card)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                if (translatedCount > 0) {
                    SwitchRow(
                        label = stringResource(R.string.epub_export_use_translations),
                        hint = stringResource(R.string.epub_export_use_translations_hint),
                        checked = useSavedTranslations,
                        onCheckedChange = { if (!busy) useSavedTranslations = it },
                    )
                }
                SwitchRow(
                    label = stringResource(R.string.epub_export_include_images),
                    hint = stringResource(R.string.epub_export_include_images_hint),
                    checked = includeImages,
                    onCheckedChange = { if (!busy) includeImages = it },
                )
                SwitchRow(
                    label = stringResource(R.string.epub_export_include_cover),
                    checked = includeCover,
                    onCheckedChange = { if (!busy) includeCover = it },
                )
            }

            if (busy) {
                Spacer(Modifier.height(14.dp))
                val fraction = if (progressTotal > 0) progressDone.toFloat() / progressTotal else 0f
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = AppColors.accent,
                    trackColor = AppColors.card,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.epub_export_progress, progressDone, progressTotal),
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                    )
                    TextButton(onClick = { runningJob?.cancel() }) {
                        Text(stringResource(R.string.action_cancel), color = AppColors.accentText)
                    }
                }
            }

            error?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    color = AppColors.danger,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { startExport(saveToDevice = false) },
                    enabled = !busy && chapters.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share))
                }
                Button(
                    onClick = { startExport(saveToDevice = true) },
                    enabled = !busy && chapters.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.accent,
                        contentColor = AppColors.onAccent,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.epub_export_save))
                }
            }
        }
    }
}
