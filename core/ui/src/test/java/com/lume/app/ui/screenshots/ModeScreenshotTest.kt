package com.lume.app.ui.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import com.lume.app.domain.MediaKind
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.shell.BottomNavBar
import com.lume.app.ui.shell.FakeModule
import com.lume.app.ui.shell.ModeComingSoon
import com.lume.app.ui.shell.ModeSwitchGuideOverlay
import com.lume.app.ui.shell.ModeSwitcherPanel
import org.junit.Test

private val modules = listOf(FakeModule(MediaKind.Comics), FakeModule(MediaKind.Novel, preview = true))

class ModeSwitcherScreenshotTest : ScreenshotTest() {
    private fun switcher(look: Look) = shoot("mode_switcher", look) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            ModeSwitcherPanel(modules = modules, active = MediaKind.Comics, onSelect = {})
        }
    }

    @Test fun light() = switcher(Look.Light)
    @Test fun dark() = switcher(Look.Dark)
    @Test fun largeFont() = switcher(Look.LargeFont)
}

class ModeComingSoonScreenshotTest : ScreenshotTest() {
    private fun comingSoon(look: Look) = shoot("mode_coming_soon", look) {
        ModeComingSoon(modules[1])
    }

    @Test fun light() = comingSoon(Look.Light)
    @Test fun dark() = comingSoon(Look.Dark)
    @Test fun largeFont() = comingSoon(Look.LargeFont)
}

class ModeSwitchGuideScreenshotTest : ScreenshotTest() {
    private fun guide(look: Look) = shoot("mode_switch_guide", look) {
        var logoBounds by remember { mutableStateOf<Rect?>(null) }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                BottomNavBar(
                    currentRoute = Routes.Home,
                    onSelect = {},
                    onHomeLongClick = {},
                    onHomeLogoBounds = { logoBounds = it },
                )
            }
            ModeSwitchGuideOverlay(
                modules = listOf(FakeModule(MediaKind.Comics), FakeModule(MediaKind.Novel)),
                active = MediaKind.Comics,
                useRail = false,
                logoBoundsInRoot = logoBounds,
                onTryNow = {},
                onDismiss = {},
            )
        }
    }

    @Test fun light() = guide(Look.Light)
    @Test fun dark() = guide(Look.Dark)
    @Test fun largeFont() = guide(Look.LargeFont)
}
