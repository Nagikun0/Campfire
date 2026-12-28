package top.mccampfire.app.friends

import android.widget.Toast
import kotlinx.coroutines.withContext
import org.json.JSONArray
import top.mccampfire.app.R
import android.content.Context
import android.os.SystemClock
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

/** The community of the signed-in account, reached over the connection of [friends]. Used on the main thread. */
class ForumCenter(private val context: Context, private val friends: FriendCenter) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val catalog = BoardCatalog(context)
    internal val boards = catalog.boards
    private val posts = Shelf(ForumFeed.All)
    private val mutableThread = MutableStateFlow<ForumThread?>(null)

    /** The posts opened before with their first comments, the one left last at the end. */
    private val kept = LinkedHashMap<Long, ForumThread>()
    private var profilePreview: Pair<PublicProfile, ForumFeed>? = null

    internal fun passProfile(profile: PublicProfile, feed: ForumFeed) {
        profilePreview = profile.copy(social = null) to feed.copy(loading = false)
    }

    internal fun takeProfile(user: String): Pair<PublicProfile, ForumFeed>? {
        val preview = profilePreview
        profilePreview = null
        return preview?.takeIf { it.first.person.id == user }
    }
    /** The lists of the boards left behind, shown while their newest posts load. */
    private val boardFeeds = HashMap<String, ForumFeed>()

    /** The first answer of the interactions page by filter. */
    private val notices = HashMap<String, JSONObject>()

    /** The profiles opened before with their posts, the one opened last at the end. */
    private val profiles = LinkedHashMap<String, Pair<PublicProfile, ForumFeed>>()

    internal fun cachedProfile(user: String): Pair<PublicProfile, ForumFeed>? = profiles[user]

    internal fun keepProfile(profile: PublicProfile, feed: ForumFeed) {
        val id = profile.person.id
        profiles.remove(id)
        profiles[id] = profile.copy(social = null) to feed.copy(loading = false, error = null)
        if (profiles.size > KeptProfiles) profiles.remove(profiles.keys.first())
    }

    /** The messages of [filter] as last received; a filter not opened yet takes them from the full list. */
    internal fun cachedNotices(filter: String): List<Interaction> {
        val own = notices[filter]
        val row = own ?: notices["all"] ?: return emptyList()
        val messages = friends.interactionPage(row)?.messages.orEmpty()
        return when {
            own != null -> messages
            filter == "likes" -> messages.filter { it.like }
            filter == "follows" -> messages.filter { it.follow }
            else -> messages.filter { it.kind == "comment" || it.kind == "reply" || it.kind == "mention" }
        }
    }

    internal fun keepNotices(filter: String, answer: JSONObject) {
        val row = JSONObject()
        listOf("messages", "revision", "next").forEach { row.put(it, answer.opt(it)) }
        notices[filter] = row
        friends.keepAnswer(StoredNotices + filter, row.toString())
    }

    /** Marks the kept copies of the messages [ids], or of all messages, as read. */
    internal fun noticesRead(ids: Collection<Long>?) {
        notices.forEach { (filter, row) ->
            val messages = row.optJSONArray("messages") ?: return@forEach
            var changed = false
            for (i in 0 until messages.length()) {
                val message = messages.optJSONObject(i) ?: continue
                if (message.optBoolean("unread") && (ids == null || message.optLong("id") in ids)) {
                    message.put("unread", false)
                    changed = true
                }
            }
            if (changed) friends.keepAnswer(StoredNotices + filter, row.toString())
        }
    }

    /** Drops every list kept for the next visit. */
    internal fun forgetLists() {
        boardFeeds.clear()
        notices.clear()
        profiles.clear()
        friends.dropAnswers(StoredPrefix)
    }

    /** Shows the lists this device keeps for [account] until the service answers. */
    private suspend fun restore(account: String) {
        val stored = friends.storedAnswers(account, StoredPrefix)
        val rows = withContext(Dispatchers.Default) { stored.mapValues { (_, body) -> runCatching { JSONObject(body) }.getOrNull() } }
        if (account != friends.state.value.myId) return
        for ((name, body) in rows) {
            try {
                val row = body ?: throw JSONException(name)
                if (name.startsWith(StoredNotices)) {
                    notices.getOrPut(name.removePrefix(StoredNotices)) { row }
                } else if (name.startsWith(StoredFeed)) {
                    val total = if (row.has("total")) row.getInt("total") else null
                    val list = ForumFeed(name.removePrefix(StoredFeed), total = total)
                    showStored(list.with(row.rows("posts", ::post), row.getLong("next")))
                }
            } catch (_: JSONException) {
                friends.dropAnswers(name)
            }
        }
    }

    /** Puts a stored list where no posts have arrived yet. */
    private fun showStored(stored: ForumFeed) {
        fun ForumFeed.filled() = if (posts == null && query.isEmpty() && board == stored.board) {
            copy(posts = stored.posts, next = stored.next, total = stored.total)
        } else {
            this
        }
        when (stored.board) {
            ForumFeed.Mine -> mine.change { it.filled() }
            ForumFeed.Saved -> saved.change { it.filled() }
            else -> {
                boardFeeds.getOrPut(stored.board) { stored }
                posts.change { it.filled() }
            }
        }
    }

    private val mutableCases = MutableStateFlow(ForumCases())
    private var casesTurn = 0
    private val mutableDraft = MutableStateFlow(ForumDraft())
    private val mutableDrafts = MutableStateFlow<List<ForumDraft>?>(null)
    private val changing = HashSet<String>()
    private var threadTurn = 0
    private var sending: Pair<String, String>? = null
    private var store: DraftStore? = null

    /** Whether the open draft was changed after it was opened. */
    private var touched = false
    private var keeping: Job? = null
    private var writing: Deferred<Boolean>? = null

    val feed: StateFlow<ForumFeed> = posts.feed

    /** The posts the user saved. */
    val saved = Shelf(ForumFeed.Saved)
    val mine = Shelf(ForumFeed.Mine)
    internal val ranking = Shelf(ForumFeed.All)
    internal val search = Shelf(ForumFeed.All)

    internal class Progress(val level: Int, val points: Long, val start: Int, val next: Int?, val checked: Boolean, val streak: Int)
    private val progress = MutableStateFlow<Progress?>(null)
    internal val points = progress.asStateFlow()

    internal suspend fun checkIn(claim: Boolean): String? =
        ask(if (claim) "points.checkin" else "points.status") { reward(it) }

    private fun reward(row: JSONObject) {
        val level = row.getInt("level")
        if (row.has("checked") || progress.value != null) {
            progress.value = Progress(
                level, row.getLong("points"), row.getInt("start"), row.optInt("next").takeIf { it > 0 },
                row.optBoolean("checked", progress.value?.checked == true), row.optInt("streak", progress.value?.streak ?: 0),
            )
        }
        val earned = row.optInt("earned")
        if (earned > 0) {
            val text = if (row.optBoolean("levelUp")) context.getString(R.string.points_upgrade, earned, level) else context.getString(R.string.points_earned, earned)
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    /** The post opened last. */
    val thread: StateFlow<ForumThread?> = mutableThread.asStateFlow()

    /** The list the moderators see. */
    val cases: StateFlow<ForumCases> = mutableCases.asStateFlow()

    /** The draft opened last. */
    val draft: StateFlow<ForumDraft> = mutableDraft.asStateFlow()

    /** The drafts of the account on this device, the one changed last first; null until they are read. */
    val drafts: StateFlow<List<ForumDraft>?> = mutableDrafts.asStateFlow()

    /** Whether the posts are old enough to load again. */
    val isStale: Boolean get() = posts.isStale

    val photosEnabled = MutableStateFlow<Boolean?>(null)

    /** The community pages on the screen, the one on top at the end; 0 stands for the list of posts. */
    private val pages = MutableStateFlow(emptyList<Long>())
    private val mutableNewPosts = MutableStateFlow(emptySet<Long>())

    /** Posts published since the list was loaded. */
    val newPosts: StateFlow<Set<Long>> = mutableNewPosts.asStateFlow()

    init {
        scope.launch { friends.state.map { it.myId }.distinctUntilChanged().collect(::reset) }
        scope.launch {
            combine(pages, friends.state.map { it.stage == FriendsStage.Online }.distinctUntilChanged()) { shown, online -> shown.lastOrNull() to online }
                .distinctUntilChanged()
                .collectLatest { (page, online) ->
                    if (!online) return@collectLatest
                    if (page == null) friends.request("forum.watch") else friends.request("forum.watch", "post" to page)
                }
        }
        scope.launch { friends.forumNews.collect { news -> launch { receiveNews(news) } } }
    }

    /** Says that a page is on the screen, to receive what others publish there: a post, or 0 for the list of posts. */
    fun watch(page: Long) = pages.update { it + page }

    /** Says that a page left the screen. */
    fun unwatch(page: Long) = pages.update { it - page }

    private suspend fun receiveNews(news: JSONObject) {
        val state = friends.state.value
        val author = news.optString("author")
        if (author == state.myId || state.blocked.any { it.id == author }) return
        val post = news.optLong("post")
        val comment = news.optLong("comment")
        if (comment != 0L) return addComment(post, comment, news.optLong("floor"))
        val now = feed.value
        val shown = now.posts ?: return
        if ((now.board == ForumFeed.All || now.board == news.optString("board")) && shown.none { it.id == post }) mutableNewPosts.update { it + post }
    }

    /** Adds a comment of another user to the open post. */
    private suspend fun addComment(post: Long, id: Long, floor: Long) {
        fun known(thread: ForumThread) = if (floor == 0L) thread.floors else thread.replies[floor]?.comments.orEmpty()
        val open = mutableThread.value?.takeIf { it.id == post && it.post != null } ?: return
        val replies = open.replies[floor]
        if (if (floor == 0L) open.next != 0L else replies?.loaded != true || replies.next != 0L) {
            changeThread(post) { it.counted(1, floor, 1) }
            return
        }
        var added: ForumComment? = null
        ask("forum.comments", "post" to post, "floor" to floor, "after" to id - 1) { answer ->
            added = answer.rows("comments", ::comment).firstOrNull { it.id == id }
        }
        val fresh = added ?: return
        changeThread(post) { thread ->
            when {
                known(thread).any { it.id == id } -> thread
                floor == 0L -> thread.with(listOf(fresh)).counted(1)
                else -> thread.onFloor(floor) { it.copy(comments = (it.comments + fresh).sortedBy(ForumComment::id)) }.counted(1, floor, 1)
            }
        }
    }

    /** Leaves the data of the last account and reads the drafts of [account]. */
    private fun reset(account: String) {
        photosEnabled.value = null
        keep()
        touched = false
        threadTurn++
        sending = null
        posts.reset(ForumFeed.All)
        saved.reset(ForumFeed.Saved)
        mine.reset(ForumFeed.Mine)
        ranking.reset(ForumFeed.All)
        search.reset(ForumFeed.All)
        progress.value = null
        revision = null
        mutableThread.value = null
        kept.clear()
        profilePreview = null
        boardFeeds.clear()
        notices.clear()
        profiles.clear()
        if (account.isNotEmpty()) scope.launch { restore(account) }
        casesTurn++
        mutableCases.value = ForumCases()
        mutableDraft.value = ForumDraft()
        mutableDrafts.value = null
        val opened = if (account.isEmpty()) null else DraftStore(context, account)
        store = opened
        if (opened != null) scope.launch {
            val found = opened.all()
            if (store === opened) mutableDrafts.update { (it.orEmpty() + found).distinctBy(ForumDraft::id) }
        }
    }

    /** Sends a request and reads its answer; returns the error, or null. */
    private suspend fun ask(op: String, vararg fields: Pair<String, Any>, read: (JSONObject) -> Unit = {}): String? = read(friends.request(op, *fields), read)

    /** Reads an [answer]; returns its error, or null. */
    private fun read(answer: JSONObject, read: (JSONObject) -> Unit): String? {
        answer.optJSONArray("boardDetails")?.let(catalog::update)
        answer.optString("error").ifEmpty { null }?.let { return it }
        if (answer.has("boardDetails") || answer.has("photosEnabled")) photosEnabled.value = answer.optBoolean("photosEnabled")
        return try {
            answer.optJSONObject("reward")?.let(::reward)
            read(answer)
            null
        } catch (_: JSONException) {
            "unavailable"
        }
    }

    private fun author(row: JSONObject): Person? = row.optJSONObject("author")?.let(friends::person)

    private fun post(row: JSONObject) = ForumPost(
        id = row.getLong("id"),
        author = author(row),
        board = row.getString("board"),
        title = row.getString("title"),
        body = row.getString("body"),
        held = row.optBoolean("held"),
        removed = row.optBoolean("removed"),
        likes = row.getInt("likes"),
        liked = row.optBoolean("liked"),
        at = row.getLong("at") * 1000,
        comments = row.getInt("comments"),
        style = row.optString("style"),
        group = row.optJSONObject("group")?.let(friends::groupCard),
        saved = row.optBoolean("saved"),
        pinned = row.optBoolean("pinned"),
        locked = row.optBoolean("locked"),
        editedAt = row.optLong("edited_at"),
        photos = if (row.has("photos")) row.rows("photos") { ForumPhoto(it.getString("id"), it.optInt("state", 1)) } else emptyList(),
    )

    private fun comment(row: JSONObject): ForumComment {
        val reply = row.optJSONObject("reply")
        return ForumComment(
            id = row.getLong("id"),
            author = author(row),
            body = row.getString("body"),
            held = row.optBoolean("held"),
            removed = row.optBoolean("removed"),
            likes = row.getInt("likes"),
            liked = row.optBoolean("liked"),
            at = row.getLong("at") * 1000,
            replies = row.optInt("replies"),
            gone = row.optBoolean("gone"),
            replyId = reply?.getLong("id") ?: 0,
            replyTo = reply?.let(::author),
            mentions = row.optJSONArray("at_users")?.let { users -> (0 until users.length()).map { friends.person(users.getJSONObject(it)) } }.orEmpty(),
        )
    }

    private fun <T> JSONObject.rows(name: String, read: (JSONObject) -> T): List<T> {
        val rows = getJSONArray(name)
        return (0 until rows.length()).map { read(rows.getJSONObject(it)) }
    }

    // ======================== Posts ========================

    /** Shows the posts of [board]. */
    fun select(board: String) {
        val now = feed.value
        if (board == now.board) return
        if (now.posts != null && now.query.isEmpty()) boardFeeds[now.board] = now.copy(loading = false, error = null)
        posts.reset(board, boardFeeds[board])
        refresh()
    }

    /** Loads the newest posts of the current board. */
    fun refresh() = posts.refresh()

    /** Loads the next page of posts. */
    fun loadMore() = posts.loadMore()

    /** A list of posts that loads page by page. */
    inner class Shelf internal constructor(board: String) {
        private val mutableFeed = MutableStateFlow(ForumFeed(board))
        private var turn = 0
        private var loadedAt = 0L

        val feed: StateFlow<ForumFeed> = mutableFeed.asStateFlow()

        /** Whether the posts are old enough to load again. */
        val isStale: Boolean get() = loadedAt == 0L || SystemClock.elapsedRealtime() - loadedAt > FeedMillis

        /** Turns the list to [board], empty or showing [known]. */
        internal fun reset(board: String, known: ForumFeed? = null) {
            turn++
            if (board == ForumFeed.All || this === posts) mutableNewPosts.value = emptySet()
            loadedAt = 0
            mutableFeed.value = known ?: ForumFeed(board)
        }

        internal fun find(query: String) {
            turn++
            loadedAt = 0
            mutableFeed.value = ForumFeed(query = query)
            if (query.isNotEmpty()) refresh()
        }

        internal fun change(change: (ForumFeed) -> ForumFeed) = mutableFeed.update(change)

        /** Loads the first page. */
        fun refresh() = load(first = true)

        /** Loads the next page. */
        fun loadMore() {
            val now = mutableFeed.value
            if (!now.loading && now.next != 0L) load(first = false)
        }

        private fun load(first: Boolean) {
            val started = ++turn
            val now = mutableFeed.value
            val before = if (first) 0 else now.next
            mutableFeed.value = now.copy(loading = true, error = null)
            scope.launch {
                var page = emptyList<ForumPost>()
                var next = 0L
                var total: Int? = null
                var local = false
                var answer: JSONObject? = null
                val read: (JSONObject) -> Unit = {
                    answer = it
                    page = it.rows("posts", ::post)
                    local = now.query.isNotEmpty() && !it.optBoolean("searched")
                    if (local) page = page.filter { post -> post.matchesPreview(now.query) }
                    next = it.getLong("next")
                    if (it.has("total")) total = it.getInt("total")
                }
                val error = when (now.board) {
                    ForumFeed.Hot -> ask("forum.feed", "sort" to "hot", "before" to before, read = read)
                    ForumFeed.Mine -> ask("forum.mine", "before" to before, read = read)
                    ForumFeed.Saved -> ask("forum.saved", "before" to before, read = read)
                    else -> if (now.query.isEmpty()) {
                        ask("forum.feed", "board" to now.board, "before" to before, "fresh" to newPosts.value.isNotEmpty(), read = read)
                    } else {
                        ask("forum.feed", "query" to now.query, "before" to before, read = read)
                    }
                }
                if (started != turn) return@launch
                if (error == "invalid" && this@Shelf === posts && now.board.isNotEmpty() && boards.value.none { it.key == now.board }) {
                    select(ForumFeed.All)
                    return@launch
                }
                if (error == null && first) {
                    loadedAt = SystemClock.elapsedRealtime()
                    if (this@Shelf === posts) mutableNewPosts.value = emptySet()
                    val own = this@Shelf === posts || this@Shelf === mine || this@Shelf === saved
                    if (own && now.query.isEmpty()) answer?.let { keepFeed(now.board, it) }
                }
                if (error == "closed") forgetLists()
                mutableFeed.update {
                    when {
                        error == "closed" -> ForumFeed(it.board, error = error, query = now.query)
                        error != null -> it.copy(loading = false, error = error)
                        first -> ForumFeed(it.board, total = total, query = now.query, locallyFiltered = local).with(page, next)
                        else -> it.copy(locallyFiltered = local).with(page, next)
                    }
                }
            }
        }
    }

    /** Writes the first page of a list to this device. */
    private fun keepFeed(board: String, answer: JSONObject) {
        val row = JSONObject()
        listOf("posts", "next", "total").forEach { name -> answer.opt(name)?.let { row.put(name, it) } }
        friends.keepAnswer(StoredFeed + board) { row.toString() }
    }

    private fun changeLists(change: (ForumFeed) -> ForumFeed) {
        boardFeeds.entries.forEach { it.setValue(change(it.value)) }
        posts.change(change)
        saved.change(change)
        mine.change(change)
        ranking.change(change)
        search.change(change)
    }

    // ======================== One post ========================

    /** Loads one page of public posts without changing the main feed. */
    internal suspend fun authorPosts(user: String, feed: ForumFeed): ForumFeed {
        var page = feed
        val error = ask("forum.author", "user" to user, "before" to feed.next) {
            page = feed.with(it.rows("posts", ::post).filter { post -> post.isPublic && post.author?.id == user }, it.getLong("next"))
        }
        return page.copy(loading = false, error = error)
    }

    /** Keeps the full list and open replies while another post is on top. */
    internal fun keepPosition(id: Long) {
        val thread = mutableThread.value?.takeIf { it.id == id && it.post != null } ?: return
        kept.remove(id)
        kept[id] = thread.copy(loading = false, replies = thread.replies.mapValues { it.value.copy(loading = false) })
        if (kept.size > KeptPosts) kept.remove(kept.keys.first())
    }

    internal fun previousThread(id: Long): ForumThread? = kept[id]

    /** Loads a post with its first comments. */
    fun open(id: Long, target: Long = 0) {
        val turn = ++threadTurn
        mutableThread.value?.takeIf { it.id != id && it.id !in kept }?.let(::remember)
        val current = mutableThread.value?.takeIf { it.id == id }
        val earlier = kept.remove(id)
        val known = current ?: earlier ?: ForumThread(id, preview = listed(id))
        mutableThread.value = known.copy(loading = true, error = null)
        scope.launch {
            var fresh = ForumThread(id)
            val locating = if (target > 0) async { friends.request("forum.locate", "post" to id, "comment" to target) } else null
            val error = ask("forum.open", "post" to id, "floor" to 0) {
                fresh = ForumThread(id, post(it.getJSONObject("post")), it.rows("comments", ::comment), next = it.getLong("next"))
            }
            if (locating != null && error == null && turn == threadTurn) {
                val problem = read(locating.await()) { page ->
                    val floor = page.getLong("floor")
                    fresh = fresh.with(page.rows("comments", ::comment))
                    page.optJSONObject("replies")?.let { replies ->
                        fresh = fresh.withReplies(floor, replies.rows("comments", ::comment))
                    }
                }
                if (problem != null) fresh = fresh.copy(error = problem)
            }
            if (turn != threadTurn) return@launch
            val shown = mutableThread.value?.takeIf { it.id == id } ?: known
            mutableThread.value = when (error) {
                null -> if (target > 0) fresh else if (earlier != null && fresh.next != 0L && shown.floors.lastOrNull()?.id?.let { it > fresh.next } == true) {
                    fresh.with(shown.floors.filter { it.id > fresh.next }).copy(next = shown.next, replies = shown.replies)
                } else if (earlier != null) fresh.copy(replies = shown.replies) else fresh
                "post_gone", "closed" -> ForumThread(id, error = error)
                else -> shown.copy(loading = false, error = error)
            }
            fresh.post?.let { post -> changeLists { it.updated(post) } }
            if (error == "post_gone") dropPost(id)
        }
    }

    /** Keeps the loaded beginning of [thread] for the next time it is opened. */
    private fun remember(thread: ForumThread) {
        if (thread.post == null) return
        val floors = thread.floors.take(KeptComments)
        kept.remove(thread.id)
        kept[thread.id] = thread.copy(
            floors = floors,
            replies = emptyMap(),
            next = if (thread.floors.size > KeptComments) floors.last().id else thread.next,
            loading = false,
            error = null,
        )
        if (kept.size > KeptPosts) kept.remove(kept.keys.first())
    }

    /** The post with [id] as a list shows it, its text cut short. */
    internal fun listed(id: Long): ForumPost? {
        val post = posts.feed.value.posts?.firstOrNull { it.id == id }
            ?: mine.feed.value.posts?.firstOrNull { it.id == id }
            ?: saved.feed.value.posts?.firstOrNull { it.id == id }
            ?: boardFeeds.values.firstNotNullOfOrNull { list -> list.posts?.firstOrNull { it.id == id } }
            ?: return null
        return if (post.body.length < ExcerptLength) post else post.copy(body = "${post.body}…")
    }

    /** Loads the next floors of the opened post. */
    fun loadMoreComments() {
        val now = mutableThread.value ?: return
        if (now.loading || now.next == 0L) return
        val turn = ++threadTurn
        mutableThread.value = now.copy(loading = true, error = null)
        scope.launch {
            var page = emptyList<ForumComment>()
            var next = 0L
            val error = ask("forum.comments", "post" to now.id, "floor" to 0, "after" to now.next) {
                page = it.rows("comments", ::comment)
                next = it.getLong("next")
            }
            if (turn != threadTurn) return@launch
            mutableThread.update {
                if (error == null) it?.with(page)?.copy(next = next, loading = false) else it?.copy(loading = false, error = error)
            }
        }
    }

    /** Shows or hides the replies on a floor. */
    fun toggleReplies(floor: Long) {
        val open = mutableThread.value ?: return
        val now = open.replies[floor]
        changeThread(open.id) { it.onFloor(floor) { all -> all.copy(open = now?.open != true) } }
        if (now?.loaded != true) scope.launch { loadReplies(open.id, floor) }
    }

    /** Loads the next replies on a floor; returns the error, or null. */
    suspend fun loadReplies(post: Long, floor: Long): String? {
        val now = mutableThread.value?.takeIf { it.id == post }?.replies?.get(floor) ?: ForumReplies()
        if (now.loading || now.loaded && now.next == 0L) return null
        changeThread(post) { it.onFloor(floor) { all -> all.copy(loading = true) } }
        var page = emptyList<ForumComment>()
        var next = 0L
        val error = ask("forum.comments", "post" to post, "floor" to floor, "after" to now.next) {
            page = it.rows("comments", ::comment)
            next = it.getLong("next")
        }
        changeThread(post) { thread ->
            if (error == null) {
                thread.withReplies(floor, page).onFloor(floor) { it.copy(next = next, loaded = true, loading = false) }
            } else {
                thread.onFloor(floor) { it.copy(loading = false, open = it.loaded && it.open) }
            }
        }
        return error
    }

    private fun changeThread(id: Long, change: (ForumThread) -> ForumThread) {
        mutableThread.update { if (it?.id == id) change(it) else it }
        mutableThread.value?.takeIf { it.id == id }?.post?.let { post -> changeLists { it.updated(post) } }
    }

    private fun dropPost(id: Long) {
        kept.remove(id)
        changeLists { it.dropped(id) }
    }

    // ======================== Drafts ========================

    /** Opens an empty draft and returns its id; without a [board] it takes the one used last. */
    fun newDraft(board: String?): String {
        keep()
        touched = false
        val now = mutableDraft.value
        val id = now.id.takeIf { it.isNotEmpty() && now.isEmpty } ?: UUID.randomUUID().toString()
        val choices = boards.value.writable(friends.state.value.isForumStaff)
        val selected = choices.find { it.key == (board ?: now.board) } ?: choices.firstOrNull()
        mutableDraft.value = ForumDraft(selected?.key.orEmpty(), id = id)
        return id
    }

    /** Opens the draft with [id]; an id that is not on this device opens an empty one. */
    fun openDraft(id: String) {
        val known = mutableDrafts.value ?: return
        if (mutableDraft.value.id == id) return
        keep()
        touched = false
        mutableDraft.value = known.firstOrNull { it.id == id } ?: ForumDraft(id = id)
    }

    /** Changes the open draft and keeps it within a moment. */
    fun edit(change: (ForumDraft) -> ForumDraft) {
        mutableDraft.update(change)
        touched = true
        if (keeping?.isActive != true) keeping = scope.launch {
            delay(KeepMillis)
            keep()
        }
    }

    /** Puts the open draft into the drafts of this device; one without a text leaves them. */
    private fun keep() {
        val now = mutableDraft.value
        val known = mutableDrafts.value?.firstOrNull { it.id == now.id }
        if (!touched || now == known) return
        if (now.isEmpty) {
            if (known != null) deleteDraft(now.id)
            return
        }
        val kept = now.copy(at = System.currentTimeMillis())
        mutableDraft.value = kept
        mutableDrafts.update { all -> listOf(kept) + all.orEmpty().filterNot { it.id == kept.id } }
        writing = store?.let { scope.async { it.save(kept) } }
    }

    /** Ends the work on the draft with [id]; calls [onKept] when its changes are on this device. */
    fun closeDraft(id: String, onKept: () -> Unit) {
        if (mutableDraft.value.id != id || !touched) return
        keep()
        touched = false
        val last = writing
        if (!mutableDraft.value.isEmpty) scope.launch { if (last?.await() == true) onKept() }
    }

    fun deleteDraft(id: String) {
        mutableDrafts.update { all -> all?.filterNot { it.id == id } }
        store?.let { scope.launch { it.delete(id) } }
    }

    // ======================== Publishing ========================

    /** The key of a text: the same one until the text changes or is published. */
    private fun keyFor(content: String): String {
        sending?.let { (sent, key) -> if (sent == content) return key }
        return UUID.randomUUID().toString().also { sending = content to it }
    }

    /** Publishes the open draft and takes it out of the drafts. */
    suspend fun publish(): Published {
        val post = mutableDraft.value.let { it.copy(title = it.title.trim()) }
        if (boards.value.writable(friends.state.value.isForumStaff).none { it.key == post.board }) return Published("board_denied")
        post.problem?.let { return Published(it) }
        var id = 0L
        val group = post.group.takeIf { id -> friends.state.value.attachable.any { it.id == id } }.orEmpty()
        val key = UUID.nameUUIDFromBytes("${post.id}/${post.board}/$group/${post.title}/${post.body.text}/${post.body.style}/${post.photos.joinToString()}".toByteArray()).toString()
        val answer = friends.request(
            "forum.publish",
            "key" to key,
            "board" to post.board,
            "title" to post.title,
            "body" to post.body.text,
            "style" to post.body.style,
            "photos" to org.json.JSONArray(post.photos),
            "group" to group,
        )
        val error = read(answer) { id = it.getLong("post") }
        if (error == "board_denied" || error == "invalid") refresh()
        if (error == null) {
            touched = false
            deleteDraft(post.id)
            refresh()
            if (mine.feed.value.posts != null) mine.refresh()
        }
        return Published(error, BlockedWords.read(answer.optJSONArray("words")), id)
    }

    internal class Revision(val post: ForumPost) {
        val original = ForumDraft(post.board, post.title, RichText.of(post.body, post.style), post.group?.id.orEmpty())
        val content = MutableStateFlow(original)
    }

    internal var revision: Revision? = null

    internal suspend fun saveRevision(edit: Revision): Published {
        val post = edit.post
        val content = edit.content.value
        content.problem?.let { return Published(it) }
        val answer = friends.request(
            "forum.edit", "post" to post.id, "edited_at" to post.editedAt,
            "title" to content.title.trim(), "body" to content.body.text, "style" to content.body.style, "group" to content.group,
        )
        val error = read(answer) {
            val held = it.getBoolean("held")
            val edited = post.copy(
                title = content.title.trim(), body = content.body.text, style = content.body.style, held = held,
                editedAt = it.getLong("edited_at"),
                group = friends.state.value.attachable.firstOrNull { group -> group.id == content.group }
                    ?: post.group?.takeIf { group -> group.id == content.group },
            )
            kept.remove(post.id)
            changeThread(post.id) { thread -> thread.copy(post = edited) }
            changeLists { feed ->
                if (held && feed.board != ForumFeed.Mine) feed.dropped(post.id)
                else feed.copy(posts = feed.posts?.map { old -> if (old.id == edited.id) edited else old })
            }
        }
        return Published(error, BlockedWords.read(answer.optJSONArray("words")), post.id, answer.optBoolean("held"))
    }

    /** Joins the group attached to [post]; returns the error, or null. */
    suspend fun join(post: ForumPost): String? = post.group?.let { friends.groupAct("join", it.id, "post" to post.id) }

    /** Publishes a comment under [post] that answers [target], if any. */
    suspend fun comment(post: Long, text: String, target: ForumComment?, mentions: List<String> = emptyList()): Published {
        val reply = target?.id ?: 0
        val body = text.trim()
        if (body.isEmpty()) return Published("empty")
        var id = 0L
        val answer = friends.request("forum.comment", "key" to keyFor("$post/$reply/$body"), "post" to post, "body" to body, "reply" to reply, "at" to JSONArray(mentions))
        read(answer) { id = it.getLong("comment") }?.let { return Published(it, BlockedWords.read(answer.optJSONArray("words"))) }
        sending = null
        val floor = target?.let { mutableThread.value?.floorOf(it) } ?: 0
        if (floor != 0L && mutableThread.value?.replies?.get(floor)?.loaded != true) loadReplies(post, floor)
        var own: ForumComment? = null
        ask("forum.comments", "post" to post, "floor" to floor, "after" to id - 1) { answer ->
            own = answer.rows("comments", ::comment).firstOrNull { it.id == id }
        }
        val added = own ?: return Published(id = id)
        changeThread(post) { thread ->
            val shown = if (added.isPublic) 1 else 0
            if (floor == 0L) thread.with(listOf(added)).counted(shown) else thread.withReplies(floor, listOf(added)).counted(shown, floor, 1)
        }
        return Published(id = id)
    }

    /** Likes [item], or takes the like back; shown at once and undone on an error, which is returned. */
    suspend fun like(item: ForumItem): String? {
        val name = "${item.kind}/${item.id}"
        if (!changing.add(name)) return null
        val open = mutableThread.value ?: return null
        fun show(likes: Int, liked: Boolean) = changeThread(open.id) { thread ->
            when (item) {
                is ForumPost -> thread.copy(post = thread.post?.let { if (it.id == item.id) it.copy(likes = likes, liked = liked) else it })
                is ForumComment -> thread.updated(item.copy(likes = likes, liked = liked))
            }
        }
        try {
            show((item.likes + if (item.liked) -1 else 1).coerceAtLeast(0), !item.liked)
            var likes = 0
            var liked = false
            ask("forum.like", item.kind to item.id, "on" to !item.liked) {
                likes = it.getInt("likes")
                liked = it.getBoolean("liked")
            }?.let {
                show(item.likes, item.liked)
                return it
            }
            show(likes, liked)
            return null
        } finally {
            changing.remove(name)
        }
    }

    /** Saves [post], or takes it out of the saved posts; shown at once and undone on an error, which is returned. */
    suspend fun save(post: ForumPost): String? {
        val name = "save/${post.id}"
        if (!changing.add(name)) return null
        val on = !post.saved
        fun show(saved: Boolean) = changeThread(post.id) { thread -> thread.copy(post = thread.post?.copy(saved = saved)) }
        try {
            show(on)
            ask("forum.save", "post" to post.id, "on" to on)?.let {
                show(!on)
                return it
            }
            saved.change { if (on) it.added(post.copy(saved = true)) else it.dropped(post.id) }
            return null
        } finally {
            changing.remove(name)
        }
    }

    /** Deletes an item of the user; returns the error, or null. */
    suspend fun delete(item: ForumItem): String? {
        ask("forum.delete", item.kind to item.id)?.let { return it }
        when (item) {
            is ForumPost -> dropPost(item.id)
            is ForumComment -> mutableThread.value?.let { open -> changeThread(open.id) { it.without(item) } }
        }
        return null
    }

    suspend fun report(item: ForumItem, reason: String, note: String): String? =
        ask("forum.report", item.kind to item.id, "reason" to reason, "note" to note)

    /** Blocks [user] and hides what they published; returns the error, or null. */
    suspend fun block(user: String): String? {
        friends.act("block", user)?.let { return it }
        changeLists { it.without(user) }
        kept.clear()
        val open = mutableThread.value
        if (open != null && open.post?.author?.id != user) open(open.id)
        refresh()
        return null
    }

    // ======================== Moderation ========================

    /** Loads the first page of the moderation list [view]. */
    fun showCases(view: String) {
        mutableCases.update { if (it.view == view) it else ForumCases(view, held = it.held, reports = it.reports) }
        loadCases(first = true)
    }

    /** Loads the next page of the moderation list. */
    fun loadMoreCases() {
        val now = mutableCases.value
        if (!now.loading && now.next != 0) loadCases(first = false)
    }

    private fun loadCases(first: Boolean) {
        val turn = ++casesTurn
        val now = mutableCases.value
        mutableCases.value = now.copy(loading = true, error = null)
        scope.launch {
            var page = ForumCases(now.view, held = now.held, reports = now.reports)
            val error = ask("forum.queue", "view" to now.view, "page" to if (first) 0 else now.next) {
                val bans = now.view == ForumCases.Bans
                page = page.copy(held = it.optInt("held", now.held), reports = it.optInt("reports", now.reports))
                    .with(if (bans) emptyList() else it.rows("items", ::case), if (bans) it.rows("bans", ::ban) else emptyList(), it.getInt("next"))
            }
            if (turn != casesTurn) return@launch
            mutableCases.update {
                when {
                    error != null -> it.copy(loading = false, error = error)
                    first -> page
                    else -> it.with(page.items, page.bans, page.next).copy(held = page.held, reports = page.reports)
                }
            }
        }
    }

    private fun case(row: JSONObject): ForumCase {
        val reasons = row.getJSONArray("reasons")
        return ForumCase(
            kind = row.getString("kind"),
            id = row.getLong("id"),
            post = row.getLong("post"),
            title = row.getString("title"),
            body = row.getString("body").trim(),
            author = author(row),
            at = row.getLong("at") * 1000,
            held = row.optBoolean("held"),
            removed = row.optBoolean("removed"),
            gone = row.optBoolean("gone"),
            reports = row.optInt("reports"),
            reasons = (0 until reasons.length()).map(reasons::getString),
            notes = row.getString("notes"),
            hint = row.getString("hint"),
        )
    }

    private fun ban(row: JSONObject) = ForumBan(
        user = row.optJSONObject("user")?.let(friends::person),
        reason = row.getString("reason"),
        at = row.getLong("at") * 1000,
        until = row.getLong("until").takeIf { it != 0L }?.let { it * 1000 },
        canLift = row.optBoolean("lift"),
    )

    /** Takes a finished entry out of the moderation list, and fills an emptied page again. */
    private fun settle(key: String) {
        mutableCases.update { it.without(key) }
        val now = mutableCases.value
        if (now.items.isEmpty() && now.bans.isEmpty() && now.next != 0) loadCases(first = true)
    }

    private suspend fun manage(action: String, vararg fields: Pair<String, Any>): String? = ask("forum.manage", "action" to action, *fields)

    /** Makes an entry public again and closes its reports; returns the error, or null. */
    suspend fun approve(item: ForumCase): String? =
        manage("approve", item.kind to item.id).also { if (it == null) settle(item.key) }

    suspend fun remove(item: ForumCase, reason: String, note: String): String? =
        manage("remove", item.kind to item.id, "reason" to reason, "note" to note).also {
            if (it == null) {
                settle(item.key)
                if (item.kind == "post") dropPost(item.id)
            }
        }

    /** Makes a held or removed post public; returns the error, or null. */
    suspend fun approve(post: ForumPost): String? {
        manage("approve", "post" to post.id)?.let { return it }
        settle("post/${post.id}")
        open(post.id)
        posts.refresh()
        return null
    }

    /** Removes an item of another user; returns the error, or null. */
    suspend fun remove(item: ForumItem, reason: String, note: String): String? {
        manage("remove", item.kind to item.id, "reason" to reason, "note" to note)?.let { return it }
        settle("${item.kind}/${item.id}")
        when (item) {
            is ForumPost -> dropPost(item.id)
            is ForumComment -> {
                val open = mutableThread.value ?: return null
                var left: ForumComment? = null
                if (item.replies > 0) ask("forum.comments", "post" to open.id, "floor" to 0, "after" to item.id - 1) { answer ->
                    left = answer.rows("comments", ::comment).firstOrNull { it.id == item.id }
                }
                changeThread(open.id) { thread -> left?.let { thread.updated(it).counted(-1) } ?: thread.without(item) }
            }
        }
        return null
    }

    /** Pins [post] to the top of the list, or takes it down; returns the error, or null. */
    suspend fun pin(post: ForumPost, on: Boolean): String? = arrange(post, "pin", "on" to on) { it.copy(pinned = on) }

    /** Stops new comments on [post], or allows them again; returns the error, or null. */
    suspend fun lock(post: ForumPost, on: Boolean): String? = arrange(post, "lock", "on" to on) { it.copy(locked = on) }

    /** Moves [post] to another board; returns the error, or null. */
    suspend fun move(post: ForumPost, board: String): String? = arrange(post, "move", "board" to board) { it.copy(board = board) }

    private suspend fun arrange(post: ForumPost, action: String, field: Pair<String, Any>, change: (ForumPost) -> ForumPost): String? {
        manage(action, "post" to post.id, field)?.let { return it }
        changeThread(post.id) { thread -> thread.copy(post = thread.post?.let(change)) }
        posts.refresh()
        return null
    }

    /** Stops [user] from posting for some [days], or for good with 0; returns the error, or null. */
    suspend fun ban(user: String, days: Int, note: String): String? = manage("ban", "user" to user, "days" to days, "note" to note)

    suspend fun lift(ban: ForumBan): String? =
        manage("unban", "user" to ban.user?.id.orEmpty()).also { if (it == null) settle(ban.key) }

    private companion object {
        const val FeedMillis = 60_000L

        /** Names under which the lists are kept on this device. */
        const val StoredPrefix = "forum:"
        const val StoredFeed = "forum:feed:"
        const val StoredNotices = "forum:notices:"
        const val KeptProfiles = 20
        const val KeptPosts = 20
        const val KeptComments = 30

        /** Length of the text of a post in a list. */
        const val ExcerptLength = 120

        /** Longest time until a change of a draft is written to this device. */
        const val KeepMillis = 1_000L
    }
}
