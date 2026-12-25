package top.mccampfire.core.link.bedrock

import top.mccampfire.core.link.LinkLogger
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * The UDP port that stands in for the remote game of one connection. Packets of the game on this device come
 * in here and packets of the remote game go out from here, unchanged and still encrypted.
 */
internal class GamePort(name: String, log: LinkLogger, private val fromGame: (data: ByteArray, length: Int) -> Unit) : Closeable {
    private val socket = UdpPort.open(InetAddress.getByAddress(ByteArray(4)))
    private val known = LinkedHashSet<InetSocketAddress>()
    private val openChecks = object : LinkedHashMap<String, InetSocketAddress>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, InetSocketAddress>): Boolean = size > MaxOpenChecks
    }
    private var dataAddress: InetSocketAddress? = null

    @Volatile
    private var lastActivity = System.nanoTime()

    val port: Int get() = socket.port

    /** Time since the last packet in either direction. */
    val idleMillis: Long get() = (System.nanoTime() - lastActivity) / 1_000_000

    init {
        socket.receive(name, log, ::handleFromGame)
    }

    /** Adds an address where the game listens; null and addresses of other devices are ignored. */
    fun addGameAddress(address: InetSocketAddress?) {
        if (address == null || !LocalAddresses.isOwn(address.address)) return
        synchronized(known) { known += address }
    }

    /** Passes a packet of the remote game to the game on this device. */
    fun sendToGame(data: ByteArray, length: Int) {
        lastActivity = System.nanoTime()
        for (target in targets(data, length)) socket.send(data, length, target)
    }

    override fun close() = socket.close()

    private fun handleFromGame(data: ByteArray, length: Int, from: InetSocketAddress) {
        if (!LocalAddresses.isOwn(from.address)) return
        lastActivity = System.nanoTime()
        synchronized(known) {
            known += from
            if (!StunPacket.isStun(data, length)) {
                dataAddress = from
            } else if (StunPacket.isRequest(data)) {
                openChecks[StunPacket.transactionId(data)] = from
            }
        }
        fromGame(data, length)
    }

    /**
     * An answer goes to the address that asked. Everything else goes to the address the game sends data from, or
     * to every known address before there is one.
     */
    private fun targets(data: ByteArray, length: Int): List<InetSocketAddress> = synchronized(known) {
        if (StunPacket.isStun(data, length) && !StunPacket.isRequest(data)) {
            openChecks[StunPacket.transactionId(data)]?.let { return listOf(it) }
        }
        dataAddress?.let(::listOf) ?: known.toList()
    }

    private companion object {
        const val MaxOpenChecks = 512
    }
}
