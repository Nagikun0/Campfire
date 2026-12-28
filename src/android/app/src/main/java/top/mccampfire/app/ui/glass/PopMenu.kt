package top.mccampfire.app.ui.glass

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.LiquidBackdrop
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import top.mccampfire.app.ui.motion.LocalPageVisible

private val MenuCorner = 24.dp
private val MenuEdge = 12.dp
private val MenuGap = 8.dp

/** One line of a menu. */
@Immutable
internal class MenuEntry(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** A menu that grows out of its button at [anchor], in window coordinates. */
@Stable
internal class PopMenu {
    var open by mutableStateOf(false)
    var anchor by mutableStateOf(Rect.Zero)
    var entries by mutableStateOf(emptyList<MenuEntry>())
    val growth = Animatable(0f)
}

/** The menus drawn above the pages. */
@Stable
internal class PopMenus {
    val shown = mutableStateListOf<PopMenu>()
}

internal val LocalPopMenus = staticCompositionLocalOf<PopMenus?> { null }

/** Button of a top bar that opens a menu with [entries]; [icon] turns while the menu is open. */
@Composable
internal fun MenuButton(entries: List<MenuEntry>, icon: @Composable () -> Unit) {
    val menus = LocalPopMenus.current
    val menu = remember { PopMenu() }
    val visible = LocalPageVisible.current
    SideEffect { menu.entries = entries }
    LaunchedEffect(visible) { if (!visible) menu.open = false }
    DisposableEffect(menu, menus) { onDispose { menus?.shown?.remove(menu) } }
    BarIconButton(
        onClick = {
            menu.open = true
            if (menus != null && menu !in menus.shown) menus.shown.add(menu)
        },
        modifier = Modifier.onGloballyPositioned { menu.anchor = it.boundsInWindow() },
    ) {
        Box(Modifier.graphicsLayer { rotationZ = 45f * menu.growth.value.coerceIn(0f, 1f) }) { icon() }
    }
}

/**
 * Draws the open menus of [menus].
 *
 * @param page Recording of the pages below, or null when menus have a solid surface.
 */
@Composable
internal fun PopMenuLayer(menus: PopMenus, page: LiquidBackdrop?) {
    menus.shown.forEach { menu -> key(menu) { MenuPanel(menu, page) { menus.shown.remove(menu) } } }
}

@Composable
private fun MenuPanel(menu: PopMenu, page: LiquidBackdrop?, onClosed: () -> Unit) {
    val still = LocalReducedMotion.current
    val density = LocalDensity.current
    val colors = ZeroTheme.colors
    var origin by remember { mutableStateOf(Offset.Zero) }
    var host by remember { mutableStateOf(IntSize.Zero) }
    var panel by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(menu) {
        snapshotFlow { panel }.first { it != IntSize.Zero }
        snapshotFlow { menu.open }.collectLatest { open ->
            val target = if (open) 1f else 0f
            when {
                still -> menu.growth.snapTo(target)
                open -> menu.growth.animateTo(target, spring(dampingRatio = 0.72f, stiffness = 420f))
                else -> menu.growth.animateTo(target, spring(dampingRatio = 1f, stiffness = 700f))
            }
            if (!open) onClosed()
        }
    }
    BackHandler(enabled = menu.open) { menu.open = false }

    /** Bounds of the panel at the current point of its growth. */
    fun frame(): Rect = with(density) {
        val from = menu.anchor.translate(-origin)
        if (panel == IntSize.Zero) return from
        val edge = MenuEdge.toPx()
        val left = (from.right - panel.width).coerceIn(edge, maxOf(edge, host.width - panel.width - edge))
        val top = from.bottom + MenuGap.toPx()
        val share = menu.growth.value.coerceAtLeast(0f)
        Rect(
            left = lerp(from.left, left, share),
            top = lerp(from.top, top, share),
            right = lerp(from.right, left + panel.width, share),
            bottom = lerp(from.bottom, top + panel.height, share),
        )
    }

    fun corner(): Float = with(density) { frame().let { min(MenuCorner.toPx(), min(it.width, it.height) / 2f) } }

    val surface = if (page != null) {
        Modifier.liquidGlass(
            backdrop = page,
            shape = { RoundedCornerShape(corner()) },
            tint = colors.card.copy(alpha = 0.62f),
            blurRadius = 18.dp,
            intensity = LocalLiquidIntensity.current,
        )
    } else {
        val shape = RoundedCornerShape(MenuCorner)
        Modifier
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.2f))
            .background(colors.card, shape)
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInWindow()
                host = it.size
            }
            .then(
                if (!menu.open) Modifier else Modifier.pointerInput(menu) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        menu.open = false
                    }
                },
            ),
    ) {
        Box(
            Modifier
                .offset { frame().let { IntOffset(it.left.roundToInt(), it.top.roundToInt()) } }
                .layout { measurable, _ ->
                    val frame = frame()
                    val size = Constraints.fixed(frame.width.roundToInt().coerceAtLeast(1), frame.height.roundToInt().coerceAtLeast(1))
                    val content = measurable.measure(size)
                    layout(content.width, content.height) { content.place(0, 0) }
                }
                .graphicsLayer { alpha = if (panel == IntSize.Zero) 0f else (menu.growth.value * 3f).coerceIn(0f, 1f) }
                .then(surface)
                .graphicsLayer {
                    shape = RoundedCornerShape(corner())
                    clip = true
                }
                .then(if (menu.open) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier),
        ) {
            Column(
                Modifier
                    .wrapContentSize(Alignment.TopEnd, unbounded = true)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(1f, 0f)
                        val share = menu.growth.value.coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * share
                        scaleY = scaleX
                        alpha = ((share - 0.3f) / 0.5f).coerceIn(0f, 1f)
                    }
                    .onSizeChanged { panel = it }
                    .widthIn(min = 196.dp, max = 300.dp)
                    .width(IntrinsicSize.Max)
                    .padding(vertical = 8.dp),
            ) {
                menu.entries.forEach { entry ->
                    MenuLine(entry, enabled = menu.open) {
                        menu.open = false
                        entry.onClick()
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuLine(entry: MenuEntry, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(entry.icon, contentDescription = null, tint = ZeroTheme.colors.content, modifier = Modifier.size(22.dp))
        Text(
            text = entry.label,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = ZeroTheme.colors.content,
            maxLines = 1,
            modifier = Modifier.padding(start = 14.dp, end = 8.dp),
        )
    }
}
