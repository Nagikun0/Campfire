package top.mccampfire.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import top.mccampfire.app.R

/** Width and height of the bar in texture pixels. */
private const val BarWidth = 182
private const val BarHeight = 5

/** Rows from the top of the control to the top of the bar, and in the whole control. */
private const val BarTop = 7
private const val Rows = BarTop + BarHeight

/** Rows of the digits 0 to 9 and the slash in the game font; the lowest bit is the left column. */
private val Glyphs = arrayOf(
    intArrayOf(14, 17, 25, 21, 19, 17, 14),
    intArrayOf(4, 6, 4, 4, 4, 4, 31),
    intArrayOf(14, 17, 16, 12, 2, 17, 31),
    intArrayOf(14, 17, 16, 12, 16, 17, 14),
    intArrayOf(24, 20, 18, 17, 31, 16, 16),
    intArrayOf(31, 1, 15, 16, 16, 17, 14),
    intArrayOf(12, 2, 1, 15, 17, 17, 14),
    intArrayOf(31, 17, 16, 8, 4, 4, 4),
    intArrayOf(14, 17, 17, 14, 17, 17, 14),
    intArrayOf(14, 17, 17, 30, 16, 8, 6),
    intArrayOf(16, 8, 8, 4, 2, 2, 1),
)

/** The Minecraft experience bar: progress within the level, with [amount] in digits above it. */
@Composable
internal fun ExperienceBar(fraction: Float, amount: String, description: String, modifier: Modifier = Modifier) {
    val progress = fraction.coerceIn(0f, 1f)
    val amountColor = colorResource(R.color.experience_amount)
    val track = ImageBitmap.imageResource(R.drawable.experience_bar_background)
    val fill = ImageBitmap.imageResource(R.drawable.experience_bar_progress)
    Canvas(
        modifier
            .semantics { contentDescription = description }
            .progressSemantics(progress)
            .layout { measurable, constraints ->
                // A texture pixel covers a whole number of screen pixels; the bar may reach a little past the width.
                val scale = ((constraints.maxWidth + 12.dp.roundToPx()) / BarWidth).coerceIn(1, 3.dp.roundToPx())
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, Rows * scale))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
    ) {
        val scale = size.height.toInt() / Rows
        val left = (size.width.toInt() - BarWidth * scale) / 2
        sprite(track, BarWidth, left, scale)
        val filled = (progress * (BarWidth + 1)).toInt().coerceAtMost(BarWidth)
        if (filled > 0) sprite(fill, filled, left, scale)
        if (amount.isNotEmpty()) {
            val x = (BarWidth - amount.length * 6) / 2
            text(amount, left, scale, x + 1, 1, Color.Black)
            text(amount, left, scale, x - 1, 1, Color.Black)
            text(amount, left, scale, x, 2, Color.Black)
            text(amount, left, scale, x, 0, Color.Black)
            text(amount, left, scale, x, 1, amountColor)
        }
    }
}

private fun DrawScope.sprite(image: ImageBitmap, width: Int, left: Int, scale: Int) = drawImage(
    image = image,
    srcSize = IntSize(width, BarHeight),
    dstOffset = IntOffset(left, BarTop * scale),
    dstSize = IntSize(width * scale, BarHeight * scale),
    filterQuality = FilterQuality.None,
)

private fun DrawScope.text(text: String, left: Int, scale: Int, x: Int, y: Int, color: Color) {
    for (i in text.indices) {
        val rows = Glyphs[if (text[i] == '/') 10 else text[i] - '0']
        for (row in rows.indices) for (column in 0 until 5) {
            if (rows[row] and (1 shl column) != 0) drawRect(
                color,
                Offset((left + (x + i * 6 + column) * scale).toFloat(), ((y + row) * scale).toFloat()),
                Size(scale.toFloat(), scale.toFloat()),
            )
        }
    }
}
