package top.mccampfire.app.feature.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.SearchField
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.TabRow
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.forum.forumError
import top.mccampfire.app.feature.forum.forumPosts
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.lobby.listErrorText
import top.mccampfire.app.feature.lobby.lobbyRooms
import top.mccampfire.app.feature.lobby.tagName
import top.mccampfire.app.feature.main.MainTab
import top.mccampfire.app.feature.main.ScrollToTopEffect
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.keepsSidewaysDrags
import top.mccampfire.app.ui.motion.Arrivals
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Delete

@Composable
fun SearchScreen(
    bottomPadding: Dp,
    active: Boolean,
    onNavigate: (AppRoute) -> Unit,
    onLobby: () -> Unit,
    onForum: (() -> Unit)?,
) {
    val container = appContainer()
    val forum = container.forum
    val friends = container.friends
    val lobby = container.lobby
    val session by remember(friends) { friends.state.map { it.stage to it.myId }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(friends) { friends.state.value.let { it.stage to it.myId } })
    val stage = session.first
    val online = stage == FriendsStage.Online
    val rooms by lobby.state.collectAsStateWithLifecycle()
    val ranking by forum.ranking.feed.collectAsStateWithLifecycle()
    val posts by forum.search.feed.collectAsStateWithLifecycle()
    val controller = LocalAppController.current
    val history = controller.observe { it.searchHistory }
    val field = rememberTextFieldState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val resultState = rememberLazyListState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var submitted by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<SearchTarget?>(null) }
    val target = selected ?: if (stage == FriendsStage.SignedOut || stage == FriendsStage.Banned) SearchTarget.Rooms else SearchTarget.Posts
    val chart = submitted.isEmpty()
    val showPosts = target == SearchTarget.Posts
    val feed = if (chart) ranking else posts
    val shelf = if (chart) forum.ranking else forum.search
    val tags = remember(rooms.list) {
        rooms.list?.takeIf { it.enabled }?.rooms.orEmpty().flatMap { it.tags }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    val labels = tags.associateWith { tagName(it) ?: it }
    val hotTags = labels.values.distinct()
    val message = when {
        showPosts && online -> feed.error?.let { stringResource(forumError(it)) }
        !showPosts && rooms.list?.enabled == false -> stringResource(R.string.lobby_closed)
        !showPosts && rooms.error != null && rooms.list == null -> stringResource(listErrorText(rooms.error))
        else -> null
    }
    val results = remember(target, submitted, feed, rooms, labels, message) {
        when {
            !showPosts -> rooms.roomPage(submitted, labels, message)
            feed.query != submitted -> SearchPage(loading = true)
            else -> feed.postPage(chart, message)
        }
    }
    val retry: () -> Unit = {
        when {
            !showPosts -> scope.launch { lobby.refresh(force = true) }
            results.more -> shelf.loadMore()
            else -> shelf.refresh()
        }
    }
    val submit: (String) -> Unit = { text ->
        val query = text.trim()
        if (query.isNotEmpty()) {
            if (query.length <= MaxQueryLength) controller.addSearchHistory(query)
            if (submitted == query && query.length <= MaxQueryLength) {
                if (showPosts && online) forum.search.find(query)
                if (!showPosts) scope.launch { lobby.refresh() }
            }
            submitted = query
            resultState.requestScrollToItem(0)
            keyboard?.hide()
        }
    }
    val switch: (SearchTarget) -> Unit = {
        selected = it
        resultState.requestScrollToItem(0)
    }
    val scrollToTop: suspend () -> Unit = {
        if (chart) listState.animateScrollToItem(0) else resultState.animateScrollToItem(0)
    }
    ScrollToTopEffect(MainTab.Search, scrollToTop)
    BackHandler(enabled = active && !chart) { field.edit { replace(0, length, "") } }
    LaunchedEffect(active) {
        if (!active && focused) focusManager.clearFocus()
    }
    LaunchedEffect(field.text.isEmpty()) {
        if (field.text.isEmpty() && submitted.isNotEmpty()) {
            submitted = ""
            forum.search.find("")
        }
    }
    LaunchedEffect(active, chart || !showPosts, submitted) {
        if (active && (chart || !showPosts)) lobby.refresh()
    }
    LaunchedEffect(active, session, submitted, target) {
        if (active && online && showPosts && submitted.length <= MaxQueryLength) {
            when {
                feed.query != submitted -> shelf.find(submitted)
                !feed.loading && (feed.posts == null || shelf.isStale) -> shelf.refresh()
            }
        }
    }
    if (active && !chart && showPosts && online && results.more && !results.manual && results.error == null) {
        LoadMoreEffect(resultState, shelf::loadMore)
    }

    ZeroPageFrame(
        title = stringResource(R.string.search),
        bottomInset = bottomPadding,
        onScrollToTop = scrollToTop,
        topBarBottom = {
            SearchField(
                state = field,
                placeholder = stringResource(R.string.search_hint),
                onSearch = submit,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).onFocusChanged { focused = it.hasFocus },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            if (chart) {
                val pick: (String) -> Unit = { query ->
                    field.edit { replace(0, length, query) }
                    submit(query)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
                ) {
                    searchHistory(history = history, onPick = pick, onClear = controller::clearSearchHistory)
                    if (hotTags.isNotEmpty()) {
                        item(key = "hot-title") { SectionTitle(text = stringResource(R.string.hot_tags_title)) }
                        item(key = "hot") {
                            TagFlow(
                                tags = hotTags.take(MaxHotTags),
                                onClick = {
                                    switch(SearchTarget.Rooms)
                                    pick(it)
                                },
                                modifier = Modifier.padding(horizontal = TagMargin),
                            )
                        }
                    }
                    searchChart(
                        chart = results,
                        target = target,
                        onTarget = switch,
                        onRetry = retry,
                        onOpen = { onNavigate(it.route) },
                        onAll = if (showPosts) onForum else onLobby,
                        unavailable = if (showPosts && !online) ({ ForumAccess(stage, onNavigate) }) else null,
                    )
                }
            } else {
                TabRow(
                    tabs = SearchTarget.entries.map { stringResource(it.labelRes) },
                    selectedTabIndex = target.ordinal,
                    onTabSelected = { switch(SearchTarget.entries[it]) },
                    modifier = Modifier.keepsSidewaysDrags().padding(vertical = 4.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                )
                if (submitted.length > MaxQueryLength) {
                    StateMessage(stringResource(R.string.search_long))
                } else if (showPosts && !online) {
                    ForumAccess(stage, onNavigate)
                } else {
                    val plain = isPlainStyle()
                    val arrivals = remember(resultState, submitted, target) { Arrivals(resultState) }
                    LazyColumn(
                        state = resultState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = if (showPosts || plain) 0.dp else 12.dp),
                        contentPadding = PaddingValues(
                            top = if (showPosts) 0.dp else 6.dp,
                            bottom = padding.calculateBottomPadding() + 10.dp,
                        ),
                    ) {
                        if (showPosts) {
                            forumPosts(results.posts, plain, arrivals, showBoard = true, onNavigate = onNavigate)
                        } else {
                            lobbyRooms(results.rooms, plain, arrivals, onNavigate)
                        }
                        resultFooter(results, retry)
                    }
                }
            }
        }
    }
}

private const val MaxHotTags = 24
private const val MaxQueryLength = 100

@Composable
private fun ForumAccess(stage: FriendsStage, onNavigate: (AppRoute) -> Unit) {
    when (stage) {
        FriendsStage.Connecting -> ListLoading()
        FriendsStage.Banned -> StateMessage(stringResource(R.string.friends_banned))
        FriendsStage.SignedOut -> StateMessage(
            message = stringResource(R.string.forum_signedout),
            actionText = stringResource(R.string.account_login),
            onAction = { onNavigate(AppRoute.Account) },
        )
        FriendsStage.Online -> Unit
    }
}

private fun LazyListScope.searchHistory(history: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    if (history.isEmpty()) return
    item(key = "history-title") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SectionTitle(text = stringResource(R.string.search_history))
            IconButton(onClick = onClear) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Delete.vector(),
                    contentDescription = stringResource(R.string.search_clear),
                    tint = ZeroTheme.colors.contentMuted,
                )
            }
        }
    }
    item(key = "history") { TagFlow(tags = history, onClick = onPick, modifier = Modifier.padding(horizontal = TagMargin)) }
}

private fun LazyListScope.searchChart(
    chart: SearchPage,
    target: SearchTarget,
    onTarget: (SearchTarget) -> Unit,
    onRetry: () -> Unit,
    unavailable: (@Composable () -> Unit)?,
    onOpen: (SearchCard) -> Unit,
    onAll: (() -> Unit)?,
) {
    item(key = "chart-title") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(text = stringResource(R.string.ranking_title), modifier = Modifier.weight(1f))
            if (onAll != null) Row(
                modifier = Modifier
                    .padding(end = 16.dp, top = 8.dp)
                    .clickable(onClick = onAll)
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = stringResource(R.string.hub_see_all), style = ZeroTheme.typography.caption, color = ZeroTheme.colors.contentMuted)
                Icon(
                    imageVector = MiuixIcons.Symbol.ChevronForward.vector(),
                    contentDescription = null,
                    tint = ZeroTheme.colors.contentMuted,
                    modifier = Modifier.padding(start = 2.dp).size(12.dp),
                )
            }
        }
    }
    item(key = "chart-tabs") {
        TabRow(
            tabs = SearchTarget.entries.map { stringResource(it.labelRes) },
            selectedTabIndex = target.ordinal,
            onTabSelected = { onTarget(SearchTarget.entries[it]) },
            modifier = Modifier.keepsSidewaysDrags().padding(vertical = 4.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
        )
    }
    item(key = "chart") {
        when {
            unavailable != null -> unavailable()
            chart.ranking.isEmpty() && chart.loading -> ListLoading()
            chart.ranking.isEmpty() && chart.error != null -> StateMessage(chart.error, onRetry = onRetry)
            chart.ranking.isEmpty() -> StateMessage(stringResource(R.string.empty_list))
            else -> Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                chart.ranking.forEachIndexed { index, card -> ChartRow(index + 1, card.title) { onOpen(card) } }
            }
        }
    }
}

@Composable
private fun ChartRow(rank: Int, title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "$rank",
            style = ZeroTheme.typography.body,
            fontWeight = FontWeight.Bold,
            color = if (rank <= 3) ZeroTheme.colors.accent else ZeroTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(22.dp),
        )
        Text(
            text = title,
            style = ZeroTheme.typography.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
