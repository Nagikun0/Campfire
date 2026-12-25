package top.mccampfire.core.link.bedrock

import top.mccampfire.core.link.LinkLogger
import top.mccampfire.core.link.runtime.LoopbackV4
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress

/**
 * The player's side for games that take players directly at a UDP port. Answers the game's search for LAN worlds with
 * the host's world and carries every connection of the game into the tunnel.
 */
internal class ClassicGuest(
    private val gameAddress: InetSocketAddress,
    private val log: LinkLogger,
    /** The local address that leads to the host's tunnel port, or null. */
    private val tunnel: () -> InetSocketAddress?,
) : Closeable {
    private val gate = Any()
    private val connections = HashMap<InetSocketAddress, Connection>()

    @Volatile
    private var relay: UdpPort? = null

    @Volatile
    private var search: UdpPort? = null

    @Volatile
    private var world: ByteArray? = null

    @Volatile
    private var closed = false

    /** The key that names this player in the tunnel. */
    @Volatile
    var key: ByteArray? = null

    /** Shows a world in the game's LAN list; called again and again with the current description. */
    fun announce(worldData: ByteArray, name: String) {
        synchronized(gate) {
            if (closed) return
            val port = relay ?: UdpPort.open(AnyV4).also {
                relay = it
                it.receive("bedrock-game-port", log, ::handleGame)
            }
            val shown = BedrockWorld.withPort(BedrockWorld.withName(worldData, name), port.port)
            world = shown
            if (search == null && !tryOpenSearch()) port.send(ClassicPacket.pong(null, shown), gameAddress)
        }
        maintain()
    }

    /** Takes the world out of the LAN list. Open connections stay. */
    fun withdraw() {
        synchronized(gate) {
            world = null
            search?.close()
            search = null
        }
        maintain()
    }

    override fun close() {
        withdraw()
        synchronized(gate) {
            closed = true
            connections.values.toList().forEach(::close)
            relay?.close()
        }
    }

    /** Takes the port the game sends its search to; false while the game holds it itself. */
    private fun tryOpenSearch(): Boolean {
        val port = try {
            UdpPort.openExactly(AnyV4, gameAddress.port)
        } catch (e: IOException) {
            return false
        }
        search = port
        port.receive("bedrock-search", log, ::answerPing)
        return true
    }

    private fun answerPing(data: ByteArray, length: Int, from: InetSocketAddress) {
        val shown = world ?: return
        if (ClassicPacket.isPing(data, length) && LocalAddresses.isOwn(from.address)) relay?.send(ClassicPacket.pong(data, shown), from)
    }

    /** Passes a packet of the game on this device to the host. */
    private fun handleGame(data: ByteArray, length: Int, from: InetSocketAddress) {
        if (!LocalAddresses.isOwn(from.address)) return
        if (ClassicPacket.isPing(data, length)) {
            answerPing(data, length, from)
            return
        }
        val opens = ClassicPacket.isConnectRequest(data, length)
        val target = tunnel() ?: return
        if (key == null) return
        val connection = synchronized(gate) { connections[from] ?: if (opens && !closed) open(from) else null } ?: return
        connection.usedAt = nowMillis()
        if (opens || !connection.answered) nameLanes(connection)
        connection.lanes.next()?.send(data, length, target)
    }

    /** Tells the host which connection the lanes belong to. */
    private fun nameLanes(connection: Connection) {
        val target = tunnel() ?: return
        val packet = TunnelKey.packet(key ?: return, connection.number)
        connection.namedAt = nowMillis()
        connection.lanes.all().forEach { it.send(packet, target) }
    }

    private fun open(game: InetSocketAddress): Connection {
        if (connections.size >= MaxConnections) close(connections.values.minBy { it.usedAt })
        log.info("The Bedrock game on this device connects to the room's world.")
        return Connection(game).also { connections[game] = it }
    }

    /** Closes unused connections and names the lanes of the others. */
    private fun maintain() {
        synchronized(gate) {
            connections.values.filter { nowMillis() - it.usedAt > ConnectionIdleMillis }.forEach(::close)
            connections.values.filter { nowMillis() - it.namedAt > NameIntervalMillis }
        }.forEach(::nameLanes)
    }

    private fun close(connection: Connection) {
        connections.remove(connection.game)
        connection.lanes.all().forEach(UdpPort::close)
    }

    private inner class Connection(val game: InetSocketAddress) {
        /** Random number the host tells this connection by. */
        val number = NetworkIds.next()

        /** Whether a packet of the host has arrived. */
        @Volatile
        var answered = false

        @Volatile
        var usedAt = nowMillis()

        /** When the lanes were last named to the host. */
        @Volatile
        var namedAt = 0L

        /** The sockets that lead into the tunnel. */
        val lanes = TunnelLanes<UdpPort>()

        init {
            repeat(TunnelLanes.Count) {
                val lane = UdpPort.open(LoopbackV4)
                lanes.add(lane)
                lane.receive("bedrock-tunnel", log) { data, length, from ->
                    if (from == tunnel()) {
                        answered = true
                        usedAt = nowMillis()
                        relay?.send(data, length, game)
                    }
                }
            }
        }
    }

    private companion object {
        /** Most connections open at once; a further one replaces the least used. */
        const val MaxConnections = 8

        /** How long a connection without any packet is kept. */
        const val ConnectionIdleMillis = 60_000L

        /** How often the lanes of a connection are named to the host again. */
        const val NameIntervalMillis = 10_000L

        fun nowMillis(): Long = System.nanoTime() / 1_000_000
    }
}
