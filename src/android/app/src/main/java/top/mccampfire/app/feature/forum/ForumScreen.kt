package top.mccampfire.app.feature.forum

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.PullToRefresh
import com.zeroui.kit.components.Scaffold
import com.zeroui.kit.components.TabRow
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TopAppBar
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.components.rememberPullRefreshState
import com.zeroui.kit.components.rememberTopBarScrollBehavior
import com.zeroui.kit.glass.BlurredTopBar
import com.zeroui.kit.glass.rememberTopBarBackdrop
import com.zeroui.kit.glass.topBarBlurSource
import com.zeroui.kit.glass.topBarColor
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.delayedFadeIn
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.data.Notice
import top.mccampfire.app.feature.friends.LoadFailed
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.feature.friends.rememberLate
import top.mccampfire.app.feature.main.MainTab
import top.mccampfire.app.feature.main.ScrollToTopEffect
import top.mccampfire.app.feature.notice.NoticeBanner
import top.mccampfire.app.feature.settings.AccountAuthSheets
import top.mccampfire.app.feature.settings.AuthSheet
import top.mccampfire.app.feature.settings.firstAuthSheet
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.isForumStaff
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.glass.FollowList
import top.mccampfire.app.ui.glass.GlassPage
import top.mccampfire.app.ui.glass.GlassRim
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.glass.rememberGlassScroll
import top.mccampfire.app.ui.keepsSidewaysDrags
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.fadingIn
import top.mccampfire.app.ui.motion.movingRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add

private fun tabIndex(board: String) = when (board) {
    ForumFeed.All -> 0
    ForumFeed.Hot -> 1
    else -> 2
}

/** How many posts before the end the next page starts to load. */
internal const val LoadAhead = 4

private val Spaces = Regex("\\s+")

/** Characters of a post that can end up in the two lines of its excerpt. */
private const val ExcerptScan = 300

/** What the list of a board shows, with its own scroll position. */
private class BoardPage(val feed: ForumFeed, val list: LazyListState, val arrivals: Arrivals)

/**
 * Community tab: the posts of a board.
 *
 * @param showsNotice True when the notices of the app are shown above the posts.
 */
@Composable
fun ForumScreen(bottomPadding: Dp, active: Boolean, showsNotice: Boolean, onNavigate: (AppRoute) -> Unit, onNoticeAction: (Notice) -> Unit) {
    val context = LocalContext.current
    val container = appContainer()
    val forum = container.forum
    val ui by container.friends.observe { it.account }
    val feed by forum.feed.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf<AuthSheet?>(null) }
    AccountAuthSheets(sheet = sheet, onSheetChange = { sheet = it })
    val signedIn = ui.stage == FriendsStage.Online || ui.stage == FriendsStage.Connecting
    val online = ui.stage == FriendsStage.Online
    val late = rememberLate(ui.stage == FriendsStage.Connecting)

    val scope = rememberCoroutineScope()
    val glass = isGlassStyle()
    val plain = isPlainStyle()
    val notice by container.notices.banner.collectAsStateWithLifecycle()
    val scrollBehavior = rememberTopBarScrollBehavior()
    val backdrop = rememberTopBarBackdrop()
    val listState = rememberSaveable(feed.board, saver = LazyListState.Saver) { LazyListState() }
    val arrivals = remember(listState) { Arrivals(listState, feed.posts.orEmpty().map { it.id }) }
    val scrollToTop: suspend () -> Unit = {
        scrollBehavior.expand()
        listState.animateScrollToItem(0)
    }
    ScrollToTopEffect(MainTab.Forum, scrollToTop)

    val atTop by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val atEnd by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) >= layout.totalItemsCount - LoadAhead
        }
    }
    LaunchedEffect(active, online) {
        if (active && online && (feed.posts == null || atTop && forum.isStale)) forum.refresh()
    }
    LifecycleResumeEffect(active) {
        if (active) forum.watch(0)
        onPauseOrDispose { if (active) forum.unwatch(0) }
    }
    val news by forum.newPosts.collectAsStateWithLifecycle()
    LaunchedEffect(atEnd, feed.next, feed.loading, feed.error, online) {
        if (atEnd && online && feed.error == null) forum.loadMore()
    }
    LaunchedEffect(feed.posts?.firstOrNull()?.id) {
        if (listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
    }

    val boards by forum.boards.collectAsStateWithLifecycle()
    val mine = feed.board == ForumFeed.Mine
    var choosing by rememberSaveable { mutableStateOf(false) }
    var remembered by rememberSaveable { mutableStateOf(ForumFeed.All) }
    val selected = tabIndex(feed.board)
    val boardKey = if (selected == 2 && !mine) feed.board else remembered.takeIf { key -> boards.any { it.key == key } }.orEmpty()
    val tabs = listOf(
        stringResource(R.string.forum_latest),
        stringResource(R.string.forum_hot),
        if (boardKey.isEmpty()) stringResource(R.string.forum_boards) else boardName(boardKey, compact = true),
    )
    var lastBoard by rememberSaveable { mutableStateOf(ForumFeed.All) }
    if (!mine) lastBoard = feed.board
    val startPost = {
        startForumDraft(context, ui, { sheet = firstAuthSheet(context) }) {
            onNavigate(AppRoute.ForumNew(forum.newDraft(feed.board.takeIf { key -> boards.any { it.key == key } })))
        }
    }
    val openStaff = { onNavigate(AppRoute.ForumStaff) }
    val pickBoard: (Int) -> Unit = { index ->
        when {
            index == 2 && (boardKey.isEmpty() || selected == 2) -> choosing = true
            index == selected -> scope.launch { scrollToTop() }
            else -> forum.select(when (index) {
                0 -> ForumFeed.All
                1 -> ForumFeed.Hot
                else -> boardKey
            })
        }
    }
    if (choosing) BoardPicker(boards, boardKey, true, onDismiss = { choosing = false }) {
        remembered = it
        forum.select(it)
    }
    BackHandler(enabled = glass && active && mine) { forum.select(lastBoard) }

    val body: @Composable (PaddingValues) -> Unit = { padding ->
        PullToRefresh(
            modifier = if (glass) Modifier else Modifier.topBarBlurSource(backdrop),
            isRefreshing = feed.loading && feed.posts != null && atTop && !atEnd,
            onRefresh = { if (online) forum.refresh() },
            state = rememberPullRefreshState(),
            contentPadding = padding,
            topBarScroll = scrollBehavior.takeUnless { glass },
            refreshTexts = listOf(
                stringResource(R.string.pull_to_refresh),
                stringResource(R.string.release_to_refresh),
                stringResource(R.string.refreshing),
                stringResource(R.string.refresh_success),
            ),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val inner = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + bottomPadding + 10.dp,
                )
                val still = LocalReducedMotion.current
                val current = remember(feed, listState, arrivals) { BoardPage(feed, listState, arrivals) }
                AnimatedContent(
                    targetState = feed.board,
                    transitionSpec = {
                        val side = if (tabIndex(targetState) > tabIndex(initialState)) 1 else -1
                        if (still) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (fadeIn(tween(220, delayMillis = 60)) + slideInHorizontally(tween(320)) { side * it / 6 }) togetherWith
                                (fadeOut(tween(140)) + slideOutHorizontally(tween(320)) { -side * it / 6 })
                        }
                    },
                    label = "board",
                ) { board ->
                    val page = rememberLastNonNull(current.takeIf { board == it.feed.board }) ?: return@AnimatedContent
                    LazyColumn(modifier = Modifier.fillMaxSize(), state = page.list, contentPadding = readablePadding(inner, maxWidth)) {
                        notice?.takeIf { showsNotice }?.let { banner ->
                            item(key = "notice-" + banner.id) {
                                NoticeBanner(
                                    notice = banner,
                                    onAction = onNoticeAction,
                                    onClose = container.notices::bannerClosed,
                                    modifier = movingRow().then(ForumBlock),
                                    raised = plain,
                                )
                            }
                        }
                        when (ui.stage) {
                            FriendsStage.SignedOut -> item {
                                if (plain) {
                                    PlainEmpty(R.drawable.ic_tab_forum, stringResource(R.string.forum_signedout), action = stringResource(R.string.friends_signin)) { sheet = firstAuthSheet(context) }
                                } else ListCard(ForumBlock) {
                                    ArrowPreference(
                                        title = stringResource(R.string.friends_signin),
                                        summary = stringResource(R.string.forum_signedout),
                                        onClick = { sheet = firstAuthSheet(context) },
                                    )
                                }
                            }
                            FriendsStage.Banned -> item {
                                AccentBanner(stringResource(R.string.friends_banned), ForumBlock.fillMaxWidth(), danger = true)
                            }
                            else -> {
                                val posts = page.feed.posts
                                forumPosts(
                                    posts.orEmpty(), plain, page.arrivals,
                                    showBoard = boards.none { it.key == page.feed.board },
                                    onNavigate = onNavigate,
                                )
                                val error = page.feed.error
                                when {
                                    error != null -> item(key = "error") { Problem(error, alone = posts.isNullOrEmpty(), movingRow().arriving(page.arrivals, "error")) { if (posts == null || page.feed.next == 0L) forum.refresh() else forum.loadMore() } }
                                    posts == null && late -> item(key = "offline") { Problem("network", alone = true, movingRow().fadingIn(true)) {} }
                                    posts == null -> item(key = "loading") { if (active) Busy() }
                                    page.feed.next != 0L -> item(key = "more") { if (active && page.feed.loading) Busy() }
                                    posts.isEmpty() -> item(key = "empty") {
                                        if (plain) PlainEmpty(R.drawable.ic_tab_forum, stringResource(R.string.forum_empty), movingRow().arriving(page.arrivals, "empty"))
                                        else AccentBanner(stringResource(R.string.forum_empty), movingRow().arriving(page.arrivals, "empty").then(ForumBlock).fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = news.isNotEmpty(),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = inner.calculateTopPadding()),
                    enter = if (still) EnterTransition.None else fadeIn(tween(200)) + scaleIn(tween(240), initialScale = 0.85f),
                    exit = if (still) ExitTransition.None else fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.9f),
                ) {
                    val count = rememberLastNonNull(news.size.takeIf { it > 0 }) ?: 0
                    NewPostsPill(stringResource(R.string.forum_new_posts, count)) {
                        scope.launch { scrollToTop() }
                        forum.refresh()
                    }
                }
            }
        }
    }

    if (glass) {
        val scroll = rememberGlassScroll(feed.board)
        FollowList(scroll, listState)
        GlassPage(
            scroll = scroll,
            plain = plain,
            bar = { layer ->
                ForumGlassBar(
                    board = feed.board,
                    loading = feed.loading,
                    scroll = scroll,
                    backdrop = layer,
                    plain = plain,
                    onTop = { scope.launch { scrollToTop() } },
                    labels = tabs,
                    selected = selected,
                    onBoard = pickBoard,
                    onMine = if (signedIn) ({ forum.select(ForumFeed.Mine) }) else null,
                    onBack = { forum.select(lastBoard) },
                    onNew = startPost,
                    unread = ui.interactions,
                    onMessages = { onNavigate(AppRoute.Interactions) },
                    onStaff = if (signedIn && ui.isForumStaff) openStaff else null,
                )
            },
            content = body,
        )
        return
    }

    Scaffold(
        topBar = {
            BlurredTopBar(backdrop, scrollBehavior) {
                TopAppBar(
                    title = stringResource(R.string.tab_forum),
                    color = topBarColor(backdrop),
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    onTap = { scope.launch { scrollToTop() } },
                    actions = {
                        ui.interactions?.let { count -> InteractionBell(count) { onNavigate(AppRoute.Interactions) } }
                        AnimatedVisibility(signedIn && ui.isForumStaff, enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                            IconButton(onClick = openStaff) {
                                Icon(painterResource(R.drawable.ic_forum_staff), contentDescription = stringResource(R.string.forum_board_staff), tint = ZeroTheme.colors.content)
                            }
                        }
                        IconButton(onClick = startPost) {
                            Icon(MiuixIcons.Symbol.Add.vector(), contentDescription = stringResource(R.string.forum_new), tint = ZeroTheme.colors.content)
                        }
                    },
                    bottomContent = {
                        if (signedIn) {
                            TabRow(
                                tabs = tabs,
                                selectedTabIndex = selected,
                                onTabSelected = pickBoard,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier.keepsSidewaysDrags().padding(bottom = 8.dp),
                            )
                        }
                    },
                )
            }
        },
        content = body,
    )
}

/** The button over the list that tells of new posts and shows them. */
@Composable
private fun NewPostsPill(text: String, onClick: () -> Unit) {
    val colors = glassColors()
    Row(
        modifier = Modifier
            .padding(8.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(colors.control.copy(alpha = 1f))
            .border(GlassRim, colors.rim, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, top = 9.dp, end = 16.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).background(ZeroTheme.colors.accent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_arrow_up), contentDescription = null, modifier = Modifier.size(14.dp), tint = ZeroTheme.colors.onAccent)
        }
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content)
    }
}

/** Shown while a page loads. */
@Composable
internal fun Busy() {
    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.delayedFadeIn()) }
}

/** An error with a button that tries again; it fills the page when [alone], and is one line below a list. */
@Composable
internal fun Problem(error: String, alone: Boolean, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    if (alone) {
        val friends = appContainer().friends
        LoadFailed(error, modifier, forumError(error)) {
            friends.retry()
            onRetry()
        }
        return
    }
    Column(modifier.then(ForumBlock).fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(forumError(error)), fontSize = 13.sp, color = ZeroTheme.colors.contentMuted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        TextButton(text = stringResource(R.string.lobby_retry), onClick = onRetry)
    }
}

internal fun LazyListScope.forumPosts(
    posts: List<ForumPost>,
    plain: Boolean,
    arrivals: Arrivals,
    showBoard: Boolean,
    onNavigate: (AppRoute) -> Unit,
) {
    items(posts, key = { it.id }) { post ->
        val modifier = movingRow().arriving(arrivals, post.id)
        val open = { onNavigate(AppRoute.ForumPost(post.id)) }
        if (plain) {
            PostRow(post, showBoard, separated = post !== posts.last(), modifier = modifier, onClick = open)
        } else {
            PostCard(post, showBoard, modifier, open)
        }
    }
}

/** One post of the list. */
@Composable
internal fun PostCard(post: ForumPost, showBoard: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.then(ForumBlock).fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        pressFeedbackType = PressFeedback.Sink,
        showIndication = true,
        onClick = onClick,
    ) {
        AuthorLine(post, 34.dp) { StateBadge(post, Modifier.padding(start = 8.dp)) }
        Spacer(Modifier.height(10.dp))
        Text(
            text = post.title,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = ZeroTheme.colors.content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = remember(post.body) { post.body.take(ExcerptScan).replace(Spaces, " ") },
            fontSize = 14.sp,
            color = ZeroTheme.colors.contentMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        PhotoStrip(post, false)
        post.group?.let { GroupCard(it, 32.dp, Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCount(if (post.liked) R.drawable.ic_forum_liked else R.drawable.ic_forum_like, post.likes, active = post.liked)
            IconCount(R.drawable.ic_forum_comment, post.comments)
            Spacer(Modifier.weight(1f))
            if (showBoard) Badge(boardName(post.board), accent = false)
        }
    }
}
