package top.mccampfire.app.feature.main

import org.junit.Assert.assertEquals
import org.junit.Test
import top.mccampfire.app.data.AppSettings

class NavLayoutTest {
    @Test
    fun forumComesFirstAndMultiplayerSecond() {
        val layout = AppSettings().navLayout(online = true)

        assertEquals(listOf(MainTab.Forum, MainTab.Home, MainTab.Search, MainTab.Friends, MainTab.Settings), layout.order)
        assertEquals(emptyList<MainTab>(), layout.hidden)
    }

    @Test
    fun newTabsJoinASavedOrderAtTheirDefaultPlace() {
        val layout = AppSettings(navOrder = "Lobby,Home,Settings").navLayout(online = true)

        assertEquals(listOf(MainTab.Forum, MainTab.Search, MainTab.Home, MainTab.Friends, MainTab.Settings), layout.order)
    }

    @Test
    fun hiddenTabsStayHidden() {
        val layout = AppSettings(navOrder = "Home,Lobby,Settings", navHidden = "Forum,Friends").navLayout(online = true)

        assertEquals(listOf(MainTab.Home, MainTab.Search, MainTab.Settings), layout.order)
        assertEquals(listOf(MainTab.Forum, MainTab.Friends), layout.hidden)
    }

    @Test
    fun hiddenLobbyMigratesToSearchWithoutDuplicates() {
        val layout = AppSettings(navOrder = "Forum,Home,Lobby,Search,Friends,Settings", navHidden = "Lobby,Search").navLayout(online = true)
        assertEquals(listOf(MainTab.Search), layout.hidden)
        assertEquals(listOf(MainTab.Forum, MainTab.Home, MainTab.Friends, MainTab.Settings), layout.order)
    }

    @Test
    fun buildsWithoutTheServiceShowTheOfflineTabs() {
        val layout = AppSettings(navOrder = "Forum,Lobby,Home,Friends,Settings").navLayout(online = false)

        assertEquals(listOf(MainTab.Home, MainTab.Settings), layout.order)
        assertEquals(MainTab.Home, startTab(layout.order, signedIn = false))
    }

    @Test
    fun signedOutUsersStartWithMultiplayer() {
        val tabs = AppSettings().navLayout(online = true).order

        assertEquals(MainTab.Home, startTab(tabs, signedIn = false))
        assertEquals(MainTab.Forum, startTab(tabs, signedIn = true))
        assertEquals(MainTab.Search, startTab(listOf(MainTab.Search, MainTab.Forum, MainTab.Home), signedIn = false))
    }
}
