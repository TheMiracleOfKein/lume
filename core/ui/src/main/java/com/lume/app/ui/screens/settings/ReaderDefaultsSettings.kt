package com.lume.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lume.app.R
import com.lume.app.data.prefs.ReaderSettings
import com.lume.app.domain.ReaderMode
import com.lume.app.domain.ReaderTheme
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.ResetReaderSettingsButton
import com.lume.app.ui.components.SwitchRow
import com.lume.app.ui.screens.SettingsViewModel

/** Reader defaults for comics/manga; mirrors the reader settings sheet's Reading / Display / Controls structure. */
@Composable
fun ReaderDefaultsSettings(vm: SettingsViewModel) {
    val reader by vm.prefs.readerSettings.collectAsState()

    SettingsNote(stringResource(R.string.settings_reader_note))

    SettingsSectionTitle(R.string.reader_tab_reading)
    SettingsGroup {
        SettingItem("reader_mode") {
            SettingsLabel(stringResource(R.string.reader_mode))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReaderMode.Rtl to R.string.reader_mode_rtl,
                    ReaderMode.Webtoon to R.string.reader_mode_webtoon,
                    ReaderMode.Ltr to R.string.reader_mode_ltr,
                ).forEach { (mode, label) ->
                    ChoiceChip(
                        label = stringResource(label),
                        selected = reader.mode == mode,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(mode = mode)) },
                    )
                }
            }
        }
        SettingItem("spreads") {
            SettingsLabel(stringResource(R.string.reader_spreads))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReaderSettings.SPREADS_OFF to R.string.reader_spreads_off,
                    ReaderSettings.SPREADS_AUTO to R.string.reader_spreads_auto,
                    ReaderSettings.SPREADS_ALWAYS to R.string.reader_spreads_always,
                ).forEach { (value, label) ->
                    ChoiceChip(
                        label = stringResource(label),
                        selected = reader.spreads == value,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(spreads = value)) },
                    )
                }
            }
            SettingsNote(stringResource(R.string.settings_reader_paged_only), Modifier.padding(top = 8.dp))
        }
        SettingItem("crop_borders") {
            SwitchRow(
                label = stringResource(R.string.reader_crop_borders),
                hint = stringResource(R.string.reader_crop_borders_hint),
                checked = reader.cropBorders,
                onCheckedChange = { vm.updateReader(reader.copy(cropBorders = it)) },
            )
        }
        SettingItem("split_wide") {
            SwitchRow(
                label = stringResource(R.string.reader_split_wide),
                hint = stringResource(R.string.reader_split_wide_hint),
                checked = reader.splitWide,
                onCheckedChange = { vm.updateReader(reader.copy(splitWide = it)) },
            )
        }
        SettingItem("guided_panels") {
            SwitchRow(
                label = stringResource(R.string.reader_guided_panels),
                hint = stringResource(R.string.reader_guided_panels_hint),
                checked = reader.guidedPanels,
                onCheckedChange = { vm.updateReader(reader.copy(guidedPanels = it)) },
            )
        }
        SettingItem("panel_order") {
            SettingsLabel(stringResource(R.string.reader_panel_order))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReaderSettings.PANELS_RTL to R.string.reader_panel_order_rtl,
                    ReaderSettings.PANELS_LTR to R.string.reader_panel_order_ltr,
                ).forEach { (value, label) ->
                    ChoiceChip(
                        label = stringResource(label),
                        selected = reader.panelOrder == value,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(panelOrder = value)) },
                    )
                }
            }
            SettingsNote(stringResource(R.string.reader_panel_order_hint), Modifier.padding(top = 8.dp))
        }
    }

    SettingsSectionTitle(R.string.reader_tab_display)
    SettingsGroup {
        SettingItem("reader_theme") {
            SettingsLabel(stringResource(R.string.reader_theme))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReaderTheme.Light to R.string.reader_theme_light,
                    ReaderTheme.Dark to R.string.reader_theme_dark,
                    ReaderTheme.System to R.string.reader_theme_system,
                ).forEach { (theme, label) ->
                    ChoiceChip(
                        label = stringResource(label),
                        selected = reader.theme == theme,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(theme = theme)) },
                    )
                }
            }
        }
        SettingItem("reader_color_filter") {
            SettingsLabel(stringResource(R.string.reader_color_filter))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReaderSettings.FILTER_NONE to R.string.reader_filter_none,
                    ReaderSettings.FILTER_SEPIA to R.string.reader_filter_sepia,
                    ReaderSettings.FILTER_GREY to R.string.reader_filter_grey,
                    ReaderSettings.FILTER_WARM to R.string.reader_filter_warm,
                ).forEach { (filter, label) ->
                    ChoiceChip(
                        label = stringResource(label),
                        selected = reader.colorFilter == filter,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(colorFilter = filter)) },
                    )
                }
            }
        }
        SettingItem("reader_orientation") {
            SettingsLabel(stringResource(R.string.reader_orientation))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReaderSettings.ORIENTATION_AUTO to R.string.reader_orientation_auto,
                    ReaderSettings.ORIENTATION_PORTRAIT to R.string.reader_orientation_portrait,
                    ReaderSettings.ORIENTATION_LANDSCAPE to R.string.reader_orientation_landscape,
                ).forEach { (orientation, label) ->
                    ChoiceChip(
                        label = stringResource(label),
                        selected = reader.orientation == orientation,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(orientation = orientation)) },
                    )
                }
            }
        }
        SettingItem("reader_eink") {
            SwitchRow(
                label = stringResource(R.string.reader_eink),
                hint = stringResource(R.string.reader_eink_hint),
                checked = reader.eInk,
                onCheckedChange = { vm.updateReader(reader.copy(eInk = it)) },
            )
        }
        SettingItem("reader_enhance_pages") {
            SwitchRow(
                label = stringResource(R.string.reader_enhance_pages),
                hint = stringResource(R.string.reader_enhance_pages_hint),
                checked = reader.enhancePages,
                onCheckedChange = { vm.updateReader(reader.copy(enhancePages = it)) },
            )
        }
        SettingItem("reader_hide_page_number") {
            SwitchRow(
                label = stringResource(R.string.reader_hide_page_number),
                checked = reader.hidePageNumber,
                onCheckedChange = { vm.updateReader(reader.copy(hidePageNumber = it)) },
            )
        }
    }

    SettingsSectionTitle(R.string.settings_section_controls)
    SettingsGroup {
        SettingItem("tap_zones") {
            SwitchRow(
                label = stringResource(R.string.reader_tap_zones),
                hint = stringResource(R.string.reader_tap_zones_hint),
                checked = reader.tapZones,
                onCheckedChange = { vm.updateReader(reader.copy(tapZones = it)) },
            )
        }
        SettingItem("double_tap_zoom") {
            SwitchRow(
                label = stringResource(R.string.reader_double_tap_zoom),
                hint = stringResource(R.string.reader_double_tap_zoom_hint),
                checked = reader.doubleTapZoom,
                onCheckedChange = { vm.updateReader(reader.copy(doubleTapZoom = it)) },
            )
        }
        SettingItem("volume_keys") {
            SwitchRow(
                label = stringResource(R.string.reader_volume_keys),
                hint = stringResource(R.string.reader_volume_keys_hint),
                checked = reader.volumeKeys,
                onCheckedChange = { vm.updateReader(reader.copy(volumeKeys = it)) },
            )
        }
        SettingItem("seamless") {
            SwitchRow(
                label = stringResource(R.string.reader_seamless),
                hint = stringResource(R.string.reader_seamless_hint),
                checked = reader.seamlessReading,
                onCheckedChange = { vm.updateReader(reader.copy(seamlessReading = it)) },
            )
        }
        SettingItem("immersive") {
            SwitchRow(
                label = stringResource(R.string.reader_immersive),
                hint = stringResource(R.string.reader_immersive_hint),
                checked = reader.immersive,
                onCheckedChange = { vm.updateReader(reader.copy(immersive = it)) },
            )
        }
        SettingItem("keep_screen_on") {
            SwitchRow(
                label = stringResource(R.string.reader_keep_screen_on),
                hint = stringResource(R.string.reader_keep_screen_on_hint),
                checked = reader.keepScreenOn,
                onCheckedChange = { vm.updateReader(reader.copy(keepScreenOn = it)) },
            )
        }
    }

    SettingsSectionTitle(R.string.reader_group_preload)
    SettingsGroup {
        SettingItem("preload") {
            SettingsLabel(pluralStringResource(R.plurals.reader_preload, reader.preloadPages, reader.preloadPages))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PRELOAD_CHOICES.forEach { n ->
                    ChoiceChip(
                        label = n.toString(),
                        selected = reader.preloadPages == n,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(preloadPages = n)) },
                    )
                }
            }
            SettingsNote(stringResource(R.string.reader_preload_hint), Modifier.padding(top = 8.dp))
        }
        SettingItem("preload_chapters") {
            SettingsLabel(stringResource(R.string.reader_preload_chapters))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (0..ReaderSettings.MAX_PRELOAD_CHAPTERS).forEach { n ->
                    ChoiceChip(
                        label = if (n == 0) stringResource(R.string.reader_spreads_off) else n.toString(),
                        selected = reader.preloadChapters == n,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.updateReader(reader.copy(preloadChapters = n)) },
                    )
                }
            }
            SettingsNote(stringResource(R.string.reader_preload_chapters_hint), Modifier.padding(top = 8.dp))
        }
    }

    ResetReaderSettingsButton(onConfirm = { vm.updateReader(ReaderSettings()) })
}

private val PRELOAD_CHOICES = listOf(0, 2, 4, 6, 8, 10)
