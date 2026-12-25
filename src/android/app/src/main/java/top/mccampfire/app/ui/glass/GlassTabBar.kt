package top.mccampfire.app.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.zeroui.kit.glass.LocalLiquidIntensity

/** Height of the glass tab bar. */
internal val GlassTabBarHeight = 62.dp
private val BarInset = 4.dp
private const val LiftedScale = 1.26f

/**
 * Floating glass tab bar. The highlight follows the pager, turns into a lens while it moves and can be
 * dragged to another tab.
 *
 * @param position Pager position in pages, fraction included.
 * @param onSelect Receives taps on every tab, the selected one included.
 * @param tab Icon and label of a tab; `active` is true for the version under the highlight.
 */
@Composable
fun GlassTabBar(
    count: Int,
    selected: Int,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    tab: @Composable ColumnScope.(index: Int, active: Boolean) -> Unit,
) {
    val colors = glassColors()
    val intensity = LocalLiquidIntensity.current
    val shape = remember { Capsule() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pill = rememberSlidingPill(position)
    val front = rememberLayerBackdrop()
    val plate = remember(colors) { colors.control.compositeOver(colors.plain).copy(alpha = 0.95f) }
    BoxWithConstraints(
        modifier = modifier.height(GlassTabBarHeight).slidingPill(pill, count, selected, BarInset, onSelect),
        contentAlignment = Alignment.CenterStart,
    ) {
        val tabWidth = (maxWidth - BarInset * 2) / count.coerceAtLeast(1)
        val tabWidthPx = with(LocalDensity.current) { tabWidth.toPx() }
        Row(
            Modifier
                .glassSurface(backdrop, shape, colors, intensity)
                .fillMaxSize()
                .padding(BarInset),
        ) {
            repeat(count) { index ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) { onSelect(index) }
                        .semantics { this.selected = index == selected },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { tab(index, false) }
            }
        }
        Row(
            Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(front)
                .background(plate, shape)
                .drawBehind { drawRect(colors.pill, alpha = 1f - pill.lift.coerceIn(0f, 1f)) }
                .fillMaxSize()
                .padding(BarInset),
        ) {
            repeat(count) { index ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val scale = 1f + 0.12f * pill.lift
                            scaleX = scale
                            scaleY = scale
                        },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { tab(index, true) }
            }
        }
        Row(
            Modifier
                .padding(horizontal = BarInset)
                .graphicsLayer {
                    val place = pill.place.coerceIn(-0.2f, count - 0.8f)
                    translationX = place * tabWidthPx * if (rtl) -1f else 1f
                }
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, front),
                    shape = { shape },
                    effects = {
                        val lift = pill.lift
                        if (lift > 0.01f) {
                            lens(10.dp.toPx() * lift * intensity, 14.dp.toPx() * lift * intensity)
                        }
                    },
                    highlight = { Highlight.Default.copy(alpha = pill.lift) },
                    shadow = { Shadow(radius = 16.dp, color = Color.Black.copy(alpha = 0.16f), alpha = pill.lift) },
                    innerShadow = { InnerShadow(radius = 8.dp * pill.lift, alpha = pill.lift) },
                    layerBlock = {
                        val scale = 1f + (LiftedScale - 1f) * pill.lift
                        scaleX = scale * (1f + 0.16f * pill.speed)
                        scaleY = scale * (1f - 0.1f * pill.speed)
                    },
                )
                .size(tabWidth, GlassTabBarHeight - BarInset * 2),
        ) {}
    }
}
