package top.mccampfire.app.feature.setup

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.NavBarItem
import com.zeroui.kit.components.Scaffold
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TopAppBar
import com.zeroui.kit.glass.BlurredTopBar
import com.zeroui.kit.glass.HyperNavigationBar
import com.zeroui.kit.glass.blurSource
import com.zeroui.kit.glass.isHyperGlass
import com.zeroui.kit.glass.rememberBlurBackdrop
import com.zeroui.kit.glass.rememberTopBarBackdrop
import com.zeroui.kit.glass.topBarBlurSource
import com.zeroui.kit.glass.topBarColor
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.LocalTopBarStyle
import com.zeroui.kit.theme.TopBarStyle
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import top.mccampfire.app.R
import top.mccampfire.app.feature.main.CapsuleBarGap
import top.mccampfire.app.feature.main.CapsuleTabBar
import top.mccampfire.app.feature.main.MainTab
import top.mccampfire.app.feature.main.mainTabIcon
import top.mccampfire.app.feature.main.mainTabSolidIcon
import top.mccampfire.app.ui.glass.GlassTabBar
import top.mccampfire.app.ui.glass.GlassTopBar
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.rememberGlassScroll
import top.mccampfire.app.ui.glass.rememberPageBackdrop

/**
 * Miniature community page drawn with the real top bar and tab bar of the current appearance:
 * the posts scroll a little and the tab bar steps through its tabs in a loop.
 */
@Composable
internal fun TierPreview(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(FrameRadius)
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .width(ScreenWidth * PreviewScale)
                .aspectRatio(ScreenWidth / ScreenHeight)
                .clip(shape)
                .border(4.dp, ZeroTheme.colors.content.copy(alpha = 0.85f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .requiredSize(ScreenWidth, ScreenHeight)
                    .graphicsLayer {
                        scaleX = PreviewScale
                        scaleY = PreviewScale
                    }
                    .consumeWindowInsets(WindowInsets.safeDrawing),
            ) {
                PreviewScreen()
            }
            Box(Modifier.matchParentSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } })
        }
    }
}

@Composable
private fun PreviewScreen() {
    val liquid = isGlassStyle()
    val navBackdrop = if (liquid) null else rememberBlurBackdrop()
    val topBackdrop = rememberTopBarBackdrop()
    val hyper = isHyperGlass()
    val tabs = MainTab.entries
    val scroll = rememberScrollState()
    var selected by remember { mutableIntStateOf(0) }
    val position = remember { Animatable(0f) }
    val reduced = LocalReducedMotion.current
    val travel = with(LocalDensity.current) { FeedTravel.roundToPx() }
    LaunchedEffect(reduced, travel) {
        if (reduced) return@LaunchedEffect
        while (true) {
            delay(StepMillis)
            scroll.animateScrollTo(travel, tween(ScrollMillis, easing = FastOutSlowInEasing))
            for (tab in 1..tabs.lastIndex) {
                delay(StepMillis)
                selected = tab
            }
            delay(StepMillis)
            selected = 0
            scroll.animateScrollTo(0, tween(ScrollMillis, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(selected) { position.animateTo(selected.toFloat(), spring(dampingRatio = 0.8f, stiffness = 380f)) }
    val title = stringResource(R.string.tab_forum)
    if (liquid) {
        val glass = rememberPageBackdrop(glassColors().plain)
        Box(Modifier.fillMaxSize().background(glassColors().plain)) {
            Box(Modifier.fillMaxSize().layerBackdrop(glass)) { PreviewFeed(scroll, PaddingValues(top = 64.dp, bottom = 140.dp)) }
            GlassTopBar(title = title, scroll = rememberGlassScroll(), backdrop = glass, plain = true, leads = true)
            GlassTabBar(
                count = tabs.size,
                selected = selected,
                position = { position.value },
                onSelect = {},
                backdrop = glass,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, bottom = 22.dp),
            ) { index, active ->
                val tint = if (active) ZeroTheme.colors.accent else ZeroTheme.colors.content
                Icon(painterResource(mainTabSolidIcon(tabs[index])), contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
                Text(stringResource(tabs[index].labelRes), color = tint, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(ZeroTheme.colors.page)) {
        Box(Modifier.fillMaxSize().then(if (navBackdrop != null) Modifier.blurSource(navBackdrop) else Modifier)) {
            Scaffold(
                contentWindowInsets = WindowInsets(0),
                topBar = {
                    CompositionLocalProvider(LocalTopBarStyle provides TopBarStyle.Compact) {
                        BlurredTopBar(topBackdrop, null) {
                            TopAppBar(title = title, color = topBarColor(topBackdrop), backdrop = topBackdrop)
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().topBarBlurSource(topBackdrop)) {
                    PreviewFeed(scroll, PaddingValues(top = padding.calculateTopPadding(), bottom = 140.dp))
                }
            }
        }
        Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            if (hyper) {
                HyperNavigationBar(
                    items = tabs.map { NavBarItem(stringResource(it.labelRes), mainTabIcon(it)) },
                    selectedIndex = selected,
                    onSelect = {},
                    backdrop = navBackdrop,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = CapsuleBarGap),
                )
            } else {
                CapsuleTabBar(
                    tabs = tabs,
                    selected = tabs[selected],
                    position = { position.value },
                    onSelect = {},
                    showsDot = { false },
                    unreadOf = { 0 },
                    showLabels = true,
                    backdrop = navBackdrop,
                )
            }
        }
    }
}

/** Placeholder posts, scrolled by [scroll] only. */
@Composable
private fun PreviewFeed(scroll: ScrollState, padding: PaddingValues) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll, enabled = false)
            .padding(padding)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(PostRows) { PreviewPost(it) }
    }
}

/** Placeholder post: an avatar with a name, a title, two lines and, on every second post, a picture. */
@Composable
private fun PreviewPost(index: Int) {
    val tint = PostTints[index % PostTints.size]
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ZeroTheme.colors.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(tint))
            Line(0.34f, 0.3f)
        }
        Line(0.82f, 0.42f)
        Line(1f, 0.14f)
        Line(0.6f, 0.14f)
        if (index % 2 == 0) Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.45f)))
    }
}

/** Placeholder line of text over [share] of the width. */
@Composable
private fun Line(share: Float, strength: Float) {
    Box(Modifier.fillMaxWidth(share).height(10.dp).clip(RoundedCornerShape(5.dp)).background(ZeroTheme.colors.content.copy(alpha = strength)))
}

private val ScreenWidth = 360.dp
private val ScreenHeight = 640.dp
private const val PreviewScale = 0.52f
private val FrameRadius = 22.dp
private const val PostRows = 6
private val FeedTravel = 260.dp
private const val ScrollMillis = 1_200
private const val StepMillis = 900L
private val PostTints = listOf(Color(0xFFE8833A), Color(0xFF57A64A), Color(0xFF4C8FD8), Color(0xFFB9647A))
