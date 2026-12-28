package top.mccampfire.app.feature.forum

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.friends.RichBlock
import top.mccampfire.app.friends.RichColor
import top.mccampfire.app.friends.RichMark
import top.mccampfire.app.friends.RichText

/** Color of marked text. */
internal val RichColor.color: Color
    get() = when (this) {
        RichColor.Red -> Color(0xFFE5484D)
        RichColor.Orange -> Color(0xFFE8730C)
        RichColor.Green -> Color(0xFF2E9E5B)
        RichColor.Blue -> Color(0xFF2F7CF6)
        RichColor.Purple -> Color(0xFF9A6AEB)
    }

internal val HeadingStyle = SpanStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
internal val CodeStyle = SpanStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace)

internal fun RichMark.span() = SpanStyle(
    color = color?.color ?: Color.Unspecified,
    fontWeight = if (bold) FontWeight.Bold else null,
    textDecoration = if (strike) TextDecoration.LineThrough else null,
)

/** The characters from [start] to [end] with their marks. */
private fun RichText.part(start: Int, end: Int): AnnotatedString = buildAnnotatedString {
    append(text.substring(start, end))
    runs(start, end).forEach { addStyle(it.mark.span(), it.start - start, it.end - start) }
}

/** The formatted text of a post. */
@Composable
internal fun RichBody(body: RichText, modifier: Modifier = Modifier) {
    val colors = ZeroTheme.colors
    val plain = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, color = colors.content)
    val groups = remember(body) {
        body.lines.fold(mutableListOf<MutableList<RichText.Line>>()) { all, line ->
            if (all.lastOrNull()?.last()?.block == line.block) all.last() += line else all += mutableListOf(line)
            all
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEach { lines ->
            val start = lines.first().start
            val end = lines.last().end
            when (lines.first().block) {
                RichBlock.Text -> BasicText(remember(body, start, end) { body.part(start, end) }, style = plain)
                RichBlock.Heading -> BasicText(
                    text = remember(body, start, end) { body.part(start, end) },
                    style = plain.copy(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(top = 4.dp),
                )
                RichBlock.List -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lines.forEach { line ->
                        BasicText(
                            text = remember(body, line) { body.part(line.start, line.end) },
                            style = plain,
                            modifier = Modifier
                                .drawBehind { drawCircle(colors.contentMuted, 2.5.dp.toPx(), Offset(6.dp.toPx(), 12.sp.toPx())) }
                                .padding(start = 18.dp),
                        )
                    }
                }
                RichBlock.Quote -> BasicText(
                    text = remember(body, start, end) { body.part(start, end) },
                    style = plain.copy(color = colors.contentMuted),
                    modifier = Modifier
                        .drawBehind {
                            drawRoundRect(colors.outline, Offset(0f, 2.dp.toPx()), Size(3.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(2.dp.toPx()))
                        }
                        .padding(start = 14.dp),
                )
                RichBlock.Code -> BasicText(
                    text = body.text.substring(start, end),
                    style = plain.copy(fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace),
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.content.copy(alpha = 0.06f))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}
