package com.lume.app.ui.screens

import com.lume.app.ui.components.LoadState
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLoadStateTest {
    private fun state(
        online: Boolean = true,
        loading: Boolean = false,
        hasFeed: Boolean = false,
        hasError: Boolean = false,
        hasHistory: Boolean = false,
    ) = homeLoadState(online, loading, hasFeed, hasError, hasHistory)

    @Test
    fun errorWithoutHistoryFillsHome() {
        assertEquals(LoadState.Error, state(hasError = true))
    }

    @Test
    fun errorWithHistoryKeepsContent() {
        assertEquals(LoadState.Content, state(hasError = true, hasHistory = true))
    }

    @Test
    fun offlineAndLoadingStillWin() {
        assertEquals(LoadState.Empty, state(online = false, hasError = true, hasHistory = true))
        assertEquals(LoadState.Loading, state(loading = true))
    }

    @Test
    fun loadingWithHistoryShowsContent() {
        assertEquals(LoadState.Content, state(loading = true, hasHistory = true))
    }
}
