package com.khumam.gbaduo.companion.ui

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import com.khumam.gbaduo.companion.tree.ZoomState
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How far a press may wander and still be a tap; Android's own distance. */
internal val TAP_SLOP = 8.dp

/**
 * Drags [scroll] with the mouse as a finger does, and lets it glide on. Compose scrolls by touch and by the wheel only, but
 * a tablet that streams a PC sends its finger as the mouse. Goes outside `verticalScroll`, where positions stay put.
 */
@Composable
internal fun Modifier.mouseDragScroll(scroll: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    val fling = ScrollableDefaults.flingBehavior()
    return pointerInput(scroll, fling) {
        val slop = TAP_SLOP.toPx()
        var glide: Job? = null
        awaitEachGesture {
            val down = awaitPress()
            if (down.type != PointerType.Mouse) return@awaitEachGesture
            // Pressed while it glides: that stops it, and isn't a tap on what happens to be there.
            if (glide?.isActive == true) {
                down.consume()
                glide?.cancel()
            }
            val velocity = VelocityTracker().apply { addPointerInputChange(down) }
            var dragging = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                velocity.addPointerInputChange(change)
                if (!change.pressed) break
                // The press itself again, now taken by the button under it.
                if (change.changedToDownIgnoreConsumed()) continue
                if (!dragging) {
                    // A widget being carried, or a list inside this one.
                    if (change.isConsumed) return@awaitEachGesture
                    val moved = change.position - down.position
                    if (abs(moved.y) <= slop || abs(moved.y) < abs(moved.x)) continue
                    if (!(if (moved.y > 0) scroll.canScrollBackward else scroll.canScrollForward)) continue
                    dragging = true
                    // Ends what else moves the list: a press also brings a button at its edge into view.
                    scope.launch { scroll.scroll(MutatePriority.UserInput) { } }
                    scroll.dispatchRawDelta(if (moved.y > 0) slop - moved.y else -slop - moved.y)
                } else {
                    scroll.dispatchRawDelta(change.previousPosition.y - change.position.y)
                }
                change.consume()
            }
            if (dragging) {
                val speed = -velocity.calculateVelocity().y
                glide = scope.launch { scroll.scroll(MutatePriority.UserInput) { with(fling) { performFling(speed) } } }
            }
        }
    }
}

/** The mouse wheel zooms around the mouse. */
internal fun Modifier.wheelZoom(zoom: ZoomState): Modifier = pointerInput(zoom) {
    awaitPointerEventScope {
        var turning = false
        while (true) {
            // The scale is handed on once the wheel rests: it is rounded then, which would swallow small turns.
            val event = if (turning) withTimeoutOrNull(150) { awaitPointerEvent() } else awaitPointerEvent()
            if (event == null) {
                turning = false
                zoom.gestureEnd()
                continue
            }
            val change = event.changes.firstOrNull() ?: continue
            if (event.type != PointerEventType.Scroll || change.isConsumed) continue
            val turned = change.scrollDelta.y
            // At its limit the page around it scrolls instead.
            if (turned == 0f || (if (turned > 0) zoom.scale <= zoom.spec.min else zoom.scale >= zoom.spec.max)) continue
            zoom.gesture(change.position, Offset.Zero, 1.2f.pow(-turned))
            change.consume()
            turning = true
        }
    }
}

/**
 * The next press, by a finger or any mouse button, before what is inside sees it. A streaming tablet changes from the left
 * button to the right one when the finger rests for a while.
 */
internal suspend fun AwaitPointerEventScope.awaitPress(): PointerInputChange {
    while (true) {
        awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.let { return it }
    }
}
