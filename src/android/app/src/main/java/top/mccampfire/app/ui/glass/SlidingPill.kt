package top.mccampfire.app.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.zeroui.kit.motion.LocalReducedMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

private const val SettleMillis = 900L

/** Share of the distance the trail makes up per second. */
private const val TrailRate = 12f

/** How far the finger moves past the middle of the current tab before the next one counts, in tabs. */
private const val SwitchDistance = 0.6f

/** Tab under a highlight at [place], coming from the tab [last]. */
internal fun tabUnder(place: Float, last: Int): Int = if (abs(place - last) > SwitchDistance) place.roundToInt() else last

/** Place of a trail that follows [goal] for [seconds]. */
internal fun trailing(from: Float, goal: Float, seconds: Float): Float {
    val next = goal + (from - goal) * exp(-TrailRate * seconds)
    return if (abs(next - goal) < 0.001f) goal else next
}

/** Place and shape of the highlight that slides between the tabs of a bar. */
@Stable
class SlidingPill internal constructor(
    private val scope: CoroutineScope,
    private val home: () -> Float,
    private val still: () -> Boolean,
) {
    private val press = Animatable(0f)
    private var finger by mutableFloatStateOf(0f)
    private var gap by mutableFloatStateOf(0f)
    private var trail by mutableFloatStateOf(home())
    private var held by mutableStateOf(false)
    private var move: Job? = null

    /** Index of the tab under the highlight, fraction included. */
    val place: Float get() = if (held) finger + gap else home()

    /** From 0 at rest to 1 while the highlight is held or travels fast. */
    val lift: Float get() = if (still()) 0f else maxOf(press.value, (abs(place - trail) * 1.6f).coerceAtMost(0.9f))

    /** From 0 at rest to 1 at full speed. */
    val speed: Float get() = if (still()) 0f else (abs(place - trail) * 1.4f).coerceAtMost(1f)

    /** Draws the trail behind the highlight while the two are apart. */
    internal suspend fun follow() {
        while (true) {
            snapshotFlow { place != trail }.first { it }
            var last = withFrameNanos { it }
            while (place != trail) {
                val now = withFrameNanos { it }
                trail = trailing(trail, place, (now - last) / 1e9f)
                last = now
            }
        }
    }

    internal fun lift() {
        scope.launch { press.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
    }

    internal fun drop() {
        scope.launch { press.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 320f)) }
    }

    /** Closes the distance between the highlight and its anchor. */
    private suspend fun glide(motion: SpringSpec<Float>) {
        animate(gap, 0f, animationSpec = motion) { value, _ -> gap = value }
    }

    /** Moves the anchor to [target]; the highlight stays where it is. */
    private fun anchor(target: Float) {
        move?.cancel()
        val start = place
        finger = target
        gap = start - target
        held = true
    }

    /** Brings the highlight under a finger at [target]. */
    internal fun grab(target: Float) {
        anchor(target)
        move = scope.launch { glide(spring(dampingRatio = 0.86f, stiffness = 700f)) }
    }

    /** Follows the finger to [target]. */
    internal fun carry(target: Float) {
        finger = target
    }

    internal fun release(target: Int, select: () -> Unit) {
        anchor(target.toFloat())
        move = scope.launch {
            select()
            glide(spring(dampingRatio = 0.72f, stiffness = 420f))
            withTimeoutOrNull(SettleMillis) { snapshotFlow(home).first { abs(it - target) < 0.01f } }
            held = false
        }
    }
}

/** @param position Place of the highlight while it is not held. */
@Composable
internal fun rememberSlidingPill(position: () -> Float): SlidingPill {
    val scope = rememberCoroutineScope()
    val home by rememberUpdatedState(position)
    val still by rememberUpdatedState(LocalReducedMotion.current)
    val pill = remember { SlidingPill(scope, { home() }, { still }) }
    LaunchedEffect(pill) { pill.follow() }
    return pill
}

/** Lets a finger pick up the highlight and carry it to another of [count] tabs. */
@Composable
internal fun Modifier.slidingPill(pill: SlidingPill, count: Int, selected: Int, inset: Dp, onSelect: (Int) -> Unit): Modifier {
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptics = LocalHapticFeedback.current
    return pointerInput(pill, count, rtl, haptics) {
        val edge = inset.toPx()
        val step = (size.width - edge * 2) / count
        fun placeAt(x: Float): Float = ((if (rtl) size.width - x else x) - edge) / step - 0.5f
        fun held(x: Float): Float = placeAt(x).coerceIn(0f, (count - 1).toFloat())
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (placeAt(down.position.x).roundToInt() == current) pill.lift()
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (start != null) {
                var over = current
                var target = held(start.position.x)
                pill.lift()
                pill.grab(target)
                over = tabUnder(target, over)
                horizontalDrag(start.id) { change ->
                    target = held(change.position.x)
                    val next = tabUnder(target, over)
                    if (next != over) {
                        over = next
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                    pill.carry(target)
                    change.consume()
                }
                val chosen = over
                pill.release(chosen) { if (chosen != current) select(chosen) }
            }
            pill.drop()
        }
    }
}
