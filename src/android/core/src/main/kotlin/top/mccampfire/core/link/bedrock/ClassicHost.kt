package top.mccampfire.core.link.bedrock

import top.mccampfire.core.link.LinkLogger
import top.mccampfire.core.link.runtime.LoopbackV4
import java.io.Closeable
import java.net.InetSocketAddress

/**
 * The host's side for games that take players directly at a UDP port. Asks the game for its world and gives every
 * player's connection a port of its own towards the game.
 */
internal class ClassicHost(
    private val pingAddress: InetSocketAddress,
    private val log: LinkLogger,
    /** Sends a game packet through the tunnel to the given address. */
    private val toPlayer: (data: ByteArray, length: Int, player: InetSocketAddress) -> Unit,
) : Closeable {
    private val finder = UdpPort.open(LoopbackV4)
    private val id = NetworkIds.next()
    private val gate = Any()
    private val keys = HashMap<String, ByteArray>()
    private val connections = ArrayList<Connection>()
    private val lanes = HashMap<InetSocketAddress, Connection>()

    @Volatile
    private var gameAddress = pingAddress

    @Volatile
    private var closed = false

    /** Runs on a worker thread whenever the game answers with its world description. */
    @Volatile
    var onWorld: (ByteArray) -> Unit = {}

    /** Whether players may connect to the game this way. */
    @Volatile
    var active = false

    fun start() = finder.receive("bedrock-ping", log, ::handlePong)

    /** Asks the game for its world and closes connections that are no longer used. */
    fun refresh() {
        finder.send(ClassicPacket.ping(System.nanoTime() / 1_000_000, id), pingAddress)
        synchronized(gate) { connections.filter { it.port.idleMillis > ConnectionIdleMillis }.forEach(::close) }
    }

    /** The key of a player, the same one until [disconnect]. */
    fun keyOf(machineId: String): ByteArray = synchronized(gate) { keys.getOrPut(machineId, TunnelKey::create) }

    /** Closes the connections of a player and makes their key useless. */
    fun disconnect(machineId: String) = synchronized(gate) {
        keys.remove(machineId)
        connections.filter { it.machineId == machineId }.forEach(::close)
    }

    /** Takes a tunnel packet of a player's connection; false when it belongs to none. */
    fun handleTunnel(data: ByteArray, length: Int, from: InetSocketAddress): Boolean {
        val named = TunnelKey.read(data, length)
        val connection = synchronized(gate) {
            if (named != null) {
                val machineId = keys.entries.firstOrNull { it.value.contentEquals(named.key) }?.key
                if (machineId != null && active && !closed) addLane(machineId, named.connection, from)
                return true
            }
            lanes[from]
        }
        connection?.port?.sendToGame(data, length)
        return connection != null
    }

    override fun close() {
        synchronized(gate) {
            closed = true
            connections.toList().forEach(::close)
        }
        finder.close()
    }

    private fun handlePong(data: ByteArray, length: Int, from: InetSocketAddress) {
        val world = (if (from == pingAddress) ClassicPacket.worldData(data, length) else null) ?: return
        if (world.size > BedrockWorld.MaxSize) return
        val port = ClassicPacket.fields(world).getOrNull(ClassicPacket.PortField)?.toIntOrNull()
        gameAddress = if (port != null && port in 1..65_535) InetSocketAddress(pingAddress.address, port) else pingAddress
        onWorld(world)
    }

    /** Adds a lane to a player's connection, which is opened with its first one. */
    private fun addLane(machineId: String, number: ULong, lane: InetSocketAddress) {
        lanes[lane]?.let {
            if (it.machineId == machineId && it.number == number) return
            close(it)
        }
        val connection = connections.firstOrNull { it.machineId == machineId && it.number == number } ?: open(machineId, number)
        if (connection.lanes.add(lane)) lanes[lane] = connection
    }

    private fun open(machineId: String, number: ULong): Connection {
        val own = connections.filter { it.machineId == machineId }
        if (own.size >= MaxConnections) close(own.maxBy { it.port.idleMillis })
        log.info("A player's Bedrock game connects to the world.")
        return Connection(machineId, number).also(connections::add)
    }

    private fun close(connection: Connection) {
        connections.remove(connection)
        connection.lanes.all().forEach(lanes::remove)
        connection.port.close()
    }

    /** [number] is what the player's Campfire calls the connection. */
    private inner class Connection(val machineId: String, val number: ULong) {
        /** Where the packets of this connection arrive from in the tunnel. */
        val lanes = TunnelLanes<InetSocketAddress>()

        val port = GamePort("bedrock-game-port", log) { data, length -> lanes.next()?.let { toPlayer(data, length, it) } }
            .also { it.addGameAddress(gameAddress) }
    }

    private companion object {
        /** Most connections one player holds; a further one replaces the least used. */
        const val MaxConnections = 8

        /** How long a connection without any packet is kept. */
        const val ConnectionIdleMillis = 60_000L
    }
}
