package top.mccampfire.app.ui.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.zeroui.kit.components.Scaffold
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.LocalTopBarStyle
import com.zeroui.kit.theme.TopBarStyle
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.ui.motion.PopIn

/** True when the pages of the tabs show their title in large type. */
@Composable
fun showsLargeTitle(): Boolean = LocalTopBarStyle.current == TopBarStyle.Large

/**
 * Page with a [GlassTopBar].
 *
 * @param plain Uses the background of plain rows.
 * @param bar Top bar of the page; receives the recording of the content.
 */
@Composable
fun GlassPage(
    scroll: GlassScroll,
    modifier: Modifier = Modifier,
    plain: Boolean = false,
    snackbarHost: @Composable () -> Unit = {},
    bar: @Composable (backdrop: Backdrop) -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    val base = if (plain) glassColors().plain else ZeroTheme.colors.page
    val backdrop = rememberPageBackdrop(base)
    Scaffold(
        modifier = modifier.nestedScroll(scroll.connection),
        topBar = { bar(backdrop) },
        snackbarHost = snackbarHost,
        containerColor = if (plain) base else Color.Unspecified,
    ) { padding ->
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) { content(padding) }
    }
}

/**
 * Page with a title bar and free-form content, in the layout of the active style.
 *
 * @param onBack Shows a back button when not null.
 * @param closes Shows a cross on the back button in the Liquid Glass layout.
 * @param bottomInset Extra bottom padding added to the content padding.
 * @param onScrollToTop Scrolls the content back to its top; runs for taps on the title bar and when [topRequests] increases.
 * @param list State of the list on the page, if it has one.
 * @param plain Uses the background of plain rows in the Liquid Glass layout.
 * @param bottom Content pinned under the title.
 */
@Composable
fun PageFrame(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    closes: Boolean = false,
    actions: (@Composable RowScope.() -> Unit)? = null,
    bottomInset: Dp = 0.dp,
    snackbarHost: @Composable () -> Unit = {},
    topRequests: Int = 0,
    onScrollToTop: (suspend () -> Unit)? = null,
    list: LazyListState? = null,
    plain: Boolean = false,
    bottom: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val current by rememberUpdatedState(content)
    val body = remember { movableContentOf<PaddingValues> { current(it) } }
    if (!isGlassStyle()) {
        ZeroPageFrame(
            title = title,
            modifier = modifier,
            onBack = onBack,
            actions = {
                val shown = rememberLastNonNull(actions)
                PopIn(actions != null) { Row(verticalAlignment = Alignment.CenterVertically) { shown?.invoke(this) } }
            },
            bottomInset = bottomInset,
            snackbarHost = snackbarHost,
            topRequests = topRequests,
            onScrollToTop = onScrollToTop,
            topBarBottom = bottom,
            content = body,
        )
        return
    }
    val scroll = rememberGlassScroll()
    val scope = rememberCoroutineScope()
    val scrollToTop by rememberUpdatedState(onScrollToTop)
    LaunchedEffect(topRequests) { if (topRequests > 0) scrollToTop?.invoke() }
    val large = onBack == null && showsLargeTitle()
    if (list != null) FollowList(scroll, list, snaps = large)
    GlassPage(
        scroll = scroll,
        modifier = modifier,
        plain = plain,
        snackbarHost = snackbarHost,
        bar = { backdrop ->
            GlassTopBar(
                title = title,
                scroll = scroll,
                backdrop = backdrop,
                plain = plain,
                large = large,
                onTap = if (onScrollToTop == null) null else ({ scope.launch { scrollToTop?.invoke() } }),
                leading = onBack?.let { back -> { BarBackButton(back, closes) } },
                actions = actions,
                bottom = { CompositionLocalProvider(LocalBarGlass provides backdrop, content = bottom) },
            )
        },
    ) { padding ->
        body(PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + bottomInset))
    }
}
