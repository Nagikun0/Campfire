package top.mccampfire.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ListRow
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.Switch
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.theme.isMaterial
import top.mccampfire.app.R
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.change
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * List row for a state that changes while it is on screen: the second line grows in, fades to its next text and collapses.
 *
 * @param opens Shows the arrow of a row that leads to another page.
 * @param live Shows a second line that counts or is measured all the time, without a fade for each value.
 */
@Composable
internal fun StatusRow(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    startAction: @Composable (() -> Unit)? = null,
    endActions: @Composable (RowScope.() -> Unit)? = null,
    opens: Boolean = false,
    live: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val material = isMaterial()
    val colors = ZeroTheme.colors
    val end: @Composable (RowScope.() -> Unit)? = if (!opens || material) endActions else {
        {
            if (endActions != null) Row(Modifier.align(Alignment.CenterVertically).padding(end = 8.dp)) { endActions(this) }
            RowArrow(Modifier.align(Alignment.CenterVertically))
        }
    }
    ListRow(modifier = modifier, startAction = startAction, endActions = end, onClick = onClick, enabled = enabled) {
        if (material) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
        } else {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = if (enabled) colors.content else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
            )
        }
        val line = rememberLastNonNull(summary?.takeIf { it.isNotEmpty() })
        Reveal(!summary.isNullOrEmpty()) {
            FadingText(if (live) "" else line.orEmpty()) { kept ->
                val shown = if (live) line.orEmpty() else kept
                if (material) {
                    Text(text = shown, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        text = shown,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = if (enabled) colors.contentMuted else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
                    )
                }
            }
        }
    }
}

/** A [StatusRow] with a switch. */
@Composable
internal fun StatusSwitchRow(title: String, summary: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) = StatusRow(
    title = title,
    summary = summary,
    endActions = { Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) },
    onClick = { onCheckedChange(!checked) },
    enabled = enabled,
)

@Composable
private fun RowArrow(modifier: Modifier) {
    val back = LocalLayoutDirection.current == LayoutDirection.Rtl
    Image(
        painter = rememberSymbolPainter(MiuixIcons.Symbol.Next, weight = SymbolWeights.Light),
        contentDescription = null,
        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantActions),
        modifier = modifier
            .size(width = 10.dp, height = 16.dp)
            .wrapContentSize(unbounded = true)
            .size(width = 12.dp, height = 32.dp)
            .graphicsLayer { if (back) scaleX = -1f },
    )
}

/** Result of one step or check. */
internal enum class Mark { None, Busy, Done, Info, Warning, Failed }

/** Picture for a [mark]; the next one pops in where the last one shrinks away. */
@Composable
internal fun StatusMark(mark: Mark, modifier: Modifier = Modifier) {
    val transform = change {
        ContentTransform(
            targetContentEnter = fadeIn(tween(140, delayMillis = 60)) + scaleIn(spring(0.55f, Spring.StiffnessMediumLow), 0.3f),
            initialContentExit = fadeOut(tween(110)) + scaleOut(tween(140), 0.5f),
            sizeTransform = null,
        )
    }
    AnimatedContent(mark, modifier.size(22.dp), transitionSpec = { transform }, contentAlignment = Alignment.Center, label = "mark") { shown ->
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            when (shown) {
                Mark.None -> Unit
                Mark.Busy -> LoadingIndicator(size = 20.dp)
                else -> Icon(
                    painter = painterResource(
                        when (shown) {
                            Mark.Done -> R.drawable.ic_check_circle
                            Mark.Failed -> R.drawable.ic_x_circle
                            else -> R.drawable.ic_alert_circle
                        },
                    ),
                    contentDescription = null,
                    tint = when (shown) {
                        Mark.Done -> ZeroTheme.colors.success
                        Mark.Failed -> ZeroTheme.colors.danger
                        Mark.Warning -> ZeroTheme.colors.accent
                        else -> ZeroTheme.colors.contentMuted
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
