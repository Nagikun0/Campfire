package top.mccampfire.app.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme

private val SegmentsHeight = 38.dp
private val SegmentsInset = 3.dp

/** Capsule with one option per segment; the highlight slides to the selected one and can be dragged. */
@Composable
fun GlassSegments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = ZeroTheme.colors
    val dark = ZeroTheme.isDark
    val shape = remember { Capsule() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val place by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = if (LocalReducedMotion.current) snap() else spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "segment",
    )
    val pill = rememberSlidingPill { place }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(SegmentsHeight)
            .background(colors.content.copy(alpha = if (dark) 0.14f else 0.07f), shape)
            .slidingPill(pill, labels.size, selected, SegmentsInset, onSelect)
            .padding(SegmentsInset),
        contentAlignment = Alignment.CenterStart,
    ) {
        val width = maxWidth / labels.size.coerceAtLeast(1)
        val widthPx = with(LocalDensity.current) { width.toPx() }
        Box(
            Modifier
                .graphicsLayer {
                    translationX = pill.place * widthPx * if (rtl) -1f else 1f
                    val scale = 1f + 0.05f * pill.lift
                    scaleX = scale * (1f + 0.08f * pill.speed)
                    scaleY = scale
                }
                .size(width, SegmentsHeight - SegmentsInset * 2)
                .dropShadow(shape, Shadow(radius = 6.dp, color = Color.Black.copy(alpha = if (dark) 0f else 0.1f), offset = DpOffset(0.dp, 1.dp)))
                .background(if (dark) colors.content.copy(alpha = 0.2f) else colors.card, shape),
        )
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) { onSelect(index) }
                        .semantics { this.selected = index == selected },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 14.sp,
                        fontWeight = if (index == selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}
