package com.lume.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion

/* Shared settings controls: one look for the Settings screen and the reader sheet. */

@Composable
fun lumeSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = AppColors.onAccent,
    checkedTrackColor = AppColors.accent,
    checkedBorderColor = AppColors.accent,
    uncheckedThumbColor = AppColors.textSecondary,
    uncheckedTrackColor = AppColors.cardHigh,
    uncheckedBorderColor = AppColors.cardHigh,
    disabledCheckedThumbColor = AppColors.onAccent.copy(alpha = 0.38f),
    disabledCheckedTrackColor = AppColors.accent.copy(alpha = 0.38f),
    disabledCheckedBorderColor = AppColors.accent.copy(alpha = 0.38f),
    disabledUncheckedThumbColor = AppColors.textSecondary.copy(alpha = 0.38f),
    disabledUncheckedTrackColor = AppColors.cardHigh.copy(alpha = 0.38f),
    disabledUncheckedBorderColor = AppColors.cardHigh.copy(alpha = 0.38f),
)

@Composable
fun lumeSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = AppColors.accent,
    activeTrackColor = AppColors.accent,
    activeTickColor = AppColors.onAccent.copy(alpha = 0.35f),
    inactiveTrackColor = AppColors.cardHigh,
    inactiveTickColor = AppColors.textTertiary,
    disabledThumbColor = AppColors.accent.copy(alpha = 0.38f),
    disabledActiveTrackColor = AppColors.accent.copy(alpha = 0.38f),
    disabledActiveTickColor = AppColors.onAccent.copy(alpha = 0.12f),
    disabledInactiveTrackColor = AppColors.cardHigh.copy(alpha = 0.38f),
    disabledInactiveTickColor = AppColors.textTertiary.copy(alpha = 0.38f),
)

/** Section title used to group settings. */
@Composable
fun SettingsSection(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title.uppercase(),
        color = AppColors.accentText,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** A whole-row toggle: tapping the label flips the switch too. */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = AppColors.textPrimary, fontSize = 15.sp)
            if (!hint.isNullOrBlank()) {
                Text(hint, color = AppColors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, colors = lumeSwitchColors())
    }
}

/** Small semibold heading above a group of rows. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, color = AppColors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = modifier)
}

/** Label with its live value above a slider; the slider is announced by the label. */
@Composable
fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    onFinished: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = AppColors.textPrimary, fontSize = 14.sp)
            if (valueText.isNotEmpty()) {
                Text(valueText, color = AppColors.textSecondary, fontSize = 14.sp)
            }
        }
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            steps = steps.coerceAtLeast(0),
            colors = lumeSliderColors(),
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

/** Selectable chip / segment with animated selection (themes, intervals, languages…). */
@Composable
fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background by animateColorAsState(
        if (selected) AppColors.accentMuted else AppColors.card,
        Motion.short(),
        label = "chipBackground",
    )
    val border by animateColorAsState(
        if (selected) AppColors.accent else Color.Transparent,
        Motion.short(),
        label = "chipBorder",
    )
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) AppColors.textPrimary else AppColors.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/** Tonal card container used to group related controls inside reader bottom sheets. */
@Composable
fun ReaderSettingsCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title.uppercase(),
                color = AppColors.accentText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                modifier = Modifier
                    .padding(start = 4.dp, bottom = 6.dp)
                    .semantics { heading() },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.background)
                .border(1.dp, AppColors.divider, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            content = content,
        )
    }
}

/** Scrollable icon+label tab row for reader settings sheets so localized labels never clip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsTabBar(
    tabs: List<Pair<ImageVector, String>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedIndex,
        modifier = modifier.fillMaxWidth(),
        containerColor = Color.Transparent,
        contentColor = AppColors.accentText,
        edgePadding = 0.dp,
        divider = { HorizontalDivider(color = AppColors.divider) },
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                modifier = Modifier.tabIndicatorOffset(selectedIndex, matchContentSize = true),
                width = Dp.Unspecified,
                color = AppColors.accent,
            )
        },
    ) {
        tabs.forEachIndexed { index, (icon, label) ->
            val selected = index == selectedIndex
            Tab(
                selected = selected,
                onClick = { onSelect(index) },
                selectedContentColor = AppColors.accentText,
                unselectedContentColor = AppColors.textSecondary,
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                },
            )
        }
    }
}

