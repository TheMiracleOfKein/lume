package com.lume.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.prefs.STORY_NOTES_FINISHED
import com.lume.app.data.prefs.STORY_NOTES_MANUAL
import com.lume.app.data.prefs.STORY_NOTES_OFF
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.SettingsSection
import com.lume.app.ui.components.SheetHeader
import com.lume.app.ui.components.SwitchRow
import com.lume.app.ui.theme.AppColors

/**
 * Per-title AI sheet: AI is off for every title until the user turns it on here.
 * Configures chapter indexing, AI recap lookback window, glossary/codex auto-updates,
 * and pre-translation of the next chapter.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TitleAiSheet(
    vm: NovelReaderViewModel,
    indexedCount: Int,
    onOpenCodex: () -> Unit,
    onOpenTranslate: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val prefs = vm.titleAi
    val utilityReady = vm.aiUtilityConfigured
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SheetHeader(stringResource(R.string.title_ai_title), onClose = onClose)

        SwitchRow(
            label = stringResource(R.string.title_ai_enable),
            hint = stringResource(R.string.title_ai_enable_hint),
            checked = prefs.aiEnabled,
            onCheckedChange = vm::setTitleAiEnabled,
        )

        if (!utilityReady) {
            Text(stringResource(R.string.title_ai_no_key), color = AppColors.textSecondary, fontSize = 13.sp)
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ai_set_up))
            }
        }

        if (prefs.aiEnabled) {
            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))

            SettingsSection(stringResource(R.string.title_ai_indexing_section))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                INDEXING_CHOICES.forEach { (mode, labelRes) ->
                    ChoiceChip(
                        label = stringResource(labelRes),
                        selected = prefs.aiIndexingMode == mode,
                        onClick = { vm.setTitleIndexingMode(mode) },
                    )
                }
            }
            Text(
                pluralStringResource(R.plurals.title_ai_indexed_count, indexedCount, indexedCount),
                color = AppColors.textSecondary,
                fontSize = 12.sp,
            )
            val progress = vm.indexingProgress
            if (progress != null) {
                Text(
                    stringResource(R.string.title_ai_indexing_progress, progress.first, progress.second),
                    color = AppColors.textSecondary,
                    fontSize = 12.sp,
                )
                LinearProgressIndicator(
                    progress = { if (progress.second > 0) progress.first.toFloat() / progress.second else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (utilityReady) {
                OutlinedButton(
                    onClick = { vm.indexRecentChapters() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(pluralStringResource(R.plurals.title_ai_index_recent, vm.effectiveRecapChapters, vm.effectiveRecapChapters))
                }
            }
            vm.indexingError?.let { err ->
                Text(err, color = AppColors.danger, fontSize = 12.sp)
            }

            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))

            SwitchRow(
                label = stringResource(R.string.title_ai_recap_enable),
                hint = stringResource(R.string.title_ai_recap_enable_hint),
                checked = prefs.aiRecapEnabled,
                onCheckedChange = vm::setTitleRecapEnabled,
            )
            if (prefs.aiRecapEnabled) {
                Text(stringResource(R.string.title_ai_recap_chapters), color = AppColors.textSecondary, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(
                        label = stringResource(R.string.title_ai_default_choice),
                        selected = prefs.aiRecapChapters == null,
                        onClick = { vm.setTitleRecapChapters(null) },
                    )
                    RECAP_WINDOW_CHOICES.forEach { count ->
                        ChoiceChip(
                            label = count.toString(),
                            selected = prefs.aiRecapChapters == count,
                            onClick = { vm.setTitleRecapChapters(count) },
                        )
                    }
                }
                if (utilityReady && vm.currentChapter != null) {
                    Button(
                        onClick = {
                            onClose()
                            vm.recapNow()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.recap_offer_show))
                    }
                }
            }

            HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))

            SwitchRow(
                label = stringResource(R.string.title_ai_glossary_auto),
                hint = stringResource(R.string.title_ai_glossary_auto_hint),
                checked = prefs.aiGlossaryAuto,
                onCheckedChange = vm::setTitleGlossaryAuto,
            )
            SwitchRow(
                label = stringResource(R.string.title_ai_pretranslate_next),
                hint = stringResource(R.string.title_ai_pretranslate_next_hint),
                checked = prefs.aiPretranslateNext,
                onCheckedChange = vm::setTitlePretranslateNext,
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onOpenCodex) { Text(stringResource(R.string.codex_title)) }
            if (onOpenTranslate != null) {
                TextButton(onClick = onOpenTranslate) { Text(stringResource(R.string.translate_title)) }
            }
            if (utilityReady) {
                TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.ai_open_settings)) }
            }
        }
    }
}

private val INDEXING_CHOICES = listOf<Pair<String?, Int>>(
    null to R.string.title_ai_default_choice,
    STORY_NOTES_FINISHED to R.string.settings_story_notes_finished,
    STORY_NOTES_MANUAL to R.string.title_ai_indexing_manual,
    STORY_NOTES_OFF to R.string.settings_story_recap_off,
)

private val RECAP_WINDOW_CHOICES = listOf(3, 5, 8, 10)
