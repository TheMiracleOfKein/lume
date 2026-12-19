package com.lume.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.lume.app.R
import com.lume.app.data.network.DohProvider
import com.lume.app.domain.MediaKind
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.ConfirmDialog
import com.lume.app.ui.components.SwitchRow
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.screens.SettingsViewModel

/* The short sections: sources and search, privacy, network and storage. */

@Composable
fun SourcesSettings(nav: NavHostController, vm: SettingsViewModel) {
    val searchNsfw by vm.prefs.globalSearchNsfw.collectAsState()
    val similarTitles by vm.prefs.similarTitles.collectAsState()
    SettingsGroup {
        SettingItem("sources") {
            SettingsLink(stringResource(R.string.settings_sources), stringResource(R.string.settings_sources_hint)) {
                nav.navigate(Routes.Sources)
            }
        }
        SettingItem("nsfw") {
            SwitchRow(
                label = stringResource(R.string.settings_search_nsfw),
                hint = stringResource(R.string.settings_search_nsfw_hint),
                checked = searchNsfw,
                onCheckedChange = vm::setSearchNsfw,
            )
        }
        if (LocalSettingsMode.current == MediaKind.Comics) {
            SettingItem("similar_titles") {
                SwitchRow(
                    label = stringResource(R.string.settings_similar_titles),
                    hint = stringResource(R.string.settings_similar_titles_hint),
                    checked = similarTitles,
                    onCheckedChange = vm::setSimilarTitles,
                )
            }
        }
    }
}

@Composable
fun PrivacySettings(vm: SettingsViewModel) {
    val prefs = vm.prefs
    val incognito by prefs.incognito.collectAsState()
    val appLock by prefs.appLock.collectAsState()
    val secureScreen by prefs.secureScreen.collectAsState()
    SettingsGroup {
        SettingItem("incognito") {
            SwitchRow(
                label = stringResource(R.string.settings_incognito),
                hint = stringResource(R.string.settings_incognito_hint),
                checked = incognito,
                onCheckedChange = vm::setIncognito,
            )
        }
        SettingItem("app_lock") {
            SwitchRow(
                label = stringResource(R.string.settings_app_lock),
                hint = stringResource(R.string.settings_app_lock_hint),
                checked = appLock,
                onCheckedChange = vm::setAppLock,
            )
        }
        SettingItem("secure_screen") {
            SwitchRow(
                label = stringResource(R.string.settings_secure_screen),
                hint = stringResource(R.string.settings_secure_screen_hint),
                checked = secureScreen,
                onCheckedChange = vm::setSecureScreen,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkSettings(nav: NavHostController, vm: SettingsViewModel) {
    val doh by vm.prefs.dnsOverHttps.collectAsState()
    var confirmCache by rememberSaveable { mutableStateOf(false) }
    var confirmCookies by rememberSaveable { mutableStateOf(false) }
    val remoteHosts by vm.prefs.remoteHosts.collectAsState()
    SettingsGroup {
        SettingItem("remote_hosts") {
            SwitchRow(
                label = stringResource(R.string.settings_remote_hosts),
                hint = stringResource(R.string.settings_remote_hosts_hint),
                checked = remoteHosts,
                onCheckedChange = vm::setRemoteHosts,
            )
        }
        SettingItem("doh") {
            SettingsLabel(stringResource(R.string.settings_doh))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChoiceChip(
                    label = stringResource(R.string.settings_doh_off),
                    selected = doh.isEmpty(),
                    onClick = { vm.setDoh("") },
                )
                DohProvider.entries.forEach { provider ->
                    ChoiceChip(label = provider.label, selected = doh == provider.id, onClick = { vm.setDoh(provider.id) })
                }
            }
            SettingsNote(stringResource(R.string.settings_doh_hint), Modifier.padding(top = 8.dp))
        }
    }
    SettingsSectionTitle(R.string.settings_group_clean)
    SettingsGroup {
        SettingsLink(stringResource(R.string.settings_section_storage), stringResource(R.string.settings_summary_storage)) {
            nav.navigate(Routes.settingsPage(SettingsPage.Storage.key))
        }
        SettingItem("clear_cache") {
            SettingsLink(stringResource(R.string.settings_clear_cache), stringResource(R.string.settings_clear_cache_hint)) {
                confirmCache = true
            }
            if (confirmCache) {
                ConfirmDialog(
                    title = stringResource(R.string.settings_clear_cache),
                    text = stringResource(R.string.settings_clear_cache_hint),
                    confirmLabel = stringResource(R.string.settings_clear_cache),
                    onConfirm = vm::clearCache,
                    onDismiss = { confirmCache = false },
                )
            }
        }
        SettingItem("clear_cookies") {
            SettingsLink(stringResource(R.string.settings_clear_cookies), stringResource(R.string.settings_clear_cookies_hint)) {
                confirmCookies = true
            }
            if (confirmCookies) {
                ConfirmDialog(
                    title = stringResource(R.string.settings_clear_cookies),
                    text = stringResource(R.string.settings_clear_cookies_hint),
                    confirmLabel = stringResource(R.string.settings_clear_cookies),
                    onConfirm = vm::clearCookies,
                    onDismiss = { confirmCookies = false },
                )
            }
        }
    }
}
