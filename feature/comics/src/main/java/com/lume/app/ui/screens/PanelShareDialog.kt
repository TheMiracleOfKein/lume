package com.lume.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lume.app.R
import com.lume.app.data.page.PageLayout
import com.lume.app.domain.page.PageRect
import com.lume.app.domain.page.PanelCrop
import com.lume.app.ui.theme.AppColors
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The page a "Share panel" dialog works on. */
internal class PanelSharePage(val bytes: ByteArray, val ext: String, val name: String, val layout: PageLayout?)

/**
 * "Share panel": the page with its detected panels outlined. A tap picks a panel, the corners
 * and the box itself can be dragged, then the crop (cut from the full-size page) is shared or saved.
 */
@Composable
internal fun PanelShareDialog(
    page: PanelSharePage,
    onDismiss: () -> Unit,
    onShare: (bytes: ByteArray, ext: String) -> Unit,
    onSave: (bytes: ByteArray, ext: String) -> Unit,
) {
    val preview by produceState<Pair<ImageBitmap, Float>?>(null, page) {
        value = withContext(Dispatchers.Default) { decodePreview(page.bytes) }
    }
    val panels = remember(page) {
        val layout = page.layout ?: return@remember emptyList()
        // Webtoon strips: the bands are the panels.
        if (layout.aspect < 0.5f && layout.bands.size > 1) layout.bands else layout.panelsLeftToRight
    }
    var crop by rememberSaveable(page, stateSaver = PageRectSaver) { mutableStateOf(PageRect.Full) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val cropFailedMsg = stringResource(R.string.reader_page_failed)

    fun cropThen(block: (ByteArray, String) -> Unit) {
        if (working) return
        working = true
        scope.launch {
            val out = withContext(Dispatchers.Default) { runCatching { cropPage(page.bytes, page.ext, crop) }.getOrNull() }
            working = false
            if (out != null) {
                block(out.first, out.second)
            } else {
                Toast.makeText(context, cropFailedMsg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 16.dp)) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.cd_back), tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.panel_share_title), color = Color.White, fontSize = 18.sp)
                    Text(
                        stringResource(if (panels.isEmpty()) R.string.panel_share_hint_no_panels else R.string.panel_share_hint),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp,
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                val loaded = preview
                if (loaded == null) {
                    CircularProgressIndicator(color = AppColors.accent)
                } else {
                    CropArea(loaded.first, loaded.second, panels, crop) { crop = it }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                TextButton(onClick = { crop = PageRect.Full }, enabled = crop != PageRect.Full) {
                    Text(stringResource(R.string.panel_share_whole_page))
                }
                Box(Modifier.weight(1f))
                OutlinedButton(onClick = { cropThen(onSave) }, enabled = !working && preview != null) {
                    Text(stringResource(R.string.panel_share_save), color = Color.White)
                }
                Button(onClick = { cropThen(onShare) }, enabled = !working && preview != null) {
                    Text(stringResource(R.string.panel_share_send))
                }
            }
        }
    }
}

@Composable
private fun CropArea(image: ImageBitmap, aspect: Float, panels: List<PageRect>, crop: PageRect, onCrop: (PageRect) -> Unit) {
    val currentCrop by rememberUpdatedState(crop)
    val handle = with(LocalDensity.current) { 28.dp.toPx() }
    val accent = AppColors.accent
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        if (maxWidth.value <= 0f || maxHeight.value <= 0f) return@BoxWithConstraints
        val boxAspect = maxWidth.value / maxHeight.value
        val w = if (aspect > boxAspect) maxWidth else maxHeight * aspect
        val h = if (aspect > boxAspect) maxWidth / aspect else maxHeight
        Box(Modifier.size(w, h)) {
            Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(panels) {
                        detectTapGestures { pos ->
                            val x = pos.x / size.width
                            val y = pos.y / size.height
                            onCrop(PanelCrop.panelAt(panels, x, y) ?: PageRect.Full)
                        }
                    }
                    .pointerInput(Unit) {
                        // -1: move the box; 0..3: a corner; null: the drag started outside the box.
                        var target: Int? = null
                        detectDragGestures(
                            onDragStart = { pos ->
                                val c = currentCrop
                                val corners = listOf(
                                    Offset(c.left * size.width, c.top * size.height),
                                    Offset(c.right * size.width, c.top * size.height),
                                    Offset(c.right * size.width, c.bottom * size.height),
                                    Offset(c.left * size.width, c.bottom * size.height),
                                )
                                val near = corners.indices.minByOrNull { (corners[it] - pos).getDistance() }
                                    ?.takeIf { (corners[it] - pos).getDistance() <= handle * 1.5f }
                                target = near ?: if (c.contains(pos.x / size.width, pos.y / size.height)) -1 else null
                            },
                            onDragEnd = { target = null },
                            onDragCancel = { target = null },
                        ) { change, amount ->
                            val t = target ?: return@detectDragGestures
                            change.consume()
                            val dx = amount.x / size.width
                            val dy = amount.y / size.height
                            onCrop(if (t < 0) PanelCrop.move(currentCrop, dx, dy) else PanelCrop.dragCorner(currentCrop, t, dx, dy))
                        }
                    },
            ) {
                val l = crop.left * size.width
                val t = crop.top * size.height
                val r = crop.right * size.width
                val b = crop.bottom * size.height
                val shade = Color.Black.copy(alpha = 0.55f)
                // Dim what falls outside the crop.
                drawRect(shade, Offset.Zero, Size(size.width, t))
                drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                drawRect(shade, Offset(0f, t), Size(l, b - t))
                drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                panels.forEach { p ->
                    drawRect(
                        Color.White.copy(alpha = 0.6f),
                        Offset(p.left * size.width, p.top * size.height),
                        Size(p.width * size.width, p.height * size.height),
                        style = Stroke(1.dp.toPx()),
                    )
                }
                drawRect(accent, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                val dot = max(4.dp.toPx(), handle / 4)
                listOf(Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b)).forEach { drawCircle(accent, dot, it) }
            }
        }
    }
}

/** A screen-sized copy of the page and its width / height. */
private fun decodePreview(bytes: ByteArray): Pair<ImageBitmap, Float>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PREVIEW_PX) sample *= 2
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    return bitmap.asImageBitmap() to bounds.outWidth.toFloat() / bounds.outHeight
}

/** The [crop] of the full-size page, encoded as PNG for PNG pages, JPEG otherwise. */
private fun cropPage(bytes: ByteArray, ext: String, crop: PageRect): Pair<ByteArray, String> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("can't decode the page")
    val box = PanelCrop.pixels(crop, bounds.outWidth, bounds.outHeight)
    // Very large crops (whole webtoon strips) are scaled down so they fit in memory and messengers.
    var sample = 1
    while (max(box.width, box.height) / sample > MAX_OUT_PX) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap: Bitmap = runCatching {
        @Suppress("DEPRECATION")
        val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        } else {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        }
        try {
            decoder?.decodeRegion(Rect(box.left, box.top, box.right, box.bottom), opts)
        } finally {
            decoder?.recycle()
        }
    }.getOrNull() ?: run {
        // Formats the region decoder can't read (GIF, some AVIF): decode it all, then cut.
        val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: error("can't decode the page")
        var cropped: Bitmap? = null
        try {
            val s = full.width.toFloat() / bounds.outWidth
            val left = (box.left * s).toInt().coerceIn(0, full.width - 1)
            val top = (box.top * s).toInt().coerceIn(0, full.height - 1)
            val width = max(1, (box.width * s).toInt()).coerceAtMost(full.width - left)
            val height = max(1, (box.height * s).toInt()).coerceAtMost(full.height - top)
            cropped = Bitmap.createBitmap(full, left, top, width, height)
            cropped
        } finally {
            if (cropped !== full) full.recycle()
        }
    }
    val png = ext.equals("png", ignoreCase = true)
    val out = ByteArrayOutputStream()
    try {
        bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 92, out)
    } finally {
        bitmap.recycle()
    }
    return out.toByteArray() to if (png) "png" else "jpg"
}

private const val PREVIEW_PX = 2048
private const val MAX_OUT_PX = 4096


/** Keeps the crop box across a rotation: its four edges as a list. */
private val PageRectSaver = Saver<PageRect, List<Float>>(
    save = { listOf(it.left, it.top, it.right, it.bottom) },
    restore = { PageRect(it[0], it[1], it[2], it[3]) },
)
