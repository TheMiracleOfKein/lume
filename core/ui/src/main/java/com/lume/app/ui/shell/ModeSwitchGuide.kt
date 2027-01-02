package com.lume.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.source.ContentModule
import com.lume.app.domain.MediaKind
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion
import kotlin.math.roundToInt

/** True when the one-time long-press reading-mode guide should be shown. */
fun shouldShowModeSwitchGuide(
    modules: List<ContentModule>,
    hintSeen: Boolean,
    onMainTab: Boolean,
    menuOpen: Boolean,
    modesOpen: Boolean,
): Boolean = canSwitchModes(modules) && !hintSeen && onMainTab && !menuOpen && !modesOpen

/**
 * One-time spotlight coachmark that points to the Home logo and explains that a long press
 * switches between reading modes (Manga / Ranobe). Dismisses on tap outside, Back, "Got it",
 * or when the user tries switching right away (via "Try it" or by long-pressing the spotlighted logo).
 */
@Composable
internal fun ModeSwitchGuide(
    visible: Boolean,
    modules: List<ContentModule>,
    active: MediaKind,
    useRail: Boolean,
    logoBoundsInRoot: Rect?,
    onTryNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.medium()) + scaleIn(Motion.medium(), initialScale = 0.96f),
        exit = fadeOut(Motion.short()) + scaleOut(Motion.short(), targetScale = 0.97f),
    ) {
        ModeSwitchGuideOverlay(
            modules = modules,
            active = active,
            useRail = useRail,
            logoBoundsInRoot = logoBoundsInRoot,
            onTryNow = onTryNow,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun ModeSwitchGuideOverlay(
    modules: List<ContentModule>,
    active: MediaKind,
    useRail: Boolean,
    logoBoundsInRoot: Rect?,
    onTryNow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val navBarBottomPx = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() }
    val bottomBarCenterOffsetPx = with(density) { (LumeInsets.BottomBarHeight / 2).toPx() }
    val railCenterOffsetPx = with(density) { (LumeInsets.RailWidth / 2).toPx() }
    val spotlightRadiusPx = with(density) { 26.dp.toPx() }
    val maxPulseSpreadPx = with(density) { 16.dp.toPx() }
    val ringStrokePx = with(density) { 2.dp.toPx() }
    val hitSize = 56.dp
    val hitHalfPx = with(density) { (hitSize / 2).toPx() }

    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    var overlaySize by remember { mutableStateOf(Offset.Zero) }

    val logoCenter = remember(logoBoundsInRoot, overlayOrigin, overlaySize, useRail, navBarBottomPx) {
        when {
            logoBoundsInRoot != null -> logoBoundsInRoot.center - overlayOrigin
            overlaySize.x > 0f && overlaySize.y > 0f && !useRail ->
                Offset(overlaySize.x / 2f, overlaySize.y - navBarBottomPx - bottomBarCenterOffsetPx)
            overlaySize.x > 0f && overlaySize.y > 0f ->
                Offset(railCenterOffsetPx, overlaySize.y * 0.25f)
            else -> null
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "modeGuidePulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulsePhase",
    )

    val accent = AppColors.accent
    val title = stringResource(R.string.mode_guide_title)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                overlayOrigin = coords.positionInRoot()
                overlaySize = Offset(coords.size.width.toFloat(), coords.size.height.toFloat())
            }
            .semantics { paneTitle = title },
    ) {
        // Dimmed backdrop with a crisp spotlight cutout and breathing accent rings around the logo.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .clickable(
                    onClickLabel = stringResource(R.string.action_close),
                    interactionSource = null,
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.58f))
            val center = logoCenter ?: return@Canvas
            drawCircle(
                color = Color.Transparent,
                radius = spotlightRadiusPx,
                center = center,
                blendMode = BlendMode.Clear,
            )
            // Two staggered ripples suggesting a press-and-hold gesture.
            val phase2 = (pulse + 0.5f) % 1f
            listOf(pulse, phase2).forEach { p ->
                drawCircle(
                    color = accent.copy(alpha = (1f - p) * 0.55f),
                    radius = spotlightRadiusPx + p * maxPulseSpreadPx,
                    center = center,
                    style = Stroke(width = ringStrokePx),
                )
            }
            drawCircle(
                color = accent.copy(alpha = 0.92f),
                radius = spotlightRadiusPx,
                center = center,
                style = Stroke(width = ringStrokePx),
            )
        }

        // Let the user actually long-press the spotlighted logo right away to try it.
        if (logoCenter != null) {
            val homeLabel = stringResource(R.string.nav_home)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (logoCenter.x - hitHalfPx).roundToInt(),
                            (logoCenter.y - hitHalfPx).roundToInt(),
                        )
                    }
                    .size(hitSize)
                    .clip(CircleShape)
                    .combinedClickable(
                        role = Role.Button,
                        onClick = onDismiss,
                        onLongClickLabel = stringResource(R.string.mode_switch_action),
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTryNow()
                        },
                    )
                    .semantics { contentDescription = homeLabel },
            )
        }

        // Speech bubble card anchored right above the bottom bar (or beside the rail).
        if (useRail) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(LumeInsets.sides.only(WindowInsetsSides.Start))
                    .padding(start = LumeInsets.RailWidth + 10.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GuideCaret(pointingDown = false)
                ModeSwitchGuideCard(
                    modules = modules,
                    active = active,
                    onTryNow = onTryNow,
                    onDismiss = onDismiss,
                    modifier = Modifier.offset(x = (-1).dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = LumeInsets.BottomBarHeight + 10.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ModeSwitchGuideCard(
                    modules = modules,
                    active = active,
                    onTryNow = onTryNow,
                    onDismiss = onDismiss,
                )
                GuideCaret(
                    pointingDown = true,
                    modifier = Modifier.offset(y = (-1).dp),
                )
            }
        }
    }
}

@Composable
private fun GuideCaret(
    pointingDown: Boolean,
    modifier: Modifier = Modifier,
) {
    val fill = AppColors.card
    val stroke = AppColors.accent.copy(alpha = 0.42f)
    val width = if (pointingDown) 20.dp else 10.dp
    val height = if (pointingDown) 10.dp else 20.dp
    Canvas(modifier = modifier.size(width, height)) {
        val w = size.width
        val h = size.height
        val fillPath = Path().apply {
            if (pointingDown) {
                moveTo(0f, 0f)
                lineTo(w / 2f, h)
                lineTo(w, 0f)
                close()
            } else {
                moveTo(w, 0f)
                lineTo(0f, h / 2f)
                lineTo(w, h)
                close()
            }
        }
        val borderPath = Path().apply {
            if (pointingDown) {
                moveTo(0f, 0f)
                lineTo(w / 2f, h)
                lineTo(w, 0f)
            } else {
                moveTo(w, 0f)
                lineTo(0f, h / 2f)
                lineTo(w, h)
            }
        }
        drawPath(fillPath, color = fill)
        drawPath(
            borderPath,
            color = stroke,
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModeSwitchGuideCard(
    modules: List<ContentModule>,
    active: MediaKind,
    onTryNow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .widthIn(min = 240.dp, max = 320.dp)
            .clip(shape)
            .background(AppColors.card)
            .border(1.dp, AppColors.accent.copy(alpha = 0.42f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // Visual header: mode pills side by side with a swap indicator.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            modules.forEachIndexed { index, module ->
                if (index > 0) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = null,
                        tint = AppColors.accentText,
                        modifier = Modifier.size(18.dp),
                    )
                }
                ModePreviewChip(module = module, selected = module.kind == active)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.mode_guide_title),
            color = AppColors.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.mode_guide_body),
            color = AppColors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onTryNow,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.mode_guide_try),
                    color = AppColors.accentText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent,
                    contentColor = AppColors.onAccent,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.mode_guide_got_it),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ModePreviewChip(module: ContentModule, selected: Boolean) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) AppColors.selection else AppColors.surface)
            .then(
                if (selected) Modifier
                else Modifier.border(1.dp, AppColors.divider, shape),
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = module.kind.icon(),
            contentDescription = null,
            tint = if (selected) AppColors.accentText else AppColors.textSecondary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(module.labelRes),
            color = AppColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
