package top.mccampfire.app.feature.main

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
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
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge as MaterialBadge
import androidx.compose.material3.BadgedBox as MaterialBadgedBox
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme as Material
import androidx.compose.material3.NavigationBar as MaterialNavigationBar
import androidx.compose.material3.NavigationBarItem as MaterialNavigationBarItem
import androidx.compose.material3.NavigationRail as MaterialNavigationRail
import androidx.compose.material3.NavigationRailItem as MaterialNavigationRailItem
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.NavBarItem
import com.zeroui.kit.components.TabRow
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.HyperNavigationBar
import com.zeroui.kit.glass.HyperNavigationRail
import com.zeroui.kit.glass.HyperNavigationRailWidth
import com.zeroui.kit.glass.LiquidRailTab
import com.zeroui.kit.glass.LiquidRailTabs
import com.zeroui.kit.glass.LocalLiquidBottomTabActive
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.LocalPageBackground
import com.zeroui.kit.glass.blurSource
import com.zeroui.kit.glass.isHyperGlass
import com.zeroui.kit.glass.isLiquidGlassSupported
import com.zeroui.kit.glass.liquidSource
import com.zeroui.kit.glass.rememberBlurBackdrop
import com.zeroui.kit.glass.rememberLiquidBackdrop
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.theme.isMaterial
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import top.mccampfire.app.BuildConfig
import top.mccampfire.app.R
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.data.AvailableUpdate
import top.mccampfire.app.data.CampfireService
import top.mccampfire.app.data.Notice
import top.mccampfire.app.data.UpdateResult
import top.mccampfire.app.feature.forum.ForumScreen
import top.mccampfire.app.feature.friends.FriendsScreen
import top.mccampfire.app.feature.friends.UnreadBadge
import top.mccampfire.app.feature.friends.unreadText
import top.mccampfire.app.feature.home.HomeScreen
import top.mccampfire.app.feature.home.rememberPageBackground
import top.mccampfire.app.feature.lobby.LobbyScreen
import top.mccampfire.app.feature.mine.MineScreen
import top.mccampfire.app.feature.notice.NoticeDialog
import top.mccampfire.app.feature.notice.noticeLanguage
import top.mccampfire.app.feature.room.ClipboardPrompt
import top.mccampfire.app.feature.search.SearchScreen
import top.mccampfire.app.feature.settings.BackgroundScope
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.LocalAppearanceExtras
import top.mccampfire.app.feature.settings.NavLabelMode
import top.mccampfire.app.feature.settings.WideNav
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.feature.update.UpdateDialog
import top.mccampfire.app.feature.update.openDownload
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.glass.GlassTabBar
import top.mccampfire.app.ui.glass.GlassTabBarHeight
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.glass.rememberPageBackdrop
import top.mccampfire.app.ui.keepsSidewaysDrags
import top.mccampfire.app.ui.motion.LocalPageVisible
import top.mccampfire.app.ui.motion.Pop
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.nav.transition.NavTransitionScope
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.springAnimateToPage

private val NavBottomPadding = 96.dp
private val MaterialNavBottomPadding = 80.dp
private val RailMinWidth = 600.dp
private val GlassNavTabWidth = 96.dp
private val GlassNavSideGap = 20.dp
private val GlassNavBottomGap = 24.dp
private val LiquidRailWidth = 64.dp
private val LiquidRailLabeledTabHeight = 72.dp
private val HyperNavHorizontalPadding = 24.dp
private const val AutoCheckIntervalMs = 6 * 60 * 60 * 1000L
private const val NoticeIntervalMs = 6 * 60 * 60 * 1000L
private const val NavRetreatSpan = 0.6f
private const val PageWarmupMillis = 700L
private const val SectionFadeMillis = 220
private const val SectionFadeOutMillis = 90
private const val SectionSlideMillis = 320

/** Navigation bar placement, used to pick the retreat direction. */
private enum class NavEdge { Bottom, Start }

/**
 * Moves a navigation bar off its edge and fades it as this page gets covered.
 *
 * @param extraDistance Gap between the bar and the screen edge, added to the travel distance.
 */
private fun Modifier.retreatWhenCovered(
    transition: NavTransitionScope,
    edge: NavEdge,
    reduced: Boolean,
    extraDistance: Dp = 0.dp,
): Modifier = graphicsLayer {
    val covered = (transition.relativeDepth / NavRetreatSpan).coerceIn(0f, 1f)
    val eased = covered * covered * (3f - 2f * covered)
    alpha = 1f - eased
    if (!reduced) {
        when (edge) {
            NavEdge.Bottom -> translationY = eased * (size.height + extraDistance.toPx())
            NavEdge.Start -> {
                val direction = if (transition.layoutDirection == LayoutDirection.Rtl) 1f else -1f
                translationX = direction * eased * size.width
            }
        }
    }
}

/**
 * Main frame: tab pager with a capsule bar, HyperOS bar, Liquid Glass bar or side rail.
 *
 * @param isActive True while this page is the top of the navigation stack.
 */
@Composable
fun MainScreen(
    isActive: Boolean,
    onNavigate: (AppRoute) -> Unit,
) {
    val context = LocalContext.current
    val controller = LocalAppController.current
    val visibleTabs = controller.observe { it.navLayout().order }
    val session by AccountService.session.collectAsStateWithLifecycle()
    val firstTab = remember(session, visibleTabs) { startTab(visibleTabs, AccountService.hasSession(context)) }
    val pagerState = rememberPagerState(initialPage = visibleTabs.indexOf(firstTab), pageCount = { visibleTabs.size })
    val pagerScope = rememberCoroutineScope()
    val tab = visibleTabs.getOrElse(pagerState.targetPage) { firstTab }

    var activeTab by rememberSaveable { mutableStateOf(firstTab) }
    val visibleTabsState = rememberUpdatedState(visibleTabs)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            visibleTabsState.value.getOrNull(page)?.let { activeTab = it }
        }
    }
    LaunchedEffect(visibleTabs) {
        val index = visibleTabs.indexOf(activeTab).let { if (it >= 0) it else 0 }
        if (index != pagerState.currentPage) pagerState.scrollToPage(index)
    }
    // Pages next to the current one that are kept ready; the others follow one by one while nothing moves.
    var readyPages by remember { mutableIntStateOf(0) }
    val shown by rememberUpdatedState(isActive)
    LaunchedEffect(visibleTabs.size) {
        withFrameNanos { }
        readyPages = maxOf(readyPages, 1)
        while (readyPages < visibleTabs.size - 1) {
            delay(PageWarmupMillis)
            snapshotFlow { shown && !pagerState.isScrollInProgress }.first { it }
            readyPages++
        }
    }
    val goToTab: (Int) -> Unit = { index ->
        if (index != pagerState.targetPage) pagerScope.launch { pagerState.springAnimateToPage(index) }
    }
    val selectTab: (Int) -> Unit = { index ->
        if (index == pagerState.targetPage) {
            visibleTabs.getOrNull(index)?.let(TabScrollRequests::request)
        } else {
            goToTab(index)
        }
    }

    var showExit by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AvailableUpdate?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val link = controller.settings.link
        if (link.usePublicNodes && link.autoPickNodes) {
            (context.applicationContext as top.mccampfire.app.CampfireApp).container.link.nodeTester.refreshIfStale()
        }
    }
    val noticeCenter = (context.applicationContext as top.mccampfire.app.CampfireApp).container.notices
    val language by rememberUpdatedState(noticeLanguage())
    LaunchedEffect(noticeCenter) {
        while (true) {
            noticeCenter.refresh(BuildConfig.VERSION_NAME, language)
            delay(NoticeIntervalMs)
        }
    }
    val noticeDialogs by noticeCenter.dialogs.collectAsStateWithLifecycle()
    var showLobby by rememberSaveable { mutableStateOf(false) }
    val openHome: (Boolean) -> Unit = { lobby ->
        showLobby = lobby && CampfireService.baseUrl != null
        goToTab(visibleTabs.indexOf(MainTab.Home))
    }
    val openNotice: (Notice) -> Unit = { notice ->
        val page = notice.buttonPage
        val tabFor: (MainTab) -> Unit = { target ->
            visibleTabs.indexOf(target).takeIf { it >= 0 }?.let(goToTab)
        }
        when {
            page == "home" -> openHome(false)
            page == "lobby" -> openHome(true)
            page == "search" -> tabFor(MainTab.Search)
            page == "friends" -> tabFor(MainTab.Friends)
            page == "forum" -> tabFor(MainTab.Forum)
            page == "linksettings" -> tabFor(MainTab.Settings)
            page == "settings" -> onNavigate(AppRoute.AppSettings)
            page == "support" -> onNavigate(AppRoute.Support)
            page == "about" -> onNavigate(AppRoute.About)
            page == "licenses" -> onNavigate(AppRoute.Licenses)
            notice.buttonUrl != null -> openDownload(context, notice.buttonUrl)
        }
    }

    LaunchedEffect(Unit) {
        val settings = controller.settings
        val checker = CampfireService.updateChecker ?: return@LaunchedEffect
        if (!settings.autoCheckUpdate) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - settings.lastUpdateCheck < AutoCheckIntervalMs) return@LaunchedEffect
        when (val result = checker.check(BuildConfig.VERSION_NAME)) {
            is UpdateResult.Available -> {
                availableUpdate = result.update
                showUpdateDialog = true
                controller.setLastUpdateCheck(now)
            }
            UpdateResult.UpToDate -> {
                availableUpdate = null
                controller.setLastUpdateCheck(now)
            }
            UpdateResult.Failed -> Unit
        }
    }

    val telemetry = (context.applicationContext as top.mccampfire.app.CampfireApp).container.telemetry
    var askStats by remember { mutableStateOf(false) }
    val statsScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        telemetry.countLaunch()
        if (telemetry.available && controller.settings.statsConsent == null) askStats = true
        telemetry.sendIfDue()
    }

    val glassMode = LocalGlassMode.current
    val liquid = glassMode == GlassMode.Liquid && isLiquidGlassSupported()
    val hyper = isHyperGlass()
    val backdrop = if (liquid) null else rememberBlurBackdrop()
    val liquidBackdrop = rememberLiquidBackdrop()
    val glassBackdrop = if (liquid) rememberPageBackdrop(ZeroTheme.colors.page) else null
    val intensity = LocalLiquidIntensity.current
    val selectedTabProvider = remember(pagerState) { { pagerState.targetPage } }

    BackHandler(enabled = isActive) {
        when {
            tab == MainTab.Home && showLobby -> showLobby = false
            tab != firstTab -> goToTab(visibleTabs.indexOf(firstTab))
            else -> showExit = true
        }
    }

    val material = isMaterial()
    val background = if (material) Material.colorScheme.surfaceContainer else MiuixTheme.colorScheme.surface

    val tabs: @Composable (bottomPadding: Dp) -> Unit = { padding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // The pages stop at the first and last tab.
            overscrollEffect = null,
            beyondViewportPageCount = readyPages,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapAnimationSpec = PagerNavigationSpringSpec,
            ),
            key = { visibleTabs.getOrNull(it)?.name ?: "page-$it" },
        ) { index ->
            // Whether this page is the one being opened, and whether the pager rests on it.
            val chosen by remember(pagerState, index) { derivedStateOf { pagerState.targetPage == index } }
            val settled by remember(pagerState, index) { derivedStateOf { pagerState.settledPage == index } }
            val visible by remember(pagerState, index) {
                derivedStateOf { abs(pagerState.currentPage + pagerState.currentPageOffsetFraction - index) < 1f }
            }
            CompositionLocalProvider(LocalPageVisible provides (isActive && visible)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        // Pages outside the screen are not drawn.
                        .drawWithContent { if (visible) drawContent() }
                        // Focus never enters a page beside the open one.
                        .focusProperties { onEnter = { if (!chosen) cancelFocusChange() } }
                        .focusGroup(),
                ) {
                    when (visibleTabs.getOrNull(index)) {
                        MainTab.Home -> {
                            val sections = rememberSaveableStateHolder()
                            val still = LocalReducedMotion.current
                            val turns = remember { intArrayOf(0) }
                            val turn = remember(showLobby) { ++turns[0] }
                            AnimatedContent(
                                targetState = showLobby,
                                modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    if (still) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        // The new section fades in over the old one; the bars of the two stay solid.
                                        ContentTransform(
                                            targetContentEnter = fadeIn(tween(SectionFadeMillis)),
                                            initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                                            targetContentZIndex = turn.toFloat(),
                                        )
                                    }
                                },
                                label = "section",
                            ) { lobby ->
                                val side = if (lobby) 1 else -1
                                val motion = if (still) Modifier else Modifier.animateEnterExit(
                                    enter = slideInHorizontally(tween(SectionSlideMillis)) { side * it / 6 },
                                    exit = fadeOut(tween(SectionFadeOutMillis)) + slideOutHorizontally(tween(SectionSlideMillis)) { side * it / 6 },
                                    label = "sectionBody",
                                )
                                // The switcher of an arriving section starts at the other one and slides over.
                                val arriving = remember { transition.currentState == EnterExitState.PreEnter }
                                var shown by remember { mutableStateOf(if (arriving) !lobby else lobby) }
                                LaunchedEffect(showLobby) { shown = showLobby }
                                val switcher: @Composable () -> Unit = {
                                    if (CampfireService.baseUrl != null) {
                                        TabRow(
                                            tabs = listOf(stringResource(R.string.tab_home), stringResource(R.string.tab_lobby)),
                                            selectedTabIndex = if (shown) 1 else 0,
                                            onTabSelected = { showLobby = it == 1 },
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            modifier = Modifier.keepsSidewaysDrags().padding(bottom = 8.dp),
                                        )
                                    }
                                }
                                sections.SaveableStateProvider(lobby) {
                                    if (lobby) {
                                        LobbyScreen(
                                            bottomPadding = padding,
                                            active = isActive && settled && chosen,
                                            onNavigate = onNavigate,
                                            switcher = switcher,
                                            bodyModifier = motion,
                                        )
                                    } else {
                                        HomeScreen(
                                            bottomPadding = padding,
                                            hasUpdate = availableUpdate != null,
                                            onUpdateClick = { if (availableUpdate != null) showUpdateDialog = true },
                                            showsNotice = firstTab != MainTab.Forum,
                                            onNavigate = onNavigate,
                                            onNoticeAction = openNotice,
                                            switcher = switcher,
                                            bodyModifier = motion,
                                        )
                                    }
                                }
                            }
                        }
                        MainTab.Search -> SearchScreen(
                            bottomPadding = padding,
                            active = isActive && settled && chosen,
                            onNavigate = onNavigate,
                            onLobby = { openHome(true) },
                            onForum = visibleTabs.indexOf(MainTab.Forum).takeIf { it >= 0 }?.let { page -> { goToTab(page) } },
                        )
                        MainTab.Friends -> FriendsScreen(
                            bottomPadding = padding,
                            active = isActive && chosen,
                            onNavigate = onNavigate,
                        )
                        MainTab.Forum -> ForumScreen(
                            bottomPadding = padding,
                            active = isActive && chosen,
                            showsNotice = firstTab == MainTab.Forum,
                            onNavigate = onNavigate,
                            onNoticeAction = openNotice,
                        )
                        MainTab.Settings -> {
                            val near by remember(pagerState, index) { derivedStateOf { abs(pagerState.targetPage - index) <= 1 } }
                            MineScreen(bottomPadding = padding, near = near, onNavigate = onNavigate)
                        }
                        null -> Unit
                    }
                }
            }
        }
    }

    val friends = (context.applicationContext as top.mccampfire.app.CampfireApp).container.friends
    val friendsUnread by remember(friends) { friends.state.map { it.unread }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(friends) { friends.state.value.unread })
    val interactionDot by remember(friends) { friends.state.map { (it.interactions ?: 0) > 0 }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(false)
    val showsDot: (MainTab) -> Boolean = { entry ->
        entry == MainTab.Home && availableUpdate != null || entry == MainTab.Forum && interactionDot
    }
    val unreadOf: (MainTab) -> Int = { entry -> if (entry == MainTab.Friends) friendsUnread else 0 }
    val tabBadge: (MainTab) -> (@Composable () -> Unit)? = { entry ->
        when (entry) {
            MainTab.Home, MainTab.Forum -> ({ Pop(showsDot(entry)) { Badge() } })
            MainTab.Friends -> ({
                val shown = rememberLastNonNull(unreadOf(entry).takeIf { it > 0 })
                Pop(unreadOf(entry) > 0) { Badge { MiuixText(unreadText(shown ?: 0)) } }
            })
            else -> null
        }
    }
    val navLabels = LocalAppearanceExtras.current.navLabels
    val railAllowed = LocalAppearanceExtras.current.wideNav == WideNav.Rail

    val capsuleBar: @Composable () -> Unit = {
        CapsuleTabBar(
            tabs = visibleTabs,
            selected = tab,
            position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
            onSelect = selectTab,
            showsDot = showsDot,
            unreadOf = unreadOf,
            showLabels = navLabels != NavLabelMode.IconOnly,
            backdrop = backdrop,
        )
    }
    val navItems = visibleTabs.map { NavBarItem(stringResource(it.labelRes), mainTabIcon(it)) }
    val navBadge: (Int) -> (@Composable () -> Unit)? = { index -> visibleTabs.getOrNull(index)?.let(tabBadge) }
    val hyperBar: @Composable () -> Unit = {
        HyperNavigationBar(
            items = navItems,
            selectedIndex = visibleTabs.indexOf(tab),
            onSelect = selectTab,
            backdrop = backdrop,
            modifier = Modifier.fillMaxWidth().padding(horizontal = HyperNavHorizontalPadding),
            showLabels = navLabels != NavLabelMode.IconOnly,
            badge = navBadge,
        )
    }
    val hyperRail: @Composable () -> Unit = {
        HyperNavigationRail(
            items = navItems,
            selectedIndex = visibleTabs.indexOf(tab),
            onSelect = selectTab,
            backdrop = backdrop,
            badge = navBadge,
        )
    }
    val capsuleRail: @Composable () -> Unit = {
        CapsuleTabRail(
            tabs = visibleTabs,
            selected = tab,
            position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
            onSelect = selectTab,
            showsDot = showsDot,
            unreadOf = unreadOf,
            showLabels = navLabels != NavLabelMode.IconOnly,
            backdrop = backdrop,
        )
    }
    val glassTabContent: @Composable (entry: MainTab, active: Boolean) -> Unit = { entry, active ->
        val tint = if (active) ZeroTheme.colors.accent else ZeroTheme.colors.content
        val label = stringResource(entry.labelRes)
        val showLabel = navLabels == NavLabelMode.IconAndText || (navLabels == NavLabelMode.SelectedOnly && entry == tab)
        val iconSize by animateDpAsState(if (showLabel) 26.dp else 28.dp, if (LocalReducedMotion.current) snap() else tween(200), label = "tabIcon")
        Box {
            Icon(
                painter = painterResource(mainTabSolidIcon(entry)),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
            Pop(showsDot(entry), Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-1).dp)) {
                Box(Modifier.size(8.dp).background(ZeroTheme.colors.danger, CircleShape))
            }
            UnreadBadge(unreadOf(entry), Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-4).dp))
        }
        Reveal(showLabel) {
            Text(
                text = label,
                color = tint,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
    val materialIcon: @Composable (MainTab) -> Unit = { entry ->
        MaterialBadgedBox(
            badge = {
                Pop(showsDot(entry)) { MaterialBadge() }
                val shown = rememberLastNonNull(unreadOf(entry).takeIf { it > 0 })
                Pop(unreadOf(entry) > 0) { MaterialBadge { MaterialText(unreadText(shown ?: 0)) } }
            },
        ) {
            MaterialIcon(imageVector = mainTabIcon(entry), contentDescription = null)
        }
    }
    val materialBar: @Composable () -> Unit = {
        MaterialNavigationBar {
            visibleTabs.forEach { entry ->
                MaterialNavigationBarItem(
                    selected = tab == entry,
                    onClick = { selectTab(visibleTabs.indexOf(entry)) },
                    icon = { materialIcon(entry) },
                    label = if (navLabels == NavLabelMode.IconOnly) {
                        null
                    } else {
                        { MaterialText(stringResource(entry.labelRes)) }
                    },
                    alwaysShowLabel = navLabels == NavLabelMode.IconAndText,
                )
            }
        }
    }
    val materialRail: @Composable () -> Unit = {
        MaterialNavigationRail {
            visibleTabs.forEach { entry ->
                MaterialNavigationRailItem(
                    selected = tab == entry,
                    onClick = { selectTab(visibleTabs.indexOf(entry)) },
                    icon = { materialIcon(entry) },
                    label = if (navLabels == NavLabelMode.IconOnly) {
                        null
                    } else {
                        { MaterialText(stringResource(entry.labelRes)) }
                    },
                    alwaysShowLabel = navLabels == NavLabelMode.IconAndText,
                )
            }
        }
    }

    val navTransition = LocalNavTransitionScope.current
    val reducedMotion = LocalReducedMotion.current
    val bottomRetreat = Modifier.retreatWhenCovered(navTransition, NavEdge.Bottom, reducedMotion)

    val pageBackground = rememberPageBackground()
        ?.takeIf { LocalAppearanceExtras.current.bgScope == BackgroundScope.All }
    CompositionLocalProvider(LocalPageBackground provides pageBackground) {
        val plain = if (isPlainStyle()) glassColors().plain else null
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(background)) {
            when {
                maxWidth >= RailMinWidth && railAllowed && hyper -> Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (backdrop != null) Modifier.blurSource(backdrop) else Modifier)
                            .padding(start = HyperNavigationRailWidth),
                    ) {
                        tabs(0.dp)
                    }
                    Box(modifier = Modifier.retreatWhenCovered(navTransition, NavEdge.Start, reducedMotion)) {
                        hyperRail()
                    }
                }
                maxWidth >= RailMinWidth && railAllowed && material -> Row(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.retreatWhenCovered(navTransition, NavEdge.Start, reducedMotion)) { materialRail() }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) { tabs(0.dp) }
                }
                maxWidth >= RailMinWidth && railAllowed && liquid && liquidBackdrop != null -> Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidSource(liquidBackdrop)
                            .drawBehind {
                                if (plain == null) return@drawBehind
                                fun ground(index: Int) = when (visibleTabs.getOrNull(index)) {
                                    MainTab.Home -> if (showLobby) plain else background
                                    in PlainTabs -> plain
                                    else -> background
                                }
                                val position = pagerState.currentPage + pagerState.currentPageOffsetFraction
                                val first = floor(position).toInt()
                                drawRect(lerp(ground(first), ground(first + 1), position - first))
                            }
                            .padding(start = LiquidRailWidth + CapsuleRailGap * 2),
                    ) {
                        tabs(0.dp)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                            .padding(start = CapsuleRailGap)
                            .retreatWhenCovered(navTransition, NavEdge.Start, reducedMotion),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        val tabHeight = if (navLabels == NavLabelMode.IconOnly) LiquidRailWidth else LiquidRailLabeledTabHeight
                        LiquidRailTabs(
                            selectedTabIndex = selectedTabProvider,
                            onTabSelected = goToTab,
                            backdrop = liquidBackdrop,
                            tabsCount = visibleTabs.size,
                            modifier = Modifier.height(tabHeight * visibleTabs.size + 8.dp),
                            railWidth = LiquidRailWidth,
                            intensity = intensity,
                            onTabReselected = selectTab,
                        ) {
                            visibleTabs.forEach { entry ->
                                LiquidRailTab(onClick = { selectTab(visibleTabs.indexOf(entry)) }) {
                                    glassTabContent(entry, LocalLiquidBottomTabActive.current)
                                }
                            }
                        }
                    }
                }
                maxWidth >= RailMinWidth && railAllowed -> Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (backdrop != null) Modifier.blurSource(backdrop) else Modifier),
                    ) {
                        Box(modifier = Modifier.fillMaxSize().padding(start = CapsuleRailContentPadding)) { tabs(0.dp) }
                    }
                    Box(modifier = Modifier.retreatWhenCovered(navTransition, NavEdge.Start, reducedMotion)) { capsuleRail() }
                }
                material -> Box(modifier = Modifier.fillMaxSize()) {
                    tabs(MaterialNavBottomPadding)
                    Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(bottomRetreat)) {
                        materialBar()
                    }
                }
                glassBackdrop != null -> Box(modifier = Modifier.fillMaxSize()) {
                    val systemBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val gap = maxOf(GlassNavBottomGap, systemBar + 4.dp)
                    Box(modifier = Modifier.fillMaxSize().layerBackdrop(glassBackdrop)) { tabs(GlassTabBarHeight + gap + 10.dp - systemBar) }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                            .padding(start = GlassNavSideGap, end = GlassNavSideGap, bottom = gap)
                            .retreatWhenCovered(navTransition, NavEdge.Bottom, reducedMotion, gap),
                    ) {
                        GlassTabBar(
                            count = visibleTabs.size,
                            selected = visibleTabs.indexOf(tab),
                            position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                            onSelect = selectTab,
                            backdrop = glassBackdrop,
                            modifier = Modifier.widthIn(max = GlassNavTabWidth * visibleTabs.size),
                        ) { index, active ->
                            visibleTabs.getOrNull(index)?.let { glassTabContent(it, active) }
                        }
                    }
                }
                else -> Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (backdrop != null) Modifier.blurSource(backdrop) else Modifier),
                    ) {
                        tabs(if (hyper) NavBottomPadding else CapsuleContentPadding)
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .retreatWhenCovered(navTransition, NavEdge.Bottom, reducedMotion, CapsuleBarGap),
                    ) {
                        if (hyper) hyperBar() else capsuleBar()
                    }
                }
            }
        }
    }

    ClipboardPrompt(onJoined = { onNavigate(AppRoute.Room) })

    if (showExit) {
        ConfirmDialog(
            title = stringResource(R.string.exit_app),
            message = stringResource(R.string.exit_app_msg),
            confirmText = stringResource(R.string.exit),
            onDismiss = { showExit = false },
            onConfirm = {
                showExit = false
                (context as? Activity)?.finish()
            },
        )
    }

    if (askStats && isActive && !showUpdateDialog) {
        ManagedDialog(
            onDismiss = { askStats = false },
            title = stringResource(R.string.stats_ask_title),
            summary = stringResource(R.string.stats_ask_body),
            dismissible = false,
        ) {
            DialogButtons(
                confirmText = stringResource(R.string.stats_allow),
                cancelText = stringResource(R.string.stats_decline),
                onConfirm = {
                    close {
                        askStats = false
                        telemetry.setConsent(true)
                        telemetry.countLaunch()
                        statsScope.launch { telemetry.sendIfDue() }
                    }
                },
                onCancel = {
                    close {
                        askStats = false
                        telemetry.setConsent(false)
                    }
                },
            )
        }
    }

    NoticeDialog(
        notice = noticeDialogs.firstOrNull().takeIf { isActive && !showUpdateDialog && !askStats },
        onAction = openNotice,
        onClose = noticeCenter::dialogClosed,
    )

    UpdateDialog(
        update = if (showUpdateDialog) availableUpdate else null,
        onDismiss = { showUpdateDialog = false },
        onUpdate = {
            availableUpdate?.let { openDownload(context, it.downloadUrl) }
            showUpdateDialog = false
        },
    )
}
