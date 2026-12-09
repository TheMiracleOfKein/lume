package com.lume.app.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Test

class NovelReaderSettingsTest {
    @Test
    fun defaultsAreInsideTheirRanges() {
        val d = NovelReaderSettings()
        assertEquals(d, d.clamped())
        assertEquals(18, d.fontSize)
        assertEquals(1.5f, d.lineHeight)
        assertEquals(NovelFont.Serif, d.font)
        assertEquals(NovelTheme.App, d.theme)
    }

    @Test
    fun valuesOutsideTheRangesAreClamped() {
        val low = NovelReaderSettings(fontSize = 2, lineHeight = 0.5f, sideMargin = -4, paragraphSpacing = -1).clamped()
        assertEquals(14, low.fontSize)
        assertEquals(1.2f, low.lineHeight)
        assertEquals(8, low.sideMargin)
        assertEquals(0, low.paragraphSpacing)
        val high = NovelReaderSettings(fontSize = 99, lineHeight = 5f, sideMargin = 400, paragraphSpacing = 80).clamped()
        assertEquals(28, high.fontSize)
        assertEquals(2.0f, high.lineHeight)
        assertEquals(48, high.sideMargin)
        assertEquals(24, high.paragraphSpacing)
    }

    @Test
    fun readingComfortDefaults() {
        val d = NovelReaderSettings()
        assertEquals(true, d.showChapterTitle)
        assertEquals(true, d.brightnessSwipe)
        assertEquals(NovelReaderSettings.BRIGHTNESS_SYSTEM, d.brightness)
        assertEquals(false, d.volumeKeys)
        assertEquals(true, d.statusLine)
        assertEquals(0, d.paragraphIndent)
        assertEquals(3, d.autoScrollSpeed)
    }

    @Test
    fun brightnessIndentAndSpeedAreClamped() {
        assertEquals(NovelReaderSettings.BRIGHTNESS_SYSTEM, NovelReaderSettings(brightness = -0.3f).clamped().brightness)
        assertEquals(NovelReaderSettings.BRIGHTNESS_SYSTEM, NovelReaderSettings(brightness = Float.NaN).clamped().brightness)
        assertEquals(NovelReaderSettings.BRIGHTNESS_MIN, NovelReaderSettings(brightness = 0f).clamped().brightness)
        assertEquals(1f, NovelReaderSettings(brightness = 3f).clamped().brightness)
        assertEquals(0.4f, NovelReaderSettings(brightness = 0.4f).clamped().brightness)
        assertEquals(2, NovelReaderSettings(paragraphIndent = 9).clamped().paragraphIndent)
        assertEquals(0, NovelReaderSettings(paragraphIndent = -1).clamped().paragraphIndent)
        assertEquals(1, NovelReaderSettings(autoScrollSpeed = 0).clamped().autoScrollSpeed)
        assertEquals(10, NovelReaderSettings(autoScrollSpeed = 50).clamped().autoScrollSpeed)
    }

    @Test
    fun screenAndNightDefaults() {
        val d = NovelReaderSettings()
        assertEquals(true, d.keepScreenOn)
        assertEquals(ReaderSettings.ORIENTATION_AUTO, d.orientation)
        assertEquals(true, d.tapZones)
        assertEquals(0f, d.dim)
        assertEquals(false, d.warmFilter)
    }

    @Test
    fun orientationAndDimAreClamped() {
        assertEquals(ReaderSettings.ORIENTATION_AUTO, NovelReaderSettings(orientation = -3).clamped().orientation)
        assertEquals(ReaderSettings.ORIENTATION_LANDSCAPE, NovelReaderSettings(orientation = 9).clamped().orientation)
        assertEquals(ReaderSettings.ORIENTATION_PORTRAIT, NovelReaderSettings(orientation = 1).clamped().orientation)
        assertEquals(0f, NovelReaderSettings(dim = -1f).clamped().dim)
        assertEquals(0f, NovelReaderSettings(dim = Float.NaN).clamped().dim)
        assertEquals(AppPreferences.MAX_DIM, NovelReaderSettings(dim = 3f).clamped().dim)
        assertEquals(0.3f, NovelReaderSettings(dim = 0.3f).clamped().dim)
    }

    @Test
    fun lineHeightSnapsToTwentiethsSoStoredDoublesCompareEqual() {
        assertEquals(1.45f, NovelReaderSettings(lineHeight = 1.4500001f).clamped().lineHeight)
    }

    @Test
    fun presetsApplyAndMatch() {
        val base = NovelReaderSettings(fontSize = 20)
        for (preset in NovelReadingPreset.entries) {
            val applied = base.applyPreset(preset)
            assertEquals(20, applied.fontSize)
            assertEquals(preset.theme, applied.theme)
            assertEquals(preset.warmFilter, applied.warmFilter)
            assertEquals(preset, applied.matchingPreset())
        }
        assertEquals(null, NovelReaderSettings(theme = NovelTheme.Sepia).matchingPreset())
    }
}
