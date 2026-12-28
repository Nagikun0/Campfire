package top.mccampfire.app.friends

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import java.io.IOException
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.json.JSONTokener
import top.mccampfire.core.ServiceHttp
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import top.mccampfire.app.R
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.data.CampfireService
import top.mccampfire.app.data.LinkIdentity
import top.mccampfire.app.data.SettingsRepository
import top.mccampfire.app.link.LinkController
import top.mccampfire.core.link.LinkRole
import top.mccampfire.core.link.LinkStage
import top.mccampfire.core.link.LinkState
import top.mccampfire.core.link.RoomCode

/** Result of looking for a user: [error], or [user] with its relation to the signed-in account. */
class SearchResult(val error: String? = null, val user: Person? = null, val relation: String = "none")

/** Result of creating a group: [error], or the id of the [group]. */
class CreateResult(val error: String? = null, val group: String? = null)

/**
 * Friends, groups and chats of the signed-in account. One connection to the service carries everything. All state
 * belongs to the main thread.
 */
class FriendCenter(
    private val context: Context,
    private val settings: SettingsRepository,
    private val identity: LinkIdentity,
    private val link: LinkController,
    private val stickers: Stickers,
) {
    private sealed interface Signal {
        data object Open : Signal
        data object Pong : Signal
        class Message(val body: JSONObject) : Signal
        class Closed(val code: Int) : Signal
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences by lazy { context.getSharedPreferences("friends", Context.MODE_PRIVATE) }
    private val notifier = FriendNotifier(context, settings)
    private val mutableState = MutableStateFlow(FriendsUi())
    private val mutableTarget = MutableStateFlow<String?>(null)
    private val wanted = MutableStateFlow<Boolean?>(null)

    private val visible = MutableStateFlow(false)
    private val mutableForumNews = MutableSharedFlow<JSONObject>(extraBufferCapacity = 64)

    /** What others published on the community page being watched. */
    internal val forumNews: SharedFlow<JSONObject> = mutableForumNews.asSharedFlow()
    private val background = MutableStateFlow(false)
    private val checking = MutableStateFlow(false)
    private val allowed = MutableStateFlow(false)

    /** Token of the signed-in account, empty when signed out; null until it is known. */
    private val account = MutableStateFlow<String?>(null)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val waiting = HashMap<Int, CompletableDeferred<JSONObject>>()
    private val avatarTags = HashMap<String, String>()
    private val wantedAvatars = LinkedHashMap<String, String>()
    private var avatarJob: Job? = null
    private val freshMembers = HashSet<String>()

    /** Local copy of the chats of [storeOwner]; null while signed out. */
    private var store: ChatStore? = null
    private var storeOwner = ""

    /** The latest groups and invites as the service sent them. */
    private var groupLists = JSONObject()

    /** Groups the user is no longer in, as the service last sent them. */
    private val formerRows = LinkedHashMap<String, JSONObject>()

    /** One history request at a time for each chat. */
    private val historyLocks = HashMap<String, Mutex>()
    private var groupsJob: Job? = null
    private var socket: WebSocket? = null
    private var pong: CompletableDeferred<Unit>? = null
    private var nextId = 0
    private var synced = false
    private var started = false
    private var reported: Activity? = null
    private var reportedAt = 0L

    /** The friend or group whose chat is on screen. */
    private var viewing: String? = null

    /** Time of the newest message known on this device. */
    private var newestSeen: Long
        get() = preferences.getLong(SeenKey, 0)
        set(value) {
            if (value > newestSeen) preferences.edit { putLong(SeenKey, value) }
        }

    /** Requests and invites already known on this device. */
    private var seenPending: Set<String>
        get() = preferences.getStringSet(PendingKey, null).orEmpty()
        set(value) {
            if (value != seenPending) preferences.edit { putStringSet(PendingKey, value) }
        }

    val state: StateFlow<FriendsUi> = mutableState.asStateFlow()

    /** Loaded avatars by user or group. */
    var avatars: Map<String, ImageBitmap> by mutableStateOf(emptyMap())
        private set

    /** Page a tapped notification asks for: a chat or one of the targets in [FriendNotifier]. */
    val target: StateFlow<String?> = mutableTarget.asStateFlow()

    /** Whether [MessageService] should run; null until it is known. */
    val backgroundWanted: StateFlow<Boolean?> = wanted.asStateFlow()

    // ======================== Connection ========================

    /** Connects when signed in, and follows later sign-ins and sign-outs. */
    fun start() {
        if (started || CampfireService.baseUrl == null) return
        started = true
        scope.launch {
            combine(visible, background, checking, link.state.map { it.isActive }) { shown, service, check, room -> shown || service || check || room }
                .distinctUntilChanged()
                .collectLatest { needed ->
                    if (!needed) delay(BackgroundGraceMillis)
                    allowed.value = needed
                }
        }
        scope.launch {
            combine(visible, wanted) { shown, service -> shown && service == true }
                .distinctUntilChanged()
                .collect { if (it) MessageService.start(context) }
        }
        scope.launch { link.state.map(::activityOf).distinctUntilChanged().collect { report() } }
        watchNetwork()
        scope.launch {
            AccountService.session.collectLatest {
                clear(cancel = storeOwner.isNotEmpty())
                val token = withContext(Dispatchers.IO) { AccountService.publishingToken(context) }
                account.value = token.orEmpty()
                if (token == null) {
                    notifier.cancelAll()
                    MessageAlarm.cancel(context)
                    wanted.value = false
                    return@collectLatest
                }
                setStage(FriendsStage.Connecting)
                withContext(Dispatchers.IO) { ChatStore.accountOf(context, token) }?.let { attach(it) }
                coroutineScope {
                    val watcher = launch {
                        settings.settings.distinctUntilChangedBy {
                            listOf(it.friendRealtime, it.friendNotices, it.interactionsMuted, it.commentNotices, it.likeNotices, it.followNotices)
                        }.collect { options ->
                            wanted.value = options.friendRealtime && options.anyNotices
                            if (!options.anyNotices) MessageAlarm.cancel(context)
                            if (!options.interactionNotices) {
                                notificationJob?.cancel()
                                if (storeOwner.isNotEmpty() && latestRevision > 0) preferences.edit { putLong(seenKey, latestRevision) }
                            }
                            val disabled = notifier.activeInteractions().keys.filterNot(options::allowsInteraction)
                            if (disabled.isNotEmpty()) notifier.trimInteractions(disabled)
                        }
                    }
                    run(token)
                    watcher.cancel()
                    wanted.value = false
                    account.value = ""
                }
            }
        }
    }

    /** Tells whether a page of the app is on screen. */
    fun setVisible(shown: Boolean) {
        visible.value = shown
        if (shown) {
            retry()
            socket?.let(::probe)
        } else if (!account.value.isNullOrEmpty() && settings.settings.value.anyNotices) {
            preferences.edit { putLong(LeftKey, System.currentTimeMillis()) }
            MessageAlarm.schedule(context, CheckMillis)
        }
    }

    /** Tells whether [MessageService] is running. */
    internal fun setBackground(running: Boolean) {
        background.value = running
    }

    /** Runs one background check for [MessageAlarm] and calls [done] within a few seconds. */
    internal fun onAlarm(done: () -> Unit) {
        scope.launch {
            try {
                val token = withTimeoutOrNull(2_000) { account.first { it != null } }
                val realtime = settings.settings.value.friendRealtime
                if (!token.isNullOrEmpty() && settings.settings.value.anyNotices) {
                    MessageAlarm.schedule(context, if (realtime) CheckMillis else checkDelay())
                    withTimeoutOrNull(7_000) { if (realtime) checkConnection() else checkNews(token) }
                }
            } finally {
                done()
            }
        }
    }

    /** Time until the next check; it grows with the time since the app was last on screen. */
    private fun checkDelay(): Long {
        val away = System.currentTimeMillis() - preferences.getLong(LeftKey, 0)
        return when {
            away < 2 * HourMillis -> CheckMillis
            away < 24 * HourMillis -> HourMillis / 2
            else -> HourMillis
        }
    }

    /** Keeps the connection of [MessageService] alive. */
    private suspend fun checkConnection() {
        if (!background.value) MessageService.start(context)
        if (socket == null) retry() else if (!ping()) socket?.cancel()
        state.first { it.stage != FriendsStage.Connecting }
    }

    /** Asks the service whether anything new arrived, and connects for a moment when it did. */
    private suspend fun checkNews(token: String) {
        val current = socket
        if (current != null) {
            if (ping()) return
            current.cancel()
            state.first { it.stage != FriendsStage.Online }
        }
        val news = withContext(Dispatchers.IO) { loadNews(token, maxOf(newestSeen, preferences.getLong(CheckedKey, 0))) } ?: return
        try {
            val changed = news.optJSONObject("interactions")
            if (news.has("interactions") && changed == null) interactionState(null)
            if (news.optBoolean("fresh") && settings.settings.value.friendNotices ||
                changed != null && (changed.optBoolean("fresh") || changed.optLong("revision") > preferences.getLong(seenKey, -1))) {
                checking.value = true
                retry()
                if (state.first { it.stage != FriendsStage.Connecting }.stage != FriendsStage.Online) return
                yield()
                notificationJob?.join()
            }
            preferences.edit { putLong(CheckedKey, news.optLong("now")) }
        } finally {
            checking.value = false
            if (!visible.value && !background.value && !link.state.value.isActive) allowed.value = false
        }
    }

    private fun loadNews(token: String, since: Long): JSONObject? = try {
        val options = settings.settings.value
        val extra = if (options.interactionNotices) "&interactions=1" else ""
        val request = Request.Builder()
            .url("${CampfireService.baseUrl}/v1/friends/news?since=$since$extra")
            .header("Authorization", "Bearer $token")
            .header("X-Campfire-Install", identity.lobbyId)
            .build()
        ServiceHttp.checkNews(request).use { if (it.isSuccessful) JSONObject(it.body.string()) else null }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    /** Ends the wait before the next attempt to connect. */
    fun retry() {
        wake.trySend(Unit)
    }

    private fun watchNetwork() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        var current: Network? = null
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    if (current != null && current != network) socket?.cancel()
                    current = network
                    retry()
                }
            }
        })
    }

    private fun setStage(stage: FriendsStage) = mutableState.update { it.copy(stage = stage) }

    private fun clear(cancel: Boolean = true) {
        notificationJob?.cancel()
        latestRevision = 0L
        viewingPost = null
        mutableState.value = FriendsUi()
        avatars = emptyMap()
        avatarTags.clear()
        wantedAvatars.clear()
        freshMembers.clear()
        historyLocks.clear()
        groupLists = JSONObject()
        formerRows.clear()
        store?.close()
        store = null
        storeOwner = ""
        synced = false
        if (cancel) notifier.cancelAll()
    }

    /** Shows the lists and chats this device keeps for the [account]. */
    private suspend fun attach(account: String) {
        if (storeOwner == account) return
        clear(cancel = storeOwner.isNotEmpty())
        setStage(FriendsStage.Connecting)
        val opened = ChatStore.open(context, account)
        opened.onDamaged = { scope.launch { restock(opened) } }
        store = opened
        storeOwner = account
        val saved = opened.load()
        val images = withContext(Dispatchers.Default) {
            saved.avatars.mapNotNull { avatar -> decodeAvatar(avatar.data)?.let { avatar.id to it } }.toMap()
        }
        val answers = withContext(Dispatchers.Default) {
            saved.answers.filterKeys { it == PeopleAnswer || it == GroupsAnswer || it == ChatStore.FormerAnswer || it.startsWith(ChatStore.MembersPrefix) }
                .mapValues { (_, body) -> runCatching { JSONTokener(body).nextValue() }.getOrNull() }
        }
        saved.avatars.forEach { avatarTags[it.id] = it.tag }
        avatars = images
        try {
            if (PeopleAnswer !in answers || GroupsAnswer !in answers) return
            val people = answers[PeopleAnswer] as? JSONObject ?: throw JSONException(PeopleAnswer)
            val lists = answers[GroupsAnswer] as? JSONObject ?: throw JSONException(GroupsAnswer)
            val members = answers.filterKeys { it.startsWith(ChatStore.MembersPrefix) }
                .map { (name, rows) -> name.removePrefix(ChatStore.MembersPrefix) to members(rows as? JSONArray ?: throw JSONException(name)) }.toMap()
            mutableState.update { it.copy(chats = saved.chats, members = members) }
            if (ChatStore.FormerAnswer in answers) {
                (answers[ChatStore.FormerAnswer] as? JSONArray ?: throw JSONException(ChatStore.FormerAnswer)).rows { formerRows[it.getString("id")] = it }
            }
            readLists(people, live = false)
            readGroups(lists, live = false)
        } catch (_: JSONException) {
            formerRows.clear()
            mutableState.value = FriendsUi(stage = FriendsStage.Connecting)
        }
    }

    /** Fills a store that was emptied by damage with the current lists; the messages load again from the service. */
    private fun restock(emptied: ChatStore) {
        if (store !== emptied) return
        mutableState.update { ui ->
            ui.copy(chats = ui.chats.mapValues { (_, chat) -> chat.copy(loaded = false, live = false, stored = false, base = "", since = 0, newest = 0) })
        }
        emptied.unlink()
        emptied.saveChats(state.value.chats)
        if (groupLists.has("groups")) emptied.saveAnswer(GroupsAnswer, groupLists.toString())
        if (formerRows.isNotEmpty()) saveFormer()
    }

    /** Keeps the account connected until the service turns it away. */
    private suspend fun run(token: String) {
        var failures = 0
        while (true) {
            allowed.first { it }
            setStage(FriendsStage.Connecting)
            val startedAt = SystemClock.elapsedRealtime()
            val code = connect(token)
            if (code == CloseExpired) clear()
            if (code == CloseExpired || code == CloseBanned) {
                setStage(if (code == CloseExpired) FriendsStage.SignedOut else FriendsStage.Banned)
                return
            }
            setStage(FriendsStage.Connecting)
            if (!allowed.value) continue
            failures = if (SystemClock.elapsedRealtime() - startedAt > StableMillis) 0 else failures + 1
            val seconds = if (code == CloseLimited || code == CloseReplaced) 60 else minOf(300, 1 shl minOf(failures, 9))
            while (wake.tryReceive().isSuccess) {}
            withTimeoutOrNull((seconds * 1000 * Random.nextDouble(0.8, 1.2)).toLong()) { wake.receive() }
        }
    }

    /** Runs one connection until it ends; returns the close code, or 0 when there was none. */
    private suspend fun connect(token: String): Int = coroutineScope {
        val origin = CampfireService.baseUrl ?: return@coroutineScope 0
        val signals = Channel<Signal>(Channel.UNLIMITED)
        val request = Request.Builder()
            .url("$origin/v1/friends/connect")
            .header("Authorization", "Bearer $token")
            .header("X-Campfire-Install", identity.lobbyId)
            .build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                signals.trySend(Signal.Open)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // Reads the answer on the thread of the connection.
                val signal = if (text == "pong") Signal.Pong else try {
                    Signal.Message(JSONObject(text))
                } catch (_: JSONException) {
                    return
                }
                signals.trySend(signal)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                signals.trySend(Signal.Closed(code))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                signals.trySend(Signal.Closed(0))
            }
        }
        val current = withContext(Dispatchers.IO) { ServiceHttp.connect(request, listener) }
        val jobs = mutableListOf<Job>()
        try {
            jobs += launch {
                allowed.first { !it }
                current.close(1000, null)
                signals.trySend(Signal.Closed(0))
            }
            for (signal in signals) {
                when (signal) {
                    Signal.Open -> {
                        socket = current
                        changeChats { ui -> ui.copy(chats = ui.chats.mapValues { (_, chat) -> chat.copy(loaded = false, live = false) }) }
                        jobs += launch { if (!sync()) current.cancel() }
                        jobs += launch { keepAlive(current) }
                    }
                    Signal.Pong -> pong?.complete(Unit)
                    is Signal.Message -> receive(signal.body)
                    is Signal.Closed -> return@coroutineScope signal.code
                }
            }
            0
        } finally {
            jobs.forEach { it.cancel() }
            if (allowed.value) current.cancel()
            socket = null
            waiting.values.toList().forEach { it.complete(problem("network")) }
            waiting.clear()
        }
    }

    private suspend fun keepAlive(current: WebSocket) {
        while (true) {
            delay(PingMillis)
            if (!ping()) current.cancel()
            report()
        }
    }

    /** Asks the service for a sign of life; returns false when none came. */
    private suspend fun ping(): Boolean {
        val answer = pong?.takeUnless { it.isCompleted } ?: CompletableDeferred<Unit>().also { pong = it }
        return socket?.send("ping") == true && withTimeoutOrNull(PongMillis) { answer.await() } != null
    }

    private fun problem(error: String): JSONObject = JSONObject().put("error", error)

    /** Sends one request and returns its answer; without a connection the error is "network". */
    internal suspend fun request(op: String, vararg fields: Pair<String, Any>): JSONObject {
        val current = socket ?: return problem("network")
        val id = ++nextId
        val answer = CompletableDeferred<JSONObject>()
        waiting[id] = answer
        try {
            val body = JSONObject().put("id", id).put("op", op)
            fields.forEach { (name, value) -> body.put(name, value) }
            if (!current.send(body.toString())) return problem("network")
            withTimeoutOrNull(ReplyMillis) { answer.await() }?.let { return it }
            probe(current)
            return problem("network")
        } finally {
            waiting.remove(id)
        }
    }

    /** Checks a connection that left a request unanswered, and drops it when nothing comes back. */
    private fun probe(current: WebSocket) {
        if (socket === current) scope.launch { if (!ping() && socket === current) current.cancel() }
    }

    private fun JSONObject.problemOrNull(): String? = optString("error").ifEmpty { null }

    private fun receive(body: JSONObject) {
        try {
            if (body.has("id")) {
                waiting[body.getInt("id")]?.complete(body)
                return
            }
            when (body.optString("event")) {
                "interactions" -> interactionState(body)
                "message" -> receiveMessage(body)
                "read" -> {
                    val peer = body.getString("peer")
                    updateChat(peer) { it.copy(unread = 0) }
                    notifier.cancel(peer)
                }
                "reaction" -> receiveReactions(body.getString("peer"), body)
                "group_reaction" -> receiveReactions(body.getString("group"), body)
                "cleared" -> forget(body.getString("peer"))
                "group_message" -> receiveGroupMessage(body)
                "group_read" -> {
                    val group = body.getString("group")
                    updateChat(group) { it.counted(read = body.getLong("read")) }
                    if (state.value.chats[group]?.unread == 0) notifier.cancel(group)
                }
                "group_cleared" -> forgetGroup(body.getString("group"))
                "groups" -> receiveGroupChange(body)
                "forum_post", "forum_comment" -> mutableForumNews.tryEmit(body)
                "changed" -> {
                    scope.launch { refresh() }
                    val nickname = body.optString("nickname")
                    when (body.optString("kind")) {
                        "request" -> notifier.request(nickname)
                        "accepted" -> notifier.accepted(body.getString("user"), nickname)
                    }
                }
            }
        } catch (_: JSONException) {
            // A message in an unknown form is skipped.
        }
    }

    // ======================== Lists ========================

    private fun <T> JSONArray.rows(read: (JSONObject) -> T): List<T> = (0 until length()).map { read(getJSONObject(it)) }

    internal fun person(row: JSONObject): Person = Person(
        id = row.getString("id"),
        nickname = row.getString("nickname"),
        avatarTag = if (row.isNull("avatar")) "" else row.optString("avatar"),
        online = row.optBoolean("online"),
        activity = row.optJSONObject("activity")?.let { Activity(it.getString("kind"), it.optString("detail")) },
        note = row.optString("note"),
        pinned = row.optBoolean("pinned"),
        role = row.optInt("role"),
        level = row.optInt("level"),
        mutual = row.optBoolean("mutual"),
    ).also { wantAvatar(it.id, it.avatarTag) }

    private fun message(row: JSONObject): ChatMessage = ChatMessage(
        id = row.getLong("id"),
        key = row.getString("key"),
        mine = row.getInt("mine") == 1,
        text = row.getString("text"),
        reactions = reactions(row),
    )

    private fun reactions(row: JSONObject): List<Reaction> = row.optJSONArray("reactions")?.rows { item ->
        val users = item.getJSONArray("users")
        Reaction(item.getString("name"), (0 until users.length()).map(users::getString))
    }.orEmpty()

    /** Shows the people in [answer]; one that is not [live] comes from this device and tells nothing about who is online. */
    private fun readLists(answer: JSONObject, live: Boolean = true): Boolean {
        if (answer.problemOrNull() != null) return false
        val waited = state.value.pending
        val known = state.value.friends.map { it.id }
        mutableState.update {
            it.copy(
                myId = answer.getJSONObject("me").getString("id"),
                handle = answer.getJSONObject("me").getString("handle"),
                role = answer.getJSONObject("me").optInt("role"),
                share = answer.getString("share"),
                allowDirect = if (answer.has("allowDirect")) answer.optBoolean("allowDirect") else null,
                direct = answer.optJSONArray("direct")?.rows { row -> person(row).copy(direct = true) }.orEmpty(),
                friends = answer.getJSONArray("friends").rows(::person)
                    .map { friend -> if (live) friend else friend.copy(online = false, activity = null) },
                requests = answer.getJSONArray("requests").rows(::person),
                blocked = answer.getJSONArray("blocked").rows(::person),
            )
        }
        if (live) {
            val body = JSONObject()
            listOf("me", "share", "friends", "requests", "blocked").forEach { body.put(it, answer.get(it)) }
            body.put("direct", answer.optJSONArray("direct"))
            store?.saveAnswer(PeopleAnswer) { body.toString() }
            val nickname = answer.getJSONObject("me").getString("nickname")
            account.value?.takeIf { it.isNotEmpty() }?.let { token -> scope.launch { AccountService.learn(context, token, nickname) } }
            val left = state.value.run { friends + direct + blocked }.mapTo(HashSet()) { it.id }
            known.filter { it !in left }.forEach(::forget)
        }
        cancelAnswered(waited)
        return true
    }

    /** Removes the notification of the requests and invites once the last of those [waited] for is answered. */
    private fun cancelAnswered(waited: Int) {
        if (waited > 0 && state.value.pending == 0) notifier.cancel(FriendNotifier.TargetRequests)
    }

    private suspend fun sync(): Boolean {
        val answer = request("sync")
        try {
            if (answer.problemOrNull() != null) return false
            val id = answer.getJSONObject("me").getString("id")
            if (id != storeOwner) {
                account.value?.takeIf { it.isNotEmpty() }?.let { ChatStore.remember(context, it, id) }
                attach(id)
            }
            if (!readLists(answer)) return false
            freshMembers.clear()
            readGroups(answer)
            if (state.value.pending == 0) notifier.cancel(FriendNotifier.TargetRequests)
            val rows = answer.getJSONArray("chats").rows { it }.associateBy { it.getString("peer") }
                .filterKeys { peer -> state.value.run { friends + direct + blocked }.any { it.id == peer } }
            val silent = answer.getJSONArray("groups").rows { it }.filter { it.isNull("last") }.mapTo(HashSet()) { it.getString("id") }
            changeChats { ui ->
                val chats = (ui.chats.keys + rows.keys).associateWith { peer ->
                    val chat = (ui.chats[peer] ?: Chat()).copy(loaded = false)
                    if (ui.formerGroup(peer) != null) return@associateWith chat
                    val group = ui.group(peer)
                    if (group != null) return@associateWith if (peer in silent && wasCleared(chat, group.joined)) emptied(peer, chat) else chat
                    val row = rows[peer] ?: return@associateWith (if (wasCleared(chat)) emptied(peer, chat) else chat).copy(unread = 0)
                    chat.copy(unread = row.getInt("unread"), last = message(row.getJSONObject("last")))
                }
                ui.copy(stage = FriendsStage.Online, chats = chats, communityVersion = answer.optInt("communityVersion"))
            }
        } catch (_: JSONException) {
            return false
        }
        interactionState(answer.optJSONObject("interactions"))
        announceMissed()
        synced = true
        reported = null
        report()
        viewing?.let { load(it) }
        return true
    }

    /**
     * Whether a chat the service no longer lists was cleared by the user: its last message is newer than [KeptSince]
     * and than the time the user [joined].
     */
    private fun wasCleared(chat: Chat, joined: Long = 0): Boolean =
        (chat.last?.id ?: 0) > maxOf(joined + JoinMarginMillis, KeptSince)

    /** The chat without its delivered messages, here and on this device. */
    private fun emptied(peer: String, chat: Chat): Chat {
        store?.drop(peer)
        return chat.reset(emptyList()).copy(last = null, stored = false, base = "", since = 0, newest = 0)
    }

    /** Announces what arrived while there was no connection. */
    private fun announceMissed() {
        val ui = state.value
        val seen = newestSeen
        newestSeen = ui.chats.values.maxOfOrNull { it.last?.id ?: 0 } ?: 0
        val known = seenPending
        rememberPending()
        if (!synced && visible.value) return
        ui.requests.filter { it.id !in known }.forEach { notifier.request(it.nickname) }
        ui.invites.filter { it.id !in known }.forEach { notifier.invite(it.sender, it.name) }
        ui.joinRequests.filter { it.id !in known }.forEach { notifier.joinRequest(it.person.nickname, it.groupName) }
        ui.conversations.mapNotNull { row -> ui.chats[row.id]?.let { row to it } }
            .filter { (row, chat) -> chat.unread > 0 && chat.last?.mine == false && chat.last.id > seen && !isViewing(row.id) }
            .filter { (row, chat) -> row.group?.silent != true || chat.mentioned }
            .sortedBy { (_, chat) -> chat.last?.id }
            .takeLast(MaxMissed)
            .forEach { (row, chat) ->
                val last = chat.last ?: return@forEach
                if (row.group != null) announceGroup(row.group, last, chat.mentioned) else announce(row.id, row.name, last)
            }
    }

    /** Marks the current requests and invites as known. */
    private fun rememberPending() {
        seenPending = state.value.run { requests.map { it.id } + invites.map { it.id } + joinRequests.map { it.id } }.toSet()
    }

    /** Loads the friend list again. */
    suspend fun refresh() {
        if (state.value.stage != FriendsStage.Online) return
        try {
            if (readLists(request("friends"))) rememberPending()
        } catch (_: JSONException) {
        }
    }

    // ======================== Groups ========================

    private fun role(row: JSONObject): GroupRole = GroupRole.entries.getOrElse(row.optInt("role")) { GroupRole.Member }

    private fun group(row: JSONObject): Group = Group(
        id = row.getString("id"),
        name = row.getString("name"),
        avatarTag = row.optString("avatar"),
        size = row.getInt("size"),
        role = role(row),
        silent = row.optBoolean("silent"),
        mutedUntil = row.optLong("muted") * 1000,
        joined = row.optLong("joined") * 1000,
        allMuted = row.optBoolean("all_muted"),
        number = row.optLong("number"),
        official = row.optBoolean("official"),
        pinned = row.optBoolean("pinned"),
        approval = row.optBoolean("approval", true),
        searchable = row.optBoolean("searchable", true),
        alias = row.optString("alias"),
        announcement = row.optString("announcement"),
        announcementVersion = row.optLong("announcementVersion"),
    ).also { wantAvatar(it.id, it.avatarTag) }

    /** A group as shown to people outside it. */
    internal fun groupCard(row: JSONObject): Group = Group(
        id = row.getString("id"),
        name = row.getString("name"),
        avatarTag = row.optString("avatar"),
        size = row.getInt("size"),
        official = row.optBoolean("official"),
        number = row.optLong("number"),
        approval = row.optBoolean("approval", true),
    ).also { wantAvatar(it.id, it.avatarTag) }

    internal suspend fun searchGroup(number: String, found: (Group, Boolean) -> Unit): String? {
        val answer = request("group.search", "number" to number)
        answer.problemOrNull()?.let { return it }
        val row = answer.optJSONObject("group") ?: return "unavailable"
        found(groupCard(row), row.optBoolean("joined"))
        return null
    }

    private fun invite(row: JSONObject): GroupInvite =
        GroupInvite(row.getString("id"), row.getString("name"), row.optString("avatar"), row.getInt("size"), row.optString("sender"))
            .also { wantAvatar(it.id, it.avatarTag) }

    private fun groupMessage(row: JSONObject): ChatMessage {
        val by = row.getString("by")
        return ChatMessage(
            id = row.getLong("id"),
            key = row.getString("key"),
            mine = by == state.value.myId,
            text = row.getString("text"),
            seq = row.getLong("seq"),
            by = by,
            name = row.getString("name"),
            type = row.getString("type"),
            extra = row.optString("extra"),
            reply = row.readReply(),
            reactions = reactions(row),
        )
    }

    /** Shows the groups and invites in [answer]; one that is not [live] comes from this device. */
    private fun readGroups(answer: JSONObject, live: Boolean = true) {
        val rows = answer.getJSONArray("groups").rows { it }
        val groups = rows.map(::group)
        val invites = answer.getJSONArray("invites").rows(::invite)
        val joins = answer.optJSONArray("joins")?.rows { JoinRequest(it.getString("group"), it.getString("name"), person(it.getJSONObject("user"))) }.orEmpty()
        val applied = answer.optJSONArray("applied")?.let { ids -> (0 until ids.length()).map(ids::getString).toSet() }.orEmpty()
        val waited = state.value.pending
        val listed = groups.associateBy { it.id }
        val changedAccess = groups.filter { it.official && state.value.group(it.id)?.role != it.role }.map { it.id }
        freshMembers.removeAll(changedAccess.toSet())
        val gone = state.value.groups.map { it.id }.filter { it !in listed }
        val again = state.value.let { ui -> ui.former + ui.groups.filter { it.joined != listed[it.id]?.joined } }.mapTo(HashSet()) { it.id }
        val changed = gone.isNotEmpty() || formerRows.keys.any { it in listed }
        formerRows -= listed.keys
        if (gone.isNotEmpty()) {
            groupLists.optJSONArray("groups")?.rows { it }?.filter { it.getString("id") in gone }?.forEach { formerRows[it.getString("id")] = it }
        }
        val former = formerRows.values.map { group(it).copy(former = true, pinned = false) }
        changeChats { ui ->
            val chats = ui.chats.toMutableMap()
            gone.forEach { id -> chats[id] = (chats[id] ?: Chat()).copy(loaded = false, live = false, base = "", mentioned = false) }
            rows.forEach { row ->
                val id = row.getString("id")
                val chat = (chats[id] ?: Chat()).let { if (id in again) it.copy(loaded = false, live = false, base = "") else it }
                val read = row.getLong("read")
                val last = row.optJSONObject("last")?.let(::groupMessage)
                chats[id] = chat.copy(
                    mentioned = if (read >= chat.read) row.optBoolean("mentioned") else chat.mentioned,
                    last = if (last != null && (chat.last == null || last.id > chat.last.id)) last else chat.last,
                ).counted(row.getLong("seq"), read)
            }
            ui.copy(groups = groups, former = former, invites = invites, joinRequests = joins, applied = applied, chats = chats, members = ui.members - changedAccess)
        }
        gone.forEach(notifier::cancel)
        groupLists = JSONObject().put("groups", answer.getJSONArray("groups")).put("invites", answer.getJSONArray("invites"))
        if (live) {
            store?.saveAnswer(GroupsAnswer, groupLists.toString())
            if (changed) saveFormer()
        }
        cancelAnswered(waited)
    }

    private fun saveFormer() {
        store?.saveAnswer(ChatStore.FormerAnswer, JSONArray(formerRows.values).toString())
    }

    /** Takes a group the user left out of the list, with its messages on this device. */
    private fun dropGroup(group: String) {
        mutableState.update { ui ->
            ui.copy(
                groups = ui.groups.filter { it.id != group },
                former = ui.former.filter { it.id != group },
                joinRequests = ui.joinRequests.filter { it.group != group },
                members = ui.members - group,
                chats = ui.chats - group,
            )
        }
        groupLists.optJSONArray("groups")?.let { rows ->
            groupLists.put("groups", JSONArray(rows.rows { it }.filter { it.getString("id") != group }))
            store?.saveAnswer(GroupsAnswer, groupLists.toString())
        }
        if (formerRows.remove(group) != null) saveFormer()
        store?.forget(group)
        notifier.cancel(group)
    }

    /** Deletes the chat of a group the user is no longer in. */
    fun deleteFormer(group: String) {
        if (state.value.formerGroup(group) != null) dropGroup(group)
    }

    /** Loads the groups and invites again. */
    private suspend fun refreshGroups() {
        val answer = request("groups")
        if (answer.problemOrNull() != null) return
        try {
            readGroups(answer)
            rememberPending()
        } catch (_: JSONException) {
        }
    }

    private fun refreshGroupsSoon() {
        groupsJob?.cancel()
        groupsJob = scope.launch {
            delay(GroupsDelayMillis)
            refreshGroups()
        }
    }

    /** Loads the members of a group when they are not up to date. */
    suspend fun loadMembers(group: String) {
        if (state.value.stage != FriendsStage.Online || state.value.formerGroup(group) != null || !freshMembers.add(group)) return
        val access = state.value.group(group)?.canViewMembers
        val answer = request("group.members", "group" to group)
        if (state.value.group(group)?.canViewMembers != access) return
        val members = if (answer.problemOrNull() != null) null else {
            runCatching {
                members(answer.getJSONArray("members"))
            }.getOrNull()
        }
        if (members == null) {
            freshMembers -= group
            return
        }
        mutableState.update { it.copy(members = it.members + (group to members)) }
        if (state.value.group(group)?.official == false) store?.saveAnswer(ChatStore.MembersPrefix + group, answer.getJSONArray("members").toString())
    }

    private fun members(rows: JSONArray): List<GroupMember> = rows.rows {
        GroupMember(person(it), role(it), it.optLong("muted") * 1000 > System.currentTimeMillis())
    }

    /** Forgets that the members of [group] are up to date. */
    private fun membersChanged(group: String) {
        freshMembers -= group
        if (viewing == group) scope.launch { loadMembers(group) }
    }

    private fun receiveGroupMessage(body: JSONObject) {
        val id = body.getString("group")
        val message = groupMessage(body.getJSONObject("message"))
        val at = body.optJSONArray("at")
        val mentioned = !message.mine && at != null && (0 until at.length()).any { at.getString(it) == state.value.myId }
        deliver(id, message) {
            it.copy(mentioned = it.mentioned || mentioned).counted(message.seq, if (message.mine && !message.isNote) message.seq else it.read)
        }
        newestSeen = message.id
        if (message.isNote) {
            membersChanged(id)
            refreshGroupsSoon()
            return
        }
        if (isViewing(id)) {
            scope.launch { read(id) }
            return
        }
        if (message.mine) return
        val group = state.value.group(id) ?: Group(id, body.optString("name"))
        if (mentioned || !group.silent) announceGroup(group, message, mentioned)
    }

    private fun receiveGroupChange(body: JSONObject) {
        val group = body.getString("group")
        val name = body.optString("name")
        membersChanged(group)
        refreshGroupsSoon()
        when (body.optString("kind")) {
            "invite" -> notifier.invite(body.optString("nickname"), name)
            "request" -> notifier.joinRequest(body.optString("nickname"), name)
            "joined" -> notifier.groupJoined(group, name)
            "left" -> dropGroup(group)
            "removed" -> notifier.groupEnded(group, name, R.string.groups_notice_removed)
            "disbanded" -> notifier.groupEnded(group, name, R.string.groups_notice_disbanded)
            "closed" -> notifier.groupEnded(group, name, R.string.groups_notice_closed)
        }
    }

    private fun forgetGroup(group: String) {
        updateChat(group) { Chat(loaded = true, opened = true, seq = it.seq, read = it.seq) }
        store?.forget(group)
        notifier.cancel(group)
    }

    private fun announceGroup(group: Group, message: ChatMessage, mentioned: Boolean) {
        val images = avatars
        notifier.groupMessage(
            group.id,
            group.name,
            images[group.id]?.asAndroidBitmap(),
            images[message.by]?.asAndroidBitmap(),
            message,
            mentioned,
        )
    }

    /** Creates a group and invites friends. */
    suspend fun createGroup(name: String, users: Collection<String>): CreateResult {
        val answer = request("group.create", "name" to name, "users" to JSONArray(users))
        answer.problemOrNull()?.let { return CreateResult(error = it) }
        refreshGroups()
        return CreateResult(group = answer.optString("group"))
    }

    /** Invites friends to a group; returns the error, or null. */
    suspend fun inviteToGroup(group: String, users: Collection<String>): String? = groupAct("invite", group, "users" to JSONArray(users))

    /**
     * Runs "accept", "decline", "rename", "avatar", "role", "owner", "kick", "mute", "muteall", "silent", "clear", "leave" or
     * "disband"; returns the error, or null.
     */
    suspend fun groupAct(action: String, group: String, vararg fields: Pair<String, Any>): String? {
        val error = request("group.$action", "group" to group, *fields).problemOrNull()
        if (error == null && action == "clear") forgetGroup(group)
        if (error == null && (action == "leave" || action == "disband")) dropGroup(group)
        freshMembers -= group
        refreshGroups()
        loadMembersIfListed(group)
        return error
    }

    /** Keeps a chat at the top of the list or lets it go; returns the error, or null. */
    suspend fun pinChat(id: String, pinned: Boolean): String? {
        if (state.value.group(id) != null) return groupAct("pin", id, "pinned" to pinned)
        val error = request("pin", "user" to id, "pinned" to pinned).problemOrNull()
        refresh()
        return error
    }

    suspend fun reportMessage(peer: String, group: Boolean, message: Long, reason: String, note: String): String? =
        request(if (group) "group.messageReport" else "message.report", (if (group) "group" else "user") to peer,
            "message" to message, "reason" to reason, "note" to note).problemOrNull()

    suspend fun onlineMembers(group: String, full: Boolean): Pair<Int, List<Person>>? {
        val answer = request("group.online", "group" to group, "countOnly" to !full)
        if (answer.problemOrNull() != null || !answer.has("total")) return null
        return answer.getInt("total") to answer.optJSONArray("online")?.rows(::person).orEmpty()
    }

    /** Reports a group with its latest messages. */
    suspend fun reportGroup(group: String, reason: String, note: String): String? =
        request("group.report", "group" to group, "reason" to reason, "note" to note).problemOrNull()

    private suspend fun loadMembersIfListed(group: String) {
        if (state.value.group(group) != null) loadMembers(group)
    }

    // ======================== Relations ========================

    /** Looks for a user by account ID. */
    suspend fun search(handle: String): SearchResult {
        val answer = request("search", "handle" to handle)
        answer.problemOrNull()?.let { return SearchResult(error = it) }
        return try {
            SearchResult(user = person(answer.getJSONObject("user")), relation = answer.getString("relation"))
        } catch (_: JSONException) {
            SearchResult(error = "unavailable")
        }
    }

    /** Runs "accept", "decline", "remove", "block" or "unblock"; returns the error, or null. */
    suspend fun act(action: String, user: String): String? {
        val answering = action == "accept" || action == "decline"
        val error = if (answering) answerRequest(action, user) else request(action, "user" to user).problemOrNull()
        if (error == null && action == "remove") forget(user)
        if (error == null && action == "block") notifier.cancel(user)
        refresh()
        // an accept that already took effect answers "request_gone"
        return error.takeUnless { action == "accept" && it == "request_gone" && state.value.friends.any { friend -> friend.id == user } }
    }

    /** Sends "accept" or "decline" over a checked connection, up to two times. */
    private suspend fun answerRequest(action: String, user: String): String? {
        var error: String? = "network"
        repeat(2) {
            if (!reconnected()) return "network"
            error = request(action, "user" to user).problemOrNull()
            if (error != "network") return error
        }
        return error
    }

    /** Waits for a connection that answers, replacing one that does not. */
    private suspend fun reconnected(): Boolean = withTimeoutOrNull(ReconnectMillis) {
        socket?.let { old ->
            if (ping()) return@withTimeoutOrNull true
            old.cancel()
            while (socket === old) delay(PollMillis)
        }
        delay(PollMillis)
        retry()
        while (socket == null) delay(PollMillis)
        true
    } == true

    /** Loads the visible account and its relation to the signed-in user. */
    internal suspend fun profile(user: String, receive: (PublicProfile) -> Unit): String? {
        val answer = request("profile", "user" to user)
        answer.problemOrNull()?.let { return it }
        if (answer.optBoolean("deleted")) return "deleted"
        return try {
            val row = answer.getJSONObject("user")
            val person = person(row)
            if (person.id != user) return "unavailable"
            receive(
                PublicProfile(
                    person, row.getString("handle"), row.getLong("joined") * 1000,
                    row.optInt("posts"), row.optLong("points"), answer.getString("relation"), answer.optBoolean("forumOpen"),
                    answer.optBoolean("canChat", answer.optString("relation") == "friend"),
                    answer.followStats(),
                ),
            )
            null
        } catch (_: JSONException) {
            "unavailable"
        }
    }

    private fun JSONObject.followStats() = optJSONObject("social")?.run {
        FollowStats(
            if (isNull("followers")) null else getInt("followers"),
            if (isNull("following")) null else getInt("following"),
            getBoolean("follows"), optBoolean("showFollowers"), optBoolean("showFollowing"), optBoolean("mutual"),
        )
    }

    private fun JSONObject.readFollowChange(receive: (FollowStats) -> Unit): String? {
        problemOrNull()?.let { return it }
        return try {
            receive(followStats() ?: return "unavailable")
            null
        } catch (_: JSONException) {
            "unavailable"
        }
    }

    internal suspend fun setFollow(user: String, follow: Boolean, receive: (FollowStats) -> Unit) =
        request("follow.set", "user" to user, "follow" to follow).readFollowChange(receive)

    internal suspend fun showList(kind: FollowList, allow: Boolean, receive: (FollowStats) -> Unit) =
        request("follow.setting", "kind" to kind.key, "allow" to allow).readFollowChange(receive)

    internal suspend fun followList(user: String, kind: FollowList, before: Long): FollowPage {
        val answer = request("follow.list", "user" to user, "kind" to kind.key, "before" to before)
        answer.problemOrNull()?.let { return FollowPage(error = it) }
        return try {
            FollowPage(answer.getJSONArray("users").rows(::person), answer.getLong("next"))
        } catch (_: JSONException) {
            FollowPage(error = "unavailable")
        }
    }

    internal suspend fun reportProfile(user: String, reason: String, note: String): String? =
        request("profile.report", "user" to user, "reason" to reason, "note" to note).problemOrNull()

    /** Asks someone to become a friend; returns the error, or the new relation. */
    suspend fun add(user: String, note: String): SearchResult {
        val answer = request("request", "user" to user, "note" to note)
        answer.problemOrNull()?.let { return SearchResult(error = it) }
        val relation = answer.optString("relation")
        if (relation == "friend") refresh()
        return SearchResult(relation = relation)
    }

    suspend fun setAllowDirect(allow: Boolean): String? {
        val answer = request("direct.setting", "allow" to allow)
        answer.problemOrNull()?.let { return it }
        if (!answer.has("allowDirect")) return "unavailable"
        mutableState.update { it.copy(allowDirect = answer.getBoolean("allowDirect")) }
        return null
    }

    /** Changes what friends may see; returns the error, or null. */
    suspend fun setShare(share: String): String? {
        val error = request("share", "share" to share).problemOrNull()
        if (error == null) {
            mutableState.update { it.copy(share = share) }
            reported = null
            report()
        }
        return error
    }

    // ======================== Chats ========================

    /** Changes the state and stores the chats that became different. */
    private fun changeChats(change: (FriendsUi) -> FriendsUi) {
        val before = state.value.chats
        mutableState.value = change(state.value)
        val changed = state.value.chats.filter { (peer, chat) -> before[peer]?.sameRow(chat) != true }
        if (changed.isNotEmpty()) store?.saveChats(changed)
    }

    private fun updateChat(peer: String, change: (Chat) -> Chat) =
        changeChats { it.copy(chats = it.chats + (peer to change(it.chats[peer] ?: Chat()))) }

    /** Adds a message that was just delivered to a chat, applies [change] and stores both. */
    private fun deliver(peer: String, message: ChatMessage, change: (Chat) -> Chat) {
        val placed = message.copy(gap = state.value.chats[peer]?.behind != false)
        updateChat(peer) { change(it.arrived(placed)) }
        store?.save(peer, listOf(placed))
    }

    private fun forget(peer: String) {
        mutableState.update { ui -> ui.copy(direct = ui.direct.filterNot { it.id == peer }) }
        updateChat(peer) { Chat(loaded = true, opened = true) }
        store?.forget(peer)
        notifier.cancel(peer)
    }

    private fun isViewing(peer: String) = viewing == peer && visible.value

    /** Tells that the chat of [peer] is on screen. */
    fun setViewing(peer: String) {
        viewing = peer
        mutableState.update { ui ->
            ui.copy(chats = ui.chats.mapValues { (id, chat) -> if (id == peer || chat.messages.size <= 2 * PageSize) chat else chat.trimmed(PageSize) })
        }
        scope.launch { read(peer) }
    }

    /** Tells that the chat of [peer] is no longer on screen. */
    fun endViewing(peer: String) {
        if (viewing == peer) viewing = null
    }

    private fun receiveMessage(body: JSONObject) {
        val peer = body.getString("peer")
        if (body.optBoolean("direct") && state.value.direct.none { it.id == peer }) scope.launch { refresh() }
        val message = message(body.getJSONObject("message"))
        deliver(peer, message) { it.copy(unread = body.getInt("unread")) }
        newestSeen = message.id
        if (message.mine) return
        if (isViewing(peer)) {
            scope.launch { read(peer) }
        } else {
            announce(peer, body.optString("nickname").ifEmpty { state.value.friends.firstOrNull { it.id == peer }?.nickname.orEmpty() }, message)
        }
    }

    private fun announce(peer: String, nickname: String, message: ChatMessage) =
        notifier.message(peer, nickname, avatars[peer]?.asAndroidBitmap(), message)

    /** Shows the messages of a chat that are kept on this device. */
    suspend fun open(peer: String) = historyLocks.getOrPut(peer) { Mutex() }.withLock { readStored(peer) }

    private suspend fun readStored(peer: String) {
        if (state.value.chats[peer]?.opened == true) return
        val from = store
        val page = from?.page(peer, Long.MAX_VALUE, PageSize, across = true)
        val failed = from?.failed(peer).orEmpty()
        if (from !== store) return
        updateChat(peer) { it.withStored(page?.messages.orEmpty() + failed, more = page?.older == true) }
    }

    /**
     * Brings the messages of a chat up to date once per connection, or with [older] loads the ones before those already
     * loaded; returns the error, or null.
     */
    suspend fun load(peer: String, older: Boolean = false): String? = historyLocks.getOrPut(peer) { Mutex() }.withLock {
        readStored(peer)
        try {
            if (older) loadOlder(peer) else loadNewest(peer)
        } catch (_: JSONException) {
            "unavailable"
        }
    }

    private suspend fun history(peer: String, vararg fields: Pair<String, Any>): JSONObject {
        val isGroup = state.value.group(peer) != null
        return request(if (isGroup) "group.history" else "history", (if (isGroup) "group" else "user") to peer, *fields)
    }

    private fun historyPage(peer: String, answer: JSONObject): List<ChatMessage> =
        answer.getJSONArray("messages").rows(if (state.value.group(peer) != null) ::groupMessage else ::message)

    private suspend fun loadNewest(peer: String): String? {
        val chat = state.value.chats[peer] ?: Chat()
        if (chat.loaded || state.value.formerGroup(peer) != null) return null
        val from = store
        val known = chat.newest > 0 && chat.base.isNotEmpty()
        val answer = if (known) history(peer, "after" to chat.newest, "base" to chat.base, "since" to chat.since) else history(peer)
        answer.problemOrNull()?.let { return it }
        if (from !== store) return null
        val page = historyPage(peer, answer)
        val now = answer.optLong("now")
        val base = answer.optString("base")
        val reset = answer.optBoolean("reset")
        if (known && now > 0 && !reset && !answer.optBoolean("gap")) {
            val changes = answer.optJSONArray("changes")?.rows { it.getLong("message") to reactions(it) }.orEmpty().toMap()
            updateChat(peer) { it.caughtUp(page, changes).copy(base = base, since = now) }
            from?.fill(peer, page, chat.newest)
            from?.react(peer, changes)
            return null
        }
        if (reset) updateChat(peer) { emptied(peer, it) }
        val more = answer.optBoolean("more")
        val merge = from?.merge(peer, page, Long.MAX_VALUE, more) ?: StoredMerge(more, false)
        if (from !== store) return null
        updateChat(peer) {
            it.withPage(page, older = false, more = merge.gap).copy(
                stored = if (page.isEmpty()) it.stored else merge.older,
                base = base,
                since = now,
                newest = page.lastOrNull()?.id ?: it.newest,
            )
        }
        return null
    }

    /** Loads the messages before the loaded ones: from this device, and from the service where some are missing. */
    private suspend fun loadOlder(peer: String): String? {
        val chat = state.value.chats[peer] ?: return null
        val top = chat.messages.firstOrNull { it.state == SendState.Sent } ?: return null
        val from = store
        val reachable = socket != null && chat.loaded && state.value.formerGroup(peer) == null
        if (top.gap && reachable) {
            val answer = history(peer, "before" to top.id)
            answer.problemOrNull()?.let { return it }
            if (from !== store) return null
            val page = historyPage(peer, answer)
            val more = answer.optBoolean("more")
            val merge = from?.merge(peer, page, top.id, more) ?: StoredMerge(more, false)
            if (from !== store) return null
            updateChat(peer) { it.withPage(page, older = true, more = merge.gap).copy(stored = merge.older) }
        } else if (chat.stored) {
            val page = from?.page(peer, top.id, PageSize, across = !reachable) ?: return null
            if (from !== store) return null
            updateChat(peer) { it.withStored(page.messages, more = page.older) }
        }
        return null
    }

    /** Deletes the chats this device keeps for the account, and loads the lists again. */
    suspend fun clearDevice() {
        val from = store ?: return
        from.clear()
        formerRows.clear()
        changeChats { ui ->
            val chats = ui.chats.mapValues { (_, chat) -> Chat(unread = chat.unread, seq = chat.seq, read = chat.read, mentioned = chat.mentioned) }
            ui.copy(former = emptyList(), chats = chats)
        }
        if (state.value.stage == FriendsStage.Online) sync()
    }

    /** Marks a chat as read on every device. */
    private suspend fun read(peer: String) {
        notifier.cancel(peer)
        val chat = state.value.chats[peer]
        if (chat == null || chat.unread == 0) return
        if (state.value.formerGroup(peer) != null) {
            updateChat(peer) { it.counted(read = chat.seq) }
            return
        }
        if (state.value.group(peer) != null) {
            updateChat(peer) { it.counted(read = chat.seq) }
            request("group.read", "group" to peer, "seq" to chat.seq)
        } else {
            updateChat(peer) { it.copy(unread = 0) }
            request("read", "user" to peer)
        }
    }

    /** Clears the own copy of a chat; returns the error, or null. */
    suspend fun clearChat(peer: String): String? {
        if (state.value.group(peer) != null) return groupAct("clear", peer)
        val error = request("clear", "user" to peer).problemOrNull()
        if (error == null) forget(peer)
        return error
    }

    /** Sends a message, or sends the failed message [again]; with [room] it is an invite to that room. */
    fun send(peer: String, text: String, again: ChatMessage? = null, room: RoomCode? = null, reply: MessageReply? = null) {
        if (state.value.formerGroup(peer) != null) return
        val last = state.value.chats[peer]?.last?.id ?: 0
        val message = ChatMessage(
            id = maxOf(System.currentTimeMillis(), last + 1),
            key = again?.key ?: UUID.randomUUID().toString(),
            mine = true,
            text = again?.text ?: text,
            state = SendState.Sending,
            type = again?.type ?: if (room != null) ChatMessage.RoomType else "",
            extra = again?.extra ?: room?.code.orEmpty(),
            reply = again?.reply ?: reply,
        )
        val isGroup = state.value.group(peer) != null
        updateChat(peer) { it.with(message) }
        val from = store
        from?.save(peer, listOf(message))
        scope.launch {
            val answer = if (isGroup) sendToGroup(peer, message) else request("send", "user" to peer, "key" to message.key, "text" to message.text)
            if (from !== store) return@launch
            val error = answer.problemOrNull()
            val row = if (error == null) answer.optJSONObject("message") else null
            val sent = row?.let { runCatching { if (isGroup) groupMessage(it) else message(it) }.getOrNull() }
            if (sent != null) {
                deliver(peer, sent) { if (isGroup) it.counted(sent.seq, sent.seq) else it }
                if (!isGroup && state.value.run { friends.none { it.id == peer } && direct.none { it.id == peer } }) refresh()
                if (again == null && !sent.isRoom) stickers.countUsed(sent.text)
                return@launch
            }
            if (state.value.chats[peer]?.messages.orEmpty().none { it.key == message.key && it.state == SendState.Sending }) return@launch
            val failed = message.copy(state = SendState.Failed, error = error ?: "unavailable", blocked = BlockedWords.read(answer.optJSONArray("words")))
            updateChat(peer) { it.with(failed) }
            store?.save(peer, listOf(failed))
        }
    }

    private fun receiveReactions(peer: String, body: JSONObject) {
        val id = body.getLong("message")
        val reactions = reactions(body)
        updateChat(peer) { it.reacted(id, reactions) }
        store?.react(peer, mapOf(id to reactions))
    }

    /** Reacts to a message with a sticker, or takes the same reaction back; returns the error, or null. */
    suspend fun react(peer: String, id: Long, name: String): String? {
        if (state.value.formerGroup(peer) != null) return null
        val myId = state.value.myId
        val from = store
        val message = state.value.chats[peer]?.messages?.firstOrNull { it.id == id && it.state == SendState.Sent } ?: return null
        val own = message.reactions.any { it.name == name && myId in it.users }
        updateChat(peer) { it.reacted(id, message.toggled(myId, name)) }
        val isGroup = state.value.group(peer) != null
        val answer = request(
            if (isGroup) "group.react" else "react",
            (if (isGroup) "group" else "user") to peer,
            "message" to id,
            "name" to if (own) "" else name,
        )
        if (from !== store) return null
        val error = answer.problemOrNull()
        val result = if (error == null) runCatching { reactions(answer) }.getOrNull() else null
        updateChat(peer) { it.reacted(id, result ?: message.reactions) }
        if (result != null) store?.react(peer, mapOf(id to result))
        return error
    }

    private suspend fun sendToGroup(group: String, message: ChatMessage): JSONObject {
        if (message.isRoom) {
            val room = JSONObject().put("name", message.text).put("code", message.extra)
            return request("group.send", "group" to group, "key" to message.key, "room" to room)
        }
        if (message.text.any { it in "@＠" }) loadMembers(group)
        val ui = state.value
        val others = if (ui.group(group)?.canViewMembers == true) ui.members[group].orEmpty().map { it.person }.filter { it.id != ui.myId } else emptyList()
        val at = JSONArray(Mentions.find(message.text, others))
        val fields = mutableListOf<Pair<String, Any>>("group" to group, "key" to message.key, "text" to message.text, "at" to at)
        message.reply?.let { fields += "replyTo" to it.id }
        return request("group.send", *fields.toTypedArray())
    }

    // ======================== Notifications ========================

    /** Remembers the page a tapped notification asks for. */
    fun openTarget(target: String?) {
        mutableTarget.value = target
    }

    internal var viewingPost: Long? = null
    private var notificationJob: Job? = null
    private var latestRevision = 0L
    private val seenKey get() = "interactionSeen:$storeOwner"

    /** The answers this device keeps for [account] whose names start with [prefix]. */
    internal suspend fun storedAnswers(account: String, prefix: String): Map<String, String> =
        store?.takeIf { storeOwner == account }?.answers(prefix).orEmpty()

    internal fun keepAnswer(name: String, body: String) {
        store?.saveAnswer(name, body)
    }

    /** Keeps an answer whose text [body] builds in the background. */
    internal fun keepAnswer(name: String, body: () -> String) {
        store?.saveAnswer(name, body)
    }

    internal fun dropAnswers(prefix: String) {
        store?.dropAnswers(prefix)
    }

    internal fun interactionPage(answer: JSONObject): InteractionPage? = try {
        if (answer.has("error")) null else InteractionPage(answer, this)
    } catch (_: JSONException) {
        null
    }

    private fun interactionState(row: JSONObject?, refresh: Boolean = true) {
        if (row == null) {
            mutableState.update { it.copy(interactions = null, interactionRevision = 0) }
            notificationJob?.cancel()
            notifier.trimInteractions(notifier.activeInteractions().keys)
            return
        }
        val version = row.optLong("revision")
        if (storeOwner.isEmpty() || version < latestRevision) return
        latestRevision = version
        mutableState.update {
            it.copy(interactions = row.optInt("unread"), interactionRevision = if (refresh) version else it.interactionRevision)
        }
        val seen = preferences.getLong(seenKey, -1L)
        if (seen < 0 || row.optInt("unread") == 0 || !settings.settings.value.interactionNotices) {
            notificationJob?.cancel()
            preferences.edit { putLong(seenKey, version) }
            notifier.trimInteractions(notifier.activeInteractions().keys)
        } else if (version > seen) {
            notificationJob?.cancel()
            notificationJob = scope.launch { reconcileInteractions(storeOwner, seen, version) }
        }
    }

    /** Reconciles unread messages with the system tray, newest version first. */
    private suspend fun reconcileInteractions(owner: String, seen: Long, version: Long) {
        val existing = notifier.activeInteractions()
        val pending = linkedMapOf<String, Interaction>()
        var before = 0L
        var through = version
        do {
            val page = interactionPage(request("forum.notifications", "before" to before)) ?: return
            if (owner != storeOwner) return
            if (before == 0L) through = page.revision
            if (page.revision != through) return
            for (item in page.messages) {
                if (item.unread && item.tag !in pending && (item.seq > seen || item.tag in existing)) pending[item.tag] = item
            }
            before = page.next
        } while (before > 0 && (before > seen || existing.keys.any { it !in pending }))
        if (pending.values.any { it.actor?.avatarTag?.isNotEmpty() == true }) withTimeoutOrNull(900) { avatarJob?.join() }
        if (owner != storeOwner || latestRevision > through) return
        val options = settings.settings.value
        val keep = mutableSetOf<String>()
        for ((tag, item) in pending) {
            if (!options.allowsInteraction(tag) || item.at <= options.interactionAlertsAfter) continue
            if (visible.value && (viewingPost == 0L || viewingPost == item.post)) continue
            if (tag !in existing && item.seq <= seen) continue
            keep += tag
            if (existing[tag] != item.seq || item.like) {
                val avatar = item.actor?.let { avatars[it.id]?.asAndroidBitmap() }
                notifier.interaction(owner, item, avatar, item.seq <= seen)
            }
        }
        notifier.trimInteractions(existing.keys - keep)
        if (keep.size > 1) notifier.groupInteractions()
        preferences.edit { putLong(seenKey, through) }
    }

    private suspend fun markInteractions(ids: List<Long>?, through: Long): String? {
        if (through <= 0) return null
        val owner = storeOwner
        val field = if (ids == null) "all" to true else "ids" to JSONArray(ids)
        val answer = request("forum.read", field, "through" to through)
        if (owner != storeOwner) return "network"
        answer.problemOrNull()?.let { return it }
        interactionState(answer, refresh = false)
        return null
    }

    internal suspend fun readInteractions(rows: List<Interaction>?): String? =
        markInteractions(rows?.map { it.id }, rows?.maxOfOrNull { it.seq } ?: latestRevision)

    internal fun openInteraction(row: Interaction) {
        if (row.unread) scope.launch { readInteractions(listOf(row)) }
    }

    internal class Destination(val post: Long, val comment: Long)

    internal fun notificationTarget(target: String): Destination? {
        val (id, seq, post, comment) = notifier.tap(target, storeOwner) ?: return null
        scope.launch { markInteractions(listOf(id), seq) }
        return Destination(post, comment)
    }

    // ======================== Avatars ========================

    private fun wantAvatar(id: String, tag: String) {
        if (tag.isEmpty() || avatarTags[id] == tag) return
        wantedAvatars[id] = tag
        if (avatarJob?.isActive == true) return
        avatarJob = scope.launch {
            delay(120)
            while (wantedAvatars.isNotEmpty()) {
                val batch = wantedAvatars.entries.take(20).map { it.key to it.value }
                batch.forEach { wantedAvatars.remove(it.first) }
                val answer = request("avatars", "users" to JSONArray(batch.map { it.first }))
                if (answer.problemOrNull() != null) return@launch
                avatarTags += batch
                val rows = runCatching {
                    answer.getJSONArray("avatars").rows { StoredAvatar(it.getString("id"), it.optString("tag"), it.optString("avatar")) }
                }.getOrDefault(emptyList())
                val images = withContext(Dispatchers.Default) {
                    rows.mapNotNull { row -> decodeAvatar(row.data)?.let { row.id to it } }.toMap()
                }
                store?.saveAvatars(rows.filter { it.id in images })
                avatars = avatars - batch.map { entry -> entry.first }.toSet() + images
            }
        }
    }

    private fun decodeAvatar(data: String): ImageBitmap? {
        val bytes = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull() ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val usable = bounds.outWidth in 1..256 && bounds.outHeight in 1..256
        return if (usable) BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { it.prepareToDraw() }?.asImageBitmap() else null
    }

    // ======================== Own activity ========================

    /** The room the user is in. */
    private fun activityOf(link: LinkState): Activity? {
        if (link.stage != LinkStage.Ready) return null
        val name = link.room?.name?.trim().orEmpty()
        return when (link.role) {
            LinkRole.Host -> Activity("host", name)
            LinkRole.Guest -> Activity("guest", name)
            null -> null
        }
    }

    /** Tells the service what the user is doing. */
    private fun report() {
        if (state.value.stage != FriendsStage.Online) return
        val activity = (if (state.value.share == "all") activityOf(link.state.value) else null) ?: Activity("", "")
        val now = SystemClock.elapsedRealtime()
        if (activity == reported && now - reportedAt < ActivityMillis) return
        reported = activity
        reportedAt = now
        scope.launch {
            val answer = request("activity", "kind" to activity.kind, "detail" to activity.detail.take(40))
            if (answer.problemOrNull() != null) reported = null
        }
    }

    private companion object {
        const val PeopleAnswer = "people"
        const val GroupsAnswer = "groups"
        const val PageSize = 50

        /** Messages sent after this time, 1 November 2026, stay on the service until they are cleared. */
        const val KeptSince = 1_793_491_200_000L
        const val JoinMarginMillis = 2_000L
        const val SeenKey = "newest_seen"
        const val PendingKey = "seen_pending"
        const val CheckedKey = "checked_at"
        const val LeftKey = "left_at"
        const val CheckMillis = 10 * 60_000L
        const val HourMillis = 60 * 60_000L
        const val CloseReplaced = 4000
        const val CloseExpired = 4401
        const val CloseBanned = 4403
        const val CloseLimited = 4429
        const val PingMillis = 50_000L
        const val PongMillis = 5_000L
        const val ReplyMillis = 15_000L
        const val ReconnectMillis = 15_000L
        const val PollMillis = 200L
        const val StableMillis = 120_000L
        const val ActivityMillis = 20 * 60_000L
        const val BackgroundGraceMillis = 30_000L
        const val MaxMissed = 5
        const val GroupsDelayMillis = 200L
    }
}
