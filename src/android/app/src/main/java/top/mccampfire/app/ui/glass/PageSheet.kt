package top.mccampfire.app.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.HighRefreshRateEffect
import com.zeroui.kit.components.WindowBottomSheet
import com.zeroui.kit.glass.LiquidBackdrop
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.glass.liquidSource
import com.zeroui.kit.glass.rememberLiquidBackdrop
import com.zeroui.kit.glass.shaderUsable
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.theme.isMaterial
import top.yukonga.miuix.kmp.layout.BottomSheetDefaults
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.LocalContentColor

private class SheetSource(val layer: LiquidBackdrop) {
    var active by mutableIntStateOf(0)
}

private val LocalSheetSource = staticCompositionLocalOf<SheetSource?> { null }
internal val LocalSheetGlass = staticCompositionLocalOf { false }

/** Captures the page while a glass sheet or a menu is visible, and draws the menus above it. */
@Composable
internal fun PageSheetHost(content: @Composable () -> Unit) {
    val layer = rememberLiquidBackdrop()
    val source = remember(layer) { layer?.let(::SheetSource) }
    val menus = remember { PopMenus() }
    CompositionLocalProvider(LocalSheetSource provides source, LocalPopMenus provides menus) {
        val used = source?.takeIf { it.active > 0 || menus.shown.isNotEmpty() }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().liquidSource(used?.layer)) { content() }
            PopMenuLayer(menus, source?.layer?.takeIf { shaderUsable() && LocalLiquidIntensity.current > 0f })
        }
    }
}

/** Bottom sheet with a common surface for account and profile content. */
@Composable
internal fun PageSheet(
    show: Boolean,
    title: String,
    allowDismiss: Boolean,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    modifier: Modifier = Modifier,
    start: @Composable (() -> Unit)? = null,
    end: @Composable (() -> Unit)? = null,
    fullWidth: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (isMaterial() || !isGlassStyle()) {
        WindowBottomSheet(
            show = show, title = title, modifier = modifier, allowDismiss = allowDismiss,
            startAction = start, endAction = end, fullWidth = fullWidth,
            onDismissRequest = onDismissRequest, onDismissFinished = onDismissFinished,
            content = content,
        )
        return
    }
    val intensity = LocalLiquidIntensity.current
    val source = LocalSheetSource.current?.takeIf { shaderUsable() && intensity > 0f }
    DisposableEffect(source) {
        if (source != null) source.active++
        onDispose { if (source != null) source.active-- }
    }
    val locals = currentCompositionLocalContext
    val radius = BottomSheetDefaults.cornerRadius
    val shape = RoundedCornerShape(topStart = radius, topEnd = radius)
    val margin = BottomSheetDefaults.insideMargin
    OverlayBottomSheet(
        show = show,
        title = title,
        startAction = start,
        endAction = end,
        insideMargin = if (fullWidth) DpSize(0.dp, margin.height) else margin,
        modifier = modifier.imePadding().liquidGlass(
            backdrop = source?.layer,
            shape = { shape },
            tint = ZeroTheme.colors.page.copy(alpha = 0.66f),
            blurRadius = 20.dp,
            intensity = intensity,
        ),
        backgroundColor = if (source == null) ZeroTheme.colors.page else Color.Transparent,
        defaultWindowInsetsPadding = false,
        allowDismiss = allowDismiss,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
    ) {
        val color = LocalContentColor.current
        CompositionLocalProvider(locals) {
            CompositionLocalProvider(LocalContentColor provides color, LocalSheetGlass provides (source != null)) {
                HighRefreshRateEffect()
                content()
            }
        }
    }
}

/** Expands on an upward drag of the header or list. The sheet handles dismissal at the top. */
@Composable
internal fun ExpandingSheet(
    show: Boolean,
    title: String,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
    content: @Composable (Modifier, Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val header = if (isMaterial()) 112.dp else 96.dp
    var expanded by rememberSaveable { mutableStateOf(false) }
    val fraction by animateFloatAsState(
        if (expanded || height < 500.dp) 0.96f else 0.71f,
        if (LocalReducedMotion.current) snap() else tween(240),
        label = "sheetHeight",
    )
    val scroll = remember(height) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && fraction < 0.96f) {
                    expanded = true
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity =
                if (available.y < 0 && fraction < 0.96f) Velocity(0f, available.y) else Velocity.Zero
        }
    }
    val headerDrag = Modifier.pointerInput(density) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (expanded) return@awaitEachGesture
            while (true) {
                val move = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!move.pressed || move.position.y - down.position.y > viewConfiguration.touchSlop) break
                if (down.position.y - move.position.y > viewConfiguration.touchSlop) {
                    expanded = true
                    break
                }
            }
        }
    }
    PageSheet(show, title, true, onDismissRequest, onDismissFinished, headerDrag, start, end, fullWidth = true) {
        val bodyHeight = (height * fraction - header).coerceAtLeast(120.dp)
        content(Modifier.height(bodyHeight).nestedScroll(scroll), expanded || height < 500.dp)
    }
}
