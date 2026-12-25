package top.mccampfire.core.link.bedrock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.core.link.LinkLogger
import top.mccampfire.core.link.runtime.LoopbackV4
import java.io.Closeable
import java.net.InetSocketAddress

/**
 * Runs next to a player's Bedrock game. Shows the host's world in the game's LAN list, passes signaling to the
 * host and carries the game traffic into the tunnel.
 */
internal class BedrockGuest private constructor(
    private val gameAddress: InetSocketAddress,
    classicAddress: InetSocketAddress,
    private val scope: CoroutineScope,
    private val log: LinkLogger,
    private val entryName: () -> String,
) : Closeable {
    private val discovery = DiscoverySocket(AnyV4, scope, log)
    private val classic = ClassicGuest(classicAddress, log) { tunnel }
    private val gate = Any()
    private val players = HashMap<ULong, Player>()
    private val connections = mutableListOf<Connection>()
    private var ticker: Job? = null

    @Volatile
    private var worldData: ByteArray? = null

    @Volatile
    private var link: BedrockLink? = null

    @Volatile
    private var closed = false

    /** The host's world, or null before it is known. */
    @Volatile
    var world: BedrockWorld? = null
        private set

    /** The local address that leads to the host's tunnel port. */
    @Volatile
    var tunnel: InetSocketAddress? = null

    /** Runs on a worker thread when the host sends another world description. */
    @Volatile
    var onWorldChanged: () -> Unit = {}

    /** Uses [link] to talk to the host until it ends, on the calling thread. */
    fun serve(link: BedrockLink) {
        this.link = link
        if (closed) link.close()
        try {
            link.run(::onWorld, ::onHostText, key = { classic.key = it })
        } finally {
            if (this.link === link) this.link = null
        }
    }

    override fun close() {
        synchronized(gate) {
            if (closed) return
            closed = true
            connections.toList().forEach(::close)
        }
        ticker?.cancel()
        discovery.close()
        classic.close()
        link?.close()
    }

    // ======================== World ========================

    private fun start() {
        discovery.onText = ::onGameText
        discovery.start("bedrock-discovery")
        ticker = scope.launch {
            while (true) {
                announce()
                synchronized(gate) { connections.filter { it.port.idleMillis > ConnectionIdleMillis }.forEach(::close) }
                delay(AnnounceMillis)
            }
        }
    }

    private fun announce() {
        val data = worldData
        if (data != null && ClassicPacket.isWorldData(data)) {
            classic.announce(data, entryName())
        } else {
            classic.withdraw()
            if (data != null) discovery.sendWorld(BedrockWorld.withName(data, entryName()), gameAddress)
        }
    }

    private fun onWorld(data: ByteArray) {
        worldData = data.takeIf { it.isNotEmpty() }
        world = worldData?.let(BedrockWorld::parse)
        onWorldChanged()
    }

    // ======================== Signaling ========================

    /** Signaling of the game on this device on its way to the host. */
    private fun onGameText(packet: DiscoveryPacket, from: InetSocketAddress) {
        val signal = BedrockSignal.parse(packet.text) ?: return
        if (!LocalAddresses.isOwn(from.address)) return
        val player = Player(packet.sender, packet.senderVersion, from)
        val connection = synchronized(gate) {
            players[packet.sender] = player
            connections.firstOrNull { it.id == signal.connectionId }
        }
        when (signal.type) {
            BedrockSignal.Offer -> if (connection == null) {
                val host = link
                val opened = if (host == null || tunnel == null) null else openConnection(signal.connectionId)
                if (host == null || opened == null) {
                    sendToGame(player, BedrockSignal(BedrockSignal.Error, signal.connectionId, UnreachableCode))
                    return
                }
                log.info("The Bedrock game on this device connects to the room's world.")
                SessionDescription.candidates(signal.data).forEach { opened.port.addGameAddress(SessionDescription.parseCandidate(it)) }
                host.sendSignal(packet.sender, signal.copy(data = SessionDescription.withoutCandidates(signal.data)).toString())
            }
            BedrockSignal.Candidate -> connection?.port?.addGameAddress(SessionDescription.parseCandidate(signal.data))
            BedrockSignal.Error -> {
                log.warn("The Bedrock game reports ${BedrockSignal.describe(packet.text)}.")
                link?.sendSignal(packet.sender, packet.text)
                if (connection != null) synchronized(gate) { close(connection) }
            }
        }
    }

    /** Signaling of the host on its way to the game on this device. */
    private fun onHostText(gameId: ULong, text: String) {
        val signal = BedrockSignal.parse(text) ?: return
        val (player, connection) = synchronized(gate) { players[gameId] to connections.firstOrNull { it.id == signal.connectionId } }
        if (player == null || connection == null) return
        if (signal.type == BedrockSignal.Error) {
            log.warn("The host reports ${BedrockSignal.describe(text)}.")
            sendToGame(player, signal)
            synchronized(gate) { close(connection) }
            return
        }
        if (signal.type != BedrockSignal.Answer) return
        val ufrag = SessionDescription.ufrag(signal.data) ?: return
        sendToGame(player, signal.copy(data = SessionDescription.withoutCandidates(signal.data)))
        for (candidate in SessionDescription.localCandidates(connection.port.port, ufrag)) {
            sendToGame(player, BedrockSignal(BedrockSignal.Candidate, signal.connectionId, candidate))
        }
    }

    private fun sendToGame(player: Player, signal: BedrockSignal) =
        discovery.sendText(player.networkId, player.version, signal.toString(), player.address)

    // ======================== Game traffic ========================

    /** A new connection with its own way into the tunnel, or null once the room has ended. */
    private fun openConnection(id: ULong): Connection? = synchronized(gate) {
        if (closed) return null
        if (connections.size >= MaxConnections) close(connections.first())
        Connection(id).also { connections += it }
    }

    private fun close(connection: Connection) {
        if (!connections.remove(connection)) return
        connection.port.close()
        connection.socket.close()
    }

    /** A game on this device that takes part in signaling; [version] is its discovery version. */
    private class Player(val networkId: ULong, val version: ULong, val address: InetSocketAddress)

    private inner class Connection(val id: ULong) {
        /** The socket whose packets the host tells this connection by. */
        val socket: UdpPort = UdpPort.open(LoopbackV4)

        val port: GamePort = GamePort("bedrock-game-port", log) { data, length -> tunnel?.let { socket.send(data, length, it) } }

        init {
            socket.receive("bedrock-tunnel", log) { data, length, from -> if (from == tunnel) port.sendToGame(data, length) }
        }
    }

    companion object {
        /** Most connections open at once; a further one replaces the oldest. */
        private const val MaxConnections = 8

        /** Error code sent to the game while the host cannot be reached. */
        private const val UnreachableCode = "1"

        private const val AnnounceMillis = 1_500L

        /** How long a connection without any packet is kept. */
        private const val ConnectionIdleMillis = 60_000L

        /**
         * Starts next to the game, whose discovery port is at [gameAddress] and whose LAN search goes to the port of
         * [classicAddress]. [entryName] names the world in its LAN list and runs on a worker thread.
         */
        fun start(
            gameAddress: InetSocketAddress,
            classicAddress: InetSocketAddress,
            scope: CoroutineScope,
            log: LinkLogger,
            entryName: () -> String,
        ): BedrockGuest = BedrockGuest(gameAddress, classicAddress, scope, log, entryName).also { it.start() }
    }
}
