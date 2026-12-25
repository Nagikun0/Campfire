package top.mccampfire.app.ui.camp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zeroui.kit.glass.rememberSquircleShape
import com.zeroui.kit.motion.LocalReducedMotion
import top.mccampfire.app.R
import top.mccampfire.app.ui.glass.rememberSceneBackdrop
import top.mccampfire.app.ui.glass.scenePanel
import top.mccampfire.app.ui.glass.sceneSource

/** Text colours on a [CampCard]. */
internal val CampInk = Color.White
internal val CampInkSoft = Color.White.copy(alpha = 0.82f)

private val CardRadius = 24.dp

/** Part of the picture's height that the panel covers. */
private val PanelRise = 42.dp

/**
 * Card with the animated camp and, on a glass panel over its lower part, what a page has to say.
 *
 * @param settled Shows the islands of the first plot without their entrance.
 */
@Composable
internal fun CampCard(
    plot: Plot,
    modifier: Modifier = Modifier,
    state: CampState = remember { CampState() },
    settled: Boolean = false,
    height: Dp = 244.dp,
    overlay: @Composable BoxScope.() -> Unit = {},
    panel: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val still = LocalReducedMotion.current
    val sheet = ImageBitmap.imageResource(R.drawable.campfire_frames)
    val painter = remember(sheet) { CampPainter(sheet.asAndroidBitmap()) }
    LaunchedEffect(plot, still) { state.play(plot, still, settled) }
    if (!still) CampClock(state)
    val backdrop = rememberSceneBackdrop()
    Box(modifier.fillMaxWidth().clip(rememberSquircleShape(CardRadius))) {
        Canvas(Modifier.matchParentSize().then(if (panel != null) Modifier.sceneSource(backdrop) else Modifier)) {
            val tone = state.sky
            drawRect(Brush.verticalGradient(0f to tone.top, 0.52f to tone.middle, 1f to tone.bottom))
            drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, height.toPx(), size.height, density, state) }
        }
        Column {
            Box(Modifier.fillMaxWidth().height(if (panel != null) height - PanelRise else height), content = overlay)
            if (panel != null) {
                Column(
                    modifier = Modifier
                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                        .fillMaxWidth()
                        .scenePanel(backdrop, CardRadius - 6.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    content = panel,
                )
            }
        }
    }
}

/** Moves the clock of [state] while the page is in front. */
@Composable
private fun CampClock(state: CampState) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(state, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                if (now - last < MinFrame) continue
                state.clock += ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
            }
        }
    }
}

private const val MinFrame = 12_000_000L
