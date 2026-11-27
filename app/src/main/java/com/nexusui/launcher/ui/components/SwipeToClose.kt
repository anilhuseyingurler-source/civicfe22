package com.nexusui.launcher.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Swipe a window down to close it (the music player, the app window, Settings): drag its [Handle] and the window
 * follows the finger; let go past [CLOSE_DP] (or with a quick flick down) and it closes, otherwise it springs back.
 */
@Stable
class SwipeToClose internal constructor(private val scope: CoroutineScope, private val closeAtPx: Float, private val onClose: () -> Unit) {
    internal val offset = Animatable(0f)

    /** Moves the window with the drag. Put it first on the window, so its background moves too. */
    val modifier: Modifier = Modifier.graphicsLayer { translationY = offset.value }

    internal fun drag(dy: Float) { scope.launch { offset.snapTo((offset.value + dy).coerceAtLeast(0f)) } }

    internal fun release(velocityY: Float) {
        scope.launch {
            if (offset.value > closeAtPx || velocityY > FLING_PX_S) onClose()
            else offset.animateTo(0f, tween(220))
        }
    }

    /** The grab bar at the top of a window: a short rounded bar, centred, in a strip tall enough to grab. */
    @Composable
    fun Handle(color: Color, modifier: Modifier = Modifier) {
        Box(
            modifier.fillMaxWidth().height(24.dp).draggable(
                rememberDraggableState { drag(it) }, Orientation.Vertical,
                onDragStopped = { v -> release(v) },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp, 5.dp).clip(CircleShape).background(color))
        }
    }

    companion object {
        const val CLOSE_DP = 120
        internal const val FLING_PX_S = 1400f
    }
}

@Composable
fun rememberSwipeToClose(onClose: () -> Unit): SwipeToClose {
    val scope = rememberCoroutineScope()
    val close = rememberUpdatedState(onClose)
    val px = with(LocalDensity.current) { SwipeToClose.CLOSE_DP.dp.toPx() }
    return remember(px) { SwipeToClose(scope, px) { close.value() } }
}
