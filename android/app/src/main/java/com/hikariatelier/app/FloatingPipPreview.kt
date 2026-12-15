package com.hikariatelier.app

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private class GhostPointerNode(
    var isGhosted: Boolean
) : Modifier.Node(), PointerInputModifierNode {
    override fun sharePointerInputWithSiblings(): Boolean = isGhosted

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
    }

    override fun onCancelPointerInput() {
    }
}

private data class GhostPointerElement(
    val isGhosted: Boolean
) : ModifierNodeElement<GhostPointerNode>() {
    override fun create(): GhostPointerNode = GhostPointerNode(isGhosted)

    override fun update(node: GhostPointerNode) {
        node.isGhosted = isGhosted
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ghostPointer"
        properties["isGhosted"] = isGhosted
    }
}

internal fun Modifier.sharePointerWithSiblings(isGhosted: Boolean): Modifier =
    this.then(GhostPointerElement(isGhosted))

internal val LocalPipGhosted = compositionLocalOf { false }

private val AUTO_RUN_CONTROL_WORDS = setOf("if", "while", "for", "with", "switch", "catch")
private val AUTO_RUN_EXPRESSION_WORDS = setOf("return", "throw", "case", "delete", "void", "typeof", "yield", "await", "in", "of", "else", "do")

/**
 * Checks whether the current code has balanced delimiters and closed literals (including JS regex
 * and template interpolations) so Auto-Run never triggers a jarring syntax error mid-typing.
 */
internal fun isCodeStructurallyReadyForAutoRun(source: String): Boolean {
    if (source.isBlank()) return false
    var i = 0
    val len = source.length

    fun scanRegex(): Boolean {
        i++ // skip opening '/'
        var characterClass = false
        while (i < len) {
            when (source[i]) {
                '\\' -> i = (i + 2).coerceAtMost(len)
                '[' -> { characterClass = true; i++ }
                ']' -> { characterClass = false; i++ }
                '/' -> {
                    if (!characterClass) {
                        i++
                        return true
                    }
                    i++
                }
                '\n', '\r' -> return false
                else -> i++
            }
        }
        return false
    }

    fun scanCode(interpolation: Boolean, depth: Int): Boolean {
        if (depth > 64) return false
        var braces = 0
        var parens = 0
        var brackets = 0
        val controlParens = mutableListOf<Boolean>()
        var expectsExpression = true
        var controlParen = false

        while (i < len) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            when {
                c.isWhitespace() -> i++
                c == '/' && next == '/' -> {
                    i = source.indexOf('\n', i + 2).let { if (it < 0) len else it + 1 }
                }
                c == '/' && next == '*' -> {
                    val close = source.indexOf("*/", i + 2)
                    if (close < 0) return false
                    i = close + 2
                }
                c == '\'' || c == '"' -> {
                    val quote = c
                    i++
                    var closed = false
                    while (i < len) {
                        if (source[i] == '\\') i += 2
                        else if (source[i] == quote) {
                            i++
                            closed = true
                            break
                        } else if (source[i] == '\n' || source[i] == '\r') {
                            return false
                        } else i++
                    }
                    if (!closed) return false
                    expectsExpression = false
                }
                c == '`' -> {
                    i++
                    var closed = false
                    while (i < len) {
                        val tc = source[i++]
                        when {
                            tc == '\\' -> i = (i + 1).coerceAtMost(len)
                            tc == '`' -> {
                                closed = true
                                break
                            }
                            tc == '$' && source.getOrNull(i) == '{' -> {
                                i++
                                if (!scanCode(interpolation = true, depth = depth + 1)) return false
                            }
                        }
                    }
                    if (!closed) return false
                    expectsExpression = false
                }
                c == '/' && expectsExpression -> {
                    if (!scanRegex()) return false
                    expectsExpression = false
                }
                c.isLetter() || c == '_' || c == '$' -> {
                    val start = i++
                    while (i < len && (source[i].isLetterOrDigit() || source[i] in "_$")) i++
                    val word = source.substring(start, i)
                    controlParen = word in AUTO_RUN_CONTROL_WORDS
                    expectsExpression = word in AUTO_RUN_EXPRESSION_WORDS
                }
                c == '{' -> { braces++; i++; expectsExpression = true }
                c == '}' -> {
                    if (interpolation && braces == 0) {
                        if (parens != 0 || brackets != 0) return false
                        i++
                        return true
                    }
                    braces--
                    if (braces < 0) return false
                    i++
                    expectsExpression = true
                }
                c == '(' -> {
                    parens++
                    controlParens.add(controlParen)
                    controlParen = false
                    i++
                    expectsExpression = true
                }
                c == ')' -> {
                    parens--
                    if (parens < 0) return false
                    expectsExpression = controlParens.removeLastOrNull() ?: false
                    i++
                }
                c == '[' -> { brackets++; i++; expectsExpression = true }
                c == ']' -> {
                    brackets--
                    if (brackets < 0) return false
                    i++
                    expectsExpression = false
                }
                c.isDigit() -> { i++; expectsExpression = false }
                (c == '+' || c == '-') && next == c -> { i += 2 }
                else -> { i++; expectsExpression = c != '.' }
            }
        }
        return !interpolation && braces == 0 && parens == 0 && brackets == 0
    }

    return scanCode(interpolation = false, depth = 0)
}

/**
 * Debounced Auto-Run effect that triggers execution 320ms after typing pauses
 * when structural brackets/quotes are balanced.
 */
@Composable
internal fun AutoRunHotSwapEffect(
    enabled: Boolean,
    editingText: String,
    previewHasChanges: Boolean,
    readOnly: Boolean,
    consumeSuppressAutoRun: () -> Boolean = { false },
    onRunChanges: () -> Unit
) {
    val currentOnRun by rememberUpdatedState(onRunChanges)
    val currentConsumeSuppress by rememberUpdatedState(consumeSuppressAutoRun)
    LaunchedEffect(enabled, editingText, previewHasChanges, readOnly) {
        if (currentConsumeSuppress()) return@LaunchedEffect
        if (!enabled || readOnly || !previewHasChanges) return@LaunchedEffect
        delay(320L)
        val ready = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            isCodeStructurallyReadyForAutoRun(editingText)
        }
        if (ready) {
            currentOnRun()
        }
    }
}

enum class PipSizePreset(val baseDp: Int, val shortLabel: String) {
    SMALL(164, "S"),
    MEDIUM(192, "M"),
    LARGE(228, "L")
}

enum class PipCorner {
    TOP_END,
    TOP_START,
    BOTTOM_END,
    BOTTOM_START
}

/**
 * Flat rounded-rectangle icon button designed specifically for Edit:RiN's PiP & Editor chrome:
 * - Clips to [RoundedCornerShape] BEFORE [clickable] so the touch ripple strictly matches the
 *   button's flat rectangular geometry instead of bleeding out as a circle.
 * - Uses a 1dp border + subtle translucent tint when active rather than heavy opaque blobs.
 */
@Composable
private fun PipFlatIconButton(
    @DrawableRes iconRes: Int,
    description: String,
    colors: ColorScheme,
    active: Boolean = false,
    accentColor: Color = colors.primary,
    badgeText: String? = null,
    height: Dp = 24.dp,
    minWidth: Dp = 26.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(7.dp)
    val bgColor = if (active) accentColor.copy(alpha = 0.15f) else Color.Transparent
    val borderColor = if (active) accentColor.copy(alpha = 0.8f) else Color.Transparent
    val tintColor = if (active) accentColor else colors.onSurfaceVariant

    Box(
        modifier = Modifier
            .height(height)
            .widthIn(min = minWidth)
            .clip(shape)
            .background(bgColor)
            .then(if (active) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = if (badgeText != null) 5.dp else 4.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tintColor,
                modifier = Modifier.size(14.dp)
            )
            if (badgeText != null) {
                Text(
                    text = badgeText,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tintColor,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Stabilized Floating Picture-in-Picture (PiP) preview window (v3.3):
 * - Opens in SMALL (`S`) size by default.
 * - Guarantees a minimum card width of `138.dp` even on tall portrait ratios (`9:16` / `device`)
 *   so the 4 header buttons (Run/Auto, Opacity, Size S/M/L, Minimize) are NEVER clipped or hidden.
 * - Uses 4-corner anchor snapping ([PipCorner]) + full-window drag support.
 * - Uses crisp flat vector icons and shape-clipped touch ripples matching Edit:RiN's flat aesthetic.
 */
@Composable
internal fun FloatingPipPreviewHost(
    aspectRatio: Float,
    containerWidthDp: Float,
    containerHeightDp: Float,
    autoRunEnabled: Boolean,
    onToggleAutoRun: () -> Unit,
    previewHasChanges: Boolean,
    onRunNow: () -> Unit,
    colors: ColorScheme,
    textTranslator: (String, Array<out Any?>) -> String,
    modifier: Modifier = Modifier,
    sizePreset: PipSizePreset = PipSizePreset.SMALL,
    onSizePresetChange: (PipSizePreset) -> Unit = {},
    translucent: Boolean = false,
    onTranslucentChange: (Boolean) -> Unit = {},
    minimized: Boolean = false,
    onMinimizedChange: (Boolean) -> Unit = {},
    snapCorner: PipCorner = PipCorner.TOP_END,
    onSnapCornerChange: (PipCorner) -> Unit = {},
    isGhosted: Boolean = false,
    onTapCanvas: ((LayoutCoordinates, Offset) -> Unit)? = null,
    onExpandFullscreen: (() -> Unit)? = null,
    previewContent: @Composable (Modifier) -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    fun uiText(source: String, vararg args: Any?): String = textTranslator(source, args)

    val safeRatio = aspectRatio.coerceIn(0.45f, 2.2f)
    val baseSize = sizePreset.baseDp.dp
    val headerHeight = 32.dp
    val minHeaderWidth = if (onExpandFullscreen != null) 164.dp else 138.dp

    val rawCanvasWidth = if (safeRatio >= 1f) {
        maxOf(minHeaderWidth, baseSize)
    } else {
        (baseSize.value * safeRatio).dp
    }
    val rawCanvasHeight = if (safeRatio >= 1f) {
        (rawCanvasWidth.value / safeRatio).dp
    } else {
        baseSize
    }

    // Guarantee minimum width so all header buttons never clip in S size or 9:16 aspect ratio
    val targetWidth = if (minimized) minHeaderWidth else maxOf(minHeaderWidth, rawCanvasWidth)
    val targetHeight = if (minimized) headerHeight else rawCanvasHeight + headerHeight

    val animatedWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pipWidth"
    )
    val animatedHeight by animateDpAsState(
        targetValue = targetHeight,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pipHeight"
    )
    val targetCanvasAlpha = when {
        isGhosted -> 0.25f
        translucent -> 0.48f
        else -> 0.98f
    }
    val canvasAlpha by animateFloatAsState(
        targetValue = targetCanvasAlpha,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pipCanvasAlpha"
    )
    val targetHeaderAlpha = when {
        isGhosted -> 0.90f
        translucent -> 0.75f
        else -> 1.0f
    }
    val headerAlpha by animateFloatAsState(
        targetValue = targetHeaderAlpha,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pipHeaderAlpha"
    )

    val coroutineScope = rememberCoroutineScope()
    var containerSize by remember(density, containerWidthDp, containerHeightDp) {
        mutableStateOf(
            with(density) {
                IntSize(
                    containerWidthDp.dp.roundToPx().coerceAtLeast(1),
                    containerHeightDp.dp.roundToPx().coerceAtLeast(1)
                )
            }
        )
    }
    val marginPx = with(density) { 8.dp.toPx() }
    val targetCardWidthPx = with(density) { targetWidth.toPx() }
    val targetCardHeightPx = with(density) { targetHeight.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                if (size.width > 0 && size.height > 0 && size != containerSize) {
                    containerSize = size
                }
            }
    ) {
        val maxX = (containerSize.width.toFloat() - targetCardWidthPx - marginPx).coerceAtLeast(marginPx)
        val maxY = (containerSize.height.toFloat() - targetCardHeightPx - marginPx).coerceAtLeast(marginPx)

        val anchorX = when (snapCorner) {
            PipCorner.TOP_START, PipCorner.BOTTOM_START -> marginPx
            PipCorner.TOP_END, PipCorner.BOTTOM_END -> maxX
        }
        val anchorY = when (snapCorner) {
            PipCorner.TOP_START, PipCorner.TOP_END -> marginPx
            PipCorner.BOTTOM_START, PipCorner.BOTTOM_END -> maxY
        }

        val animatedX by animateFloatAsState(
            targetValue = anchorX,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            label = "pipOffsetX"
        )
        val animatedY by animateFloatAsState(
            targetValue = anchorY,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            label = "pipOffsetY"
        )

        var draggingActive by remember { mutableStateOf(false) }
        var dragDx by remember { mutableFloatStateOf(0f) }
        var dragDy by remember { mutableFloatStateOf(0f) }
        val releaseAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
        var releaseJob by remember { mutableStateOf<Job?>(null) }

        val currentMaxX by rememberUpdatedState(maxX)
        val currentMaxY by rememberUpdatedState(maxY)
        val currentMarginPx by rememberUpdatedState(marginPx)
        val currentAnimatedXState = rememberUpdatedState(animatedX)
        val currentAnimatedYState = rememberUpdatedState(animatedY)
        val currentSnapCorner by rememberUpdatedState(snapCorner)
        val currentOnSnapCornerChange by rememberUpdatedState(onSnapCornerChange)

        val headerDragGestureModifier = Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = {
                    releaseJob?.cancel()
                    releaseJob = null
                    val residual = releaseAnim.value
                    dragDx = residual.x
                    dragDy = residual.y
                    draggingActive = true
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    val clampedX = (currentAnimatedXState.value + dragDx + dragAmount.x).coerceIn(currentMarginPx, currentMaxX)
                    val clampedY = (currentAnimatedYState.value + dragDy + dragAmount.y).coerceIn(currentMarginPx, currentMaxY)
                    dragDx = clampedX - currentAnimatedXState.value
                    dragDy = clampedY - currentAnimatedYState.value
                },
                onDragEnd = {
                    val finalX = (currentAnimatedXState.value + dragDx).coerceIn(currentMarginPx, currentMaxX)
                    val finalY = (currentAnimatedYState.value + dragDy).coerceIn(currentMarginPx, currentMaxY)
                    val preferRight = finalX >= (currentMarginPx + currentMaxX) * 0.5f
                    val preferBottom = finalY >= (currentMarginPx + currentMaxY) * 0.5f
                    val nextCorner = when {
                        preferBottom && preferRight -> PipCorner.BOTTOM_END
                        preferBottom && !preferRight -> PipCorner.BOTTOM_START
                        !preferBottom && preferRight -> PipCorner.TOP_END
                        else -> PipCorner.TOP_START
                    }
                    val cornerChanged = nextCorner != currentSnapCorner
                    if (cornerChanged) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    currentOnSnapCornerChange(nextCorner)
                    val startOffset = Offset(finalX - currentAnimatedXState.value, finalY - currentAnimatedYState.value)
                    dragDx = 0f
                    dragDy = 0f
                    releaseJob?.cancel()
                    releaseJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        releaseAnim.snapTo(startOffset)
                        draggingActive = false
                        releaseAnim.animateTo(
                            Offset.Zero,
                            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
                        )
                    }
                },
                onDragCancel = {
                    val residual = Offset(dragDx, dragDy)
                    dragDx = 0f
                    dragDy = 0f
                    releaseJob?.cancel()
                    releaseJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        releaseAnim.snapTo(residual)
                        draggingActive = false
                        releaseAnim.animateTo(
                            Offset.Zero,
                            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
                        )
                    }
                }
            )
        }

        val outerShape = RoundedCornerShape(12.dp)
        val pipFrameModifier = Modifier
            .offset {
                val liveCardW = animatedWidth.toPx()
                val liveCardH = animatedHeight.toPx()
                val liveMaxX = (containerSize.width.toFloat() - liveCardW - marginPx).coerceAtLeast(marginPx)
                val liveMaxY = (containerSize.height.toFloat() - liveCardH - marginPx).coerceAtLeast(marginPx)
                val dx = if (draggingActive) dragDx else releaseAnim.value.x
                val dy = if (draggingActive) dragDy else releaseAnim.value.y
                IntOffset(
                    x = (currentAnimatedXState.value + dx).coerceIn(marginPx, liveMaxX).roundToInt(),
                    y = (currentAnimatedYState.value + dy).coerceIn(marginPx, liveMaxY).roundToInt()
                )
            }
            .size(animatedWidth, animatedHeight)
            .sharePointerWithSiblings(isGhosted)
            .shadow(elevation = if (isGhosted) 0.dp else 4.dp, shape = outerShape, clip = false)
            .clip(outerShape)
            .background(if (isGhosted) Color.Transparent else colors.surface)
            .border(
                width = 1.dp,
                color = if (isGhosted) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant,
                shape = outerShape
            )
        Box(modifier = pipFrameModifier) {
            Column(Modifier.fillMaxSize()) {
                // Flat Header Bar with 4 Unified Vector Buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(headerHeight)
                        .graphicsLayer { this.alpha = headerAlpha }
                        .background(colors.surface)
                        .then(headerDragGestureModifier)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Button 1: Run Now (when pending changes & auto-run off) or Toggle Auto-Run
                    val showRunPending = previewHasChanges && !autoRunEnabled
                    PipFlatIconButton(
                        iconRes = if (showRunPending) R.drawable.ic_play else R.drawable.ic_auto_run,
                        description = uiText(
                            if (showRunPending) "変更を実行" else "自動実行を切り替え"
                        ),
                        colors = colors,
                        active = autoRunEnabled || showRunPending,
                        accentColor = if (showRunPending) colors.tertiary else colors.primary,
                        badgeText = when {
                            minimized -> "PiP"
                            showRunPending -> "RUN"
                            autoRunEnabled -> "AUTO"
                            else -> null
                        },
                        enabled = true,
                        onClick = {
                            if (showRunPending) onRunNow() else onToggleAutoRun()
                        }
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (!minimized) {
                            // Button 2: Opacity / Ghost Toggle
                            PipFlatIconButton(
                                iconRes = R.drawable.ic_pip_opacity,
                                description = uiText("半透明表示を切り替え"),
                                colors = colors,
                                active = translucent,
                                enabled = true,
                                onClick = { onTranslucentChange(!translucent) }
                            )

                            // Button 3: Size Cycle (S -> M -> L)
                            PipFlatIconButton(
                                iconRes = R.drawable.ic_pip_resize,
                                description = uiText("小窓サイズを変更"),
                                colors = colors,
                                active = false,
                                badgeText = sizePreset.shortLabel,
                                enabled = true,
                                onClick = {
                                    val nextPreset = when (sizePreset) {
                                        PipSizePreset.SMALL -> PipSizePreset.MEDIUM
                                        PipSizePreset.MEDIUM -> PipSizePreset.LARGE
                                        PipSizePreset.LARGE -> PipSizePreset.SMALL
                                    }
                                    onSizePresetChange(nextPreset)
                                }
                            )
                        }

                        if (onExpandFullscreen != null) {
                            // Full-screen Preview Button
                            PipFlatIconButton(
                                iconRes = R.drawable.ic_fullscreen,
                                description = uiText("プレビューを全画面表示"),
                                colors = colors,
                                active = false,
                                enabled = true,
                                onClick = onExpandFullscreen
                            )
                        }

                        // Button 4: Minimize / Expand
                        PipFlatIconButton(
                            iconRes = if (minimized) R.drawable.ic_pip_expand else R.drawable.ic_pip_minimize,
                            description = uiText(if (minimized) "小窓を展開" else "小窓を最小化"),
                            colors = colors,
                            active = minimized,
                            enabled = true,
                            onClick = { onMinimizedChange(!minimized) }
                        )
                    }
                }

                if (!minimized) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.outlineVariant.copy(alpha = 0.6f)
                    )
                }

                var canvasLayoutCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .sharePointerWithSiblings(isGhosted)
                        .graphicsLayer { this.alpha = canvasAlpha }
                        .background(if (isGhosted) Color.Transparent else Color.Black)
                        .onGloballyPositioned { canvasLayoutCoordinates = it },
                    contentAlignment = Alignment.Center
                ) {
                    // Keep the WebView mounted even when minimized (clipped to 0dp height)
                    // so minimizing/restoring PiP never detaches or pauses the WebView
                    CompositionLocalProvider(LocalPipGhosted provides isGhosted) {
                        previewContent(
                            Modifier.size(rawCanvasWidth, rawCanvasHeight)
                        )
                    }

                    // Transparent canvas tap shield: tapping anywhere on the canvas moves caret to code behind & focuses editor
                    if (!minimized && onTapCanvas != null) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .pointerInput(onTapCanvas) {
                                    detectTapGestures { offset ->
                                        val coords = canvasLayoutCoordinates
                                        if (coords != null && coords.isAttached) {
                                            onTapCanvas(coords, offset)
                                        }
                                    }
                                }
                        )
                    }
                }
            }
        }
    }
}
