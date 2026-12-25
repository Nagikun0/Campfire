package top.mccampfire.app.feature.friends

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.zeroui.kit.components.Text
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.friends.StickerOffsets
import top.mccampfire.app.friends.StickerText
import top.mccampfire.app.friends.Stickers
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.min
import kotlin.math.roundToInt

private const val MaxLines = 5
private const val LineScale = 1.4f

/** Width of a sticker in the text, in em. */
private const val StickerScale = 1.4f
private const val StickerTag = "sticker"

/** Invisible full-width character that holds the place of a sticker. */
private const val StickerGlyph = "口"
private val StickerSpan = SpanStyle(color = Color.Transparent, textGeometricTransform = TextGeometricTransform(scaleX = StickerScale))

/**
 * Message input that shows the stickers of its text as pictures; [value] keeps their text form.
 * With [enterSends] the Enter key calls [onSend], and Shift+Enter starts a new line.
 */
@Suppress("DEPRECATION")
@Composable
internal fun StickerField(
    stickers: Stickers,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    hint: String,
    enterSends: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transformation = remember(stickers) { StickerTransformation(stickers::exists) }
    val names = remember(stickers, value.text) { stickers.split(value.text).mapNotNull { it.sticker }.distinct() }
    val images = remember(stickers) { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(stickers, names) {
        names.forEach { name -> if (name !in images) stickers.load(name)?.let { images[name] = it } }
    }

    val typed = remember { TypedBreak() }
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val offsets = remember(stickers, value.text) { StickerOffsets(StickerText.find(value.text, stickers::exists)) }
    KeepCursorVisible(scroll, cursor = offsets.toShown(value.selection.end)) { layout }

    val style = MiuixTheme.textStyles.main.copy(
        color = ZeroTheme.colors.content,
        lineHeight = LineScale.em,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    val maxHeight = with(LocalDensity.current) { (style.fontSize * (LineScale * MaxLines)).toDp() }

    BasicTextField(
        value = value,
        onValueChange = { next ->
            if (enterSends && !typed.withShift && next.isLineBreakAfter(value)) onSend() else onValueChange(next.snapped(value, stickers::exists))
        },
        modifier = modifier.onPreviewKeyEvent { event ->
            val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
            val send = enterSends && enter && !event.isShiftPressed
            typed.withShift = enter && event.isShiftPressed && event.type == KeyEventType.KeyDown
            if (send && event.type == KeyEventType.KeyDown) onSend()
            send
        },
        textStyle = style,
        keyboardOptions = if (enterSends) KeyboardOptions(imeAction = ImeAction.Send) else KeyboardOptions.Default,
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        visualTransformation = transformation,
        onTextLayout = { layout = it },
        cursorBrush = SolidColor(ZeroTheme.colors.accent),
        decorationBox = { innerTextField ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                if (value.text.isEmpty()) {
                    Text(
                        text = hint,
                        fontSize = style.fontSize,
                        color = ZeroTheme.colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight)
                        .verticalScroll(scroll)
                        .drawWithContent {
                            drawContent()
                            layout?.let { drawStickers(it) { name -> images[name] ?: stickers.cached(name) } }
                        },
                ) {
                    innerTextField()
                }
            }
        },
    )
}

/** Whether the line break being typed comes from Shift+Enter. */
private class TypedBreak {
    var withShift = false
}

/** Whether this value is [old] with one line break typed at the cursor. */
private fun TextFieldValue.isLineBreakAfter(old: TextFieldValue): Boolean {
    val cursor = selection.start
    return selection.collapsed && text.length == old.text.length + 1 && cursor > 0 && text[cursor - 1] == '\n' &&
        text.removeRange(cursor - 1, cursor) == old.text
}

/** Scrolls to the line of [cursor] when the cursor, the text or the size of the field changes. */
@Composable
private fun KeepCursorVisible(scroll: ScrollState, cursor: Int, layout: () -> TextLayoutResult?) {
    val currentCursor by rememberUpdatedState(cursor)
    LaunchedEffect(scroll) {
        snapshotFlow {
            layout()?.let { result ->
                val line = result.getLineForOffset(currentCursor.coerceIn(0, result.layoutInput.text.length))
                CursorLine(currentCursor, result.getLineTop(line), result.getLineBottom(line), scroll.viewportSize, scroll.maxValue)
            }
        }.collect { line ->
            if (line == null || line.viewport == 0) return@collect
            val position = scroll.value.toFloat()
            when {
                line.top < position -> scroll.dispatchRawDelta(line.top - position)
                line.bottom > position + line.viewport -> scroll.dispatchRawDelta(line.bottom - line.viewport - position)
            }
        }
    }
}

private data class CursorLine(val cursor: Int, val top: Float, val bottom: Float, val viewport: Int, val range: Int)

/** Draws the pictures over the places kept for them in [layout]. */
private fun DrawScope.drawStickers(layout: TextLayoutResult, image: (String) -> ImageBitmap?) {
    val text = layout.layoutInput.text
    for (place in text.getStringAnnotations(StickerTag, 0, text.length)) {
        val picture = image(place.item) ?: continue
        val box = layout.getBoundingBox(place.start)
        val side = (min(box.width, box.height) - 1.dp.toPx()).roundToInt()
        if (side <= 0) continue
        drawImage(
            image = picture,
            dstOffset = IntOffset((box.center.x - side / 2f).roundToInt(), (box.center.y - side / 2f).roundToInt()),
            dstSize = IntSize(side, side),
        )
    }
}

/** Replaces the text form of each sticker with one invisible character that carries its name. */
private class StickerTransformation(private val exists: (String) -> Boolean) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val ranges = StickerText.find(text.text, exists)
        if (ranges.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val offsets = StickerOffsets(ranges)
        val shown = buildAnnotatedString {
            var start = 0
            for (range in ranges) {
                append(text.subSequence(start, range.start))
                pushStringAnnotation(StickerTag, range.name)
                pushStyle(StickerSpan)
                append(StickerGlyph)
                pop()
                pop()
                start = range.end
            }
            append(text.subSequence(start, text.length))
        }
        return TransformedText(
            shown,
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int = offsets.toShown(offset)
                override fun transformedToOriginal(offset: Int): Int = offsets.toText(offset)
            },
        )
    }
}

/** This value with its cursor and selection moved out of the stickers; text being composed stays as it is. */
private fun TextFieldValue.snapped(old: TextFieldValue, exists: (String) -> Boolean): TextFieldValue {
    if (composition != null) return this
    val offsets = StickerOffsets(StickerText.find(text, exists))
    val moved = when {
        selection.collapsed -> TextRange(offsets.snapCursor(selection.start, old.selection.start))
        selection.reversed -> TextRange(offsets.endAround(selection.start), offsets.startAround(selection.end))
        else -> TextRange(offsets.startAround(selection.start), offsets.endAround(selection.end))
    }
    return if (moved == selection) this else copy(selection = moved)
}

/** Removes the whole sticker when its last character was deleted. */
internal fun removeSticker(old: TextFieldValue, next: TextFieldValue, exists: (String) -> Boolean): TextFieldValue {
    val cursor = next.selection.start
    val deleted = next.text.length == old.text.length - 1 && old.selection.collapsed && old.selection.start == cursor + 1
    if (!deleted) return next
    val length = StickerText.tokenBefore(old.text, cursor + 1, exists)
    if (length == 0) return next
    val start = cursor + 1 - length
    return TextFieldValue(old.text.removeRange(start, cursor + 1), TextRange(start))
}
