package top.mccampfire.app.friends

import androidx.compose.runtime.Immutable

enum class GroupRole { Member, Admin, Owner }

/** A group chat the user belongs to. */
@Immutable
data class Group(
    val id: String,
    val name: String,
    /** Changes with the avatar; empty for the default one. */
    val avatarTag: String = "",
    val size: Int = 1,
    val role: GroupRole = GroupRole.Member,
    /** Whether only mentions are announced. */
    val silent: Boolean = false,
    /** End of the mute in Unix milliseconds. */
    val mutedUntil: Long = 0,
    /** When the user joined, in Unix milliseconds. */
    val joined: Long = 0,
    /** Whether only the owner and the admins may write. */
    val allMuted: Boolean = false,
    /** The group number shown to members, or 0. */
    val number: Long = 0,
    /** The group everyone belongs to. */
    val official: Boolean = false,
    /** Whether the chat stays at the top of the list. */
    val pinned: Boolean = false,
    /** Whether people who join from a post need approval. */
    val approval: Boolean = true,
    /** Whether the user is no longer a member. */
    val former: Boolean = false,
    val searchable: Boolean = true,
    val alias: String = "",
    val announcement: String = "",
    val announcementVersion: Long = 0,
) {
    val canViewMembers: Boolean get() = !former && (!official || role != GroupRole.Member)
    val chatTitle: String get() = if (canViewMembers) "$name ($size)" else name

    /** Whether the mute of everyone applies to the user. */
    val isSilenced: Boolean get() = allMuted && role == GroupRole.Member
}

/** A group the user is invited to. */
@Immutable
data class GroupInvite(val id: String, val name: String, val avatarTag: String, val size: Int, val sender: String)

/** Someone who asks to join a group the user manages. */
@Immutable
data class JoinRequest(val group: String, val groupName: String, val person: Person) {
    val id: String get() = group + person.id
}

@Immutable
data class GroupMember(val person: Person, val role: GroupRole = GroupRole.Member, val muted: Boolean = false)

/** One row of the chat list: a friend or a group. */
@Immutable
data class Conversation(val id: String, val name: String, val person: Person? = null, val group: Group? = null) {
    val pinned: Boolean get() = person?.pinned == true || group?.pinned == true
}

/** Members named after an @ sign of either width. */
object Mentions {
    private val typing = Regex("[@＠]([^@＠\\s\\[\\]]{0,20})$")

    /** The members mentioned in [text]: an @ sign, the nickname, and then a space, a sticker or the end. */
    fun find(text: String, members: List<Person>): List<String> =
        members.filter { contains(text, it.nickname) }.map { it.id }

    private fun contains(text: String, nickname: String): Boolean {
        var at = text.indexOf(nickname, 1)
        while (at > 0) {
            val next = text.getOrNull(at + nickname.length)
            if (text[at - 1] in "@＠" && (next == null || next.isWhitespace() || next == '[')) return true
            at = text.indexOf(nickname, at + 1)
        }
        return false
    }

    /** The start of a name typed right before [cursor], or null without an @ sign. */
    fun typed(text: String, cursor: Int): String? = typing.find(text.substring(0, cursor))?.groupValues?.get(1)
}
