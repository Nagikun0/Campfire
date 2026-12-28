package top.mccampfire.app.navigation

import com.zeroui.kit.navigation.pushUnique
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Test
import top.yukonga.miuix.kmp.nav.core.NavController
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

class AppRouteTest {
    @Test
    fun routesRoundTripThroughSavedStateFormat() {
        val routes: List<AppRoute> = listOf(
            AppRoute.Main,
            AppRoute.AppSettings,
            AppRoute.Theme,
            AppRoute.NavTabs,
            AppRoute.HomeBackground,
            AppRoute.GlassIntensity,
            AppRoute.About,
            AppRoute.Licenses,
            AppRoute.Contributors,
            AppRoute.Join,
            AppRoute.Room,
            AppRoute.LobbyRoom("abc"),
            AppRoute.LobbyPublish,
            AppRoute.FriendChat("abc"),
            AppRoute.FriendAdd,
            AppRoute.FriendRequests,
            AppRoute.FriendOptions,
            AppRoute.FriendOption(FriendSection.Notices),
            AppRoute.GroupNew,
            AppRoute.GroupInvite("abc"),
            AppRoute.GroupInfo("abc"),
            AppRoute.GroupMembers("abc"),
            AppRoute.GroupManage("abc"),
            AppRoute.ForumPost(12),
            AppRoute.UserProfile("abc", 1),
            AppRoute.ForumPost(12, 2),
            AppRoute.ForumNew("abc"),
            AppRoute.ForumDrafts,
            AppRoute.ForumSaved,
        )
        val serializer = serializer<List<AppRoute>>()

        assertEquals(routes, Json.decodeFromString(serializer, Json.encodeToString(serializer, routes)))
    }

    @Test
    fun pushUniqueIgnoresADestinationAlreadyOnTheStack() {
        val controller = NavController(navBackStackOf(AppRoute.Main))

        controller.pushUnique(AppRoute.About)
        controller.pushUnique(AppRoute.About)

        assertEquals(listOf(AppRoute.Main, AppRoute.About), controller.backStack.toList())
    }

    @Test
    fun routesWithDifferentArgumentsAreDistinct() {
        val controller = NavController(navBackStackOf(AppRoute.Main))

        controller.pushUnique(AppRoute.LobbyRoom("a"))
        controller.pushUnique(AppRoute.LobbyRoom("b"))

        assertEquals(3, controller.backStack.size)
    }
}
