package com.lume.app.ui.components

import android.content.pm.ActivityInfo
import com.lume.app.data.prefs.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderWindowSupportTest {
    @Test
    fun tapsSplitTheWidthInThirds() {
        assertEquals(TapZone.Previous, tapZoneOf(0f, 300f))
        assertEquals(TapZone.Previous, tapZoneOf(99f, 300f))
        assertEquals(TapZone.Menu, tapZoneOf(100f, 300f))
        assertEquals(TapZone.Menu, tapZoneOf(150f, 300f))
        assertEquals(TapZone.Menu, tapZoneOf(200f, 300f))
        assertEquals(TapZone.Next, tapZoneOf(201f, 300f))
        assertEquals(TapZone.Next, tapZoneOf(300f, 300f))
    }

    @Test
    fun withTapZonesOffEveryTapIsTheMenu() {
        assertEquals(TapZone.Menu, tapZoneOf(0f, 300f, enabled = false))
        assertEquals(TapZone.Menu, tapZoneOf(299f, 300f, enabled = false))
    }

    @Test
    fun orientationSettingMapsToTheActivityRequest() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, readerRequestedOrientation(ReaderSettings.ORIENTATION_AUTO))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, readerRequestedOrientation(ReaderSettings.ORIENTATION_PORTRAIT))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, readerRequestedOrientation(ReaderSettings.ORIENTATION_LANDSCAPE))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, readerRequestedOrientation(99))
    }
}
