package com.noop.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** How far a card must be pulled, as a share of its width, to leave when the finger lets go. */
internal const val SWIPE_AWAY_SHARE = 0.32f

/** A quick flick leaves too, however short; one back toward the middle never does. Speed in dp per second. */
internal fun leavesOnRelease(x: Float, width: Float, speedDp: Float): Boolean = when {
    x == 0f || width <= 0f -> false
    abs(speedDp) >= 700f -> speedDp > 0 == x > 0
    else -> abs(x) >= width * SWIPE_AWAY_SHARE
}

/**
 * A notice that is pulled away to either side. It follows the finger, tilting and fading a little; let go early
 * and it springs back, far enough and it flies out while what is below slides up into its place.
 * [key] names the notice, so the next one starts in place. [label] is the same action for a screen reader.
 */
@Composable
fun SwipeAway(key: Any, label: String, onGone: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val x = remember(key) { Animatable(0f) }
    val closed = remember(key) { Animatable(0f) }
    var width by remember { mutableStateOf(0f) }
    var leaving by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current.density
    val reduce = rememberReduceMotion()
    val gone by rememberUpdatedState(onGone)

    fun leave(toRight: Boolean, speed: Float = 0f) {
        if (leaving) return
        leaving = true
        scope.launch {
            if (!reduce) {
                launch { x.animateTo((if (toRight) 1.15f else -1.15f) * width, tween(if (abs(speed) > 700f) 170 else 240, easing = FastOutSlowInEasing)) }
                closed.animateTo(1f, tween(300, delayMillis = 90, easing = FastOutSlowInEasing))
            }
            gone()
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                width = p.width.toFloat()
                layout(p.width, (p.height * (1f - closed.value)).roundToInt()) { p.place(0, 0) }
            }
            .semantics { customActions = listOf(CustomAccessibilityAction(label) { leave(true); true }) }
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = !leaving,
                state = rememberDraggableState { by ->
                    val past = abs(x.value) >= width * SWIPE_AWAY_SHARE
                    val next = x.value + by
                    // A small tick says that letting go now sends it away.
                    if (!past && width > 0f && abs(next) >= width * SWIPE_AWAY_SHARE) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    scope.launch { x.snapTo(next) }
                },
                onDragStopped = { speed ->
                    if (leavesOnRelease(x.value, width, speed / density)) leave(x.value > 0, speed / density)
                    else scope.launch { x.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow), initialVelocity = speed) }
                },
            )
            .graphicsLayer {
                val share = if (size.width > 0f) (x.value / size.width).coerceIn(-1f, 1f) else 0f
                translationX = x.value
                rotationZ = share * 5f
                alpha = 1f - abs(share) * 0.85f
                val s = 1f - abs(share) * 0.05f
                scaleX = s; scaleY = s
                cameraDistance = 12.dp.toPx()
            },
    ) { content() }
}
