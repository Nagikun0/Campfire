package top.mccampfire.app.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.ZeroMotion
import com.zeroui.kit.motion.rememberLastNonNull
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope

private val RowSize = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, IntSize.VisibilityThreshold)
private val RowMove = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, IntOffset.VisibilityThreshold)
private val PopSpring = spring<Float>(0.6f, Spring.StiffnessMediumLow)
private const val StaggerMillis = 35L
private const val StaggerRows = 7

/** Part of a [FadeOver] that each of its two values takes. */
private const val FadePart = 0.6f

/** Whether the page around an element is on screen; animations that never end stand still while it is not. */
internal val LocalPageVisible = compositionLocalOf { true }

/** Longest time a page may take to move in. */
private const val EntranceMillis = 900L

/** Part of the way at which a page that moves in counts as arrived. */
private const val EntranceRest = 0.02f

/** Returns [value] as it was when the page was opened until the page has moved in, and the current one from then on. */
@Composable
internal fun <T> afterEntrance(value: T): T {
    val entrance = LocalNavTransitionScope.current
    val first = remember { value }
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(entrance) {
        repeat(2) { withFrameNanos { } }
        withTimeoutOrNull(EntranceMillis) {
            snapshotFlow { !entrance.isRunning || abs(entrance.relativeDepth) < EntranceRest }.first { it }
        }
        arrived = true
    }
    return if (arrived) value else first
}

/** Lets a list row fade out when removed and, with [slides], glide to its new place. */
@Composable
internal fun LazyItemScope.movingRow(slides: Boolean = true): Modifier =
    if (LocalReducedMotion.current) Modifier else Modifier.animateItem(fadeInSpec = null, placementSpec = RowMove.takeIf { slides }, fadeOutSpec = tween(140))

/** True for a moment after [rows] change; false while rows only change their height and when the first ones come in. */
@Composable
internal fun rememberSliding(rows: List<Any>): Boolean {
    val before = remember { arrayOf(emptyList<Any>()) }
    var sliding by remember(rows) { mutableStateOf(before[0].isNotEmpty().also { before[0] = rows }) }
    LaunchedEffect(rows) {
        delay(500)
        sliding = false
    }
    return sliding
}

/** Remembers which rows of [list] were shown. A row arrives once; [first] rows and rows met while scrolling are there at once. */
internal class Arrivals(private val list: LazyListState, first: Collection<Any> = emptyList()) {
    private val known = HashSet(first)
    private var last = 0L
    private var row = 0

    /** The delay of a new row, or null for one that was shown before. */
    fun delayOf(key: Any): Long? {
        if (!known.add(key) || Snapshot.withoutReadObservation { list.isScrollInProgress }) return null
        val now = System.currentTimeMillis()
        row = if (now - last < 80) row + 1 else 0
        last = now
        return row.coerceAtMost(StaggerRows) * StaggerMillis
    }
}

/** Fades a new row in while it rises, one row after the other. */
@Composable
internal fun Modifier.arriving(arrivals: Arrivals, key: Any): Modifier {
    val reduced = LocalReducedMotion.current
    val wait = remember(key) { arrivals.delayOf(key).takeUnless { reduced } } ?: return this
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        delay(wait)
        progress.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18.dp.toPx()
    }
}

/** Whether an element that comes and goes is shown, or null while there is nothing to draw. */
@Composable
private fun rememberPresence(visible: Boolean): MutableTransitionState<Boolean>? {
    val state = remember { MutableTransitionState(visible) }
    state.targetState = visible
    return state.takeIf { visible || it.currentState || !it.isIdle }
}

/** Shows [content] while [visible], like [Reveal]; costs nothing while hidden. */
@Composable
internal fun Unfold(visible: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val presence = rememberPresence(visible) ?: return
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visibleState = presence,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else expandVertically(RowSize, Alignment.Top) + fadeIn(tween(220, delayMillis = 60, easing = LinearOutSlowInEasing)),
        exit = if (reduced) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(RowSize, Alignment.Top),
        label = "unfold",
    ) { Column(content = content) }
}

private class RevealRow<T>(item: T, shown: Boolean) {
    var item by mutableStateOf(item)
    val state = MutableTransitionState(shown).apply { targetState = true }
}

/** The rows of [items] and those that are still leaving. */
@Composable
private fun <T> rememberRevealed(items: List<T>, keyOf: (T) -> Any): SnapshotStateList<RevealRow<T>> {
    val reduced = LocalReducedMotion.current
    val rows = remember { mutableStateListOf<RevealRow<T>>().apply { items.forEach { add(RevealRow(it, true)) } } }
    remember(items) {
        val old = rows.associateBy { keyOf(it.item) }
        val kept = items.mapTo(HashSet(), keyOf)
        val next = items.mapTo(mutableListOf()) { item ->
            old[keyOf(item)]?.also {
                it.item = item
                it.state.targetState = true
            } ?: RevealRow(item, reduced)
        }
        rows.forEachIndexed { index, row ->
            if (keyOf(row.item) !in kept && !reduced) {
                row.state.targetState = false
                val before = rows.subList(0, index).lastOrNull { it in next }
                next.add(if (before == null) 0 else next.indexOf(before) + 1, row)
            }
        }
        rows.clear()
        rows.addAll(next)
    }
    return rows
}

@Composable
private fun <T> Revealed(items: List<T>, keyOf: (T) -> Any, enter: EnterTransition, exit: ExitTransition, content: @Composable (T) -> Unit) {
    val rows = rememberRevealed(items, keyOf)
    rows.forEach { row ->
        key(keyOf(row.item)) {
            AnimatedVisibility(visibleState = row.state, enter = enter, exit = exit) { content(row.item) }
            if (row.state.isIdle && !row.state.currentState) LaunchedEffect(Unit) { rows.remove(row) }
        }
    }
}

/** Rows that grow in when added and collapse when removed. The first rows are there from the start. */
@Composable
internal fun <T> RevealRows(items: List<T>, keyOf: (T) -> Any, content: @Composable (T) -> Unit) = Revealed(
    items = items,
    keyOf = keyOf,
    enter = expandVertically(RowSize, Alignment.Top) + fadeIn(tween(240, delayMillis = 60)),
    exit = fadeOut(tween(130)) + shrinkVertically(RowSize, Alignment.Top),
    content = content,
)

/** Items side by side that pop in when added and close up when removed. The first ones are there from the start. */
@Composable
internal fun <T> RevealChips(items: List<T>, keyOf: (T) -> Any, content: @Composable (T) -> Unit) = Revealed(
    items = items,
    keyOf = keyOf,
    enter = expandHorizontally(RowSize, clip = false) + fadeIn(tween(140, delayMillis = 40)) + scaleIn(PopSpring, 0.4f),
    exit = fadeOut(tween(110)) + scaleOut(tween(150), 0.4f) + shrinkHorizontally(RowSize, clip = false),
    content = content,
)

/** The usual change of content, or an instant one with reduced motion. */
@Composable
internal fun change(transform: () -> ContentTransform = ZeroMotion::fadeThrough): ContentTransform =
    if (LocalReducedMotion.current) ContentTransform(EnterTransition.None, ExitTransition.None) else transform()

/**
 * Swaps [state] with a cross-fade while the size follows.
 *
 * @param keyOf States with the same key replace each other without a change.
 */
@Composable
internal fun <S> Swap(
    state: S,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.TopStart,
    keyOf: (S) -> Any? = { it },
    content: @Composable (S) -> Unit,
) {
    val transform = change { ZeroMotion.fadeThrough(clip = false) }
    AnimatedContent(state, modifier, transitionSpec = { transform }, contentAlignment = alignment, contentKey = keyOf, label = "swap") { content(it) }
}

@Composable
internal fun animatedColor(target: Color): State<Color> =
    animateColorAsState(target, if (LocalReducedMotion.current) snap() else tween(180), label = "color")

/** Shrinks a little while pressed. */
@Composable
internal fun Modifier.sinking(source: InteractionSource, depth: Float = 0.88f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !LocalReducedMotion.current) depth else 1f, spring(0.55f, Spring.StiffnessMedium), label = "press")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Bounces each time [on] becomes true. */
@Composable
internal fun Modifier.popping(on: Boolean): Modifier {
    val reduced = LocalReducedMotion.current
    val scale = remember { Animatable(1f) }
    var before by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on == before) return@LaunchedEffect
        before = on
        if (reduced) return@LaunchedEffect
        scale.animateTo(if (on) 0.6f else 0.82f, tween(70))
        scale.animateTo(1f, spring(if (on) 0.38f else 0.7f, Spring.StiffnessMediumLow))
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Shows [content] while [visible]: it pops in from a point and shrinks away. */
@Composable
internal fun Pop(visible: Boolean, modifier: Modifier = Modifier, origin: TransformOrigin = TransformOrigin.Center, content: @Composable () -> Unit) {
    val presence = rememberPresence(visible) ?: return
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visibleState = presence,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else fadeIn(tween(120)) + scaleIn(PopSpring, 0.3f, origin),
        exit = if (reduced) ExitTransition.None else fadeOut(tween(120)) + scaleOut(tween(150), 0.3f, origin),
        label = "pop",
    ) { content() }
}

/** Like [Pop], and the row around it makes room for the content and closes up after it. */
@Composable
internal fun RowScope.PopIn(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val presence = rememberPresence(visible) ?: return
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visibleState = presence,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else expandHorizontally(RowSize, clip = false) + fadeIn(tween(160, 40)) + scaleIn(PopSpring, 0.4f),
        exit = if (reduced) ExitTransition.None else fadeOut(tween(110)) + scaleOut(tween(150), 0.4f) + shrinkHorizontally(RowSize, clip = false),
        label = "popIn",
    ) { content() }
}

/** Shows [value] as it is until it first changes, then lets [change] animate from the first value to the current one. */
@Composable
internal fun <S> UntilChanged(
    value: S,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.TopStart,
    content: @Composable (S) -> Unit,
    change: @Composable (Transition<S>) -> Unit,
) {
    val state = remember { MutableTransitionState(value) }
    var changed by remember { mutableStateOf(false) }
    if (value != state.targetState) {
        state.targetState = value
        changed = true
    }
    if (changed) change(rememberTransition(state, "change")) else Box(modifier, alignment, propagateMinConstraints = true) { content(value) }
}

/** Rolls to a new [text], upwards for a larger number and downwards for a smaller one. */
@Composable
internal fun RollingText(text: String, modifier: Modifier = Modifier, alignment: Alignment = Alignment.CenterStart, content: @Composable (String) -> Unit) {
    val reduced = LocalReducedMotion.current
    UntilChanged(text, modifier, alignment, content) { change ->
        change.AnimatedContent(
            modifier = modifier,
            transitionSpec = {
                if (reduced) {
                    ContentTransform(EnterTransition.None, ExitTransition.None)
                } else {
                    val way = if ((targetState.leadingNumber() ?: 0) < (initialState.leadingNumber() ?: 0)) -1 else 1
                    ContentTransform(
                        fadeIn(tween(200, 50)) + slideInVertically(tween(260, 30)) { way * it / 2 },
                        fadeOut(tween(120)) + slideOutVertically(tween(220)) { -way * it / 2 },
                        sizeTransform = SizeTransform(clip = false),
                    )
                }
            },
            contentAlignment = alignment,
        ) { content(it) }
    }
}

private fun String.leadingNumber(): Int? = takeWhile(Char::isDigit).toIntOrNull()

/** Text that cross-fades when it changes. */
@Composable
internal fun FadingText(text: String, modifier: Modifier = Modifier, alignment: Alignment = Alignment.TopStart, content: @Composable (String) -> Unit) {
    val transform = change(ZeroMotion::crossFade)
    UntilChanged(text, modifier, alignment, content) { change ->
        change.AnimatedContent(modifier, transitionSpec = { transform }, contentAlignment = alignment) { content(it) }
    }
}

/** Banner that cross-fades when its text or tone changes, and follows the height of the new text. */
@Composable
internal fun FadingBanner(
    text: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    compact: Boolean = false,
    textAlign: TextAlign? = null,
) {
    val transform = change(ZeroMotion::crossFade)
    AnimatedContent(text to danger, transitionSpec = { transform }, label = "banner") { (words, alarming) ->
        AccentBanner(text = words, modifier = modifier, compact = compact, textAlign = textAlign, danger = alarming)
    }
}

/** Banner that grows in with [text], cross-fades to another text and collapses when it is null. */
@Composable
internal fun RevealBanner(
    text: String?,
    modifier: Modifier = Modifier,
    danger: Boolean = true,
    compact: Boolean = false,
    textAlign: TextAlign? = null,
) {
    val shown = rememberLastNonNull(text?.let { it to danger })
    Reveal(text != null) {
        shown?.let { (words, alarming) -> FadingBanner(words, modifier, alarming, compact, textAlign) }
    }
}

/**
 * Fades a new [value] in over the one before it.
 *
 * @param keyOf Values with the same key replace each other without a fade.
 */
@Composable
internal fun <T> FadeOver(value: T, modifier: Modifier = Modifier, keyOf: (T) -> Any? = { it }, content: @Composable (T) -> Unit) {
    val reduced = LocalReducedMotion.current
    val key = keyOf(value)
    var under by remember { mutableStateOf(value) }
    var rising by remember { mutableStateOf(key) }
    val level = remember { Animatable(1f) }
    val latest by rememberUpdatedState(value)
    val settled = keyOf(under) == key
    if (settled && under != value) under = value
    if (settled && rising != key) rising = key
    if (!settled) LaunchedEffect(key) {
        if (!reduced) {
            level.snapTo(0f)
            rising = key
            level.animateTo(1f, tween(280, easing = LinearEasing))
        }
        under = latest
    }
    val moving = !settled && !reduced
    Box(modifier, propagateMinConstraints = true) {
        if (moving) {
            val below = Modifier.graphicsLayer { alpha = if (rising == key) ((1f - level.value) / FadePart).coerceAtMost(1f) else 1f }
            Box(below, propagateMinConstraints = true) { content(under) }
        }
        val above = if (!moving) Modifier else Modifier.graphicsLayer {
            alpha = if (rising == key) (level.value / FadePart).coerceAtMost(1f) else 0f
        }
        Box(above, propagateMinConstraints = true) { content(value) }
    }
}

/** A [TextButton] that fades to its next label, look and state. */
@Composable
internal fun FadingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: ButtonVariant = ButtonVariant.Secondary,
    minWidth: Dp = ButtonDefaults.MinWidth,
) {
    FadeOver(Triple(text, enabled, variant), modifier) { (label, usable, look) ->
        TextButton(text = label, onClick = onClick, enabled = usable, variant = look, minWidth = minWidth)
    }
}

/** Fades the element in when it is first shown and [active]. */
@Composable
internal fun Modifier.fadingIn(active: Boolean): Modifier {
    val reduced = LocalReducedMotion.current
    val fades = remember { active && !reduced }
    if (!fades) return this
    val level = remember { Animatable(0f) }
    LaunchedEffect(level) { level.animateTo(1f, tween(180)) }
    return graphicsLayer { alpha = level.value }
}

/** Grows the element from a point when it is first shown, [delayMillis] later than the page around it. */
@Composable
internal fun Modifier.poppingIn(delayMillis: Long = 0): Modifier {
    val reduced = LocalReducedMotion.current
    val level = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(level) {
        if (level.value < 1f) {
            delay(delayMillis)
            level.animateTo(1f, PopSpring)
        }
    }
    return graphicsLayer {
        scaleX = level.value
        scaleY = level.value
        alpha = (level.value * 2f).coerceIn(0f, 1f)
    }
}
