package top.mccampfire.app.feature.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import top.mccampfire.app.R
import top.mccampfire.app.core.GamepadSymbol
import top.mccampfire.app.core.PersonSymbol
import top.mccampfire.app.core.vector
import top.mccampfire.app.data.AppSettings
import top.mccampfire.app.data.CampfireService
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Community
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Search

/** Top-level tabs; [removable] tabs can be hidden from the navigation bar. */
enum class MainTab(@StringRes val labelRes: Int, val removable: Boolean) {
    Forum(R.string.tab_forum, true),
    Home(R.string.tab_home, false),
    Search(R.string.search, true),
    Friends(R.string.tab_friends, true),
    Settings(R.string.tab_settings, false),
}

/** Tabs that need the online service. */
private val OnlineTabs = setOf(MainTab.Forum, MainTab.Search, MainTab.Friends)

/** Tabs with plain rows in the Liquid Glass layout. */
internal val PlainTabs = setOf(MainTab.Forum, MainTab.Friends)

/** Icon of a tab. */
fun mainTabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.Forum -> MiuixIcons.Symbol.Community.vector()
    MainTab.Home -> GamepadSymbol
    MainTab.Search -> MiuixIcons.Symbol.Search.vector()
    MainTab.Friends -> MiuixIcons.Symbol.Contacts.vector()
    MainTab.Settings -> PersonSymbol
}

/** Solid icon of a tab for the glass tab bar. */
@DrawableRes
fun mainTabSolidIcon(tab: MainTab): Int = when (tab) {
    MainTab.Forum -> R.drawable.ic_tab_forum
    MainTab.Home -> R.drawable.ic_tab_link
    MainTab.Search -> R.drawable.ic_tab_lobby
    MainTab.Friends -> R.drawable.ic_tab_friends
    MainTab.Settings -> R.drawable.ic_person
}

/** Visible tabs in order and hidden tabs. */
data class NavLayout(val order: List<MainTab>, val hidden: List<MainTab>)

private fun parseTabs(csv: String): List<MainTab> =
    csv.split(",").mapNotNull { name ->
        if (name == "Lobby") MainTab.Search else MainTab.entries.firstOrNull { it.name == name }
    }.distinct()

/** Tab the app opens with: the first one, or multiplayer in place of the community while signed out. */
internal fun startTab(tabs: List<MainTab>, signedIn: Boolean): MainTab =
    tabs.first().let { if (it == MainTab.Forum && !signedIn) MainTab.Home else it }

/**
 * Reads the navigation layout; tabs missing from both lists return to their default position.
 * Without [online] the tabs that need the service are left out.
 */
fun AppSettings.navLayout(online: Boolean = CampfireService.baseUrl != null): NavLayout {
    val all = MainTab.entries.filter { online || it !in OnlineTabs }
    val hidden = parseTabs(navHidden).filter { it.removable && it in all }
    val saved = parseTabs(navOrder).filter { it in all && it !in hidden }
    val order = saved.toMutableList()
    all.filterNot { it in saved || it in hidden }.forEach { tab ->
        order.add(all.indexOf(tab).coerceAtMost(order.size), tab)
    }
    return NavLayout(order, hidden)
}
