package top.mccampfire.app.feature.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.BlurBackdrop
import com.zeroui.kit.glass.frostedEdge
import com.zeroui.kit.glass.frostedGlass
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.feature.friends.UnreadBadge
import top.mccampfire.app.ui.motion.Pop

/** Height of the capsule tab bar. */
internal val CapsuleBarHeight = 70.dp

/** Space between the capsule and the bottom edge, above the system navigation bar. */
internal val CapsuleBarGap = 10.dp

/** Bottom padding that keeps page content clear of the capsule. */
internal val CapsuleContentPadding = CapsuleBarHeight + CapsuleBarGap + 18.dp

private val CapsuleInset = 5.dp
private val CapsuleMaxWidth = 460.dp
private val CapsuleTabWidth = 96.dp
private const val CapsuleWidthFraction = 0.9f

/**
 * Floating capsule tab bar with a sliding highlight.
 *
 * @param position Pager position in pages, fraction included; the highlight follows it while swiping.
 * @param unreadOf Unread count shown on a tab; zero shows none.
 * @param backdrop Blur source; null draws a solid surface.
 */
@Composable
internal fun CapsuleTabBar(
    tabs: List<MainTab>,
    selected: MainTab,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    showsDot: (MainTab) -> Boolean,
    unreadOf: (MainTab) -> Int,
    showLabels: Boolean,
    backdrop: BlurBackdrop?,
    modifier: Modifier = Modifier,
) {
    val colors = ZeroTheme.colors
    val dark = ZeroTheme.isDark
    val shape = CircleShape
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = CapsuleBarGap),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val width = minOf(maxWidth * CapsuleWidthFraction, CapsuleMaxWidth, CapsuleTabWidth * tabs.size.coerceAtLeast(1))
        val tabWidth: Dp = (width - CapsuleInset * 2) / tabs.size.coerceAtLeast(1)
        val tabWidthPx = with(density) { tabWidth.toPx() }
        val shadowColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.12f)
        Box(
            modifier = Modifier
                .width(width)
                .height(CapsuleBarHeight)
                .shadow(16.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
                .clip(shape)
                .then(
                    if (backdrop != null) {
                        Modifier.frostedGlass(backdrop, shape, colors.card.copy(alpha = 0.62f))
                    } else {
                        Modifier
                            .background(colors.card)
                            .border(0.5.dp, colors.content.copy(alpha = if (dark) 0.1f else 0.06f), shape)
                    },
                )
                .frostedEdge(backdrop, shape, dark)
                .padding(CapsuleInset),
        ) {
            Box(
                modifier = Modifier
                    .width(tabWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val page = position().coerceIn(0f, (tabs.size - 1).coerceAtLeast(0).toFloat())
                        translationX = page * tabWidthPx * if (rtl) -1f else 1f
                    }
                    .clip(shape)
                    .background(colors.accent.copy(alpha = if (dark) 0.22f else 0.12f)),
            )
            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    CapsuleTab(
                        tab = tab,
                        selected = tab == selected,
                        dot = showsDot(tab),
                        unread = unreadOf(tab),
                        showLabel = showLabels,
                        onClick = { onSelect(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.CapsuleTab(
    tab: MainTab,
    selected: Boolean,
    dot: Boolean,
    unread: Int,
    showLabel: Boolean,
    onClick: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "tabPress",
    )
    val tint by animateColorAsState(
        targetValue = if (selected) colors.accent else colors.content.copy(alpha = 0.6f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tabTint",
    )
    val label = stringResource(tab.labelRes)
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(
                imageVector = mainTabIcon(tab),
                contentDescription = if (showLabel) null else label,
                tint = tint,
                modifier = Modifier.size(25.dp),
            )
            Pop(dot, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-1).dp)) {
                Box(Modifier.size(8.dp).background(colors.danger, CircleShape))
            }
            UnreadBadge(unread, Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-4).dp))
        }
        Reveal(showLabel) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                color = tint,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** Width of the capsule rail. */
internal val CapsuleRailWidth = 76.dp

/** Space between the capsule rail and the start edge. */
internal val CapsuleRailGap = 12.dp

/** Start padding that keeps page content clear of the capsule rail. */
internal val CapsuleRailContentPadding = CapsuleRailWidth + CapsuleRailGap * 2

private val CapsuleRailTabHeight = 72.dp

/**
 * Floating vertical capsule for wide windows, with the same sliding highlight as [CapsuleTabBar].
 *
 * @param position Pager position in pages, fraction included.
 * @param unreadOf Unread count shown on a tab; zero shows none.
 * @param backdrop Blur source; null draws a solid surface.
 */
@Composable
internal fun CapsuleTabRail(
    tabs: List<MainTab>,
    selected: MainTab,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    showsDot: (MainTab) -> Boolean,
    unreadOf: (MainTab) -> Int,
    showLabels: Boolean,
    backdrop: BlurBackdrop?,
    modifier: Modifier = Modifier,
) {
    val colors = ZeroTheme.colors
    val dark = ZeroTheme.isDark
    val shape = RoundedCornerShape(CapsuleRailWidth / 2)
    val density = LocalDensity.current
    val count = tabs.size.coerceAtLeast(1)
    val tabHeightPx = with(density) { CapsuleRailTabHeight.toPx() }
    val shadowColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.12f)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .padding(start = CapsuleRailGap),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .width(CapsuleRailWidth)
                .height(CapsuleRailTabHeight * count + CapsuleInset * 2)
                .shadow(16.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
                .clip(shape)
                .then(
                    if (backdrop != null) {
                        Modifier.frostedGlass(backdrop, shape, colors.card.copy(alpha = 0.62f))
                    } else {
                        Modifier
                            .background(colors.card)
                            .border(0.5.dp, colors.content.copy(alpha = if (dark) 0.1f else 0.06f), shape)
                    },
                )
                .frostedEdge(backdrop, shape, dark)
                .padding(CapsuleInset),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CapsuleRailTabHeight)
                    .graphicsLayer {
                        translationY = position().coerceIn(0f, (count - 1).toFloat()) * tabHeightPx
                    }
                    .clip(RoundedCornerShape(CapsuleRailWidth / 2 - CapsuleInset))
                    .background(colors.accent.copy(alpha = if (dark) 0.22f else 0.12f)),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    Box(modifier = Modifier.fillMaxWidth().height(CapsuleRailTabHeight)) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            CapsuleTab(
                                tab = tab,
                                selected = tab == selected,
                                dot = showsDot(tab),
                                unread = unreadOf(tab),
                                showLabel = showLabels,
                                onClick = { onSelect(index) },
                            )
                        }
                    }
                }
            }
        }
    }
}
