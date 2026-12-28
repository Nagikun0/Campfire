package top.mccampfire.app.feature.forum

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.readablePadding
import top.mccampfire.app.R
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow

/** Saved posts or posts by the signed-in account. */
@Composable
fun ForumSavedPage(mine: Boolean = false, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val container = appContainer()
    val saved = if (mine) container.forum.mine else container.forum.saved
    val ui by container.friends.observe { it.account }
    val feed by saved.feed.collectAsStateWithLifecycle()
    val online = ui.stage == FriendsStage.Online
    val plain = isPlainStyle()
    val listState = rememberLazyListState()
    val arrivals = remember { Arrivals(listState, saved.feed.value.posts.orEmpty().map { it.id }) }
    val atEnd by remember { derivedStateOf { listState.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - LoadAhead } } }

    LaunchedEffect(ui.stage) { if (ui.stage == FriendsStage.SignedOut || ui.stage == FriendsStage.Banned) onBack() }
    LaunchedEffect(online) { if (online && !saved.feed.value.loading && (saved.feed.value.posts == null || saved.isStale)) saved.refresh() }
    LaunchedEffect(atEnd, feed.next, feed.loading, feed.error, online) { if (atEnd && online && feed.error == null) saved.loadMore() }

    PageFrame(
        title = stringResource(if (mine) R.string.forum_board_mine else R.string.forum_saved),
        list = listState,
        plain = plain,
        onBack = onBack,
        bottomInset = 24.dp,
        onScrollToTop = { listState.animateScrollToItem(0) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = readablePadding(padding, maxWidth)) {
                val posts = feed.posts
                items(posts.orEmpty(), key = { it.id }) { post ->
                    val place = movingRow().arriving(arrivals, post.id)
                    if (plain) {
                        PostRow(post, showBoard = true, separated = post !== posts?.lastOrNull(), modifier = place) { onOpen(post.id) }
                    } else {
                        PostCard(post, showBoard = true, modifier = place) { onOpen(post.id) }
                    }
                }
                val error = feed.error
                when {
                    error != null -> item(key = "error") {
                        Problem(error, alone = posts.isNullOrEmpty(), movingRow().arriving(arrivals, "error")) { if (posts == null || feed.next == 0L) saved.refresh() else saved.loadMore() }
                    }
                    posts == null -> item(key = "loading") { Busy() }
                    feed.next != 0L -> item(key = "more") { Busy() }
                    posts.isEmpty() -> item(key = "empty") {
                        val place = movingRow().arriving(arrivals, "empty")
                        if (plain) {
                            PlainEmpty(R.drawable.ic_forum_save, stringResource(if (mine) R.string.forum_empty else R.string.forum_saved_empty), place)
                        } else {
                            AccentBanner(stringResource(if (mine) R.string.forum_empty else R.string.forum_saved_empty), place.then(ForumBlock).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}
