package com.lume.app.ui.screens

import com.lume.app.data.prefs.NovelReaderSettings
import com.lume.app.data.prefs.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class NovelLayoutOnlyTest {
    @Test
    fun screenAndNightSettingsDoNotChangeThePagination() {
        val changed = NovelReaderSettings(
            keepScreenOn = false,
            orientation = ReaderSettings.ORIENTATION_LANDSCAPE,
            tapZones = false,
            dim = 0.5f,
            warmFilter = true,
        )
        assertEquals(NovelReaderSettings(), changed.layoutOnly())
    }

    @Test
    fun textLayoutSurvives() {
        val s = NovelReaderSettings(fontSize = 22, sideMargin = 30, dim = 0.4f)
        assertEquals(NovelReaderSettings(fontSize = 22, sideMargin = 30), s.layoutOnly())
    }
}
