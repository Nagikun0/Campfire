package top.mccampfire.app.friends

import androidx.compose.runtime.Immutable

/** Something a user published in the community. */
sealed interface ForumItem {
    val id: Long

    /** Who wrote it; null when the account no longer exists. */
    val author: Person?
    val body: String

    /** Whether it waits for review and only its author sees it. */
    val held: Boolean

    /** Whether an administrator removed it. */
    val removed: Boolean
    val likes: Int
    val liked: Boolean

    /** Unix milliseconds. */
    val at: Long

    /** Name of the request field that carries [id]. */
    val kind: String

    val isPublic: Boolean get() = !held && !removed
}

/** A post; [body] is only its beginning in a [ForumFeed]. */
@Immutable
data class ForumPhoto(val id: String, val state: Int)

@Immutable
data class ForumPost(
    override val id: Long,
    override val author: Person?,
    val board: String,
    val title: String,
    override val body: String,
    override val held: Boolean = false,
    override val removed: Boolean = false,
    override val likes: Int = 0,
    override val liked: Boolean = false,
    override val at: Long = 0,
    /** Number of public comments. */
    val comments: Int = 0,
    /** Format of [body]. */
    val style: String = "",
    /** The group attached to the post; it only has the details everyone may see. */
    val group: Group? = null,
    /** Whether the user saved the post. */
    val saved: Boolean = false,
    /** Whether the post stays at the top of the list. */
    val pinned: Boolean = false,
    /** Whether only moderators can comment. */
    val locked: Boolean = false,
    val editedAt: Long = 0,
    val photos: List<ForumPhoto> = emptyList(),
) : ForumItem {
    override val kind: String get() = "post"

    companion object {
        const val TitleLimit = 40
        const val BodyLimit = 2000
    }
}

@Immutable
data class ForumComment(
    override val id: Long,
    override val author: Person?,
    override val body: String,
    override val held: Boolean = false,
    override val removed: Boolean = false,
    override val likes: Int = 0,
    override val liked: Boolean = false,
    override val at: Long = 0,
    /** Number of replies on this floor. */
    val replies: Int = 0,
    /** Whether the comment was hidden and only its replies are left. */
    val gone: Boolean = false,
    /** The comment this one replies to; 0 for a floor. */
    val replyId: Long = 0,
    /** Who wrote the comment this one replies to; null when that comment is gone. */
    val replyTo: Person? = null,
    /** The accounts the text mentions. */
    val mentions: List<Person> = emptyList(),
) : ForumItem {
    override val kind: String get() = "comment"

    companion object {
        const val BodyLimit = 500
    }
}

internal fun ForumPost.matchesPreview(query: String): Boolean =
    isPublic && (title.contains(query, ignoreCase = true) || body.contains(query, ignoreCase = true))

/** The posts of one board, newest first, or the saved posts, the one saved last first. */
@Immutable
data class ForumFeed(
    /** A board key or a built-in feed. */
    val board: String = All,
    /** Null until the first page arrives. */
    val posts: List<ForumPost>? = null,
    /** Where the next page starts; 0 on the last page. */
    val next: Long = 0,
    val loading: Boolean = false,
    /** Why the last request failed. */
    val error: String? = null,
    /** Number of all posts of the list; known for [Saved] and [Mine]. */
    val total: Int? = null,
    val query: String = "",
    val locallyFiltered: Boolean = false,
) {
    /** Adds the next page. */
    fun with(page: List<ForumPost>, next: Long): ForumFeed =
        copy(posts = (posts.orEmpty() + page).distinctBy { it.id }, next = next, loading = false, error = null)

    /** Replaces the counters of [post] and keeps its shortened text. */
    fun updated(post: ForumPost): ForumFeed = copy(
        posts = posts?.map {
            if (it.id == post.id) it.copy(likes = post.likes, liked = post.liked, comments = post.comments, board = post.board, pinned = post.pinned, locked = post.locked) else it
        },
    )

    /** Leaves out the posts written by [user]. */
    fun without(user: String): ForumFeed = leavingOut { it.author?.id == user }

    /** Leaves out the post with [id]. */
    fun dropped(id: Long): ForumFeed = leavingOut { it.id == id }

    /** Puts [post] first. */
    fun added(post: ForumPost): ForumFeed = dropped(post.id).let { it.copy(posts = it.posts?.let { rest -> listOf(post) + rest }, total = it.total?.plus(1)) }

    private fun leavingOut(leaves: (ForumPost) -> Boolean): ForumFeed {
        val left = posts?.filterNot(leaves)
        return copy(posts = left, total = total?.minus(posts.orEmpty().size - left.orEmpty().size))
    }

    companion object {
        const val All = ""
        const val Hot = ":hot"
        const val Mine = ":mine"
        const val Saved = ":saved"
    }
}

/** The loaded part of the replies on one floor, oldest first. */
@Immutable
data class ForumReplies(
    val comments: List<ForumComment> = emptyList(),
    /** Where the next replies start; 0 when all are loaded. */
    val next: Long = 0,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val open: Boolean = true,
)

private fun List<ForumComment>.merged(page: List<ForumComment>): List<ForumComment> {
    val ids = page.mapTo(HashSet()) { it.id }
    return (filterNot { it.id in ids } + page).sortedBy { it.id }
}

/** One post with the loaded part of its comments. */
@Immutable
data class ForumThread(
    val id: Long,
    val post: ForumPost? = null,
    /** The comments on the post itself, oldest first. */
    val floors: List<ForumComment> = emptyList(),
    /** The replies by the id of their floor. */
    val replies: Map<Long, ForumReplies> = emptyMap(),
    /** Where the next floors start; 0 when all are loaded. */
    val next: Long = 0,
    val loading: Boolean = false,
    val error: String? = null,
    /** The post as the list shows it, while [post] is not loaded yet. */
    val preview: ForumPost? = null,
) {
    /** Adds floors, replacing those already loaded. */
    fun with(page: List<ForumComment>): ForumThread = copy(floors = floors.merged(page))

    /** Changes the replies on one floor. */
    fun onFloor(floor: Long, change: (ForumReplies) -> ForumReplies): ForumThread =
        copy(replies = replies + (floor to change(replies[floor] ?: ForumReplies())))

    /** Adds replies to a floor. */
    fun withReplies(floor: Long, page: List<ForumComment>): ForumThread =
        onFloor(floor) { it.copy(comments = it.comments.merged(page), open = true) }

    /** Moves the counters of the post by [all] and of [floor] by [replies]. */
    fun counted(all: Int, floor: Long = 0, replies: Int = 0): ForumThread = copy(
        post = post?.let { it.copy(comments = (it.comments + all).coerceAtLeast(0)) },
        floors = floors.map { if (it.id == floor) it.copy(replies = (it.replies + replies).coerceAtLeast(0)) else it },
    )

    /** Replaces one comment wherever it is shown. */
    fun updated(comment: ForumComment): ForumThread = copy(
        floors = floors.map { if (it.id == comment.id) comment else it },
        replies = replies.mapValues { (_, floor) -> floor.copy(comments = floor.comments.map { if (it.id == comment.id) comment else it }) },
    )

    /** The floor [comment] stands on; its own id for a floor. */
    fun floorOf(comment: ForumComment): Long =
        replies.entries.firstOrNull { (_, floor) -> floor.comments.any { it.id == comment.id } }?.key ?: comment.id

    /** Leaves out one comment, and with a floor also its replies. */
    fun without(comment: ForumComment): ForumThread {
        val shown = if (comment.isPublic) 1 else 0
        val floor = floorOf(comment)
        if (floor == comment.id) {
            return copy(floors = floors.filterNot { it.id == comment.id }, replies = replies - comment.id).counted(-shown - comment.replies)
        }
        return onFloor(floor) { all -> all.copy(comments = all.comments.filterNot { it.id == comment.id }) }.counted(-shown, floor, -1)
            .let { thread -> thread.copy(floors = thread.floors.filterNot { it.gone && it.replies == 0 }) }
    }
}

/** A post or comment that waits for review, was reported or was removed. */
@Immutable
data class ForumCase(
    /** "post" or "comment". */
    val kind: String,
    val id: Long,
    /** The post it belongs to; 0 when it was deleted. */
    val post: Long = 0,
    /** Title of the post; empty for a report. */
    val title: String = "",
    val body: String = "",
    val author: Person? = null,
    /** Unix milliseconds. */
    val at: Long = 0,
    val held: Boolean = false,
    val removed: Boolean = false,
    /** Whether the content no longer exists. */
    val gone: Boolean = false,
    /** How many users reported it. */
    val reports: Int = 0,
    val reasons: List<String> = emptyList(),
    val notes: String = "",
    /** What the automatic review says about it. */
    val hint: String = "",
) {
    val key: String get() = "$kind/$id"
}

/** A user who cannot post in the community. */
@Immutable
data class ForumBan(
    /** The user; null when the account no longer exists. */
    val user: Person?,
    val reason: String = "",
    /** Unix milliseconds. */
    val at: Long = 0,
    /** When the ban ends; null for a permanent one. */
    val until: Long? = null,
    /** Whether the signed-in user may lift it. */
    val canLift: Boolean = false,
) {
    val key: String get() = "ban/${user?.id}/$at"

    companion object {
        /** Lengths of a ban; 0 is permanent. */
        val Days = listOf(1, 3, 7, 30, 0)
    }
}

/** One list of the moderators. */
@Immutable
data class ForumCases(
    /** One of [Views]. */
    val view: String = Held,
    val items: List<ForumCase> = emptyList(),
    val bans: List<ForumBan> = emptyList(),
    /** Number of the next page; 0 on the last one. */
    val next: Int = 0,
    /** How many entries wait in [Held] and [Reports]. */
    val held: Int = 0,
    val reports: Int = 0,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
) {
    fun count(view: String): Int = when (view) {
        Held -> held
        Reports -> reports
        else -> 0
    }

    /** Adds the next page. */
    fun with(page: List<ForumCase>, bans: List<ForumBan>, next: Int): ForumCases =
        copy(items = (items + page).distinctBy { it.key }, bans = (this.bans + bans).distinctBy { it.key }, next = next, loaded = true, loading = false, error = null)

    /** Leaves out an entry that was dealt with. */
    fun without(key: String): ForumCases {
        val left = items.filterNot { it.key == key }
        val taken = items.size - left.size
        return copy(
            items = left,
            bans = bans.filterNot { it.key == key },
            held = if (view == Held) (held - taken).coerceAtLeast(0) else held,
            reports = if (view == Reports) (reports - taken).coerceAtLeast(0) else reports,
        )
    }

    companion object {
        const val Held = "held"
        const val Reports = "reports"
        const val Removed = "removed"
        const val Bans = "bans"
        val Views = listOf(Held, Reports, Removed, Bans)
    }
}

/** Whether the signed-in user is the owner of the community or a moderator. */
val FriendsUi.isForumStaff: Boolean get() = role > 0

/** Whether the signed-in user may remove what [author] wrote. */
fun FriendsUi.canManage(author: Person?): Boolean = role == 2 || role == 1 && (author?.role ?: 0) == 0

/** A post being written. */
@Immutable
data class ForumDraft(
    val board: String = initialBoards.first().key,
    val title: String = "",
    val body: RichText = RichText.Empty,
    /** Number of the attached group, or empty. */
    val group: String = "",
    val id: String = "",
    /** When the draft was last kept, in Unix milliseconds. */
    val at: Long = 0,
    val photos: List<String> = emptyList(),
) {
    /** Whether nothing is written yet. */
    val isEmpty: Boolean get() = title.isBlank() && body.text.isBlank() && photos.isEmpty()

    /** What is wrong with the draft, or null. */
    val problem: String?
        get() = when {
            title.isBlank() -> "title_empty"
            title.trim().length > ForumPost.TitleLimit -> "title_long"
            body.text.isBlank() -> "empty"
            body.text.trim().length > ForumPost.BodyLimit -> "long"
            else -> null
        }
}

/** The first [limit] UTF-16 units of the text, without half a character at the end. */
fun String.limited(limit: Int): String = when {
    length <= limit -> this
    this[limit - 1].isHighSurrogate() -> take(limit - 1)
    else -> take(limit)
}

/** What came of a post or a comment: its number, or the [error] with the [blocked] parts of the text. */
data class Published(val error: String? = null, val blocked: List<String> = emptyList(), val id: Long = 0, val held: Boolean = false)
