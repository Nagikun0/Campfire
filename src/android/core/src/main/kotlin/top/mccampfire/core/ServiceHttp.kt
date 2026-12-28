package top.mccampfire.core

import java.io.IOException
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink

/** 服务请求和长连接的线路选择。 */
object ServiceHttp {
    private const val Header = "x-campfire-relay"
    private const val Hour = 3600_000L
    private const val Cooldown = 300_000L
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "Campfire relay").apply { isDaemon = true } }
    private val direct = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private data class Route(val client: OkHttpClient, val ticket: String, val expires: Long, val host: String, val data: String?) {
        fun sign(request: Request) = request.newBuilder().header(Header, ticket).build()
    }
    @Volatile private var origin: HttpUrl? = null
    @Volatile private var mode = 0
    @Volatile private var route: Route? = null
    @Volatile private var retryAt = 0L
    @Volatile private var version = 0
    @Volatile private var selection: CompletableDeferred<Unit>? = null
    private var nextFailureProbe = 0L
    @Volatile private var refreshAt = 0L
    private var measured = 0L
    private var selected = false
    @Volatile private var saved: Route? = null
    @Volatile private var ranked = emptyList<Route>()
    @Volatile private var candidates = emptyList<Route>()
    private fun now() = System.currentTimeMillis()
    @Volatile private var network = ""
    @Volatile private var foreground = false

    fun start(base: String?, preference: Int, directory: File, dataKey: String, networkId: String) {
        origin = base?.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 } ?: return
        PublicData.directory = directory
        PublicData.key = dataKey
        mode = preference
        network = networkId
        worker.scheduleWithFixedDelay({ update() }, 30, 30, TimeUnit.SECONDS)
    }

    @Synchronized fun visible(shown: Boolean) {
        foreground = shown
        if (shown && (selection == null || now() >= refreshAt && selection?.isCompleted == true)) change()
    }

    @Synchronized fun networkChanged(id: String) {
        if (network == id) return
        network = id
        change(mode, true)
    }

    @Synchronized fun change(preference: Int = mode, invalidate: Boolean = false) {
        mode = preference
        version++
        if (invalidate) PublicData.write("relay", "", 0)
        route = null
        retryAt = 0
        nextFailureProbe = 0
        val pending = CompletableDeferred<Unit>()
        selection?.complete(Unit)
        selection = pending
        worker.execute {
            try {
                if (selection !== pending) return@execute
                saved = null
                candidates = emptyList()
                selected = false
                measured = 0
                refreshAt = 0
                update()
            } finally {
                pending.complete(Unit)
            }
        }
    }

    private fun proxied(url: HttpUrl) = runCatching {
        ProxySelector.getDefault()?.select(url.toUri())?.any { it.type() != Proxy.Type.DIRECT } == true
    }.getOrDefault(true)

    private fun update() {
        val generation = version
        val url = origin ?: return
        val time = now()
        if (!foreground || mode == 2 || time < retryAt || proxied(url)) return
        try {
            if (time >= refreshAt) {
                val id = "$url\n$network\n"
                val stored = PublicData.read("relay")?.takeIf { it.second.startsWith(id) }
                val raw = stored?.second?.removePrefix(id) ?: direct.newCall(
                    Request.Builder().url(url.resolve("/v1/relay")!!).build(),
                ).execute().use {
                    if (!it.isSuccessful) throw IOException()
                    it.body.string()
                }
                val data = Json.parseToJsonElement(raw).jsonObject
                val enabled = data.getValue("enabled").jsonPrimitive.content.toBooleanStrict()
                val ticket = data["ticket"]?.jsonPrimitive?.content.orEmpty()
                val host = data["host"]?.jsonPrimitive?.content.orEmpty()
                val ttl = if (enabled) data.getValue("expiresIn").jsonPrimitive.content.toLong().coerceAtMost(86400) else 21600L
                require(ttl >= 60 && (!enabled || (ticket.isNotBlank() && host.isNotBlank() && data.getValue("port").jsonPrimitive.content == "443")))
                val expires = stored?.first ?: (time + ttl * 1000)
                synchronized(this) {
                    if (generation != version) return
                    if (stored == null) PublicData.write("relay", id + raw, expires)
                }
                refreshAt = expires
                if (!enabled || !eligible(mode, ticket)) {
                    saved = null
                    candidates = emptyList()
                    route = null
                    return
                }
                val hosts = listOf(host) + (data["hosts"] as? JsonArray).orEmpty().mapNotNull {
                    (it as? kotlinx.serialization.json.JsonPrimitive)?.content
                }
                val previous = candidates.associateBy { it.host }
                candidates = hosts.distinct().filter { it.matches(Regex("[a-zA-Z0-9.-]{1,253}")) }.take(12).map { target ->
                    val client = previous[target]?.client ?: direct.newBuilder().connectionPool(ConnectionPool())
                        .proxy(Proxy.NO_PROXY).dns { name ->
                            require(name == url.host)
                            InetAddress.getAllByName(target).toList()
                        }.connectTimeout(5, TimeUnit.SECONDS).build()
                    Route(client, ticket, expires, target, data["data"]?.jsonPrimitive?.content)
                }
                measured = 0
                saved = candidates.firstOrNull()
            }
            if (candidates.isEmpty()) return
            if (measured == 0L || time - measured >= Hour) {
                val automatic = mode == 0
                val (order, normal) = runBlocking {
                    val baseline = async(Dispatchers.IO) { if (automatic) latency(url.host, url.host) else Long.MAX_VALUE }
                    rank(candidates) { if (generation == version) latency(it.host, url.host) else Long.MAX_VALUE } to baseline.await()
                }
                if (generation != version) return
                val best = order.firstOrNull()
                ranked = order.map { it.first }
                saved = best?.first
                selected = best != null && (!automatic || preferRelay(normal, best.second))
                if (best == null) retryAt = time + Cooldown
                measured = if (best == null) 0 else time
            }
            synchronized(this) {
                if (generation == version) route = saved.takeIf { selected }
            }
        } catch (_: Exception) {
            refreshAt = time + Cooldown
        }
    }

    /** 从直连服务签发的票据中读取选路地区。 */
    internal fun eligible(preference: Int, ticket: String): Boolean {
        if (ticket.isBlank() || ticket.length > 2048) return false
        if (preference == 1) return true
        if (preference != 0) return false
        val separator = ticket.indexOf('.')
        if (separator <= 0 || separator == ticket.lastIndex) return false
        return runCatching {
            val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
                .decode(ticket.substring(0, separator)).decodeToString()
            Json.parseToJsonElement(payload).jsonObject["country"]?.jsonPrimitive?.content == "CN"
        }.getOrDefault(false)
    }

    internal fun preferRelay(normal: Long, hk: Long) = hk != Long.MAX_VALUE &&
        (normal == Long.MAX_VALUE || !(normal + 30 < hk && normal * 10 < hk * 8))

    internal fun <T> rank(values: List<T>, handshake: (T) -> Long) =
        values.map { it to handshake(it) }.filter { it.second != Long.MAX_VALUE }.sortedBy { it.second }

    private fun latency(host: String, serverName: String): Long = runCatching {
        val start = System.nanoTime()
        Socket().use { tcp ->
            tcp.connect(InetSocketAddress(host, 443), 3500)
            tcp.soTimeout = 3500
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            (factory.createSocket(tcp, serverName, 443, true) as SSLSocket).use { tls ->
                tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                tls.startHandshake()
            }
        }
        (System.nanoTime() - start) / 1_000_000L
    }.getOrDefault(Long.MAX_VALUE)

    private fun choose(request: Request): Route? {
        val url = request.url
        val current = route ?: return null
        return current.takeIf { url.isHttps && url.host == origin?.host && url.port == 443 &&
            url.encodedPath.startsWith("/v1/") && !url.encodedPath.startsWith("/v1/download/") &&
            url.encodedPath != "/v1/relay" && now() < it.expires && !proxied(url) }
    }

    @Volatile private var retryPhotosAt = 0L
    val photoCacheHost: String?
        get() {
            val api = origin ?: return null
            return route?.takeIf { now() < it.expires && now() >= retryPhotosAt && !proxied(api) }?.data
        }

    /** 通过当前线路读取已审核的单张图片。 */
    fun cachedPhoto(host: String, id: String, thumb: Boolean, ticket: String): ByteArray? {
        if (host != photoCacheHost || ticket.isEmpty()) return null
        return try {
            val url = HttpUrl.Builder().scheme("https").host(host).addPathSegments("v1/photos")
                .addPathSegment(id).addPathSegment(if (thumb) "thumb" else "full").build()
            val call = direct.newCall(Request.Builder().url(url).header("X-Photo-Ticket", ticket).build())
            call.timeout().timeout(6, TimeUnit.SECONDS)
            call.execute().use { response ->
                val limit = if (thumb) 49152L else 409600L
                require(response.code == 200 && response.header("Content-Type") == "image/jpeg")
                response.peekBody(limit + 1).bytes().also { require(it.size.toLong() in 1..limit) }
            }
        } catch (_: Exception) {
            retryPhotosAt = now() + 60_000L
            null
        }
    }

    @Synchronized private fun failed(current: Route?) {
        if (mode == 2 || origin == null || now() < retryAt) return
        if (current?.client != route?.client) return
        if (current == null) {
            if (now() < nextFailureProbe) return
            nextFailureProbe = now() + Cooldown
        }
        version++
        if (current != null) {
            val next = ranked.getOrNull(ranked.indexOf(current) + 1)
            if (next != null && next.expires > now() && current in ranked) {
                route = next
                saved = next
                return
            }
            retryAt = now() + Cooldown
        }
        route = null
        worker.execute {
            measured = 0
            if (current == null) update()
        }
    }

    /** 单次发送的写入正文。 */
    fun body(text: String): RequestBody {
        val bytes = text.toByteArray()
        return object : RequestBody() {
            override fun contentType() = null
            override fun contentLength() = bytes.size.toLong()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.write(bytes) }
        }
    }

    @Volatile var lobbyChangedAt = 0L
        private set

    fun execute(request: Request, timeout: Int = 20_000): Response {
        val url = request.url
        if (request.method != "GET" || url.host != origin?.host || !url.isHttps || url.port != 443 ||
            url.encodedPath != "/v1/maps/categories" || url.query != null) return executeNetwork(request, timeout)
        val prefix = "$url\n"
        val stored = PublicData.read("map-categories")?.second
        if (stored != null && stored.startsWith(prefix)) {
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(stored.removePrefix(prefix).toResponseBody()).build()
        }
        return executeNetwork(request, timeout).also { reply ->
            if (reply.code == 200) try {
                val bytes = reply.peekBody(4194305).bytes()
                if (bytes.size <= 4194304) {
                    val body = bytes.decodeToString()
                    if (Json.parseToJsonElement(body).jsonObject["categories"] is JsonArray)
                        PublicData.write("map-categories", prefix + body, now() + 24 * Hour)
                }
            } catch (_: Exception) {
                return@also
            }
        }
    }

    private fun executeNetwork(request: Request, timeout: Int): Response {
        val url = request.url
        val path = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
        val api = url.isHttps && url.host == origin?.host && url.port == 443
        val listing = api && ((request.method == "POST" && path == "/v1/lobby/rooms") ||
            (request.method == "DELETE" && path.startsWith("/v1/lobby/rooms/")))
        if (listing) PublicData.write("lobby", "direct", now() + 30_000)
        val publicGet = api && request.method == "GET" && PublicData.accepts(path)
        if (publicGet) selection?.takeUnless { it.isCompleted }?.let { runBlocking { withTimeoutOrNull(2000L) { it.await() } } }
        val current = choose(request)
        if (publicGet && current?.data != null && (path != "/v1/lobby" || PublicData.read("lobby") == null)) {
            PublicData.fetch(current.data, path)?.let { return it }
        }
        var sending = false
        fun send(via: Route?): Response {
            val client = (via?.client ?: direct).newBuilder()
                .readTimeout(timeout.toLong(), TimeUnit.MILLISECONDS)
                .addNetworkInterceptor { chain ->
                    sending = true
                    chain.proceed(chain.request())
                }.build()
            return client.newCall(via?.sign(request) ?: request).execute().also {
                if (listing && it.isSuccessful) {
                    lobbyChangedAt = now()
                    PublicData.write("lobby", "direct", lobbyChangedAt + 30_000)
                }
            }
        }
        var via = current
        val attempted = mutableSetOf<String>()
        while (via != null && attempted.add(via.host)) {
            sending = false
            val response = try { send(via) } catch (e: IOException) {
                failed(via)
                if (sending && request.method != "GET") throw e
                via = choose(request)
                continue
            }
            if (response.code != 403 || response.peekBody(128).string() != "{\"error\":\"relay\"}") return response
            response.close()
            if (via === route) change(mode, true)
            break
        }
        return try { send(null) } catch (e: IOException) { failed(null); throw e }
    }

    fun checkNews(request: Request): Response = direct.newCall(request).apply {
        timeout().timeout(6, TimeUnit.SECONDS)
    }.execute()

    internal enum class SocketFailure { KeepRoute, RefreshTicket, Network }

    internal fun socketFailure(response: Response?, relayed: Boolean): SocketFailure {
        if (response == null || response.code !in 400..499) return SocketFailure.Network
        if (relayed && response.code == 403 &&
            runCatching { response.peekBody(128).string() }.getOrNull() == "{\"error\":\"relay\"}"
        ) return SocketFailure.RefreshTicket
        return SocketFailure.KeepRoute
    }

    suspend fun connect(request: Request, listener: WebSocketListener): WebSocket {
        selection?.takeUnless { it.isCompleted }?.let { pending ->
            withTimeoutOrNull(3000L) { pending.await() }
        }
        val current = choose(request)
        return (current?.client ?: direct).newWebSocket(current?.sign(request) ?: request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen(webSocket, response)
            override fun onMessage(webSocket: WebSocket, text: String) = listener.onMessage(webSocket, text)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = listener.onClosing(webSocket, code, reason)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                when (socketFailure(response, current != null)) {
                    SocketFailure.RefreshTicket -> synchronized(this@ServiceHttp) {
                        if (current === route) change(mode, true)
                    }
                    SocketFailure.Network -> failed(current)
                    SocketFailure.KeepRoute -> Unit
                }
                listener.onFailure(webSocket, t, response)
            }
        })
    }
}
