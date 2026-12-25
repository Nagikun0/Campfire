package top.mccampfire.core.link.bedrock

import top.mccampfire.core.link.LinkLogger
import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import kotlin.concurrent.thread

/** A UDP socket on this device with a receiving thread. Datagrams that cannot be sent are dropped. */
internal class UdpPort private constructor(private val socket: DatagramSocket) : Closeable {
    @Volatile
    private var closed = false

    val port: Int = socket.localPort

    /** The buffer given to [handle] is used again after it returns. */
    fun receive(name: String, log: LinkLogger, handle: (data: ByteArray, length: Int, from: InetSocketAddress) -> Unit) {
        thread(name = name, isDaemon = true) {
            val packet = DatagramPacket(ByteArray(MaxDatagram), MaxDatagram)
            while (!closed) {
                try {
                    packet.length = MaxDatagram
                    socket.receive(packet)
                } catch (e: IOException) {
                    if (closed) return@thread
                    Thread.sleep(10)
                    continue
                }
                try {
                    handle(packet.data, packet.length, packet.socketAddress as InetSocketAddress)
                } catch (e: Exception) {
                    log.warn("$name: a datagram could not be handled: ${e.message}")
                }
            }
        }
    }

    fun send(data: ByteArray, length: Int, target: InetSocketAddress) {
        if (closed) return
        try {
            socket.send(DatagramPacket(data, length, target))
        } catch (e: IOException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
    }

    fun send(data: ByteArray, target: InetSocketAddress) = send(data, data.size, target)

    override fun close() {
        closed = true
        socket.close()
    }

    companion object {
        private const val MaxDatagram = 65_535
        private const val BufferSize = 1 shl 20

        /** Opens a port on [address]: [preferredPort] when it is free, or any free one. */
        fun open(address: InetAddress, preferredPort: Int = 0): UdpPort {
            if (preferredPort != 0) runCatching { bind(address, preferredPort) }.getOrNull()?.let { return it }
            return bind(address, 0)
        }

        /** Opens one [port] on [address]; throws an [IOException] when it is taken. */
        fun openExactly(address: InetAddress, port: Int): UdpPort = bind(address, port)

        private fun bind(address: InetAddress, port: Int): UdpPort {
            val socket = DatagramSocket(null)
            try {
                socket.receiveBufferSize = BufferSize
                socket.sendBufferSize = BufferSize
                socket.bind(InetSocketAddress(address, port))
                return UdpPort(socket)
            } catch (e: IOException) {
                socket.close()
                throw e
            }
        }
    }
}

/** IPv4 addresses of this device. */
internal object LocalAddresses {
    private const val LifetimeMillis = 5_000L

    private var cached: Set<InetAddress> = emptySet()
    private var readAt = 0L

    /** Addresses of the active networks. */
    fun all(): List<Inet4Address> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filterNot { it.isLinkLocalAddress }
            .distinct()
    }.getOrDefault(emptyList())

    /** Whether [address] belongs to this device. */
    fun isOwn(address: InetAddress): Boolean {
        if (address.isLoopbackAddress) return true
        synchronized(this) {
            val now = System.nanoTime() / 1_000_000
            if (cached.isEmpty() || now - readAt > LifetimeMillis) {
                cached = all().toSet()
                readAt = now
            }
            return address in cached
        }
    }
}

/** All IPv4 addresses of this device. */
internal val AnyV4: InetAddress = InetAddress.getByAddress(ByteArray(4))

/** Random network IDs. */
internal object NetworkIds {
    private val random = SecureRandom()

    fun bytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    /** A random network ID, never 0. */
    fun next(): ULong = random.nextLong().toULong() or 1u
}
