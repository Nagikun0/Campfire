package top.mccampfire.app.feature.search

import androidx.annotation.StringRes
import top.mccampfire.app.R
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.lobby.LobbyState
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.core.lobby.LobbyRoom

internal enum class SearchTarget(@StringRes val labelRes: Int) {
    Posts(R.string.forum_post),
    Rooms(R.string.room_title),
}

internal data class SearchCard(
    val id: String,
    val title: String,
    val route: AppRoute,
)

internal data class SearchPage(
    val ranking: List<SearchCard> = emptyList(),
    val posts: List<ForumPost> = emptyList(),
    val rooms: List<LobbyRoom> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val more: Boolean = false,
    val manual: Boolean = false,
)

internal fun LobbyRoom.matches(query: String, labels: Map<String, String>): Boolean =
    listOf(title, host, version, map, description, country, region, id).any { it.contains(query, ignoreCase = true) } ||
        tags.any { it.contains(query, ignoreCase = true) || labels[it]?.contains(query, ignoreCase = true) == true }

internal fun LobbyState.roomPage(query: String, labels: Map<String, String>, message: String?): SearchPage {
    val rooms = list?.takeIf { it.enabled }?.rooms.orEmpty()
    val chart = query.isEmpty()
    return SearchPage(
        ranking = if (chart) rooms.sortedByDescending { it.players }.take(ChartSize).map {
            SearchCard(it.id, it.title, AppRoute.LobbyRoom(it.id))
        } else emptyList(),
        rooms = if (chart) emptyList() else rooms.filter { it.matches(query, labels) },
        loading = list == null && message == null,
        error = message,
    )
}

internal fun ForumFeed.postPage(chart: Boolean, message: String?): SearchPage {
    val visible = posts.orEmpty().filter { it.isPublic }
    return SearchPage(
        ranking = if (chart) visible.sortedByDescending { it.likes + it.comments }.take(ChartSize).map {
            SearchCard(it.id.toString(), it.title, AppRoute.ForumPost(it.id))
        } else emptyList(),
        posts = if (chart) emptyList() else visible,
        loading = loading || (posts == null && message == null),
        error = message,
        more = !chart && next != 0L,
        manual = locallyFiltered,
    )
}

private const val ChartSize = 10
