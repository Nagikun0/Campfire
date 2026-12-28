package top.mccampfire.app.lobby

import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import top.mccampfire.app.data.CampfireService
import top.mccampfire.app.data.Telemetry
import top.mccampfire.core.ServiceHttp
import top.mccampfire.core.link.RoomCode
import top.mccampfire.core.lobby.LobbyClient
import top.mccampfire.core.lobby.LobbyError
import top.mccampfire.core.lobby.LobbyException
import top.mccampfire.core.lobby.LobbyList

internal fun LobbyList.visibleTo(hidden: Map<String, String>) =
    if (hidden.isEmpty()) this else copy(rooms = rooms.filterNot { it.creator in hidden })

/** State of the lobby list. */
data class LobbyState(
    val loading: Boolean = false,
    val list: LobbyList? = null,
    val unfiltered: LobbyList? = list,
    val hidden: Map<String, String> = emptyMap(),
    val error: LobbyError? = null,
    val loadedAtMillis: Long = 0,
)

/** The public lobby of the Campfire service, shared by the lobby pages. */
class LobbyRepository(
    private val telemetry: Telemetry? = null,
    baseUrl: String? = CampfireService.baseUrl,
    private val hiddenHosts: android.content.SharedPreferences? = null,
) {
    private val client = baseUrl?.let { LobbyClient(it, CampfireService.userAgent) }
    private val mutableState = MutableStateFlow(LobbyState(hidden = hiddenHosts?.all.orEmpty().mapValues { it.value.toString() }))
    private val mutex = Mutex()

    /** Whether the list is received live. */
    @Volatile
    private var live = false

    /** Whether this build has a service with a lobby. */
    val available: Boolean = client != null

    val state: StateFlow<LobbyState> = mutableState.asStateFlow()

    fun setHidden(creator: String, name: String?) {
        if (creator.isBlank()) return
        if (name == null) hiddenHosts?.edit()?.remove(creator)?.apply()
        else hiddenHosts?.edit()?.putString(creator, name)?.apply()
        mutableState.update {
            val hidden = if (name == null) it.hidden - creator else it.hidden + (creator to name)
            it.copy(hidden = hidden, list = it.unfiltered?.visibleTo(hidden))
        }
    }

    private fun LobbyState.loaded(rooms: LobbyList) = LobbyState(
        list = rooms.visibleTo(hidden), unfiltered = rooms, hidden = hidden, loadedAtMillis = System.currentTimeMillis(),
    )

    /** Loads the list unless it was loaded within the interval the service asks for; a [quiet] load does not show that it runs. */
    suspend fun refresh(force: Boolean = false, quiet: Boolean = false) {
        val api = client ?: return
        mutex.withLock {
            val current = mutableState.value
            val wait = (current.list?.refreshSeconds ?: 0) * 1000L
            if (!force && current.list != null && current.loadedAtMillis >= ServiceHttp.lobbyChangedAt &&
                System.currentTimeMillis() - current.loadedAtMillis < wait) return
            if (!quiet) mutableState.update { it.copy(loading = true) }
            try {
                val list = try {
                    withContext(Dispatchers.IO) { api.list() }
                } catch (e: LobbyException) {
                    if (e.kind != LobbyError.TooMany) throw e
                    delay(RateLimitWaitMillis)
                    withContext(Dispatchers.IO) { api.list() }
                }
                // The list received live is the newer one.
                mutableState.update { if (live) it.copy(loading = false, error = null) else it.loaded(list) }
            } catch (e: LobbyException) {
                mutableState.update { if (live || quiet && it.list != null) it.copy(loading = false) else it.copy(loading = false, error = e.kind) }
            }
        }
    }

    /** Receives the list whenever it changes, until cancelled; loads it now and then while there is no connection. */
    suspend fun watch() {
        val api = client ?: return
        coroutineScope {
            launch {
                while (true) {
                    delay(PollMillis)
                    if (!live) refresh(force = true, quiet = true)
                }
            }
            var failures = 0
            while (true) {
                failures = if (receive(api)) 0 else failures + 1
                delay((minOf(300_000L, 5_000L shl minOf(failures, 6)) * Random.nextDouble(0.7, 1.3)).toLong())
            }
        }
    }

    /** Runs one connection until it ends; returns whether a list arrived. */
    private suspend fun receive(api: LobbyClient): Boolean = coroutineScope {
        val messages = Channel<String>(Channel.UNLIMITED)
        val socket = withContext(Dispatchers.IO) {
            ServiceHttp.connect(api.liveRequest(), object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.trySend(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    messages.close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    messages.close()
                }
            })
        }
        var heard = false
        val pings = launch {
            while (true) {
                delay(PingMillis)
                heard = false
                socket.send("ping")
                delay(PongMillis)
                if (!heard) socket.cancel()
            }
        }
        var received = false
        try {
            for (text in messages) {
                heard = true
                val list = withContext(Dispatchers.Default) { api.parseLive(text, mutableState.value.unfiltered) } ?: continue
                received = true
                live = true
                mutableState.update { it.loaded(list) }
            }
        } finally {
            live = false
            pings.cancel()
            socket.cancel()
        }
        received
    }

    /** The invite code of a listed room. */
    suspend fun join(roomId: String, password: String?): RoomCode {
        val api = client ?: throw LobbyException(LobbyError.Closed, "No service")
        return withContext(Dispatchers.IO) { api.join(roomId, password) }.also { telemetry?.count("lobby.join") }
    }

    /** Reports a room whose name or content is not fit to show. */
    suspend fun report(roomId: String) {
        val api = client ?: return
        withContext(Dispatchers.IO) { api.report(roomId, "content") }
    }

    private companion object {
        /** How long a per-IP-address limit lasts before a retry can get through. */
        const val RateLimitWaitMillis = 11_000L
        const val PollMillis = 60_000L
        const val PingMillis = 50_000L
        const val PongMillis = 15_000L
    }
}
