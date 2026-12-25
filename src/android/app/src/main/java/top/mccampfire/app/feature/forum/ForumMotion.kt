package top.mccampfire.app.feature.forum

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.zeroui.kit.motion.LocalReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Tints the background for a moment when [active]. */
@Composable
internal fun Modifier.flashing(active: Boolean, color: Color): Modifier {
    val glow = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        glow.snapTo(1f)
        delay(500)
        glow.animateTo(0f, tween(900))
    }
    return drawBehind {
        if (glow.value > 0f) {
            val edge = 8.dp.toPx()
            drawRoundRect(color.copy(alpha = 0.14f * glow.value), Offset(-edge, -edge / 2), Size(size.width + edge, size.height + edge / 2), CornerRadius(12.dp.toPx()))
        }
    }
}

private object NoScroll : NestedScrollConnection

/** Folds the large title of the page when code, not a finger, scrolls [list] away from the top. */
@Composable
internal fun Modifier.foldingTitle(list: LazyListState): Modifier {
    val reduced = LocalReducedMotion.current
    val scroll = remember { NestedScrollDispatcher() }
    val reach = with(LocalDensity.current) { 160.dp.toPx() }
    LaunchedEffect(list, reach, reduced) {
        snapshotFlow { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 }.collectLatest { scrolled ->
            if (!scrolled) return@collectLatest
            var done = 0f
            animate(0f, reach, animationSpec = if (reduced) snap() else tween(240, easing = FastOutSlowInEasing)) { value, _ ->
                scroll.dispatchPreScroll(Offset(0f, done - value), NestedScrollSource.UserInput)
                done = value
            }
        }
    }
    return nestedScroll(NoScroll, scroll)
}
