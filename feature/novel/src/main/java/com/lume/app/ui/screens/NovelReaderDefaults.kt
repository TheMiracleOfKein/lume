package com.lume.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lume.app.AppContainer
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.db.TextIndexSize
import com.lume.app.data.prefs.NovelReaderSettings
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.ResetReaderSettingsButton
import com.lume.app.ui.components.SwitchRow
import com.lume.app.ui.screens.settings.SettingItem
import com.lume.app.ui.screens.settings.SettingsGroup
import com.lume.app.ui.screens.settings.SettingsLink
import com.lume.app.ui.screens.settings.SettingsNote
import com.lume.app.ui.screens.settings.SettingsSectionTitle
import kotlinx.coroutines.launch

/** Settings → Reader in the Ranobe mode: grouped cleanly into matching sections for easy navigation. */
@Composable
internal fun NovelReaderDefaults() {
    val container = LocalAppContainer.current
    val vm: NovelReaderDefaultsViewModel = viewModel { NovelReaderDefaultsViewModel(container) }
    val settings = vm.settings
    val latest = remember { arrayOf(settings) }
    latest[0] = settings
    val change: (NovelReaderSettings) -> Unit = { latest[0] = it; vm.update(it, commit = false) }
    val commitLatest: () -> Unit = { vm.update(latest[0], commit = true) }
    val commit: (NovelReaderSettings) -> Unit = { vm.update(it, commit = true) }
    val item: @Composable (String, @Composable () -> Unit) -> Unit = { id, content -> SettingItem(id, content) }

    SettingsNote(stringResource(R.string.settings_reader_note))
    Spacer(Modifier.height(6.dp))
    NovelPreviewCard(settings)

    SettingsSectionTitle(R.string.reader_group_theme)
    SettingsGroup {
        Spacer(Modifier.height(4.dp))
        NovelThemeControls(settings, commit, item)
        Spacer(Modifier.height(4.dp))
    }

    SettingsSectionTitle(R.string.reader_group_font)
    SettingsGroup {
        Spacer(Modifier.height(4.dp))
        NovelFontControls(settings, latest, change, commitLatest, commit, item)
    }

    SettingsSectionTitle(R.string.reader_group_spacing)
    SettingsGroup {
        Spacer(Modifier.height(4.dp))
        NovelSpacingControls(settings, latest, change, commitLatest, commit, item)
    }

    SettingsSectionTitle(R.string.reader_group_comfort)
    SettingsGroup {
        Spacer(Modifier.height(4.dp))
        NovelComfortControls(settings, latest, change, commitLatest, commit, item)
        Spacer(Modifier.height(4.dp))
    }

    SettingsSectionTitle(R.string.reader_tab_controls)
    SettingsGroup {
        Spacer(Modifier.height(4.dp))
        NovelFlowControls(settings, latest, change, commitLatest, commit, item)
        NovelNavigationControls(settings, commit, item)
        NovelAidsControls(settings, commit, item)
    }

    SettingsSectionTitle(R.string.reader_group_preload)
    SettingsGroup {
        Spacer(Modifier.height(4.dp))
        NovelPreloadControls(settings, commit, item)
        Spacer(Modifier.height(4.dp))
    }

    StorySettings(vm)
    ResetReaderSettingsButton(onConfirm = vm::reset)
}

/** Local story text index (offline name lookup) and index size. */
@Composable
private fun StorySettings(vm: NovelReaderDefaultsViewModel) {
    val context = LocalContext.current
    val storyIndex by vm.storyIndex.collectAsState()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshIndexSize() }
    SettingsSectionTitle(R.string.reader_group_aids)
    SettingsGroup {
        SettingItem("story_index") {
            SwitchRow(
                label = stringResource(R.string.settings_story_index),
                hint = stringResource(R.string.settings_story_index_hint),
                checked = storyIndex,
                onCheckedChange = vm::setStoryIndex,
            )
        }
        SettingItem("story_index_clear") {
            vm.indexSize?.let { size ->
                SettingsNote(
                    stringResource(
                        R.string.settings_story_index_size,
                        size.blocks,
                        android.text.format.Formatter.formatShortFileSize(context, size.chars * BYTES_PER_CHAR),
                    ),
                )
            }
            SettingsLink(stringResource(R.string.settings_story_index_clear), stringResource(R.string.settings_story_index_clear_hint)) {
                confirmClear = true
            }
            if (confirmClear) {
                ConfirmDialog(
                    title = stringResource(R.string.settings_story_index_clear),
                    text = stringResource(R.string.settings_story_index_clear_hint),
                    confirmLabel = stringResource(R.string.action_clear),
                    onConfirm = {
                        vm.clearIndex()
                        Toast.makeText(context, R.string.settings_story_index_cleared, Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = { confirmClear = false },
                )
            }
        }
    }
}

/** Text is stored as UTF-16 in the database file's estimate: about two bytes a character. */
private const val BYTES_PER_CHAR = 2L

internal class NovelReaderDefaultsViewModel(private val app: AppContainer) : ViewModel() {
    val storyIndex = app.prefs.storyIndex

    /** What the story index holds; null until read. */
    var indexSize by mutableStateOf<TextIndexSize?>(null)
        private set

    fun refreshIndexSize() {
        viewModelScope.launch { indexSize = app.dao.textIndexSize() }
    }

    fun setStoryIndex(on: Boolean) {
        viewModelScope.launch { app.prefs.setStoryIndex(on) }
    }

    fun clearIndex() {
        viewModelScope.launch {
            app.storage.clearNovelTextIndex()
            indexSize = app.dao.textIndexSize()
        }
    }

    /** Read once; after that only this page changes it, so a DataStore round trip can't snap a slider back. */
    var settings by mutableStateOf(app.prefs.novelReaderSettings.value)
        private set

    /** Live edit (slider drag); [commit] also saves it. */
    fun update(next: NovelReaderSettings, commit: Boolean) {
        val clean = next.clamped()
        settings = clean
        if (commit) viewModelScope.launch { app.prefs.setNovelReaderSettings(clean) }
    }

    fun reset() = update(NovelReaderSettings(), commit = true)
}
