package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.lume.app.R
import com.lume.app.data.novel.NovelBlock
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.SheetHeader
import com.lume.app.ui.theme.AppColors

internal data class NovelIllustration(
    val src: String,
    val chapterId: String,
    val chapterTitle: String,
    val blockIndex: Int,
)

/** Collects every illustration across the currently loaded chapters, in reading order. */
internal fun collectIllustrations(loaded: List<LoadedNovelChapter>): List<NovelIllustration> {
    val out = ArrayList<NovelIllustration>()
    for (lc in loaded) {
        val title = lc.translatedTitle?.takeIf { it.isNotBlank() } ?: lc.chapter.title
        lc.blocks.forEachIndexed { idx, block ->
            if (block is NovelBlock.Image) {
                out += NovelIllustration(
                    src = block.src,
                    chapterId = lc.chapter.id,
                    chapterTitle = title,
                    blockIndex = idx,
                )
            }
        }
    }
    return out
}

/** Fullscreen pinch-to-zoom & double-tap-to-zoom lightbox with swipe across illustrations. */
@Composable
internal fun IllustrationLightboxDialog(
    illustrations: List<NovelIllustration>,
    initialIndex: Int,
    onDismiss: () -> Unit,
) {
    if (illustrations.isEmpty()) return
    val start = initialIndex.coerceIn(0, illustrations.lastIndex)
    val pagerState = rememberPagerState(initialPage = start) { illustrations.size }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ZoomableIllustrationPage(illustrations[page].src)
            }

            val current = illustrations[pagerState.currentPage]
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding()
                    .windowInsetsPadding(LumeInsets.sides)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${illustrations.size}",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (current.chapterTitle.isNotBlank()) {
                        Text(
                            text = current.chapterTitle,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.action_close), tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ZoomableIllustrationPage(src: String) {
    var scale by remember(src) { mutableFloatStateOf(1f) }
    var offset by remember(src) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(src) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(src) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val multiTouch = event.changes.count { it.pressed } > 1
                        if (multiTouch || scale > 1.01f) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val prevOffsetX = offset.x
                            val maxX = size.width * (nextScale - 1f) / 2f
                            val maxY = size.height * (nextScale - 1f) / 2f
                            val nextOffset = if (nextScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                Offset(
                                    (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            }
                            scale = nextScale
                            offset = nextOffset
                            val atHorizontalEdge = (prevOffsetX <= -maxX + 0.5f && panChange.x < 0f) ||
                                (prevOffsetX >= maxX - 0.5f && panChange.x > 0f)
                            val canConsumeHorizontal = kotlin.math.abs(panChange.x) > kotlin.math.abs(panChange.y) && !atHorizontalEdge
                            if (multiTouch || (scale > 1.01f && (canConsumeHorizontal || kotlin.math.abs(panChange.y) >= kotlin.math.abs(panChange.x)) && panChange != Offset.Zero)) {
                                event.changes.forEach { if (it.pressed) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = src,
            contentDescription = stringResource(R.string.novel_illustration),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** Bottom-sheet thumbnail gallery of illustrations in the loaded chapters. */
@Composable
internal fun IllustrationGallerySheet(
    illustrations: List<NovelIllustration>,
    onOpen: (Int) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        SheetHeader(stringResource(R.string.novel_illustrations), onClose = onClose)
        if (illustrations.isEmpty()) {
            Text(
                text = stringResource(R.string.novel_illustrations_empty),
                color = AppColors.textSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
            ) {
                itemsIndexed(illustrations, key = { idx, item -> "${item.chapterId}:${item.blockIndex}:$idx" }) { idx, item ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.surface)
                            .clickable { onOpen(idx) },
                    ) {
                        AsyncImage(
                            model = item.src,
                            contentDescription = stringResource(R.string.novel_illustration),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.75f),
                        )
                        if (item.chapterTitle.isNotBlank()) {
                            Text(
                                text = item.chapterTitle,
                                color = AppColors.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
