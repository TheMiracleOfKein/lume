package com.lume.app.translate

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.update.UpdateState
import com.lume.app.llm.AiServices
import com.lume.app.llm.ServiceCheck
import com.lume.app.ui.components.SettingsSection
import com.lume.app.ui.components.SheetHeader
import com.lume.app.ui.components.SwitchRow
import com.lume.app.ui.theme.AppColors
import com.lume.translate.ModelPair
import com.lume.translate.TranslateContract
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.util.Locale

/** A language's name in the app's language, capitalised ("Russian", "Русский"). */
internal fun languageName(code: String): String {
    val locale = Locale.getDefault()
    return Locale(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}

/**
 * Everything about translating this title, in one place: the language to read in, the engine
 * (on the phone with the add-on, Google, DeepL or AI online), the AI service and model, and the
 * glossary. Keys live in Settings → AI and translation; the sheet links there.
 */
@Composable
fun TranslateSheet(
    translation: ReaderTranslation,
    onOpenGlossary: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTitleAi: (() -> Unit)? = null,
    aiEnabled: Boolean = false,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val engineId by container.prefs.translationEngine.collectAsStateWithLifecycle()
    val deeplKey by container.prefs.deeplKey.collectAsStateWithLifecycle()
    // Read so the switches' hints recompose when the AI service or model changes.
    val llmPreset by container.prefs.llmPreset.collectAsStateWithLifecycle()
    val llmUrl by container.prefs.llmBaseUrl.collectAsStateWithLifecycle()
    val llmModel by container.prefs.llmModels.collectAsStateWithLifecycle()
    val llmKeys by container.prefs.llmKeys.collectAsStateWithLifecycle()
    val checks by container.prefs.aiChecks.collectAsStateWithLifecycle()
    val saveAiTranslations by container.prefs.saveAiTranslations.collectAsStateWithLifecycle()
    val addon by TranslateAddon.state.collectAsStateWithLifecycle()
    val engine = TranslationEngine.fromId(engineId)
    // Back from the system installer (or app info): look at the add-on again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { TranslateAddon.refresh(context) } }
    LaunchedEffect(Unit) { TranslateAddon.refresh(context) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
    ) {
        SheetHeader(stringResource(R.string.translate_title), onClose = onClose)

        // ---- Reading mode (mutually exclusive) ----
        SettingsSection(stringResource(R.string.translate_mode_section))
        EngineRow(
            title = stringResource(R.string.translate_mode_original),
            hint = stringResource(R.string.translate_mode_original_hint),
            selected = translation.target == null,
            onSelect = { if (translation.target != null) translation.disable() },
        )
        val polishBlocker = remember(llmPreset, llmUrl, llmModel, llmKeys, checks) { translation.polishBlocker() }
        EngineRow(
            title = stringResource(R.string.polish_switch),
            hint = when (polishBlocker) {
                null -> stringResource(R.string.polish_switch_hint)
                else -> stringResource(R.string.translate_needs_llm)
            },
            selected = translation.isPolish,
            enabled = polishBlocker == null || translation.isPolish,
            onSelect = { if (!translation.isPolish && polishBlocker == null) translation.enablePolish() },
        )
        if (polishBlocker != null && engine != TranslationEngine.Llm) {
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.ai_set_up)) }
        }
        // The sheet recomposes when the add-on state or the DeepL key changes (both collected above).
        for (to in translation.targets) {
            val blocker = remember(engine, to, deeplKey, addon, llmPreset, llmUrl, llmModel, llmKeys, checks) { translation.blocker(engine, to) }
            val selected = translation.target == to && !translation.isPolish
            EngineRow(
                title = stringResource(R.string.translate_switch, languageName(to)),
                hint = when (blocker) {
                    null -> stringResource(R.string.translate_switch_hint)
                    TranslationBlocker.NoEngine -> stringResource(R.string.translate_pick_engine)
                    TranslationBlocker.AddonMissing -> stringResource(R.string.translate_needs_addon)
                    TranslationBlocker.PackMissing -> stringResource(R.string.translate_needs_pack)
                    TranslationBlocker.NoDeepLKey -> stringResource(R.string.translate_needs_deepl_key)
                    TranslationBlocker.NoLlmSetup -> stringResource(R.string.translate_needs_llm)
                },
                selected = selected,
                enabled = blocker == null || selected,
                onSelect = { if (!selected && blocker == null) translation.enable(to) },
            )
        }

        // ---- Quick original / processed toggle for the current chapter ----
        when {
            translation.target != null && translation.hasCurrentProcessed -> {
                Spacer(Modifier.height(4.dp))
                if (translation.peekingOriginal) {
                    Hint(stringResource(R.string.translate_showing_original_note))
                    OutlinedButton(
                        onClick = translation::toggleOriginalForCurrent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(
                                if (translation.isPolish) R.string.translate_show_polished
                                else R.string.translate_show_translation,
                            ),
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = translation::toggleOriginalForCurrent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.translate_show_original))
                    }
                }
            }
            translation.target == null && translation.shownSavedLang != null -> {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = translation::toggleOriginalForCurrent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.translate_show_original))
                }
            }
            translation.target == null && ((translation.peekingOriginal && translation.hasCurrentProcessed) || translation.hasCurrentSavedAiTranslation) -> {
                Spacer(Modifier.height(4.dp))
                Hint(stringResource(R.string.translate_saved_available_hint))
                OutlinedButton(
                    onClick = if (translation.peekingOriginal) translation::toggleOriginalForCurrent else translation::showSavedForCurrent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (translation.currentSavedIsPolish) R.string.translate_show_saved_polish
                            else R.string.translate_show_saved_ai,
                        ),
                    )
                }
            }
        }
        TranslationStatusPanel(
            progress = translation.progress,
            onStop = translation::disable,
            onRetry = translation::retry,
            onOpenSettings = onOpenSettings,
        )

        if (translation.isPolish) {
            LlmOptionsPanel(
                translation = translation,
                saveAiTranslations = saveAiTranslations,
                onSaveAiTranslationsChange = { scope.launch { container.prefs.setSaveAiTranslations(it) } },
                onOpenSettings = onOpenSettings,
                onOpenTitleAi = onOpenTitleAi,
                aiEnabled = aiEnabled,
            )
        }

        // ---- Engine ----
        SettingsSection(stringResource(R.string.translate_engine))
        val offlineAvailable = translation.targets.any { translation.offlinePair(it) != null }
        EngineRow(
            title = stringResource(R.string.translate_engine_offline),
            hint = stringResource(if (offlineAvailable) R.string.translate_engine_offline_hint else R.string.translate_engine_offline_none),
            selected = engine == TranslationEngine.Offline,
            enabled = offlineAvailable,
        ) { translation.setEngine(TranslationEngine.Offline) }
        EngineRow(
            title = stringResource(R.string.translate_engine_google),
            hint = stringResource(R.string.translate_engine_google_hint),
            selected = engine == TranslationEngine.Google,
        ) { translation.setEngine(TranslationEngine.Google) }
        EngineRow(
            title = stringResource(R.string.translate_engine_deepl),
            hint = stringResource(R.string.translate_engine_deepl_hint),
            selected = engine == TranslationEngine.DeepL,
        ) { translation.setEngine(TranslationEngine.DeepL) }
        EngineRow(
            title = stringResource(R.string.translate_engine_llm),
            hint = stringResource(R.string.translate_engine_llm_hint),
            selected = engine == TranslationEngine.Llm,
        ) { translation.setEngine(TranslationEngine.Llm) }

        when (engine) {
            TranslationEngine.Offline -> when (val a = addon) {
                AddonState.Unknown -> Unit
                AddonState.NotInstalled -> AddonInstall(update = false)
                is AddonState.Incompatible -> AddonInstall(update = true)
                AddonState.WrongSignature -> {
                    Hint(stringResource(R.string.translate_addon_wrong_signature))
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_DELETE, "package:${TranslateContract.ADDON_PACKAGE}".toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }) { Text(stringResource(R.string.translate_addon_uninstall)) }
                }
                is AddonState.Ready -> {
                    for (to in translation.targets) {
                        val pair = translation.offlinePair(to) ?: continue
                        PackRow(pair, installed = pair.id in a.installedPairs, translation = translation)
                    }
                }
            }
            TranslationEngine.DeepL -> {
                Hint(checkLine(ServiceCheck.decode(checks[AiServices.DEEPL]), hasKey = !deeplKey.isNullOrBlank()))
                if (deeplKey.isNullOrBlank()) {
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ai_set_up)) }
                } else {
                    TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.ai_open_settings)) }
                }
            }
            TranslationEngine.Llm -> {
                if (!translation.isPolish) {
                    LlmOptionsPanel(
                        translation = translation,
                        saveAiTranslations = saveAiTranslations,
                        onSaveAiTranslationsChange = { scope.launch { container.prefs.setSaveAiTranslations(it) } },
                        onOpenSettings = onOpenSettings,
                        onOpenTitleAi = onOpenTitleAi,
                        aiEnabled = aiEnabled,
                    )
                }
            }
            TranslationEngine.Google, null -> Unit
        }

        // ---- Glossary ----
        SettingsSection(stringResource(R.string.translate_glossary))
        Hint(stringResource(R.string.translate_glossary_hint))
        OutlinedButton(onClick = onOpenGlossary, modifier = Modifier.fillMaxWidth()) {
            val n = translation.glossary.size
            Text(if (n == 0) stringResource(R.string.glossary_open) else pluralStringResource(R.plurals.glossary_open_count, n, n))
        }
        translation.suggestedCount.takeIf { it > 0 }?.let { n ->
            Hint(pluralStringResource(R.plurals.glossary_suggested_waiting, n, n))
        }
        GlossaryAdd(onAdd = translation::addTerm)
    }
    // Keeps the add-on updater alive with the sheet.
    remember(container) { TranslateAddon.updater(container) }
}

@Composable
private fun LlmOptionsPanel(
    translation: ReaderTranslation,
    saveAiTranslations: Boolean,
    onSaveAiTranslationsChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTitleAi: (() -> Unit)?,
    aiEnabled: Boolean,
) {
    LlmQuickChoice(onPreset = translation::setLlmPreset, onModel = translation::setLlmModel, onOpenSettings = onOpenSettings)
    StyleNote(saved = translation.style, onSave = translation::setStyleNote)
    SwitchRow(
        label = stringResource(R.string.ai_save_translations),
        hint = stringResource(R.string.ai_save_translations_hint),
        checked = saveAiTranslations,
        onCheckedChange = onSaveAiTranslationsChange,
    )
    if (onOpenTitleAi != null) {
        TextButton(onClick = onOpenTitleAi) {
            Text(stringResource(if (aiEnabled) R.string.title_ai_configure else R.string.title_ai_enable))
        }
    }
    if (translation.target != null) {
        TextButton(onClick = translation::translateCurrentAgain) {
            Text(stringResource(if (translation.isPolish) R.string.polish_again else R.string.translate_again))
        }
    }
    if (translation.hasCurrentSavedAiTranslation) {
        TextButton(onClick = translation::deleteCurrentSavedTranslation) {
            Text(stringResource(R.string.ai_delete_saved_translation), color = AppColors.danger)
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = AppColors.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun EngineRow(title: String, hint: String, selected: Boolean, enabled: Boolean = true, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Text(title, color = if (enabled) AppColors.textPrimary else AppColors.textSecondary, fontSize = 15.sp)
            Text(hint, color = AppColors.textSecondary, fontSize = 12.sp)
        }
    }
}

/** "Install Lume Translate": the add-on APK from Lume's latest release, through the system installer. */
@Composable
private fun AddonInstall(update: Boolean) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val updater = remember(container) { TranslateAddon.updater(container) }
    val state by updater.state.collectAsStateWithLifecycle()
    Hint(stringResource(if (update) R.string.translate_addon_outdated else R.string.translate_addon_about))
    when (val s = state) {
        UpdateState.Idle, UpdateState.UpToDate -> Button(onClick = { updater.check(manual = true) }) {
            Text(stringResource(if (update) R.string.translate_addon_update else R.string.translate_addon_install))
        }
        UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
        is UpdateState.Available -> {
            LaunchedEffect(s.release) {
                if (s.release.apkUrl != null) updater.download(s.release)
            }
            if (s.release.apkUrl == null) Hint(stringResource(R.string.translate_addon_not_in_release))
        }
        is UpdateState.Downloading -> {
            Hint(stringResource(R.string.translate_addon_downloading))
            val f = s.fraction
            if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateState.ReadyToInstall -> {
            LaunchedEffect(s.apk) { updater.install(context, s.apk) }
            Button(onClick = { updater.install(context, s.apk) }) { Text(stringResource(R.string.translate_addon_open_installer)) }
        }
        is UpdateState.Failed -> {
            Hint(s.message)
            Button(onClick = { updater.check(manual = true) }) { Text(stringResource(R.string.action_retry)) }
        }
    }
}

/** One offline language pack: download it, or delete it. */
@Composable
private fun PackRow(pair: ModelPair, installed: Boolean, translation: ReaderTranslation) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Text(
        stringResource(R.string.translate_pair, languageName(pair.from), languageName(pair.to)),
        color = AppColors.textPrimary,
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 8.dp),
    )
    var downloading by remember { mutableStateOf<Job?>(null) }
    var fraction by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    if (installed) {
        TextButton(onClick = {
            scope.launch {
                if (translation.target == pair.to) translation.disable()
                runCatching { TranslateAddon.delete(context, pair) }
            }
        }) {
            Text(stringResource(R.string.translate_pack_delete, Formatter.formatShortFileSize(context, pair.installedSize)))
        }
        return
    }
    val size = Formatter.formatShortFileSize(context, pair.downloadSize)
    Hint(stringResource(R.string.translate_pack_about, size))
    failed?.let { Hint(stringResource(R.string.translate_pack_failed, it)) }
    if (downloading?.isActive == true) {
        val f = fraction
        if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { downloading?.cancel() }) { Text(stringResource(R.string.action_cancel)) }
    } else {
        Button(onClick = {
            failed = null
            downloading = scope.launch {
                TranslateAddon.download(context, pair)
                    .catch { e -> failed = e.message }
                    .collect { p ->
                        when (p) {
                            is PackDownload.Progress -> fraction = if (p.total > 0) p.done.toFloat() / p.total else null
                            PackDownload.Done -> {
                                TranslateAddon.refresh(context)
                                translation.enable(pair.to)
                            }
                        }
                    }
            }
        }) { Text(stringResource(R.string.translate_pack_download, size)) }
    }
}

@Composable
internal fun GlossaryAdd(initialSource: String = "", onAdd: (String, String) -> Unit) {
    var source by rememberSaveable { mutableStateOf(initialSource) }
    var target by rememberSaveable { mutableStateOf("") }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = source,
            onValueChange = { source = it },
            label = { Text(stringResource(R.string.translate_glossary_source)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = target,
            onValueChange = { target = it },
            label = { Text(stringResource(R.string.translate_glossary_target)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
    TextButton(
        enabled = source.isNotBlank() && target.isNotBlank(),
        onClick = {
            onAdd(source, target)
            source = ""
            target = ""
        },
    ) { Text(stringResource(R.string.translate_glossary_add)) }
}
