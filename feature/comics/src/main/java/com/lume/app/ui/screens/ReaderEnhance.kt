package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.enhance.PageEnhancer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The address to load [imageUrl] from: its enhanced copy once [PageEnhancer] has made one
 * (when [enabled]), until then the page itself. The page shows at once and is swapped for the
 * sharper copy when it is ready, but not while [hold] (zoomed in), so the picture never jumps
 * under the fingers.
 */
@Composable
internal fun rememberEnhancedUrl(imageUrl: String, enabled: Boolean, hold: Boolean = false): String {
    val context = LocalContext.current
    var ready by remember(imageUrl, enabled) { mutableStateOf<String?>(null) }
    var shown by remember(imageUrl, enabled) { mutableStateOf<String?>(null) }
    LaunchedEffect(imageUrl, enabled) {
        if (enabled && ready == null) {
            ready = withContext(Dispatchers.IO) { PageEnhancer.cachedPath(context, imageUrl) }
                ?: PageEnhancer.enhance(context, imageUrl)
        }
    }
    LaunchedEffect(ready, hold) {
        if (!hold) shown = ready
    }
    return shown ?: imageUrl
}

/**
 * Holds the enhancer's GPU work while a finger is on the reader and for a moment after (a fling
 * goes on after the finger lifts), so scrolling, zooming and panning get the GPU to themselves.
 * Watches touches without taking them from the reader.
 */
internal fun Modifier.pauseEnhancingOnTouch(enabled: Boolean): Modifier = if (!enabled) this else composed {
    var touching by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(touching) {
        if (touching) {
            paused = true
        } else {
            // Released: keep holding while a fling settles.
            delay(TOUCH_RESUME_DELAY_MS)
            paused = false
        }
    }
    DisposableEffect(paused) {
        // Captured: by the time onDispose runs, [paused] already holds the new value.
        val held = paused
        if (held) PageEnhancer.pause()
        onDispose { if (held) PageEnhancer.resume() }
    }
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                touching = event.changes.any { it.pressed }
            }
        }
    }
}

private const val TOUCH_RESUME_DELAY_MS = 300L

/**
 * A small badge while a page is being enhanced: which page ([pageNumber] finds its number in
 * the chapter, null when it isn't one of the loaded pages) and how far along it is.
 */
@Composable
internal fun EnhancingBadge(pageNumber: (String) -> Int?, modifier: Modifier = Modifier) {
    val progress by PageEnhancer.progress.collectAsState()
    val p = progress ?: return
    val percent = (p.fraction * 100).roundToInt().coerceIn(0, 100)
    val number = pageNumber(p.imageUrl)
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(
            progress = { p.fraction },
            modifier = Modifier.size(14.dp),
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.25f),
            strokeWidth = 2.dp,
        )
        Text(
            text = if (number != null) {
                stringResource(R.string.reader_enhancing_page, number, percent)
            } else {
                stringResource(R.string.reader_enhancing, percent)
            },
            color = Color.White,
            fontSize = 12.sp,
        )
    }
}
