package com.hos.app.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * App-wide "reduce motion" flag, provided from the `reduced_motion` preference
 * in HosApp. Read with `LocalReducedMotion.current`. Defaults to false so
 * @Preview and tests animate normally.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Shared motion tokens so the counter, the goal ring and screen transitions
 *  all move on the same durations and curve. */
object Motion {
    const val FAST_MS = 120
    const val STANDARD_MS = 160
    const val PULSE_MS = 300
    const val SCREEN_MS = 340

    /** Ported from the prototype's ring transition — cubic-bezier(.2,.7,.3,1). */
    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0.7f, 0.3f, 1f)
}

/** `tween(durationMs, easing)`, or an instant `snap()` when reduce-motion is on. */
fun <T> motionSpec(
    reduced: Boolean,
    durationMs: Int = Motion.STANDARD_MS,
    easing: Easing = Motion.StandardEasing,
): AnimationSpec<T> = if (reduced) snap() else tween(durationMs, easing = easing)

/**
 * A 0..1 fill fraction that sweeps up from empty to [target] when the composable
 * first appears (so bars and rings replay on every return to a screen), then
 * eases to any later change. Returns [target] untouched when reduce-motion is on.
 */
@Composable
fun animatedFill(target: Float, durationMs: Int = 700): State<Float> {
    // A State, read by callers inside draw: the sweep then redraws only, without recomposing each frame (matters in long lists).
    val reduced = LocalReducedMotion.current
    if (reduced) return rememberUpdatedState(target)
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    return animateFloatAsState(
        targetValue = if (started) target else 0f,
        animationSpec = motionSpec(false, durationMs),
        label = "fill",
    )
}
