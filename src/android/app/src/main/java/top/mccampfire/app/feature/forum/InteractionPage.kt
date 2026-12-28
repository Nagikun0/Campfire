package top.mccampfire.app.feature.forum

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.zeroui.kit.components.*
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.PersonAvatar
import top.mccampfire.app.feature.friends.UnreadBadge
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.messageTime
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Interaction
import top.mccampfire.app.friends.Person
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.glass.*
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete

@Composable
internal fun InteractionBell(count: Int, open: () -> Unit) {
    Box(Modifier.zIndex(1f)) {
        BarIconButton(open) {
            Icon(painterResource(R.drawable.ic_interactions), stringResource(R.string.interactions), Modifier.size(24.dp), tint = ZeroTheme.colors.content)
        }
        UnreadBadge(count, Modifier.align(Alignment.TopEnd).offset(5.dp, (-2).dp))
    }
}

@Composable
internal fun ViewingInteractions(post: Long) {
    val friends = appContainer().friends
    LifecycleResumeEffect(friends, post) {
        friends.viewingPost = post
        onPauseOrDispose { if (friends.viewingPost == post) friends.viewingPost = null }
    }
}

@Composable
internal fun InteractionPageScreen(onBack: () -> Unit, navigate: (AppRoute) -> Unit) {
    val friends = appContainer().friends
    val forum = appContainer().forum
    val ui by friends.observe { it.account }
    val scope = rememberCoroutineScope()
    val glass = isGlassStyle()
    val plain = isPlainStyle()
    val list = rememberLazyListState()
    val atTop by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    var segment by rememberSaveable { mutableIntStateOf(0) }
    var viewing by remember(ui.myId) { mutableStateOf<Person?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val filter = listOf("all", "likes", "comments", "follows")[segment]
    var rows by remember(ui.myId, segment) { mutableStateOf(forum.cachedNotices(filter)) }
    var read by remember(ui.myId, segment) { mutableStateOf(emptySet<Long>()) }
    var error by remember(ui.myId, segment) { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var active by remember { mutableStateOf(false) }
    LifecycleResumeEffect(friends) {
        active = true
        friends.viewingPost = 0
        onPauseOrDispose {
            active = false
            if (friends.viewingPost == 0L) friends.viewingPost = null
        }
    }
    val online = ui.stage == FriendsStage.Online
    LaunchedEffect(active, online, ui.myId, filter, retry, ui.interactionRevision) {
        if (!active) return@LaunchedEffect
        if (ui.stage == FriendsStage.SignedOut || ui.stage == FriendsStage.Banned) return@LaunchedEffect onBack()
        if (!online) {
            delay(if (rows.isEmpty()) 1800 else 10_000)
            loading = false
            error = "network"
            return@LaunchedEffect
        }
        error = null
        var cursor = 0L
        do {
            loading = true
            val answer = friends.request("forum.notifications", "filter" to filter, "before" to cursor)
            val page = friends.interactionPage(answer)
            loading = false
            if (page == null) {
                error = answer.optString("error", "unavailable")
                if (error == "closed") {
                    rows = emptyList()
                    forum.forgetLists()
                }
                return@LaunchedEffect
            }
            if (cursor == 0L) {
                read = emptySet()
                forum.keepNotices(filter, answer)
            }
            rows = if (cursor == 0L) page.messages else (rows + page.messages).distinctBy { it.id }
            cursor = page.next
            if (cursor != 0L) snapshotFlow {
                (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= rows.size - LoadAhead
            }.first { it }
        } while (cursor != 0L)
    }
    LaunchedEffect(active, online, filter, ui.myId) {
        if (!active || !online) return@LaunchedEffect
        snapshotFlow {
            val visible = list.layoutInfo.visibleItemsInfo.map { it.key }
            rows.filter { it.unread && it.seq !in read && it.id in visible }.take(20)
        }.collectLatest { seen ->
            if (seen.isEmpty()) return@collectLatest
            delay(850)
            val problem = friends.readInteractions(seen)
            if (problem == null) {
                read = read + seen.map { it.seq }
                forum.noticesRead(seen.map { it.id })
            } else {
                error = problem
            }
        }
    }
    val labels = listOf(stringResource(R.string.interaction_all), stringResource(R.string.interaction_likes),
        stringResource(R.string.interaction_comments), stringResource(R.string.interaction_follows))
    val select: (Int) -> Unit = {
        segment = it
        scope.launch { list.scrollToItem(0) }
    }
    PageFrame(
        title = stringResource(R.string.interactions), list = list, onBack = onBack, plain = plain, bottomInset = 24.dp,
        onScrollToTop = { list.animateScrollToItem(0) },
        actions = {
            val controller = LocalAppController.current
            val muted = controller.observe { it.interactionsMuted }
            val muteLabel = stringResource(if (muted) R.string.interaction_unmute else R.string.interaction_mute)
            TooltipBox(text = muteLabel) {
                BarIconButton(onClick = { controller.setInteractionsMuted(!muted) }) {
                    Icon(
                        painterResource(if (muted) R.drawable.ic_interactions_muted else R.drawable.ic_interactions),
                        muteLabel, Modifier.size(24.dp), tint = ZeroTheme.colors.content,
                    )
                }
            }
            val enabled = online && (ui.interactions ?: 0) > 0
            val label = stringResource(R.string.interaction_read)
            TooltipBox(text = label) {
                BarIconButton(enabled = enabled, onClick = {
                    scope.launch {
                        error = friends.readInteractions(null)
                        if (error == null) {
                            read = read + rows.map { it.seq }
                            forum.noticesRead(null)
                        }
                    }
                }) {
                    Icon(MiuixIcons.Symbol.Delete.vector(), label, Modifier.size(24.dp),
                        tint = if (enabled) ZeroTheme.colors.content else ZeroTheme.colors.contentMuted)
                }
            }
        },
    ) { padding ->
        PullToRefresh(
            isRefreshing = loading && rows.isNotEmpty() && atTop,
            onRefresh = { friends.retry(); retry++ },
            state = rememberPullRefreshState(), contentPadding = padding,
            refreshTexts = listOf(stringResource(R.string.pull_to_refresh), stringResource(R.string.release_to_refresh),
                stringResource(R.string.refreshing), stringResource(R.string.refresh_success)),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = readablePadding(padding, maxWidth)) {
                    item("tabs") {
                        if (glass) GlassSegments(labels, segment, select, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        else TabRow(tabs = labels, selectedTabIndex = segment, onTabSelected = select, contentPadding = PaddingValues(horizontal = 12.dp))
                    }
                    items(rows, key = { it.id }) { row ->
                        val open: () -> Unit = {
                            if (row.follow && row.actor != null) {
                                friends.openInteraction(row)
                                forum.noticesRead(listOf(row.id))
                                viewing = row.actor
                            } else if (row.post > 0) {
                                friends.openInteraction(row)
                                forum.noticesRead(listOf(row.id))
                                navigate(AppRoute.ForumPost(row.post, comment = row.comment, reply = row.canReply))
                            }
                        }
                        val content: @Composable ColumnScope.() -> Unit = {
                            InteractionRow(row, row.unread && row.seq !in read) { viewing = it }
                        }
                        if (plain) PlainRow(separated = row !== rows.last(), lineStart = 72.dp, onClick = open, content = content)
                        else Card(ForumBlock.fillMaxWidth(), contentPadding = PaddingValues(0.dp), pressFeedbackType = PressFeedback.Sink,
                            onClick = open, content = content)
                    }
                    when {
                        error != null -> item { Problem(error!!, rows.isEmpty()) { friends.retry(); retry++ } }
                        loading && (rows.isEmpty() || !atTop) -> item { Busy() }
                        rows.isEmpty() -> item { PlainEmpty(R.drawable.ic_interactions, stringResource(R.string.interaction_empty)) }
                    }
                }
            }
        }
    }
    viewing?.let { user ->
        UserSheet(user, { viewing = null }, { navigate(AppRoute.FriendChat(it)) }, { navigate(AppRoute.ForumPost(it)) },
            { retry++ }, { navigate(AppRoute.UserProfile(it, 0)) })
    }
}

@Composable
private fun InteractionRow(row: Interaction, unread: Boolean, profile: (Person) -> Unit) {
    val context = LocalContext.current
    val colors = ZeroTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        val actor = row.actor
        if (actor == null) {
            Box(Modifier.size(40.dp).background(colors.accent.copy(alpha = 0.1f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_forum_staff), null, Modifier.size(22.dp), tint = colors.accent)
            }
        } else PersonAvatar(actor, 40.dp, modifier = Modifier.clickable { profile(actor) })
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.title(context), Modifier.weight(1f), color = colors.content, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (unread) Spacer(Modifier.padding(start = 8.dp).size(8.dp).background(colors.danger, CircleShape))
            }
            if (row.summary.isNotBlank()) {
                Text(row.summary, Modifier.padding(top = 5.dp), fontSize = 14.sp, lineHeight = 20.sp,
                    color = colors.contentMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (row.original.isNotBlank()) {
                Text(stringResource(R.string.interaction_original, row.original), Modifier.padding(top = 4.dp),
                    fontSize = 13.sp, color = colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(messageTime(context, row.at, false), Modifier.weight(1f), fontSize = 12.sp, color = colors.contentMuted)
                if (row.mutual) Text(stringResource(R.string.mutual_follow), color = colors.accent, fontSize = 14.sp)
            }
        }
    }
}
