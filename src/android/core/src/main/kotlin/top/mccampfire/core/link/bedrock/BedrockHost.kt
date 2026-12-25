package top.mccampfire.core.link.bedrock

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import top.mccampfire.core.link.LinkLogger
import top.mccampfire.core.link.runtime.LoopbackV4
import java.io.Closeable
import java.net.InetSocketAddress

/**
 * Runs next to the hosting Bedrock game. Finds its world, passes signaling between the game and the players, and
 * carries the game traffic of every player through one UDP port.
 */
internal class BedrockHost private constructor(
    private val gameAddress: InetSocketAddress,
    classicAddress: InetSocketAddress,
    private val scope: CoroutineScope,
    private val log: LinkLogger,
    preferredPort: Int,
    private val worldSilenceMillis: Long,
) : Closeable {
    private val finder = DiscoverySocket(LoopbackV4, scope, log)
    private val tunnel = UdpPort.open(LoopbackV4, preferredPort)
    private val classic = ClassicHost(classicAddress, log) { data, length, player -> tunnel.send(data, length, player) }
    private val firstWorld = CompletableDeferred<Unit>()
    private val gate = Any()
    private val links = HashMap<String, BedrockLink>()
    private val games = mutableListOf<Game>()
    private val connections = mutableListOf<Connection>()
    private val tunnelSources = HashMap<InetSocketAddress, Connection>()
    private val worldGate = Any()
    private var ticker: Job? = null
    private var classicSeenAt: Long? = null

    @Volatile
    private var current: FoundWorld? = null

    @Volatile
    private var closed = false

    /** Runs on a worker thread when the world appears or its description changes. */
    @Volatile
    var onWorldChanged: () -> Unit = {}

    /** The UDP port of this device that takes the players' game traffic. */
    val tunnelPort: Int get() = tunnel.port

    /** The world, or null before it is found. */
    val world: BedrockWorld? get() = current?.info

    /** Whether the game still answers with its world. */
    val isWorldOpen: Boolean get() = current?.let { nowMillis() - it.seenAt < worldSilenceMillis } ?: false

    /** Returns once a world on this device has been found. */
    suspend fun awaitWorld() = firstWorld.await()

    /**
     * Serves the signaling connection of a player on the calling thread until it ends. A newer one of the same
     * player replaces it.
     */
    fun serve(machineId: String, link: BedrockLink) {
        synchronized(gate) { links.put(machineId, link) }?.close()
        link.sendKey(classic.keyOf(machineId))
        link.sendWorld(current?.data)
        try {
            link.run(world = {}, signal = { game, text -> onPlayerText(machineId, game, text) })
        } finally {
            synchronized(gate) { if (links[machineId] === link) links.remove(machineId) }
        }
    }

    /** Closes everything a player has open. */
    fun disconnect(machineId: String) {
        val link = synchronized(gate) {
            games.filter { it.machineId == machineId }.forEach(::close)
            links.remove(machineId)
        }
        classic.disconnect(machineId)
        link?.close()
    }

    override fun close() {
        val open = synchronized(gate) {
            if (closed) return
            closed = true
            games.toList().forEach(::close)
            links.values.toList().also { links.clear() }
        }
        open.forEach { it.close() }
        ticker?.cancel()
        finder.close()
        classic.close()
        tunnel.close()
        firstWorld.cancel()
    }

    // ======================== World ========================

    private fun start() {
        finder.onWorld = ::onWorld
        finder.start("bedrock-finder")
        classic.onWorld = ::onClassicWorld
        classic.start()
        tunnel.receive("bedrock-tunnel", log, ::handleTunnel)
        ticker = scope.launch {
            while (true) {
                finder.sendRequest(gameAddress)
                classic.refresh()
                synchronized(gate) { connections.filter { it.port.idleMillis > ConnectionIdleMillis }.forEach(::close) }
                delay(RequestMillis)
            }
        }
    }

    private fun onWorld(packet: DiscoveryPacket, from: InetSocketAddress) {
        if (from != gameAddress || packet.worldData.size > BedrockWorld.MaxSize || ClassicPacket.isWorldData(packet.worldData)) return
        useWorld(packet.sender, packet.senderVersion, packet.worldData)
    }

    /** Uses the world of a game that takes players directly, unless the discovery port shows one. */
    private fun onClassicWorld(data: ByteArray) {
        val now = nowMillis()
        val first = classicSeenAt ?: now.also { classicSeenAt = it }
        val shown = current
        val usable = when {
            shown == null -> now - first >= ClassicDelayMillis
            ClassicPacket.isWorldData(shown.data) -> true
            else -> now - shown.seenAt >= worldSilenceMillis
        }
        if (usable) useWorld(0u, 0u, data)
    }

    private fun useWorld(networkId: ULong, version: ULong, data: ByteArray) {
        val same = synchronized(worldGate) {
            val before = current
            val same = before != null && before.networkId == networkId && before.data.contentEquals(data)
            val info = if (same) before.info else BedrockWorld.parse(data)
            if (info == null) {
                if (before == null) log.warn("A Bedrock world was found, but its description could not be read (format ${data.firstOrNull()}).")
                return
            }
            current = FoundWorld(networkId, version, data, info, nowMillis())
            classic.active = ClassicPacket.isWorldData(data)
            if (before == null) log.info("Bedrock world found, version ${info.version.ifEmpty { "unknown, format ${data[0]}" }}.")
            same
        }
        if (!same) {
            synchronized(gate) { links.values.toList() }.forEach { it.sendWorld(data) }
            onWorldChanged()
        }
        firstWorld.complete(Unit)
    }

    // ======================== Signaling ========================

    /** Signaling of a player's game on its way to the hosting game. */
    private fun onPlayerText(machineId: String, gameId: ULong, text: String) {
        val signal = BedrockSignal.parse(text) ?: return
        val world = current
        if (world == null || ClassicPacket.isWorldData(world.data)) {
            reply(machineId, gameId, BedrockSignal(BedrockSignal.Error, signal.connectionId, NoWorldCode))
            return
        }
        if (signal.type == BedrockSignal.Offer) {
            val ufrag = SessionDescription.ufrag(signal.data) ?: return
            val connection = openConnection(machineId, gameId, signal.connectionId) ?: return
            log.info("A player's Bedrock game connects to the world.")
            sendToGame(connection.game, world, signal.copy(data = SessionDescription.withoutCandidates(signal.data)))
            for (candidate in SessionDescription.localCandidates(connection.port.port, ufrag)) {
                sendToGame(connection.game, world, BedrockSignal(BedrockSignal.Candidate, signal.connectionId, candidate))
            }
        } else if (signal.type == BedrockSignal.Error) {
            log.warn("A player's Bedrock game reports ${BedrockSignal.describe(text)}.")
            val failed = synchronized(gate) {
                connections.firstOrNull { it.id == signal.connectionId && it.game.machineId == machineId }?.also(::close)
            }
            if (failed != null) sendToGame(failed.game, world, signal)
        }
    }

    /** Signaling of the hosting game on its way to a player's game. */
    private fun onGameText(game: Game, text: String) {
        val signal = BedrockSignal.parse(text) ?: return
        val connection = synchronized(gate) { connections.firstOrNull { it.id == signal.connectionId && it.game === game } } ?: return
        when (signal.type) {
            BedrockSignal.Answer -> {
                connection.gameUfrag = SessionDescription.ufrag(signal.data)
                SessionDescription.candidates(signal.data).forEach { connection.port.addGameAddress(SessionDescription.parseCandidate(it)) }
                reply(game.machineId, game.id, signal.copy(data = SessionDescription.withoutCandidates(signal.data)))
            }
            BedrockSignal.Candidate -> connection.port.addGameAddress(SessionDescription.parseCandidate(signal.data))
            BedrockSignal.Error -> {
                log.warn("The Bedrock game reports ${BedrockSignal.describe(text)}.")
                reply(game.machineId, game.id, signal)
                synchronized(gate) { close(connection) }
            }
        }
    }

    private fun reply(machineId: String, gameId: ULong, signal: BedrockSignal) {
        synchronized(gate) { links[machineId] }?.sendSignal(gameId, signal.toString())
    }

    private fun sendToGame(game: Game, world: FoundWorld, signal: BedrockSignal) =
        game.socket.sendText(world.networkId, world.version, signal.toString(), gameAddress)

    /** A new connection of a player's game, or null when the number is taken or the room is closed. */
    private fun openConnection(machineId: String, gameId: ULong, connectionId: ULong): Connection? = synchronized(gate) {
        if (closed || machineId !in links || connections.any { it.id == connectionId }) return null
        val game = games.firstOrNull { it.machineId == machineId && it.id == gameId } ?: run {
            val others = games.filter { it.machineId == machineId }
            if (others.size >= MaxGames) close(others.first())
            Game(machineId, gameId, DiscoverySocket(LoopbackV4, scope, log)).also { added ->
                added.socket.onText = { packet, _ -> onGameText(added, packet.text) }
                added.socket.start("bedrock-player")
                games += added
            }
        }
        val own = connections.filter { it.game.machineId == machineId }
        if (own.size >= MaxConnections) close(own.first())
        Connection(connectionId, game).also { connections += it }
    }

    private fun close(game: Game) {
        connections.filter { it.game === game }.forEach(::close)
        games -= game
        game.socket.close()
    }

    private fun close(connection: Connection) {
        if (!connections.remove(connection)) return
        connection.tunnelSource?.let(tunnelSources::remove)
        connection.port.close()
    }

    // ======================== Game traffic ========================

    /**
     * Passes a packet of a player to the hosting game. A connection check names the connection that its sender
     * belongs to; packets of unknown senders are dropped.
     */
    private fun handleTunnel(data: ByteArray, length: Int, from: InetSocketAddress) {
        if (classic.handleTunnel(data, length, from)) return
        val target = synchronized(gate) {
            val known = tunnelSources[from]
            val named = if (StunPacket.isStun(data, length) && StunPacket.isRequest(data)) {
                StunPacket.username(data, length)?.substringBefore(':')?.let { ufrag -> connections.firstOrNull { it.gameUfrag == ufrag } }
            } else {
                null
            }
            if (named != null && named !== known) {
                named.tunnelSource?.let(tunnelSources::remove)
                known?.tunnelSource = null
                named.tunnelSource = from
                tunnelSources[from] = named
                named
            } else {
                known
            }
        }
        target?.port?.sendToGame(data, length)
    }

    private class FoundWorld(
        val networkId: ULong,
        /** Discovery version of the hosting game; 0 for games without the discovery port. */
        val version: ULong,
        val data: ByteArray,
        val info: BedrockWorld,
        val seenAt: Long,
    )

    /** A player's game as the hosting game sees it; [id] is its network ID on the player's device. */
    private class Game(val machineId: String, val id: ULong, val socket: DiscoverySocket)

    private inner class Connection(val id: ULong, val game: Game) {
        /** The name the hosting game takes connection checks under. */
        @Volatile
        var gameUfrag: String? = null

        /** Where the packets of this connection arrive from in the tunnel. */
        @Volatile
        var tunnelSource: InetSocketAddress? = null

        val port: GamePort = GamePort("bedrock-game-port", log) { data, length ->
            tunnelSource?.let { tunnel.send(data, length, it) }
        }
    }

    companion object {
        /** Most connections one player holds; a further one replaces the oldest. */
        private const val MaxConnections = 8

        /** Most games one player signals from; a further one replaces the oldest. */
        private const val MaxGames = 4

        /** Error code sent to a player's game while no world is open. */
        private const val NoWorldCode = "1"

        private const val RequestMillis = 2_000L

        /** How long the discovery port may take to answer before a world found by a ping is used. */
        private const val ClassicDelayMillis = 1_500L

        /** How long the game may leave requests unanswered before its world counts as closed. */
        const val WorldSilenceMillis = 20_000L

        /** How long a connection without any packet is kept. */
        private const val ConnectionIdleMillis = 60_000L

        private fun nowMillis(): Long = System.nanoTime() / 1_000_000

        /**
         * Starts looking for the world of the game, which answers at the discovery port [gameAddress] or takes pings at
         * [classicAddress]. Players reach it through [preferredPort] when that is free.
         */
        fun start(
            gameAddress: InetSocketAddress,
            classicAddress: InetSocketAddress,
            scope: CoroutineScope,
            log: LinkLogger,
            preferredPort: Int = 0,
            worldSilenceMillis: Long = WorldSilenceMillis,
        ): BedrockHost = BedrockHost(gameAddress, classicAddress, scope, log, preferredPort, worldSilenceMillis).also { it.start() }
    }
}

/** Looks for a Bedrock Edition world that is open on this device. */
object BedrockWorlds {
    /** The world the game on this device has open, or null when none answers within [timeoutMillis]. */
    suspend fun find(scope: CoroutineScope, log: LinkLogger, timeoutMillis: Long): BedrockWorld? {
        val host = BedrockHost.start(
            InetSocketAddress(LoopbackV4, DiscoveryPacket.GamePort), InetSocketAddress(LoopbackV4, ClassicPacket.GamePort), scope, log,
        )
        return try {
            withTimeoutOrNull(timeoutMillis) {
                host.awaitWorld()
                host.world
            }
        } finally {
            host.close()
        }
    }
}
