package top.mccampfire.app.ui.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.FloatingPanel
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.glass.PanelMaterial
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.feature.friends.frostedShadow
import kotlin.math.abs
import kotlin.math.roundToInt

private val DockHeight = 56.dp
private val DockInset = 6.dp
private val DockCorner = 28.dp
private val SlotMaxWidth = 50.dp
private val SlotHeight = 44.dp
private val LensCorner = 18.dp
private const val RestScale = 0.84f

/** Distance above and below the dock at which a finger still chooses a tool. */
private val ReleaseSlop = 44.dp

/** Time a finger rests on a tool until its name appears. */
private const val NameMillis = 280L

/**
 * One tool of a [ToolDock].
 *
 * @param visible Tools that change it grow in or shrink away.
 * @param active Marks the tool as switched on.
 */
@Immutable
class DockTool(
    val key: String,
    val label: String,
    val visible: Boolean = true,
    val enabled: Boolean = true,
    val active: Boolean = false,
    val role: Role = Role.Checkbox,
    val tint: Color = Color.Unspecified,
    val onClick: () -> Unit,
    val glyph: @Composable () -> Unit,
)

/** The finger on the dock and the place of the highlight below it. */
@Stable
private class DockTouch {
    var pressed by mutableStateOf(false)
    var resting by mutableStateOf(false)
    var sliding by mutableStateOf(false)
    var over by mutableStateOf<String?>(null)
    var width by mutableIntStateOf(0)
    val x = Animatable(0f)
    val press = Animatable(0f)

    val lift: Float get() = press.value.coerceIn(0f, 1f)
    val shown: Boolean get() = pressed || press.value > 0.002f
    val stretch: Float get() = (abs(x.velocity) / 2400f).coerceIn(0f, 1f)
}

/**
 * Floating bar of tools. A tap runs a tool. A finger that stays on the bar sees the name of the tool, can slide
 * to another one and runs it by letting go; letting go away from the bar runs nothing.
 *
 * @param slots Number of tools the width of the bar is made for.
 * @param panel Material of the bar outside the Liquid Glass layout.
 * @param page Recording of the page below the bar in the Liquid Glass layout, null in the others.
 */
@Composable
fun ToolDock(tools: List<DockTool>, slots: Int, panel: PanelBackdrop, page: LayerBackdrop?, modifier: Modifier = Modifier) {
    val touch = remember { DockTouch() }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val width = minOf(SlotMaxWidth, (maxWidth - DockInset * 2) / slots.coerceAtLeast(1))
        if (page != null) {
            val front = rememberLayerBackdrop()
            Box {
                Box(Modifier.layerBackdrop(front).glassSurface(page, remember { Capsule() }, glassColors(), LocalLiquidIntensity.current)) {
                    DockRow(tools, width, touch)
                }
                DockLens(touch, page, front, width)
                DockName(touch, tools, panel, page)
            }
        } else {
            val shape = RoundedCornerShape(DockCorner)
            val edge = if (panel.material == PanelMaterial.Solid) Modifier.border(1.dp, ZeroTheme.colors.content.copy(alpha = 0.08f), shape) else Modifier
            Box {
                FloatingPanel(panel, Modifier.frostedShadow(panel, DockCorner), cornerRadius = DockCorner) {
                    Box(edge.dockHighlight(touch, width, ZeroTheme.colors.accent)) { DockRow(tools, width, touch) }
                }
                DockName(touch, tools, panel, null)
            }
        }
    }
}

@Composable
private fun DockRow(tools: List<DockTool>, width: Dp, touch: DockTouch) {
    val places = remember { mutableMapOf<String, Rect>() }
    val latest by rememberUpdatedState(tools)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val order = tools.filter { it.visible }.map { it.key }
    Row(
        modifier = Modifier
            .height(DockHeight)
            .onSizeChanged { touch.width = it.width }
            .pointerInput(haptics) {
                val slop = ReleaseSlop.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val row = latest.filter { it.visible }.mapNotNull { tool -> places[tool.key]?.let { tool.key to it } }.sortedBy { it.second.left }
                    if (row.isEmpty()) return@awaitEachGesture
                    fun under(at: Offset): Pair<String, Rect>? = when {
                        at.y < -slop || at.y > size.height + slop -> null
                        else -> row.lastOrNull { at.x >= it.second.left } ?: row.first()
                    }

                    val first = under(down.position) ?: return@awaitEachGesture
                    touch.pressed = true
                    touch.resting = false
                    touch.sliding = false
                    touch.over = first.first
                    scope.launch { touch.x.snapTo(first.second.center.x) }
                    scope.launch { touch.press.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 700f)) }
                    var now = down.uptimeMillis
                    var released = false
                    while (true) {
                        val event = if (touch.resting) {
                            awaitPointerEvent(PointerEventPass.Initial)
                        } else {
                            withTimeoutOrNull((NameMillis - (now - down.uptimeMillis)).coerceAtLeast(0)) { awaitPointerEvent(PointerEventPass.Initial) }
                        }
                        if (event == null) {
                            touch.resting = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        now = change.uptimeMillis
                        if (!change.pressed) {
                            released = true
                            if (touch.resting || touch.sliding) change.consume()
                            break
                        }
                        val next = under(change.position)
                        if (next?.first != first.first) touch.sliding = true
                        if (next?.first != touch.over) {
                            touch.over = next?.first
                            if (next != null) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                scope.launch { touch.x.animateTo(next.second.center.x, spring(dampingRatio = 0.78f, stiffness = 520f)) }
                            }
                        }
                    }
                    if (released && touch.sliding) {
                        latest.firstOrNull { it.key == touch.over && it.visible }?.let { tool ->
                            haptics.performHapticFeedback(if (tool.enabled) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
                            if (tool.enabled) tool.onClick()
                        }
                    }
                    touch.pressed = false
                    scope.launch { touch.press.animateTo(0f, spring(dampingRatio = 1f, stiffness = 500f)) }
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(DockInset))
        tools.forEach { tool -> DockSlot(tool, width, order.indexOf(tool.key).coerceAtLeast(0)) { places[tool.key] = it } }
        Spacer(Modifier.width(DockInset))
    }
}

/** Place of one tool; it grows in after the [index] tools before it. */
@Composable
private fun DockSlot(tool: DockTool, width: Dp, index: Int, onPlaced: (Rect) -> Unit) {
    val still = LocalReducedMotion.current
    val wait = 60 + index * 32
    AnimatedVisibility(
        visible = tool.visible,
        modifier = Modifier.onPlaced { onPlaced(it.boundsInParent()) },
        enter = if (still) {
            EnterTransition.None
        } else {
            expandHorizontally(tween(320, wait, FastOutSlowInEasing), Alignment.CenterHorizontally, clip = false) +
                fadeIn(tween(200, wait)) + scaleIn(tween(420, wait, EaseOutBack), initialScale = 0.3f)
        },
        exit = if (still) {
            ExitTransition.None
        } else {
            shrinkHorizontally(tween(260, easing = FastOutSlowInEasing), Alignment.CenterHorizontally, clip = false) +
                fadeOut(tween(140)) + scaleOut(tween(200), targetScale = 0.3f)
        },
        label = "tool",
    ) {
        val accent = if (tool.tint == Color.Unspecified) ZeroTheme.colors.accent else tool.tint
        val on by animateFloatAsState(if (tool.active) 1f else 0f, if (still) snap() else spring(dampingRatio = 0.62f, stiffness = 420f), label = "active")
        val strength by animateFloatAsState(if (tool.enabled) 1f else 0.3f, tween(200), label = "enabled")
        Box(
            modifier = Modifier
                .size(width, SlotHeight)
                .drawBehind {
                    val level = on.coerceIn(0f, 1f)
                    if (level > 0f) {
                        val side = 40.dp.toPx() * (0.7f + 0.3f * on)
                        val area = Size(minOf(side, size.width - 4.dp.toPx()), side)
                        drawRoundRect(accent.copy(alpha = 0.15f * level), Offset((size.width - area.width) / 2, (size.height - area.height) / 2), area, CornerRadius(13.dp.toPx()))
                    }
                }
                .clickable(interactionSource = null, indication = null, enabled = tool.enabled, role = tool.role, onClick = tool.onClick)
                .semantics {
                    contentDescription = tool.label
                    if (tool.role == Role.Checkbox) toggleableState = ToggleableState(tool.active)
                }
                .graphicsLayer { alpha = strength },
            contentAlignment = Alignment.Center,
        ) { tool.glyph() }
    }
}

/** Tinted highlight below the finger. */
private fun Modifier.dockHighlight(touch: DockTouch, width: Dp, color: Color): Modifier = drawBehind {
    if (!touch.shown) return@drawBehind
    val scale = lerp(RestScale, 1f, touch.lift)
    val area = Size(width.toPx() * scale * (1f + 0.18f * touch.stretch), SlotHeight.toPx() * scale * (1f - 0.1f * touch.stretch))
    drawRoundRect(color.copy(alpha = 0.14f * touch.lift), Offset(touch.x.value - area.width / 2, (size.height - area.height) / 2), area, CornerRadius(LensCorner.toPx()))
}

/** Glass lens below the finger that enlarges the tools. */
@Composable
private fun DockLens(touch: DockTouch, page: LayerBackdrop, front: LayerBackdrop, width: Dp) {
    val dark = ZeroTheme.isDark
    val intensity = LocalLiquidIntensity.current
    val shape = remember { RoundedCornerShape(LensCorner) }
    Box(
        Modifier
            .floating { _, height -> IntOffset(0, ((DockHeight.toPx() - height) / 2).roundToInt()) }
            .drawWithContent { if (touch.shown) drawContent() }
            .graphicsLayer { translationX = touch.x.value - size.width / 2 }
            .drawBackdrop(
                backdrop = rememberCombinedBackdrop(page, front),
                shape = { shape },
                effects = { lens(10.dp.toPx() * touch.lift * intensity, 14.dp.toPx() * touch.lift * intensity, chromaticAberration = true) },
                highlight = { Highlight.Default.copy(alpha = touch.lift) },
                shadow = { Shadow(radius = 14.dp, color = Color.Black.copy(alpha = 0.14f), alpha = touch.lift) },
                innerShadow = { InnerShadow(radius = 8.dp * touch.lift, alpha = touch.lift) },
                layerBlock = {
                    val scale = lerp(RestScale, 1.12f, touch.lift)
                    scaleX = scale * (1f + 0.18f * touch.stretch)
                    scaleY = scale * (1f - 0.1f * touch.stretch)
                    alpha = touch.lift
                },
                onDrawSurface = { drawRect(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.03f)) },
            )
            .size(width, SlotHeight),
    )
}

/** Name of the tool below the finger, above the bar. */
@Composable
private fun DockName(touch: DockTouch, tools: List<DockTool>, panel: PanelBackdrop, page: LayerBackdrop?) {
    val row = tools.filter { it.visible }
    val index = row.indexOfFirst { it.key == touch.over }
    val show = touch.pressed && (touch.resting || touch.sliding) && index >= 0
    val appear = animateFloatAsState(if (show) 1f else 0f, if (show) spring(dampingRatio = 0.85f, stiffness = 700f) else tween(120), label = "name")
    val last = remember { arrayOf(0 to "") }
    if (index >= 0) last[0] = index to row[index].label
    val place = Modifier
        .clearAndSetSemantics {}
        .floating { width, height -> IntOffset((touch.x.value - width / 2f).roundToInt().coerceIn(0, (touch.width - width).coerceAtLeast(0)), -(height + 12.dp.roundToPx())) }
        .drawWithContent { if (appear.value > 0.002f) drawContent() }
        .graphicsLayer {
            val shown = appear.value.coerceIn(0f, 1f)
            alpha = shown
            scaleX = lerp(0.88f, 1f, shown)
            scaleY = scaleX
            translationY = (1f - shown) * 6.dp.toPx()
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
    val text: @Composable () -> Unit = {
        AnimatedContent(
            targetState = last[0],
            transitionSpec = {
                val side = if (targetState.first >= initialState.first) 1 else -1
                (fadeIn(tween(160)) + slideInHorizontally(tween(220)) { it / 3 * side }) togetherWith
                    (fadeOut(tween(110)) + slideOutHorizontally(tween(220)) { -it / 3 * side }) using SizeTransform(clip = false)
            },
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            label = "nameText",
        ) { (_, name) -> Text(text = name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content, maxLines = 1) }
    }
    if (page != null) {
        Box(place.glassSurface(page, remember { Capsule() }, glassColors(), LocalLiquidIntensity.current, blurRadius = 8.dp, depth = 8.dp)) { text() }
    } else {
        Box(place) { FloatingPanel(panel, Modifier.frostedShadow(panel, 16.dp), cornerRadius = 16.dp) { text() } }
    }
}

/** Takes no space in the layout; [position] places it by its own size. */
private fun Modifier.floating(position: Density.(width: Int, height: Int) -> IntOffset): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints())
    val density: Density = this
    layout(0, 0) { placeable.place(density.position(placeable.width, placeable.height)) }
}
