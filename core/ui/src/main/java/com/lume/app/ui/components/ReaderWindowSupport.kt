package com.lume.app.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.lume.app.data.prefs.ReaderSettings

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
