package top.mccampfire.app.navigation

import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

/** Groups of the friend settings. */
@Serializable
enum class FriendSection { Privacy, Notices, Chat, Blocked }

/** Destinations of the app navigation stack. */
@Serializable
sealed interface AppRoute : NavKey {
    @Serializable
    data object Main : AppRoute

    @Serializable
    data object Account : AppRoute

    @Serializable
    data object AppSettings : AppRoute

    /** Multiplayer options opened from the profile tab. */
    @Serializable
    data object LinkOptions : AppRoute

    @Serializable
    data object Join : AppRoute

    @Serializable
    data object Host : AppRoute

    @Serializable
    data object Room : AppRoute

    @Serializable
    data object Nodes : AppRoute

    @Serializable
    data object LinkLog : AppRoute

    @Serializable
    data object RoomSettings : AppRoute

    @Serializable
    data object Allowlist : AppRoute

    @Serializable
    data object LobbyPublish : AppRoute

    @Serializable
    data object Diagnostics : AppRoute

    @Serializable
    data object GameFolders : AppRoute

    @Serializable
    data class LobbyRoom(val id: String) : AppRoute

    @Serializable
    data class FriendChat(val id: String) : AppRoute

    @Serializable
    data object FriendAdd : AppRoute

    @Serializable
    data object FriendRequests : AppRoute

    @Serializable
    data object FriendOptions : AppRoute

    /** One group of the friend settings. */
    @Serializable
    data class FriendOption(val section: FriendSection) : AppRoute

    @Serializable
    data object GroupNew : AppRoute

    @Serializable
    data class GroupInvite(val id: String) : AppRoute

    @Serializable
    data class GroupInfo(val id: String) : AppRoute

    @Serializable
    data class GroupNotice(val id: String) : AppRoute

    @Serializable
    data class GroupMembers(val id: String) : AppRoute

    /** What the owner and the admins can change about a group. */
    @Serializable
    data class GroupManage(val id: String) : AppRoute

    @Serializable
    data class ForumPost(val id: Long, val depth: Int = 0, val comment: Long = 0, val reply: Boolean = false) : AppRoute

    @Serializable
    data object Interactions : AppRoute

    @Serializable
    data class UserProfile(val user: String, val depth: Int) : AppRoute

    @Serializable
    data class ForumNew(val draft: String) : AppRoute

    @Serializable
    data object ForumDrafts : AppRoute

    @Serializable
    data object ForumSaved : AppRoute

    @Serializable
    data object ForumMine : AppRoute

    @Serializable
    data class ForumEdit(val post: Long) : AppRoute

    @Serializable
    data object ForumStaff : AppRoute

    @Serializable
    data object Theme : AppRoute

    @Serializable
    data object NavTabs : AppRoute

    @Serializable
    data object HomeBackground : AppRoute

    @Serializable
    data object GlassIntensity : AppRoute

    @Serializable
    data object About : AppRoute

    @Serializable
    data object Licenses : AppRoute

    @Serializable
    data object Contributors : AppRoute

    @Serializable
    data object Support : AppRoute
}

/** The friend or group a chat page belongs to. */
val AppRoute.chatId: String?
    get() = when (this) {
        is AppRoute.FriendChat -> id
        is AppRoute.GroupInvite -> id
        is AppRoute.GroupInfo -> id
        is AppRoute.GroupNotice -> id
        is AppRoute.GroupMembers -> id
        is AppRoute.GroupManage -> id
        else -> null
    }
