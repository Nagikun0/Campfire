package top.mccampfire.app.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.matchesPreview
import top.mccampfire.app.lobby.LobbyState
import top.mccampfire.app.lobby.visibleTo
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.core.lobby.LobbyList
import top.mccampfire.core.lobby.LobbyRoom

class SearchModelsTest {
    private val post = ForumPost(1, null, "maps", "Build", "联机")
    private val room = LobbyRoom(
        id = "r1", title = "Survival world", host = "Player", version = "1.21", map = "Town",
        tags = listOf("building"), players = 2, maxPlayers = 5, country = "CN", region = "广东",
        createdAtMillis = 0, locked = true, icon = "", description = "一起联机", voice = false,
    )

    @Test
    fun roomFieldsAndTranslatedTagsMatchWithoutCaseSensitivity() {
        val labels = mapOf("building" to "建筑")
        listOf("r1", "survival", "PLAYER", "1.21", "town", "建筑", "building", "广东", "cn", "联机").forEach {
            assertTrue(it, room.matches(it, labels))
        }
        assertFalse(room.matches("不存在", labels))
    }

    @Test
    fun hidingAHostFiltersNewRoomsAndRankingsWithoutHidingNamesakes() {
        val first = room.copy(creator = "one", players = 5)
        val next = first.copy(id = "r2", host = "Renamed")
        val namesake = room.copy(id = "r3", creator = "two")
        val list = LobbyList(true, "", 30, emptyList(), listOf(first, next, namesake))
        val state = LobbyState(list = list.visibleTo(mapOf("one" to room.host)))
        assertEquals(namesake, state.roomPage("town", emptyMap(), null).rooms.single())
        assertEquals(namesake.id, state.roomPage("", emptyMap(), null).ranking.single().id)
        assertEquals(list, list.visibleTo(emptyMap()))
    }

    @Test
    fun roomsKeepTheirDetailRouteAndRespectLobbyAvailability() {
        val list = LobbyList(true, "", 30, emptyList(), listOf(room, room.copy(id = "r2", players = 4)))
        assertEquals(AppRoute.LobbyRoom("r2"), LobbyState(list = list).roomPage("", emptyMap(), null).ranking.first().route)
        assertTrue(LobbyState(list = list.copy(enabled = false)).roomPage("r1", emptyMap(), "closed").rooms.isEmpty())
    }

    @Test
    fun roomRankingOnlyNeedsTitlesAndRoutesWhileResultsKeepTheCover() {
        val state = LobbyState(list = LobbyList(true, "", 30, emptyList(), listOf(room)))
        val ranked = state.roomPage("", emptyMap(), null).ranking.single()
        assertEquals(SearchCard(room.id, room.title, AppRoute.LobbyRoom(room.id)), ranked)
        assertEquals(room, state.roomPage("town", emptyMap(), null).rooms.single())
    }

    @Test
    fun postRankingUsesTitlesAndResultsKeepFullPosts() {
        val feed = ForumFeed(posts = listOf(post, post.copy(id = 2, likes = 3, title = "More")))
        assertEquals(SearchCard("2", "More", AppRoute.ForumPost(2)), feed.postPage(true, null).ranking.first())
        assertEquals(post, feed.postPage(false, null).posts.first())
    }

    @Test
    fun fallbackFiltersPublicPreviewsOnly() {
        assertTrue(post.matchesPreview("BUILD"))
        assertTrue(post.matchesPreview("联机"))
        assertFalse(post.matchesPreview("other"))
        assertFalse(post.copy(held = true).matchesPreview("Build"))
        assertFalse(post.copy(removed = true).matchesPreview("Build"))
    }

    @Test
    fun serverSearchPreservesMatchesBeyondPreviewAndPaginates() {
        val feed = ForumFeed(query = "末尾").with(listOf(post, post.copy(id = 2, held = true)), 42)
        val page = feed.postPage(chart = false, message = null)
        assertEquals(post, page.posts.single())
        assertTrue(page.more)
        assertFalse(page.manual)
        val next = feed.with(listOf(post, post.copy(id = 3)), 0).postPage(chart = false, message = null)
        assertEquals(2, next.posts.size)
        assertFalse(next.more)
    }
}
