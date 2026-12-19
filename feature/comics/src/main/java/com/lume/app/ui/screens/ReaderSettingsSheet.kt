package com.lume.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SwipeLeft
import androidx.compose.material.icons.outlined.SwipeRight
import androidx.compose.material.icons.outlined.SwipeVertical
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.prefs.AppPreferences
import com.lume.app.data.prefs.ReaderSettings
import com.lume.app.domain.ReaderMode
import com.lume.app.domain.ReaderTheme
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.ReaderSettingsCard
import com.lume.app.ui.components.ReaderSettingsTabBar
import com.lume.app.ui.components.ResetReaderSettingsButton
import com.lume.app.ui.components.SheetHeader
import com.lume.app.ui.components.SliderRow
import com.lume.app.ui.components.SwitchRow
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion
import kotlin.math.roundToInt

// Comic/manga reader settings sheet organized into Reading, Display, and Controls tabs.

private enum class ComicSettingsTab { Reading, Display, Controls }

@Composable
internal fun ReaderSettingsSheet(
    settings: ReaderSettings,
    onClose: () -> Unit,
    /** Live preview while a slider moves; not written anywhere yet. */
    onChange: (ReaderSettings) -> Unit,
    /** A finished edit: becomes the new default. */
    onCommit: (ReaderSettings) -> Unit,
    onSaveForTitle: (ReaderSettings) -> Unit,
    onReset: () -> Unit,
) {
    // A tap on a slider fires "change" and "finished" in the same frame, before [settings]
    // catches up; "finished" saves the latest edit kept here, not the value from before it.
    val latest = remember { arrayOf(settings) }
    latest[0] = settings
    val change: (ReaderSettings) -> Unit = { latest[0] = it; onChange(it) }
    val commitLatest: () -> Unit = { onCommit(latest[0]) }

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    LaunchedEffect(tabIndex) { scrollState.scrollTo(0) }

    val tabs = listOf(
        Icons.AutoMirrored.Outlined.MenuBook to stringResource(R.string.reader_tab_reading),
        Icons.Outlined.Palette to stringResource(R.string.reader_tab_display),
        Icons.Outlined.Tune to stringResource(R.string.reader_tab_controls),
    )

    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            SheetHeader(stringResource(R.string.settings_title), onClose = onClose)
            ReaderSettingsTabBar(
                tabs = tabs,
                selectedIndex = tabIndex,
                onSelect = { tabIndex = it },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(scrollState)
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (ComicSettingsTab.entries[tabIndex]) {
                ComicSettingsTab.Reading -> ReadingTab(settings, change, commitLatest, onCommit)
                ComicSettingsTab.Display -> DisplayTab(settings, change, commitLatest, onCommit)
                ComicSettingsTab.Controls -> ControlsTab(settings, change, commitLatest, onCommit)
            }

            HorizontalDivider(color = AppColors.divider)
            Column(Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = { onSaveForTitle(settings) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.reader_save_for_title),
                        color = AppColors.accentText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                ResetReaderSettingsButton(onConfirm = onReset)
            }
        }
    }
}

@Composable
private fun ReadingTab(
    settings: ReaderSettings,
    change: (ReaderSettings) -> Unit,
    commitLatest: () -> Unit,
    onCommit: (ReaderSettings) -> Unit,
) {
    ReaderSettingsCard(title = stringResource(R.string.reader_mode)) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeCard(
                selected = settings.mode == ReaderMode.Rtl,
                icon = Icons.Outlined.SwipeLeft,
                label = stringResource(ReaderMode.Rtl.labelRes),
                onClick = { onCommit(settings.copy(mode = ReaderMode.Rtl)) },
                modifier = Modifier.weight(1f),
            )
            ModeCard(
                selected = settings.mode == ReaderMode.Webtoon,
                icon = Icons.Outlined.SwipeVertical,
                label = stringResource(ReaderMode.Webtoon.labelRes),
                onClick = { onCommit(settings.copy(mode = ReaderMode.Webtoon)) },
                modifier = Modifier.weight(1f),
            )
            ModeCard(
                selected = settings.mode == ReaderMode.Ltr,
                icon = Icons.Outlined.SwipeRight,
                label = stringResource(ReaderMode.Ltr.labelRes),
                onClick = { onCommit(settings.copy(mode = ReaderMode.Ltr)) },
                modifier = Modifier.weight(1f),
            )
        }
    }

    ReaderSettingsCard(title = stringResource(R.string.reader_group_layout)) {
        if (settings.mode == ReaderMode.Webtoon) {
            SliderRow(
                label = stringResource(R.string.reader_gap, settings.gap.toInt()),
                valueText = "",
                value = settings.gap,
                range = 0f..32f,
                steps = 0,
                onChange = { change(settings.copy(gap = it)) },
                onFinished = commitLatest,
            )
            Spacer(Modifier.height(4.dp))
            SliderRow(
                label = stringResource(R.string.reader_side_padding, settings.sidePaddingPercent),
                valueText = "",
                value = settings.sidePaddingPercent.toFloat(),
                range = 0f..AppPreferences.MAX_SIDE_PADDING.toFloat(),
                steps = AppPreferences.MAX_SIDE_PADDING / 5 - 1,
                onChange = { change(settings.copy(sidePaddingPercent = it.roundToInt())) },
                onFinished = commitLatest,
            )
            Spacer(Modifier.height(4.dp))
            SliderRow(
                label = stringResource(R.string.reader_auto_scroll_speed, settings.autoScrollSpeed),
                valueText = "",
                value = settings.autoScrollSpeed.toFloat(),
                range = 1f..ReaderSettings.MAX_AUTO_SCROLL.toFloat(),
                steps = ReaderSettings.MAX_AUTO_SCROLL - 2,
                onChange = { change(settings.copy(autoScrollSpeed = it.roundToInt())) },
                onFinished = commitLatest,
            )
        } else {
            PagedLayoutSettings(settings, onCommit)
        }
    }
}

@Composable
private fun DisplayTab(
    settings: ReaderSettings,
    change: (ReaderSettings) -> Unit,
    commitLatest: () -> Unit,
    onCommit: (ReaderSettings) -> Unit,
) {
    ReaderSettingsCard(title = stringResource(R.string.reader_group_screen)) {
        Text(stringResource(R.string.reader_theme), color = AppColors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(
                label = stringResource(ReaderTheme.Light.labelRes),
                selected = settings.theme == ReaderTheme.Light,
                onClick = { onCommit(settings.copy(theme = ReaderTheme.Light)) },
                modifier = Modifier.weight(1f),
            )
            ChoiceChip(
                label = stringResource(ReaderTheme.Dark.labelRes),
                selected = settings.theme == ReaderTheme.Dark,
                onClick = { onCommit(settings.copy(theme = ReaderTheme.Dark)) },
                modifier = Modifier.weight(1f),
            )
            ChoiceChip(
                label = stringResource(ReaderTheme.System.labelRes),
                selected = settings.theme == ReaderTheme.System,
                onClick = { onCommit(settings.copy(theme = ReaderTheme.System)) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        SliderRow(
            label = stringResource(R.string.reader_dim, (settings.dim * 100).roundToInt()),
            valueText = "",
            value = settings.dim,
            range = 0f..AppPreferences.MAX_DIM,
            steps = 0,
            onChange = { change(settings.copy(dim = it)) },
            onFinished = commitLatest,
        )
        SwitchRow(
            label = stringResource(R.string.reader_brightness_own),
            checked = settings.brightness >= 0f,
            onCheckedChange = { on -> onCommit(settings.copy(brightness = if (on) 0.5f else ReaderSettings.BRIGHTNESS_SYSTEM)) },
        )
        if (settings.brightness >= 0f) {
            Spacer(Modifier.height(4.dp))
            SliderRow(
                label = stringResource(R.string.reader_brightness, (settings.brightness * 100).roundToInt()),
                valueText = "",
                value = settings.brightness,
                range = 0.01f..1f,
                steps = 0,
                onChange = { change(settings.copy(brightness = it)) },
                onFinished = commitLatest,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.reader_orientation), color = AppColors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ReaderSettings.ORIENTATION_AUTO to R.string.reader_orientation_auto,
                ReaderSettings.ORIENTATION_PORTRAIT to R.string.reader_orientation_portrait,
                ReaderSettings.ORIENTATION_LANDSCAPE to R.string.reader_orientation_landscape,
            ).forEach { (orientation, label) ->
                ChoiceChip(
                    label = stringResource(label),
                    selected = settings.orientation == orientation,
                    onClick = { onCommit(settings.copy(orientation = orientation)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    ReaderSettingsCard(title = stringResource(R.string.reader_group_image)) {
        Text(stringResource(R.string.reader_color_filter), color = AppColors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                ReaderSettings.FILTER_NONE to R.string.reader_filter_none,
                ReaderSettings.FILTER_SEPIA to R.string.reader_filter_sepia,
                ReaderSettings.FILTER_GREY to R.string.reader_filter_grey,
                ReaderSettings.FILTER_WARM to R.string.reader_filter_warm,
            ).forEach { (filter, label) ->
                ChoiceChip(
                    label = stringResource(label),
                    selected = settings.colorFilter == filter,
                    onClick = { onCommit(settings.copy(colorFilter = filter)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        SwitchRow(
            label = stringResource(R.string.reader_eink),
            hint = stringResource(R.string.reader_eink_hint),
            checked = settings.eInk,
            onCheckedChange = { onCommit(settings.copy(eInk = it)) },
        )
        SwitchRow(
            label = stringResource(R.string.reader_enhance_pages),
            hint = stringResource(R.string.reader_enhance_pages_hint),
            checked = settings.enhancePages,
            onCheckedChange = { onCommit(settings.copy(enhancePages = it)) },
        )
        SwitchRow(
            label = stringResource(R.string.reader_hide_page_number),
            checked = settings.hidePageNumber,
            onCheckedChange = { onCommit(settings.copy(hidePageNumber = it)) },
        )
    }
}

@Composable
private fun ControlsTab(
    settings: ReaderSettings,
    change: (ReaderSettings) -> Unit,
    commitLatest: () -> Unit,
    onCommit: (ReaderSettings) -> Unit,
) {
    ReaderSettingsCard(title = stringResource(R.string.reader_group_navigation)) {
        if (settings.mode == ReaderMode.Webtoon) {
            SwitchRow(
                label = stringResource(R.string.reader_webtoon_tap_zones),
                hint = stringResource(R.string.reader_webtoon_tap_zones_hint),
                checked = settings.webtoonTapZones,
                onCheckedChange = { onCommit(settings.copy(webtoonTapZones = it)) },
            )
        } else {
            SwitchRow(
                label = stringResource(R.string.reader_tap_zones),
                checked = settings.tapZones,
                onCheckedChange = { onCommit(settings.copy(tapZones = it)) },
            )
        }
        SwitchRow(
            label = stringResource(R.string.reader_double_tap_zoom),
            checked = settings.doubleTapZoom,
            onCheckedChange = { onCommit(settings.copy(doubleTapZoom = it)) },
        )
        SwitchRow(
            label = stringResource(R.string.reader_volume_keys),
            checked = settings.volumeKeys,
            onCheckedChange = { onCommit(settings.copy(volumeKeys = it)) },
        )
    }

    ReaderSettingsCard(title = stringResource(R.string.reader_group_behavior)) {
        SwitchRow(
            label = stringResource(R.string.reader_seamless),
            checked = settings.seamlessReading,
            onCheckedChange = { onCommit(settings.copy(seamlessReading = it)) },
        )
        SwitchRow(
            label = stringResource(R.string.reader_immersive),
            hint = stringResource(R.string.reader_immersive_hint),
            checked = settings.immersive,
            onCheckedChange = { onCommit(settings.copy(immersive = it)) },
        )
        SwitchRow(
            label = stringResource(R.string.reader_keep_screen_on),
            checked = settings.keepScreenOn,
            onCheckedChange = { onCommit(settings.copy(keepScreenOn = it)) },
        )
    }

    ReaderSettingsCard(title = stringResource(R.string.reader_group_preload)) {
        SliderRow(
            label = pluralStringResource(R.plurals.reader_preload, settings.preloadPages, settings.preloadPages),
            valueText = "",
            value = settings.preloadPages.toFloat(),
            range = 0f..ReaderSettings.MAX_PRELOAD.toFloat(),
            steps = ReaderSettings.MAX_PRELOAD - 1,
            onChange = { change(settings.copy(preloadPages = it.roundToInt())) },
            onFinished = commitLatest,
        )
        Text(stringResource(R.string.reader_preload_hint), color = AppColors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.reader_preload_chapters), color = AppColors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0..ReaderSettings.MAX_PRELOAD_CHAPTERS).forEach { n ->
                ChoiceChip(
                    label = if (n == 0) stringResource(R.string.reader_spreads_off) else n.toString(),
                    selected = settings.preloadChapters == n,
                    onClick = { onCommit(settings.copy(preloadChapters = n)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.reader_preload_chapters_hint), color = AppColors.textSecondary, fontSize = 12.sp)
    }
}

/** Paged modes: two-page spreads, cropping, split double pages and guided panel view. */
@Composable
private fun PagedLayoutSettings(settings: ReaderSettings, onCommit: (ReaderSettings) -> Unit) {
    Text(stringResource(R.string.reader_spreads), color = AppColors.textSecondary, fontSize = 13.sp)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            ReaderSettings.SPREADS_OFF to R.string.reader_spreads_off,
            ReaderSettings.SPREADS_AUTO to R.string.reader_spreads_auto,
            ReaderSettings.SPREADS_ALWAYS to R.string.reader_spreads_always,
        ).forEach { (value, label) ->
            ChoiceChip(
                label = stringResource(label),
                selected = settings.spreads == value,
                onClick = { onCommit(settings.copy(spreads = value)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
    if (settings.spreads != ReaderSettings.SPREADS_OFF) {
        SwitchRow(
            label = stringResource(R.string.reader_spread_cover),
            hint = stringResource(R.string.reader_spread_cover_hint),
            checked = settings.spreadCoverAlone,
            onCheckedChange = { onCommit(settings.copy(spreadCoverAlone = it)) },
        )
    }
    Spacer(Modifier.height(4.dp))
    SwitchRow(
        label = stringResource(R.string.reader_crop_borders),
        hint = stringResource(R.string.reader_crop_borders_hint),
        checked = settings.cropBorders,
        onCheckedChange = { onCommit(settings.copy(cropBorders = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_split_wide),
        hint = stringResource(R.string.reader_split_wide_hint),
        checked = settings.splitWide,
        onCheckedChange = { onCommit(settings.copy(splitWide = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_guided_panels),
        hint = stringResource(R.string.reader_guided_panels_hint),
        checked = settings.guidedPanels,
        onCheckedChange = { onCommit(settings.copy(guidedPanels = it)) },
    )
    if (settings.guidedPanels) {
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.reader_panel_order), color = AppColors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ReaderSettings.PANELS_RTL to R.string.reader_panel_order_rtl,
                ReaderSettings.PANELS_LTR to R.string.reader_panel_order_ltr,
            ).forEach { (value, label) ->
                ChoiceChip(
                    label = stringResource(label),
                    selected = settings.panelOrder == value,
                    onClick = { onCommit(settings.copy(panelOrder = value)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.reader_panel_order_hint), color = AppColors.textSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background by animateColorAsState(
        if (selected) AppColors.selection else AppColors.card,
        Motion.short(),
        label = "modeBackground",
    )
    val border by animateColorAsState(
        if (selected) AppColors.accent else Color.Transparent,
        Motion.short(),
        label = "modeBorder",
    )
    Column(
        modifier = modifier
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (selected) AppColors.accentText else AppColors.textPrimary, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            color = if (selected) AppColors.textPrimary else AppColors.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
        )
    }
}

private val ReaderMode.labelRes: Int
    get() = when (this) {
        ReaderMode.Rtl -> R.string.reader_mode_rtl
        ReaderMode.Webtoon -> R.string.reader_mode_webtoon
        ReaderMode.Ltr -> R.string.reader_mode_ltr
    }

private val ReaderTheme.labelRes: Int
    get() = when (this) {
        ReaderTheme.Light -> R.string.reader_theme_light
        ReaderTheme.Dark -> R.string.reader_theme_dark
        ReaderTheme.System -> R.string.reader_theme_system
    }
