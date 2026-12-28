package top.mccampfire.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/** Keeps sideways drags on this element from the pager around it. */
fun Modifier.keepsSidewaysDrags(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
        if (start != null) horizontalDrag(start.id) { it.consume() }
    }
}
