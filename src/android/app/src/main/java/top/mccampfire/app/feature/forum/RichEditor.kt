package top.mccampfire.app.feature.forum

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.zeroui.kit.components.Icon
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.RichBlock
import top.mccampfire.app.friends.RichColor
import top.mccampfire.app.friends.RichMark
import top.mccampfire.app.friends.RichText
import top.mccampfire.app.ui.glass.DockTool
import top.mccampfire.app.ui.glass.ToolDock
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.change
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.app.ui.wavyUnderline
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Photos

/** Cursor and chosen format of an editor. */
@Stable
internal class RichEditorState {
    val focus = FocusRequester()
    var field by mutableStateOf(TextFieldValue())

    /** Format for the next characters; null continues the format at the cursor. */
    var next by mutableStateOf<RichMark?>(null)

    /** The lines whose block was just chosen, as positions in the text, and how far it has appeared. */
    var chosen by mutableStateOf(TextRange.Zero)
    val appear = Animatable(1f)

    /** The selection within a text of [length] characters. */
    fun selection(length: Int): TextRange = TextRange(field.selection.min.coerceAtMost(length), field.selection.max.coerceAtMost(length))
}

/** Editor that shows the format of [body] while it is written, with [marked] parts underlined in red. [covered] is the height hidden at the bottom of the page. */
@Composable
internal fun RichEditor(
    state: RichEditorState,
    body: RichText,
    limit: Int,
    enabled: Boolean,
    hint: String,
    covered: Int,
    onChange: (RichText) -> Unit,
    modifier: Modifier = Modifier,
    marked: List<IntRange> = emptyList(),
) {
    val colors = ZeroTheme.colors
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val place = remember { BringIntoViewRequester() }
    val shown = remember(body, colors) { body.shown(colors.contentMuted) }
    val value = state.field.copy(
        annotatedString = shown,
        selection = TextRange(state.field.selection.start.coerceAtMost(shown.length), state.field.selection.end.coerceAtMost(shown.length)),
    )
    LaunchedEffect(value.selection, layout, covered) {
        val now = layout ?: return@LaunchedEffect
        val at = value.selection.end
        if (state.field.text.isNotEmpty() && at <= now.layoutInput.text.length) {
            val cursor = now.getCursorRect(at)
            place.bringIntoView(cursor.copy(bottom = cursor.bottom + covered))
        }
    }
    BasicTextField(
        value = value,
        onValueChange = { typed ->
            if (typed.text == body.text) {
                if (typed.selection != value.selection) state.next = null
                state.field = typed
            } else {
                val (result, cursor) = body.edited(typed.text, typed.selection.end, state.next, limit)
                state.field = if (result.text == typed.text) typed else TextFieldValue(result.text, TextRange(cursor))
                state.next = null
                onChange(result)
            }
        },
        enabled = enabled,
        textStyle = fieldStyle(17.sp, 28.sp, colors.content),
        cursorBrush = SolidColor(colors.accent),
        onTextLayout = { layout = it },
        modifier = modifier.focusRequester(state.focus),
        decorationBox = { inner ->
            Box(
                Modifier
                    .bringIntoViewRequester(place)
                    .drawBehind { layout?.let { drawBlocks(it, body, state, colors.contentMuted, colors.outline, colors.content.copy(alpha = 0.06f)) } }
                    .wavyUnderline(marked) { layout },
            ) {
                if (body.text.isEmpty()) BasicText(hint, style = fieldStyle(17.sp, 28.sp, colors.contentMuted.copy(alpha = 0.7f)))
                inner()
            }
        },
    )
}

/** Style of a text field; every line has the height [line]. */
internal fun fieldStyle(size: TextUnit, line: TextUnit, color: Color, weight: FontWeight = FontWeight.Normal): TextStyle =
    TextStyle(color = color, fontSize = size, fontWeight = weight, lineHeight = line, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

/** The text with all its styles. */
private fun RichText.shown(muted: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    lines.forEach { line ->
        val block = when (line.block) {
            RichBlock.Heading -> HeadingStyle
            RichBlock.Quote -> SpanStyle(color = muted)
            RichBlock.Code -> CodeStyle
            else -> null
        }
        if (block != null) addStyle(block, line.start, line.end)
        if (line.block != RichBlock.Code) runs(line.start, line.end).forEach { addStyle(it.mark.span(), it.start, it.end) }
    }
}

/** Draws the bullets, bars and code backgrounds in the margin left of the text and behind it. */
private fun DrawScope.drawBlocks(layout: TextLayoutResult, body: RichText, state: RichEditorState, bullet: Color, bar: Color, code: Color) {
    if (layout.layoutInput.text.length != body.text.length) return
    val lines = body.lines
    var index = 0
    while (index < lines.size) {
        val first = lines[index]
        while (first.block != RichBlock.List && index + 1 < lines.size && lines[index + 1].block == first.block) index++
        val row = layout.getLineForOffset(first.start)
        val top = layout.getLineTop(row)
        val bottom = layout.getLineBottom(layout.getLineForOffset(lines[index].end))
        val shown = if (first.start <= state.chosen.max && lines[index].end >= state.chosen.min) state.appear.value else 1f
        when (first.block) {
            RichBlock.List -> drawCircle(bullet, 2.5.dp.toPx() * shown, Offset(-9.dp.toPx(), (top + layout.getLineBottom(row)) / 2))
            RichBlock.Quote -> drawRoundRect(bar, Offset(-10.dp.toPx(), top + 2.dp.toPx()), Size(3.dp.toPx(), (bottom - top - 4.dp.toPx()) * shown), CornerRadius(2.dp.toPx()))
            RichBlock.Code -> drawRoundRect(code, Offset(-10.dp.toPx(), top), Size(size.width + 20.dp.toPx(), bottom - top), CornerRadius(10.dp.toPx()), alpha = shown)
            else -> Unit
        }
        index++
    }
}

/** Floating bar with the formats for the selection or the next characters; choosing a color turns it into a palette. */
@Composable
internal fun RichDock(
    panel: PanelBackdrop,
    page: LayerBackdrop?,
    state: RichEditorState,
    body: RichText,
    enabled: Boolean,
    attached: Boolean,
    onAttach: (() -> Unit)?,
    onPhoto: () -> Unit,
    canAddPhoto: Boolean,
    onChange: (RichText) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    val selection = state.selection(body.text.length)
    val mark = state.next ?: body.markOf(selection.min, selection.max)
    val block = body.blockOf(selection.min, selection.max)
    val marks = enabled && block != RichBlock.Code

    fun apply(change: (RichMark) -> RichMark) {
        if (selection.collapsed) state.next = change(mark) else onChange(body.marked(selection.min, selection.max, change))
        state.focus.requestFocus()
    }

    fun apply(target: RichBlock) {
        state.chosen = selection
        scope.launch {
            if (reduced) return@launch
            state.appear.snapTo(0f)
            state.appear.animateTo(1f, spring(0.7f, Spring.StiffnessMediumLow))
        }
        onChange(body.toggled(selection.min, selection.max, target))
        state.focus.requestFocus()
    }

    BackHandler(enabled = picking) { picking = false }

    val tools = buildList {
        fun format(key: String, icon: Int, label: String, active: Boolean, usable: Boolean, onClick: () -> Unit) = add(
            DockTool(key, label, visible = !picking, enabled = usable, active = active, onClick = onClick) { ToolGlyph(icon, active) },
        )
        format("heading", R.drawable.ic_rich_heading, stringResource(R.string.forum_rich_heading), block == RichBlock.Heading, enabled) { apply(RichBlock.Heading) }
        format("bold", R.drawable.ic_rich_bold, stringResource(R.string.forum_rich_bold), mark.bold, marks) { apply { it.copy(bold = !mark.bold) } }
        format("strike", R.drawable.ic_rich_strike, stringResource(R.string.forum_rich_strike), mark.strike, marks) { apply { it.copy(strike = !mark.strike) } }
        val color = mark.color?.color ?: Color.Unspecified
        add(
            DockTool("color", stringResource(R.string.forum_rich_color), !picking, marks, mark.color != null, Role.Button, color, { picking = true }) {
                ToolGlyph(R.drawable.ic_rich_color, mark.color != null, color)
            },
        )
        format("list", R.drawable.ic_rich_list, stringResource(R.string.forum_rich_list), block == RichBlock.List, enabled) { apply(RichBlock.List) }
        format("quote", R.drawable.ic_rich_quote, stringResource(R.string.forum_rich_quote), block == RichBlock.Quote, enabled) { apply(RichBlock.Quote) }
        format("code", R.drawable.ic_rich_code, stringResource(R.string.forum_rich_code), block == RichBlock.Code, enabled) { apply(RichBlock.Code) }
        add(
            DockTool("photo", stringResource(R.string.social_pictures), visible = true, enabled = enabled && canAddPhoto, role = Role.Button, onClick = {
                picking = false
                onPhoto()
            }) {
                Icon(MiuixIcons.Symbol.Photos.vector(), contentDescription = null, tint = ZeroTheme.colors.content, modifier = Modifier.size(24.dp))
            },
        )
        if (onAttach != null) {
            add(
                DockTool("group", stringResource(R.string.forum_group), !picking, enabled, attached, Role.Button, onClick = onAttach) {
                    ToolGlyph(R.drawable.ic_rich_group, attached)
                },
            )
        }
        add(
            DockTool("back", stringResource(R.string.back), picking, role = Role.Button, onClick = { picking = false }) {
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                Icon(MiuixIcons.Symbol.ChevronBackward.vector(), contentDescription = null, tint = ZeroTheme.colors.content, modifier = Modifier.size(24.dp).graphicsLayer { if (rtl) scaleX = -1f })
            },
        )
        (listOf<RichColor?>(null) + RichColor.entries).forEach { entry ->
            add(
                DockTool("color-$entry", stringResource(colorName(entry)), picking, enabled, role = Role.RadioButton, onClick = {
                    picking = false
                    apply { it.copy(color = entry) }
                }) { Swatch(entry, selected = mark.color == entry) },
            )
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CountHint(body.text.length, ForumPost.BodyLimit, Modifier.padding(bottom = 6.dp))
        ToolDock(tools, slots = if (onAttach == null) 8 else 9, panel = panel, page = page)
    }
}

/** Icon of a format in the color of its state. */
@Composable
private fun ToolGlyph(icon: Int, active: Boolean, color: Color = Color.Unspecified) {
    val on = if (color == Color.Unspecified) ZeroTheme.colors.accent else color
    val tint by animatedColor(if (active) on else ZeroTheme.colors.content)
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.popping(active).size(24.dp))
}

private fun colorName(color: RichColor?): Int = when (color) {
    null -> R.string.forum_rich_color_default
    RichColor.Red -> R.string.forum_rich_color_red
    RichColor.Orange -> R.string.forum_rich_color_orange
    RichColor.Green -> R.string.forum_rich_color_green
    RichColor.Blue -> R.string.forum_rich_color_blue
    RichColor.Purple -> R.string.forum_rich_color_purple
}

/** One color to choose; null is the default one. */
@Composable
private fun Swatch(color: RichColor?, selected: Boolean) {
    val tone = color?.color ?: ZeroTheme.colors.content
    val ring by animateFloatAsState(if (selected) 1f else 0f, spring(0.6f, Spring.StiffnessMediumLow), label = "ring")
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .graphicsLayer {
                    alpha = ring.coerceIn(0f, 1f)
                    scaleX = 0.7f + 0.3f * ring
                    scaleY = scaleX
                }
                .size(34.dp)
                .border(2.dp, tone, CircleShape),
        )
        Box(Modifier.size(24.dp).background(tone, CircleShape))
    }
}
