package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.novel.TextCleanup
import com.lume.app.data.novel.TextCleanupPreset
import com.lume.app.data.novel.TextCleanupRule
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.SheetHeader
import com.lume.app.ui.theme.AppColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TextCleanupSheet(
    rules: List<TextCleanupRule>,
    titleKey: String,
    onAdd: (TextCleanupRule) -> Unit,
    onAddPreset: (TextCleanupPreset) -> Unit,
    onToggle: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
) {
    var pattern by rememberSaveable { mutableStateOf("") }
    var replacement by rememberSaveable { mutableStateOf("") }
    var isRegex by rememberSaveable { mutableStateOf(false) }
    var caseSensitive by rememberSaveable { mutableStateOf(false) }
    var onlyThisTitle by rememberSaveable { mutableStateOf(true) }

    val visibleRules = rules.filter { it.titleKey == null || it.titleKey == titleKey }
    val regexInvalid = isRegex && pattern.isNotEmpty() && !TextCleanup.isValidPattern(pattern, isRegex = true)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
    ) {
        SheetHeader(stringResource(R.string.novel_cleanup_title), onClose = onClose)
        Text(
            text = stringResource(R.string.novel_cleanup_hint),
            color = AppColors.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )

        Text(stringResource(R.string.novel_cleanup_presets), color = AppColors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { onAddPreset(TextCleanupPreset.DashesAndEllipsis) }) {
                Text(stringResource(R.string.novel_cleanup_preset_dashes), fontSize = 12.sp)
            }
            OutlinedButton(onClick = { onAddPreset(TextCleanupPreset.ExtraSpaces) }) {
                Text(stringResource(R.string.novel_cleanup_preset_spaces), fontSize = 12.sp)
            }
            OutlinedButton(onClick = { onAddPreset(TextCleanupPreset.SiteWatermarks) }) {
                Text(stringResource(R.string.novel_cleanup_preset_watermarks), fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = pattern,
            onValueChange = { pattern = it },
            label = { Text(stringResource(R.string.novel_cleanup_find)) },
            isError = regexInvalid,
            supportingText = if (regexInvalid) {
                { Text(stringResource(R.string.novel_cleanup_invalid_regex), color = AppColors.danger) }
            } else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = replacement,
            onValueChange = { replacement = it },
            label = { Text(stringResource(R.string.novel_cleanup_replace)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip(
                label = stringResource(R.string.novel_cleanup_regex),
                selected = isRegex,
                onClick = { isRegex = !isRegex },
            )
            ChoiceChip(
                label = stringResource(R.string.novel_cleanup_case_sensitive),
                selected = caseSensitive,
                onClick = { caseSensitive = !caseSensitive },
            )
            ChoiceChip(
                label = stringResource(R.string.novel_cleanup_this_title),
                selected = onlyThisTitle,
                onClick = { onlyThisTitle = !onlyThisTitle },
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                onAdd(
                    TextCleanupRule(
                        pattern = pattern,
                        replacement = replacement,
                        isRegex = isRegex,
                        ignoreCase = !caseSensitive,
                        enabled = true,
                        titleKey = if (onlyThisTitle) titleKey else null,
                    ),
                )
                pattern = ""
                replacement = ""
            },
            enabled = pattern.isNotEmpty() && !regexInvalid,
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.novel_cleanup_add))
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = AppColors.divider)
        Spacer(Modifier.height(12.dp))

        if (visibleRules.isEmpty()) {
            Text(
                text = stringResource(R.string.novel_cleanup_empty),
                color = AppColors.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            visibleRules.forEach { rule ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.surface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (rule.replacement.isEmpty()) rule.pattern else "${rule.pattern} → ${rule.replacement}",
                            color = AppColors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(
                            stringResource(if (rule.titleKey == null) R.string.novel_cleanup_scope_all else R.string.novel_cleanup_scope_title),
                            if (rule.isRegex) stringResource(R.string.novel_cleanup_regex) else null,
                            if (!rule.ignoreCase) stringResource(R.string.novel_cleanup_case_sensitive) else null,
                        ).joinToString(" · ")
                        Text(meta, color = AppColors.textSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = { onToggle(rule.id) },
                    )
                    IconButton(
                        onClick = { onDelete(rule.id) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.cd_delete_rule),
                            tint = AppColors.danger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
