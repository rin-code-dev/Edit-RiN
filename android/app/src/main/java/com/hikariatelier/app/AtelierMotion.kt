package com.hikariatelier.app

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

internal const val ATELIER_PRESS_SCALE = 0.96f
internal const val ATELIER_MODAL_ENTER_SCALE = 0.98f
internal const val ATELIER_PANEL_EXIT_SCALE = 0.99f
internal const val ATELIER_ENTER_MS = 250
internal const val ATELIER_EXIT_MS = 150
internal const val ATELIER_ICON_SWAP_MS = 300
internal const val ATELIER_STAGGER_MS = 55L

internal fun <T> atelierSpring() = spring<T>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

internal fun <T> atelierQuickSpring() = spring<T>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMedium
)

private fun readReducedMotion(context: android.content.Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) == 0f
}.getOrDefault(false)

@Composable
internal fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    var reducedMotion by remember(context) { mutableStateOf(readReducedMotion(context)) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = runCatching {
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        }.getOrNull()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reducedMotion = readReducedMotion(context)
            }
        }
        if (uri != null) {
            runCatching { resolver.registerContentObserver(uri, false, observer) }
        }
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
    return reducedMotion
}

@Composable
internal fun rememberAtelierPressScale(
    enabled: Boolean = true,
    pressedScale: Float = ATELIER_PRESS_SCALE
): Pair<Modifier, Float> {
    val reducedMotion = rememberReducedMotionEnabled()
    if (reducedMotion) return Modifier to 1f
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = tween(durationMillis = ATELIER_EXIT_MS, easing = LinearOutSlowInEasing),
        label = "atelierPressScale"
    )
    val pointerModifier = Modifier.pointerInput(enabled) {
        if (!enabled) {
            pressed = false
            return@pointerInput
        }
        awaitPointerEventScope {
            while (true) {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pressed = true
                waitForUpOrCancellation(pass = PointerEventPass.Initial)
                pressed = false
            }
        }
    }
    return pointerModifier to scale
}

/**
 * Tactile press scale (0.96f over 150ms ease-out) that preserves clickable semantics,
 * skips scaling when disabled or when system reduced-motion is active.
 */
internal fun Modifier.atelierPressScale(
    enabled: Boolean = true,
    pressedScale: Float = ATELIER_PRESS_SCALE
): Modifier = composed {
    val (pointerModifier, scale) = rememberAtelierPressScale(enabled = enabled, pressedScale = pressedScale)
    if (scale == 1f && pointerModifier === Modifier) return@composed this
    this
        .then(pointerModifier)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

/**
 * Crisp 0.98 -> 1.0 modal entrance (or pure opacity fade under reduced motion)
 * while composing content at full size on frame 0 to avoid dialog window resizing.
 */
@Composable
internal fun AtelierModalReveal(
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val alphaAnim = remember { Animatable(0f) }
    val scaleAnim = remember { Animatable(if (reducedMotion) 1f else ATELIER_MODAL_ENTER_SCALE) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            scaleAnim.snapTo(1f)
            alphaAnim.animateTo(1f, tween(150))
        } else {
            launch {
                alphaAnim.animateTo(1f, tween(ATELIER_ENTER_MS, easing = FastOutSlowInEasing))
            }
            launch {
                scaleAnim.animateTo(1f, tween(ATELIER_ENTER_MS, easing = FastOutSlowInEasing))
            }
        }
    }
    Box(
        modifier = Modifier.graphicsLayer {
            alpha = alphaAnim.value
            scaleX = scaleAnim.value
            scaleY = scaleAnim.value
        }
    ) {
        content()
    }
}
