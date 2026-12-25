package top.mccampfire.core.link.bedrock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.core.link.LinkLogger
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * One member of the LAN discovery network with its own network ID. Sends and receives world descriptions and
 * signaling text, and repeats signaling until the other side confirms it.
 */
internal class DiscoverySocket(address: InetAddress, private val scope: CoroutineScope, private val log: LinkLogger) : Closeable {
    private val socket = UdpPort.open(address)
    private val nonce = NetworkIds.next()
    private val pending = ConcurrentHashMap.newKeySet<ULong>()
    private val seen = HashMap<Triple<ULong, ULong, ULong>, Long>()
    private val sequence = AtomicLong()

    @Volatile
    private var closed = false

    val networkId: ULong = NetworkIds.next()

    /** Runs on a worker thread when a game answered a request with its world. */
    @Volatile
    var onWorld: (packet: DiscoveryPacket, from: InetSocketAddress) -> Unit = { _, _ -> }

    /** Runs on a worker thread, once per message, when signaling text for this network ID arrived. */
    @Volatile
    var onText: (packet: DiscoveryPacket, from: InetSocketAddress) -> Unit = { _, _ -> }

    fun start(name: String) = socket.receive(name, log, ::handle)

    fun sendRequest(target: InetSocketAddress) = socket.send(DiscoveryPacket.request(networkId), target)

    fun sendWorld(worldData: ByteArray, target: InetSocketAddress) = socket.send(DiscoveryPacket.response(networkId, worldData), target)

    /** Sends signaling text; [version] is the discovery version of the recipient. */
    fun sendText(recipient: ULong, version: ULong, text: String, target: InetSocketAddress) {
        if (version == 0uL) {
            socket.send(DiscoveryPacket.message(networkId, recipient, text), target)
            return
        }
        val number = sequence.incrementAndGet().toULong()
        val data = DiscoveryPacket.reliable(networkId, recipient, nonce, number, text)
        pending += number
        socket.send(data, target)
        scope.launch {
            for (wait in RepeatDelays) {
                delay(wait)
                if (closed || number !in pending) return@launch
                socket.send(data, target)
            }
            delay(LastWaitMillis)
            if (!closed && pending.remove(number)) log.warn("The Bedrock game did not confirm: " + BedrockSignal.describe(text))
        }
    }

    override fun close() {
        closed = true
        socket.close()
    }

    private fun handle(data: ByteArray, length: Int, from: InetSocketAddress) {
        val packet = DiscoveryPacket.parse(data, length) ?: return
        if (packet.sender == networkId) return
        when (packet.type) {
            DiscoveryType.Request -> Unit
            DiscoveryType.Response -> onWorld(packet, from)
            DiscoveryType.Message -> if (packet.recipient == networkId) deliver(packet, from)
            DiscoveryType.Reliable -> if (packet.recipient == networkId) {
                socket.send(DiscoveryPacket.acknowledgement(networkId, packet), from)
                if (isFirst(packet)) deliver(packet, from)
            }
            DiscoveryType.Acknowledgement -> if (packet.recipient == networkId && packet.nonce == nonce) pending.remove(packet.sequence)
        }
    }

    private fun deliver(packet: DiscoveryPacket, from: InetSocketAddress) {
        if (packet.text.isNotEmpty() && packet.text != "Ping") onText(packet, from)
    }

    /** False when the same reliable packet arrived before. */
    private fun isFirst(packet: DiscoveryPacket): Boolean {
        val now = System.nanoTime() / 1_000_000
        seen.values.removeAll { now - it > SeenMillis }
        return seen.put(Triple(packet.sender, packet.nonce, packet.sequence), now) == null
    }

    private companion object {
        val RepeatDelays = longArrayOf(100, 200, 400, 500, 500, 500, 500)
        const val LastWaitMillis = 500L
        const val SeenMillis = 15_000L
    }
}
