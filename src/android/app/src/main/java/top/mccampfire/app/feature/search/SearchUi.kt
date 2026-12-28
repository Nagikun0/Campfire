package top.mccampfire.app.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.ui.motion.LocalPageVisible
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info

internal val TagMargin = 28.dp

private val TagShape = RoundedCornerShape(12.dp)

/** Placeholder rows for titles. */
@Composable
internal fun ListLoading(modifier: Modifier = Modifier.fillMaxWidth()) {
    Box(modifier = modifier.padding(top = 4.dp).clipToBounds()) {
        TitleListSkeleton()
    }
}

/** An empty state, or with [onRetry] a card with the load error and a retry button. */
@Composable
internal fun StateMessage(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    hint: String? = null,
) {
    if (onRetry == null) {
        EmptyState(message, modifier, hint, actionText, onAction)
        return
    }
    Box(
        modifier = modifier.fillMaxWidth().heightIn(min = stateHeight()).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.widthIn(max = StateCardWidth).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.load_failed_title),
                style = ZeroTheme.typography.title,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
            Text(
                text = message,
                style = ZeroTheme.typography.label,
                color = ZeroTheme.colors.contentMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = stringResource(R.string.retry),
                onClick = onRetry,
                variant = ButtonVariant.Primary,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
            )
            if (actionText != null && onAction != null) {
                TextButton(text = actionText, onClick = onAction, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            }
        }
    }
}

/** Nothing to show: an icon, one line, an optional subtitle and an optional action. */
@Composable
private fun EmptyState(message: String, modifier: Modifier, hint: String?, actionText: String?, onAction: (() -> Unit)?) {
    val accent = ZeroTheme.colors.accent
    Column(
        modifier = modifier.fillMaxWidth().heightIn(min = stateHeight()).padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier.size(80.dp).clip(CircleShape).background(accent.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = MiuixIcons.Symbol.Info.vector(), contentDescription = null, tint = accent, modifier = Modifier.size(36.dp))
        }
        Text(text = message, style = ZeroTheme.typography.title, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (hint != null) {
            Text(text = hint, style = ZeroTheme.typography.label, color = ZeroTheme.colors.contentMuted, textAlign = TextAlign.Center)
        }
        if (actionText != null && onAction != null) {
            TextButton(
                text = actionText,
                onClick = onAction,
                variant = ButtonVariant.Primary,
                modifier = Modifier.padding(top = 8.dp).widthIn(min = 180.dp),
            )
        }
    }
}

private val StateCardWidth = 400.dp

/** Height that puts a state in the middle of a page under its title bar. */
@Composable
private fun stateHeight(): Dp = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * StateHeightShare).toDp() }

private const val StateHeightShare = 0.6f

internal fun LazyListScope.resultFooter(state: SearchPage, onRetry: () -> Unit) {
    item(key = "search:footer") {
        when {
            state.error != null -> StateMessage(state.error, onRetry = onRetry)
            state.loading -> Box(
                modifier = Modifier.fillMaxWidth().height(72.dp),
                contentAlignment = Alignment.Center,
            ) { if (LocalPageVisible.current) LoadingIndicator() }
            state.more -> TextButton(
                text = stringResource(R.string.search_more),
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
            )
            state.posts.isEmpty() && state.rooms.isEmpty() -> StateMessage(stringResource(R.string.empty_list))
            else -> Unit
        }
    }
}

/** Calls [onLoadMore] when the list scrolls near its last item. */
@Composable
internal fun LoadMoreEffect(listState: LazyListState, onLoadMore: () -> Unit, threshold: Int = 9) {
    val callback by rememberUpdatedState(onLoadMore)
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount to (info.totalItemsCount > 0 && last >= info.totalItemsCount - threshold)
        }
            .distinctUntilChanged()
            .collect { (_, nearEnd) -> if (nearEnd) callback() }
    }
}

/** Wrapping row of tappable labels. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagFlow(
    tags: List<String>,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: ((String) -> Unit)? = null,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tags.forEach { tag ->
            Text(
                text = tag,
                style = ZeroTheme.typography.caption,
                color = ZeroTheme.colors.content,
                modifier = Modifier
                    .clip(TagShape)
                    .background(ZeroTheme.colors.content.copy(alpha = 0.05f))
                    .border(0.5.dp, ZeroTheme.colors.outline.copy(alpha = 0.35f), TagShape)
                    .combinedClickable(onClick = { onClick(tag) }, onLongClick = onLongClick?.let { { it(tag) } })
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
