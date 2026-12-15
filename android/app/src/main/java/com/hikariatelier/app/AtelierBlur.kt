package com.hikariatelier.app

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.roundToInt

internal data class GalleryOverlayInsets(
    val topInset: Dp = 0.dp,
    val workBarHeight: Dp = 0.dp,
    val bottomInset: Dp = 0.dp,
    val startInset: Dp = 0.dp,
    val endInset: Dp = 0.dp
)

internal val LocalGalleryOverlayInsets = compositionLocalOf { GalleryOverlayInsets() }

private fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
        Build.HARDWARE.equals("robolectric", ignoreCase = true)

/**
 * Renders [content] full-bleed behind [topOverlay], applying a Haze 2.2 progressive blur + soft
 * backdrop dissolve across the top overlay region and [blurFadeExtension] below it.
 * Falls back cleanly to a multi-stop translucent scrim on API 30, Robolectric, or preview environments.
 */
@Composable
internal fun AtelierProgressiveBlurBox(
    modifier: Modifier = Modifier,
    backdropColor: Color = MaterialTheme.colorScheme.background,
    blurFadeExtension: Dp = 24.dp,
    minBlurHeight: Dp = 0.dp,
    topOverlay: @Composable () -> Unit = {},
    content: @Composable (topOverlayHeight: Dp) -> Unit
) {
    val density = LocalDensity.current
    val isInspection = LocalInspectionMode.current
    val supportsHaze = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isInspection && !isRobolectricRuntime()
    val hazeState = rememberHazeState()
    val safeBackdropColor = if (backdropColor.isSpecified) backdropColor else MaterialTheme.colorScheme.background
    val isDark = safeBackdropColor.luminance() < 0.25f

    val blurStyle = remember {
        HazeBlurStyle {
            blurRadius(18.dp)
            backgroundColor(Color.Transparent)
            noiseFactor(0f)
            progressive(
                HazeProgressive.verticalGradient(
                    easing = FastOutSlowInEasing,
                    startIntensity = 1f,
                    endIntensity = 0f
                )
            )
        }
    }

    val minBlurHeightPx = with(density) { minBlurHeight.toPx() }.roundToInt().coerceAtLeast(0)
    val fadeExtensionPx = with(density) { (blurFadeExtension + 20.dp).toPx() }.roundToInt().coerceAtLeast(0)

    SubcomposeLayout(modifier = modifier) { constraints ->
        val overlayMeasurables = subcompose("topOverlay", topOverlay)
        val overlayConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val overlayPlaceables = overlayMeasurables.map { it.measure(overlayConstraints) }
        val overlayHeightPx = overlayPlaceables.maxOfOrNull { it.height } ?: 0
        val overlayHeightDp = with(density) { overlayHeightPx.toDp() }

        val contentMeasurables = subcompose("content") {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (supportsHaze) Modifier.hazeSource(state = hazeState) else Modifier)
            ) {
                content(overlayHeightDp)
            }
        }
        val contentPlaceables = contentMeasurables.map { it.measure(constraints) }

        val effectiveTopPx = maxOf(minBlurHeightPx, overlayHeightPx)
        val blurHeightPx = if (effectiveTopPx > 0) effectiveTopPx + fadeExtensionPx else 0
        val blurHeightDp = with(density) { blurHeightPx.toDp() }
        val overlayRatio = if (blurHeightPx > 0) {
            (effectiveTopPx.toFloat() / blurHeightPx.toFloat()).coerceIn(0.35f, 0.80f)
        } else 0.6f

        val blurPlaceables = if (blurHeightPx > 0) {
            val tailSpan = 1f - overlayRatio
            val featherStart = (overlayRatio * 0.85f).coerceIn(0.20f, 0.72f)
            val featherSpan = 1f - featherStart
            val topAlpha = if (isDark) 0.56f else 0.64f

            subcompose("blurScrim") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(blurHeightDp)
                ) {
                    if (supportsHaze) {
                        val blurAlphaMask = Brush.verticalGradient(
                            0.0f to Color.Black,
                            featherStart to Color.Black,
                            (featherStart + featherSpan * 0.25f) to Color.Black.copy(alpha = 0.78f),
                            (featherStart + featherSpan * 0.55f) to Color.Black.copy(alpha = 0.36f),
                            (featherStart + featherSpan * 0.82f) to Color.Black.copy(alpha = 0.10f),
                            1.0f to Color.Transparent
                        )
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(brush = blurAlphaMask, blendMode = BlendMode.DstIn)
                                }
                                .hazeBlur(
                                    input = HazeInput.Sources(hazeState),
                                    style = blurStyle
                                )
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to safeBackdropColor.copy(alpha = topAlpha),
                                    (overlayRatio * 0.72f) to safeBackdropColor.copy(alpha = topAlpha * 0.84f),
                                    overlayRatio to safeBackdropColor.copy(alpha = topAlpha * 0.58f),
                                    (overlayRatio + tailSpan * 0.28f) to safeBackdropColor.copy(alpha = topAlpha * 0.40f),
                                    (overlayRatio + tailSpan * 0.56f) to safeBackdropColor.copy(alpha = topAlpha * 0.16f),
                                    (overlayRatio + tailSpan * 0.82f) to safeBackdropColor.copy(alpha = topAlpha * 0.04f),
                                    1.0f to Color.Transparent
                                )
                            )
                        }
                    } else {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to safeBackdropColor.copy(alpha = 0.96f),
                                    (overlayRatio * 0.72f) to safeBackdropColor.copy(alpha = 0.90f),
                                    overlayRatio to safeBackdropColor.copy(alpha = 0.72f),
                                    (overlayRatio + tailSpan * 0.28f) to safeBackdropColor.copy(alpha = 0.46f),
                                    (overlayRatio + tailSpan * 0.56f) to safeBackdropColor.copy(alpha = 0.20f),
                                    (overlayRatio + tailSpan * 0.82f) to safeBackdropColor.copy(alpha = 0.05f),
                                    1.0f to Color.Transparent
                                )
                            )
                        }
                    }
                }
            }.map {
                it.measure(
                    constraints.copy(
                        minWidth = constraints.maxWidth,
                        minHeight = blurHeightPx,
                        maxHeight = blurHeightPx
                    )
                )
            }
        } else {
            emptyList()
        }

        val layoutWidth = contentPlaceables.maxOfOrNull { it.width } ?: constraints.minWidth
        val layoutHeight = contentPlaceables.maxOfOrNull { it.height } ?: constraints.minHeight
        layout(layoutWidth, layoutHeight) {
            contentPlaceables.forEach { it.placeRelative(0, 0) }
            blurPlaceables.forEach { it.placeRelative(0, 0) }
            overlayPlaceables.forEach { it.placeRelative(0, 0) }
        }
    }
}
