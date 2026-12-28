package top.mccampfire.app.ui.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.Capsule
import com.zeroui.kit.components.BackButton
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.LocalPageBackground
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.Pop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward

private val BarHeight = 56.dp
private val ButtonSize = 44.dp
private val SideMargin = 16.dp
private val LargeTitleHeight = 50.dp

/** Extra margin of a title at the start of the bar. */
private val StartInset = 4.dp

/** Scroll distance over which the line of the bar appears. */
private val EdgeDistance = 14.dp

/** Distance the content of a page is scrolled under its top bar. */
@Stable
class GlassScroll internal constructor(initial: Float) {
    var offset by mutableFloatStateOf(initial)
        private set

    /** Changes the offset step by step. */
    internal suspend fun glideTo(target: Float, still: Boolean) {
        if (offset == target) return
        animate(offset, target, animationSpec = if (still) snap() else tween(240, easing = FastOutSlowInEasing)) { value, _ -> offset = value }
    }

    /** Follows the vertical scrolling of the content. */
    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            offset = if (available.y > 0.5f) 0f else (offset - consumed.y).coerceAtLeast(0f)
            return Offset.Zero
        }
    }

    internal companion object {
        val Saver = Saver<GlassScroll, Float>({ it.offset }, { GlassScroll(it) })
    }
}

@Composable
fun rememberGlassScroll(vararg keys: Any?): GlassScroll = rememberSaveable(*keys, saver = GlassScroll.Saver) { GlassScroll(0f) }

/**
 * Keeps [scroll] right when code, not a finger, scrolls [list] to its top or away from it.
 *
 * @param snaps Settles [list] with its large title fully shown or fully tucked away when scrolling stops.
 */
@Composable
fun FollowList(scroll: GlassScroll, list: LazyListState, snaps: Boolean = false) {
    val still = LocalReducedMotion.current
    val title = with(LocalDensity.current) { LargeTitleHeight.toPx() }
    val reach = title * 2
    LaunchedEffect(scroll, list, reach, still) {
        snapshotFlow { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }.collectLatest { top ->
            if (top) scroll.glideTo(0f, still) else if (scroll.offset == 0f) scroll.glideTo(reach, still)
        }
    }
    if (snaps) {
        LaunchedEffect(scroll, list, title, still) {
            // Not collectLatest: the settling scroll itself flips isScrollInProgress and must not cancel itself.
            snapshotFlow { list.isScrollInProgress }.collect { moving ->
                if (moving || list.firstVisibleItemIndex != 0) return@collect
                val shown = list.firstVisibleItemScrollOffset.toFloat()
                if (shown <= 0f || shown >= title) return@collect
                val target = if (shown < title / 2) 0f else title
                try {
                    // Code scrolls the list without nested scrolling, so the bar is moved along with it.
                    coroutineScope {
                        launch { scroll.glideTo(target, still) }
                        if (still) list.scrollBy(target - shown) else list.animateScrollBy(target - shown, tween(240, easing = FastOutSlowInEasing))
                    }
                    if (list.firstVisibleItemIndex == 0) scroll.glideTo(list.firstVisibleItemScrollOffset.toFloat(), true)
                } catch (stopped: CancellationException) {
                    // A finger took over the list; its own scrolling moves the bar from here.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }
}

/** True inside the button groups of a [GlassTopBar]. */
private val LocalGlassBar = staticCompositionLocalOf { false }

/**
 * Top bar with a title and round glass buttons. Content scrolled under it is blurred evenly, and a
 * line marks the bottom of the bar.
 *
 * @param plain True on a page with the background of plain rows.
 * @param large Shows the title in large type below the bar until the page scrolls.
 * @param leads Places the title in bold type at the start of the bar instead of the middle.
 * @param mark Picture in front of a title at the start of the bar.
 * @param bottom Content pinned under the title.
 */
@Composable
fun GlassTopBar(
    title: String,
    scroll: GlassScroll,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    plain: Boolean = false,
    subtitle: String = "",
    large: Boolean = false,
    leads: Boolean = false,
    mark: @Composable () -> Unit = {},
    onTap: (() -> Unit)? = null,
    leading: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    bottom: @Composable () -> Unit = {},
) {
    val colors = glassColors()
    val tint = (if (plain) colors.plain else ZeroTheme.colors.page).copy(alpha = if (colors.dark) 0.74f else 0.8f)
    val pictured = LocalPageBackground.current != null
    val still = LocalReducedMotion.current
    val centered = animateFloatAsState(if (leads) 0f else 1f, if (still) snap() else spring(dampingRatio = 0.9f, stiffness = 420f), label = "titlePlace")
    val tap by rememberUpdatedState(onTap)
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Column(modifier.fillMaxWidth()) {
        Box {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = if (pictured) edge(scroll) else 1f }
                    .drawPlainBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            vibrancy()
                            blur(24.dp.toPx())
                        },
                        onDrawSurface = { drawRect(tint) },
                    )
                    .drawBehind { drawRect(colors.separator, Offset(0f, size.height - 1f), Size(size.width, 1f), alpha = if (pictured) 1f else edge(scroll)) },
            )
            Column(
                Modifier
                    .then(if (onTap != null) Modifier.pointerInput(Unit) { detectTapGestures { tap?.invoke() } } else Modifier)
                    .windowInsetsPadding(insets),
            ) {
                BarRow(
                    modifier = Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = SideMargin),
                    centered = { centered.value },
                    leading = { GlassBarGroup(backdrop, leading) },
                    title = {
                        Column(
                            modifier = Modifier.graphicsLayer {
                                val reach = LargeTitleHeight.toPx()
                                alpha = if (large) ((scroll.offset - reach * 0.45f) / (reach * 0.35f)).coerceIn(0f, 1f) else 1f
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AnimatedContent(
                                targetState = title to leads,
                                transitionSpec = {
                                    if (still) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) using SizeTransform(clip = false)
                                    }
                                },
                                contentAlignment = Alignment.Center,
                                label = "title",
                            ) { (text, first) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (first) mark()
                                    Text(
                                        text = text,
                                        fontSize = if (first) 25.sp else 17.sp,
                                        fontWeight = if (first) FontWeight.Bold else FontWeight.SemiBold,
                                        color = ZeroTheme.colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = if (large) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() },
                                    )
                                }
                            }
                            val line = rememberLastNonNull(subtitle.takeIf { it.isNotEmpty() })
                            Reveal(subtitle.isNotEmpty()) {
                                FadingText(line.orEmpty(), alignment = Alignment.Center) {
                                    Text(text = it, fontSize = 12.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    },
                    actions = { GlassBarGroup(backdrop, actions) },
                )
                bottom()
            }
        }
        if (large) {
            Box(Modifier.fillMaxWidth().height(LargeTitleHeight).clipToBounds(), contentAlignment = Alignment.CenterStart) {
                Text(
                    text = title,
                    fontSize = 32.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = ZeroTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .graphicsLayer {
                            // Fades as it slides under the bar, before the small title appears in it.
                            val reach = LargeTitleHeight.toPx()
                            translationY = -scroll.offset
                            alpha = 1f - ((scroll.offset - reach * 0.2f) / (reach * 0.4f)).coerceIn(0f, 1f)
                        }
                        .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 20.dp)
                        .semantics { heading() },
                )
            }
        }
    }
}

/** From 0 on an unscrolled page to 1. */
private fun Density.edge(scroll: GlassScroll): Float = (scroll.offset / EdgeDistance.toPx()).coerceIn(0f, 1f)

/**
 * Places the title in the bar, always clear of the buttons.
 *
 * @param centered From 0 for a title at the start to 1 for one in the middle.
 */
@Composable
private fun BarRow(modifier: Modifier, centered: () -> Float, leading: @Composable () -> Unit, title: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Layout(
        modifier = modifier,
        content = {
            Box { leading() }
            Box { actions() }
            Box { title() }
        },
    ) { parts, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val start = parts[0].measure(loose)
        val end = parts[1].measure(loose)
        val gap = 10.dp.roundToPx()
        val width = constraints.maxWidth
        val between = (width - start.width - end.width - gap * 2).coerceAtLeast(0)
        val text = parts[2].measure(loose.copy(maxWidth = between))
        val height = constraints.maxHeight
        layout(width, height) {
            start.placeRelative(0, (height - start.height) / 2)
            end.placeRelative(width - end.width, (height - end.height) / 2)
            val lowest = start.width + gap
            val highest = (width - end.width - gap - text.width).coerceAtLeast(lowest)
            val first = StartInset.roundToPx()
            val middle = ((width - text.width) / 2).coerceIn(lowest, highest)
            text.placeRelative((first + (middle - first) * centered()).roundToInt(), (height - text.height) / 2)
        }
    }
}

/** Glass capsule behind the buttons at one end of a top bar; the buttons may reach past its edge. It leaves when [content] becomes null. */
@Composable
private fun GlassBarGroup(backdrop: Backdrop, content: (@Composable RowScope.() -> Unit)?) {
    val colors = glassColors()
    val shape = remember { Capsule() }
    val shown = rememberLastNonNull(content)
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        visible = content != null,
        enter = if (still) EnterTransition.None else fadeIn(tween(200)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = 420f), initialScale = 0.6f),
        exit = if (still) ExitTransition.None else fadeOut(tween(140)) + scaleOut(tween(180), targetScale = 0.6f),
    ) {
        CompositionLocalProvider(LocalGlassBar provides true) {
            Box {
                Box(Modifier.matchParentSize().glassSurface(backdrop, shape, colors, LocalLiquidIntensity.current, blurRadius = 6.dp, depth = 8.dp))
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { shown?.invoke(this) }
            }
        }
    }
}

/** Grows and brightens while pressed. */
@Composable
internal fun Modifier.glassPress(source: InteractionSource, grow: Float = 1.14f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val ink = ZeroTheme.colors.content
    val press by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 420f), label = "glassPress")
    return graphicsLayer {
        val scale = if (reduced) 1f else 1f + (grow - 1f) * press
        scaleX = scale
        scaleY = scale
    }.drawBehind { drawCircle(ink.copy(alpha = 0.07f * press.coerceIn(0f, 1f))) }
}

/** Icon button of a top bar: a round glass button in a [GlassTopBar], a regular icon button elsewhere. */
@Composable
fun BarIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!LocalGlassBar.current) {
        IconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
        return
    }
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(ButtonSize)
            .glassPress(source)
            .clip(CircleShape)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * Button with a word for the main action of a page.
 *
 * @param ready Fills the button with the accent color; it stays usable without it.
 * @param busy Shows a progress ring in place of the word.
 */
@Composable
fun BarAction(text: String, onClick: () -> Unit, ready: Boolean, busy: Boolean) {
    val colors = ZeroTheme.colors
    val still = LocalReducedMotion.current
    val fill by animateColorAsState(if (ready) colors.accent else colors.content.copy(alpha = 0.08f), if (still) snap() else tween(200), label = "fill")
    val ink by animateColorAsState(if (ready) colors.onAccent else colors.contentMuted, if (still) snap() else tween(200), label = "ink")
    val source = remember { MutableInteractionSource() }
    val framed = LocalGlassBar.current
    Box(
        modifier = Modifier
            .padding(end = if (framed) 0.dp else 12.dp)
            .height(if (framed) ButtonSize else 36.dp)
            .glassPress(source, 1.06f)
            .clip(CircleShape)
            .background(fill)
            .clickable(source, indication = null, enabled = !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        val level by animateFloatAsState(if (busy) 0f else 1f, if (still) snap() else tween(180), label = "busy")
        FadingText(text, alignment = Alignment.Center) {
            Text(text = it, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, modifier = Modifier.graphicsLayer { alpha = level })
        }
        Pop(busy) { LoadingIndicator(Modifier.size(20.dp), color = ink) }
    }
}

/** Back button of a top bar; [closes] shows a cross. */
@Composable
fun BarBackButton(onClick: () -> Unit, closes: Boolean = false) {
    if (!LocalGlassBar.current) {
        BackButton(onClick)
        return
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BarIconButton(onClick) {
        if (closes) Icon(
            painter = painterResource(R.drawable.ic_cross),
            contentDescription = stringResource(R.string.close),
            tint = ZeroTheme.colors.content,
            modifier = Modifier.size(23.dp),
        ) else Icon(
            imageVector = MiuixIcons.Symbol.ChevronBackward.vector(),
            contentDescription = stringResource(R.string.back),
            tint = ZeroTheme.colors.content,
            modifier = Modifier.size(28.dp).graphicsLayer { if (rtl) scaleX = -1f },
        )
    }
}
