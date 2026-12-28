package com.lume.app.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.lume.app.data.prefs.ReaderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// Parts of the readers' look that the manga and the text reader share: orientation lock, night dim,
// the warm colour filter and the tap zones of paged reading.

/** The activity's screen orientation request for a reader's orientation setting. */
fun readerRequestedOrientation(orientation: Int): Int = when (orientation) {
    ReaderSettings.ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    ReaderSettings.ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

/** Locks [activity] to [orientation] ([ReaderSettings.ORIENTATION_AUTO] and the like) while the reader is open. */
@Composable
fun ReaderOrientationEffect(activity: Activity?, orientation: Int) {
    DisposableEffect(activity, orientation) {
        activity?.requestedOrientation = readerRequestedOrientation(orientation)
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/** Night dimming above the reader's content, below its controls; it does not take touches. */
@Composable
fun ReaderDimOverlay(dim: Float) {
    if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
}

/** The warm colour filter: less blue light for night reading. */
fun warmColorMatrix(): ColorMatrix = ColorMatrix().apply { setToScale(1f, 0.86f, 0.62f, 1f) }

/** Draws this node and its children through [filter]; nothing changes when it is null. */
fun Modifier.colorFilterLayer(filter: ColorFilter?): Modifier =
    if (filter == null) this else drawWithContent {
        drawIntoCanvas { canvas ->
            val paint = Paint().apply { colorFilter = filter }
            canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
            drawContent()
            canvas.restore()
        }
    }

/**
 * Steady auto-scroll glide on a reader [LazyListState]; a drag by hand or reaching the end stops it.
 */
@Composable
fun ReaderAutoScrollEffect(
    listState: LazyListState,
    enabled: Boolean,
    dpPerSecond: () -> Float,
    atEnd: () -> Boolean,
    onStop: () -> Unit,
) {
    val currentStop by rememberUpdatedState(onStop)
    val currentDpPerSecond by rememberUpdatedState(dpPerSecond)
    val currentAtEnd by rememberUpdatedState(atEnd)
    val density = LocalDensity.current
    LaunchedEffect(listState, enabled) {
        if (!enabled) return@LaunchedEffect
        val glide = launch {
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                val seconds = if (last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                val pxPerSecond = with(density) { currentDpPerSecond().dp.toPx() }
                if (seconds > 0f) {
                    // A page turn (tap zone, volume key) cancels this step; the glide goes on.
                    try {
                        listState.scrollBy(pxPerSecond * seconds)
                    } catch (e: CancellationException) {
                        if (!isActive) throw e
                    }
                }
                if (currentAtEnd()) {
                    currentStop()
                    break
                }
            }
        }
        listState.interactionSource.interactions.first { it is DragInteraction.Start }
        glide.cancel()
        currentStop()
    }
}

/** Where a tap in a paged reader lands. */
enum class TapZone { Previous, Menu, Next }

/**
 * The zone of a tap at [x] in a view [width] wide: the left third, the right third or the middle.
 * With [enabled] off every tap is [TapZone.Menu].
 */
fun tapZoneOf(x: Float, width: Float, enabled: Boolean = true): TapZone {
    val third = width / 3f
    return when {
        !enabled -> TapZone.Menu
        x < third -> TapZone.Previous
        x > width - third -> TapZone.Next
        else -> TapZone.Menu
    }
}
