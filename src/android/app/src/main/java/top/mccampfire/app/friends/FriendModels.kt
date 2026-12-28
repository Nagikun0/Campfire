package top.mccampfire.app.friends

import androidx.compose.runtime.Immutable

/** Connection of the signed-in account to the friend service. */
enum class FriendsStage { SignedOut, Connecting, Online, Banned }

/** What a user is doing: "game", "host" or "guest", with a version or a room name. */
@Immutable
data class Activity(val kind: String, val detail: String)

/** Someone in the friend list, the requests or the blocklist. */
@Immutable
data class Person(
    val id: String,
    val nickname: String,
    /** Changes with the avatar; empty for the default one. */
    val avatarTag: String = "",
    val online: Boolean = false,
    val activity: Activity? = null,
    /** The message sent with a friend request. */
    val note: String = "",
    /** Whether the chat with this friend stays at the top of the list. */
    val pinned: Boolean = false,
    /** Rank in the community: 2 for the owner, 1 for a moderator, 0 for everyone else. */
    val role: Int = 0,
    val level: Int = 0,
    val direct: Boolean = false,
    val mutual: Boolean = false,
)

/** Public fields shown in the user sheet. */
@Immutable
data class PublicProfile(
    val person: Person,
    val handle: String,
    val joined: Long,
    val posts: Int,
    val points: Long,
    val relation: String,
    val forumOpen: Boolean,
    val canChat: Boolean,
    val social: FollowStats? = null,
)

enum class FollowList(val key: String) { Followers("followers"), Following("following") }

@Immutable
data class FollowStats(
    val followers: Int?,
    val following: Int?,
    val follows: Boolean,
    val showFollowers: Boolean,
    val showFollowing: Boolean,
    val mutual: Boolean = false,
)

internal data class FollowPage(val users: List<Person> = emptyList(), val next: Long = 0, val error: String? = null)

/** One kind of reaction to a message: a sticker and the [users] who chose it. */
@Immutable
data class Reaction(val name: String, val users: List<String>)

enum class SendState { Sent, Sending, Failed }

@Immutable
data class MessageReply(val id: Long, val by: String, val name: String, val text: String) {
    fun visible(now: Long = System.currentTimeMillis()) = id > 0 && id > now - 90L * 86400000
}

@Immutable
data class ChatMessage(
    /** Time of the message in Unix milliseconds; also its place in the chat. */
    val id: Long,
    val key: String,
    val mine: Boolean,
    val text: String,
    val state: SendState = SendState.Sent,
    /** Why sending failed. */
    val error: String? = null,
    /** The parts of the text that the service refused. */
    val blocked: List<String> = emptyList(),
    /** Position among the counted messages of a group. */
    val seq: Long = 0,
    /** Sender in a group; empty in a chat with a friend. */
    val by: String = "",
    val name: String = "",
    /** Empty for text, [RoomType] for a shared room, otherwise the kind of a group note. */
    val type: String = "",
    /** Invite code of a shared room. */
    val extra: String = "",
    val reactions: List<Reaction> = emptyList(),
    /** Whether messages right before this one may be missing on this device. */
    val gap: Boolean = false,
    val reply: MessageReply? = null,
) {
    /** The reactions once [user] picks [name]; the same one again removes it. */
    fun toggled(user: String, name: String): List<Reaction> {
        val own = reactions.any { it.name == name && user in it.users }
        val left = reactions.map { it.copy(users = it.users - user) }
        val next = when {
            own -> left
            left.any { it.name == name } -> left.map { if (it.name == name) it.copy(users = it.users + user) else it }
            else -> left + Reaction(name, listOf(user))
        }
        return next.filter { it.users.isNotEmpty() }
    }

    val isRoom: Boolean get() = type == RoomType

    /** Whether the message tells about the group itself, such as a new member. */
    val isNote: Boolean get() = type.isNotEmpty() && !isRoom

    companion object {
        const val RoomType = "room"
    }
}

/** One chat; [messages] is the loaded part, oldest first. */
@Immutable
data class Chat(
    val unread: Int = 0,
    val last: ChatMessage? = null,
    val messages: List<ChatMessage> = emptyList(),
    /** Whether the newest messages have been loaded since the last connection. */
    val loaded: Boolean = false,
    /** Newest and last read position in a group. */
    val seq: Long = 0,
    val read: Long = 0,
    /** Whether an unread message mentions the user. */
    val mentioned: Boolean = false,
    /** Whether the messages stored on this device have been read. */
    val opened: Boolean = false,
    /** Whether this device stores messages older than the loaded ones. */
    val stored: Boolean = false,
    /** Whether a message has arrived since the last connection. */
    val live: Boolean = false,
    /** Mark and time the service gave with the latest history. */
    val base: String = "",
    val since: Long = 0,
    /** Newest stored message that was loaded together with everything after the gap before it. */
    val newest: Long = 0,
) {
    /** Whether the service may hold messages before the loaded ones. */
    val more: Boolean get() = messages.firstOrNull { it.state == SendState.Sent }?.gap == true

    /** Whether the part kept on this device, apart from the messages, is the same as in [other]. */
    fun sameRow(other: Chat): Boolean = unread == other.unread && last == other.last && seq == other.seq &&
        read == other.read && mentioned == other.mentioned && base == other.base && since == other.since && newest == other.newest

    /** Whether messages may be missing right before one that arrives now. */
    val behind: Boolean get() = !loaded && !live

    /** Adds a message that was just delivered. */
    fun arrived(message: ChatMessage): Chat =
        with(message).copy(live = true, newest = if (loaded) maxOf(newest, message.id) else newest)

    /** Adds messages stored on this device; the loaded ones win. */
    fun withStored(page: List<ChatMessage>, more: Boolean): Chat {
        val ids = messages.filter { it.state == SendState.Sent }.mapTo(HashSet()) { it.id }
        val keys = messages.mapTo(HashSet()) { it.mine to it.key }
        val added = page.filter { it.id !in ids && (it.mine to it.key) !in keys }
        return copy(messages = sorted(messages + added), opened = true, stored = more)
    }

    /** Adds the [page] with all messages missed since [newest] and the reactions that [changes] list by message. */
    fun caughtUp(page: List<ChatMessage>, changes: Map<Long, List<Reaction>>): Chat {
        val ids = page.mapTo(HashSet()) { it.id }
        val sent = messages.filter { it.state == SendState.Sent && it.id !in ids }
            .map { message -> changes[message.id]?.let { message.copy(reactions = it) } ?: message }
            .map { if (it.gap && it.id > newest) it.copy(gap = false) else it }
        return reset(sent + page).copy(loaded = true, newest = maxOf(newest, page.lastOrNull()?.id ?: 0)).fromLastGap()
    }

    /** Leaves out the loaded messages before the newest gap; they stay on this device. */
    private fun fromLastGap(): Chat {
        val start = messages.lastOrNull { it.gap && it.state == SendState.Sent } ?: return this
        val kept = messages.filter { it.state != SendState.Sent || it.id >= start.id }
        return if (kept.size == messages.size) this else copy(messages = kept, stored = true)
    }

    /** Keeps only the [count] newest delivered messages loaded. */
    fun trimmed(count: Int): Chat {
        val sent = messages.filter { it.state == SendState.Sent }
        return if (sent.size <= count) this else copy(messages = sorted(sent.takeLast(count) + (messages - sent.toSet())), stored = true)
    }

    /** Adds [message], or replaces the one with the same key. */
    fun with(message: ChatMessage): Chat = copy(
        messages = sorted(messages.filterNot { it.mine == message.mine && it.key == message.key } + message),
        last = if (message.state == SendState.Sent && !message.isNote && (last == null || message.id >= last.id)) message else last,
    )

    /** Replaces the reactions of the message with [id]. */
    fun reacted(id: Long, reactions: List<Reaction>): Chat =
        copy(messages = messages.map { if (it.id == id && it.state == SendState.Sent) it.copy(reactions = reactions) else it })

    /** Moves the positions of a group forward and counts its unread messages. */
    fun counted(seq: Long = this.seq, read: Long = this.read): Chat {
        val newest = maxOf(seq, this.seq)
        val seen = maxOf(read, this.read)
        val unread = (newest - seen).coerceAtLeast(0).toInt()
        return copy(seq = newest, read = seen, unread = unread, mentioned = mentioned && unread > 0)
    }

    /** Replaces the sent messages; messages not delivered yet stay. */
    fun reset(received: List<ChatMessage>): Chat {
        val keys = received.mapTo(HashSet()) { it.key }
        return copy(messages = sorted(received + messages.filter { it.state != SendState.Sent && it.key !in keys }))
    }

    /**
     * Merges one page of the history: an [older] one goes before the loaded messages, the latest one takes their place.
     * [more] tells whether messages before the page may be missing.
     */
    fun withPage(page: List<ChatMessage>, older: Boolean, more: Boolean): Chat {
        val ids = page.mapTo(HashSet()) { it.id }
        val end = page.lastOrNull()?.id ?: Long.MIN_VALUE
        val kept = messages.filter { it.state == SendState.Sent && it.id !in ids && (older || it.id > end) }.map { it.copy(gap = false) }
        val merged = reset(page.mapIndexed { index, message -> message.copy(gap = more && index == 0) } + kept)
        return merged.copy(loaded = loaded || !older)
    }

    private fun sorted(list: List<ChatMessage>): List<ChatMessage> =
        list.sortedWith(compareBy<ChatMessage> { it.state == SendState.Sending }.thenBy { it.id })
}

/** Everything the friend pages show. */
@Immutable
data class FriendsUi(
    val stage: FriendsStage = FriendsStage.SignedOut,
    val communityVersion: Int = 0,
    val interactions: Int? = null,
    val interactionRevision: Long = 0,
    val allowDirect: Boolean? = null,
    val direct: List<Person> = emptyList(),
    /** Id of the signed-in user; empty before the first answer. */
    val myId: String = "",
    /** Account ID of the signed-in user; empty before the first answer. */
    val handle: String = "",
    /** Rank of the signed-in user in the community, as in [Person.role]. */
    val role: Int = 0,
    /** What friends may see: "all", "online" or "none". */
    val share: String = "all",
    val friends: List<Person> = emptyList(),
    val requests: List<Person> = emptyList(),
    val blocked: List<Person> = emptyList(),
    val groups: List<Group> = emptyList(),
    /** Groups the user was removed from or that were disbanded, kept for their messages. */
    val former: List<Group> = emptyList(),
    val invites: List<GroupInvite> = emptyList(),
    /** Requests to join the groups the user manages. */
    val joinRequests: List<JoinRequest> = emptyList(),
    /** Ids of the groups the user asked to join. */
    val applied: Set<String> = emptySet(),
    /** Loaded members by group, the owner first. */
    val members: Map<String, List<GroupMember>> = emptyMap(),
    /** Chats by friend or group. */
    val chats: Map<String, Chat> = emptyMap(),
) {
    /** Requests and invites waiting for an answer. */
    val pending: Int get() = requests.size + invites.size + joinRequests.size

    /** Unread messages, requests and invites; silent groups count once they mention the user. */
    val unread: Int
        get() = pending + (friends + direct).sumOf { chats[it.id]?.unread ?: 0 } +
            (groups + former).sumOf { group -> chats[group.id]?.takeIf { !group.silent || it.mentioned }?.unread ?: 0 }

    /** Friends and groups with the most recent chat first, then the friends online. */
    val conversations: List<Conversation>
        get() = ((friends + direct).map { Conversation(it.id, it.nickname, person = it) } + (groups + former).map { Conversation(it.id, it.name, group = it) })
            .sortedWith(
                compareByDescending<Conversation> { it.pinned }
                    .thenByDescending { chats[it.id]?.last?.id ?: it.group?.joined ?: 0L }
                    .thenByDescending { it.person?.online == true }
                    .thenBy { it.name },
            )

    fun group(id: String): Group? = groups.firstOrNull { it.id == id }

    /** The state without people and chats, for pages that show neither. */
    val account: FriendsUi
        get() = copy(
            direct = emptyList(), friends = emptyList(), requests = emptyList(), blocked = emptyList(), invites = emptyList(),
            joinRequests = emptyList(), members = emptyMap(), chats = emptyMap(),
        )

    /** The state with nothing but the chat of [peer]. */
    fun only(peer: String): FriendsUi = account.copy(
        direct = direct.filter { it.id == peer }, friends = friends.filter { it.id == peer },
        groups = groups.filter { it.id == peer }, former = former.filter { it.id == peer }, applied = emptySet(),
        members = members.filterKeys { it == peer }, chats = chats.filterKeys { it == peer },
    )

    /** The state for the list of chats, without the loaded messages and members. */
    val overview: FriendsUi
        get() = copy(members = emptyMap(), chats = chats.mapValues { (_, chat) -> Chat(unread = chat.unread, last = chat.last, mentioned = chat.mentioned) })

    /** Ids of the groups that have a chat page. */
    val groupChats: List<String> get() = (groups + former).map { it.id }

    fun formerGroup(id: String): Group? = former.firstOrNull { it.id == id }

    /** Groups the user may attach to a post. */
    val attachable: List<Group> get() = groups.filter { !it.official }
}
