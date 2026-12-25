package top.mccampfire.app.ui.glass

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.theme.ZeroTheme

/** Side margin of plain rows. */
val PlainMargin = 20.dp

/** Draws the line under a plain row, [start] away from the leading edge. */
@Composable
fun Modifier.plainSeparator(start: Dp = PlainMargin): Modifier {
    val color = glassColors().separator
    return drawBehind {
        val from = start.toPx()
        val to = PlainMargin.toPx()
        val left = if (layoutDirection == LayoutDirection.Ltr) from else to
        val right = if (layoutDirection == LayoutDirection.Ltr) to else from
        drawLine(color, Offset(left, size.height - 0.5f), Offset(size.width - right, size.height - 0.5f), strokeWidth = 1f)
    }
}

/**
 * List row over the full width with a line below it.
 *
 * @param separated False hides the line.
 * @param lineStart Distance of the line from the leading edge.
 */
@Composable
fun PlainRow(
    modifier: Modifier = Modifier,
    separated: Boolean = true,
    lineStart: Dp = PlainMargin,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (separated) Modifier.plainSeparator(lineStart) else Modifier)
            .then(
                if (onClick == null && onLongPress == null) {
                    Modifier
                } else {
                    Modifier.combinedClickable(source, LocalIndication.current, onLongClick = onLongPress, onClick = onClick ?: {})
                },
            ),
        content = content,
    )
}

/** Centered picture, text and button for a page without rows. */
@Composable
fun PlainEmpty(icon: Int, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = ZeroTheme.colors.contentMuted.copy(alpha = 0.45f), modifier = Modifier.size(56.dp))
        Text(
            text = text,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Medium,
            color = ZeroTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
        )
        if (action != null) TextButton(text = action, onClick = onAction, variant = ButtonVariant.Primary, minWidth = 120.dp)
    }
}
