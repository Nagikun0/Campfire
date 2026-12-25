package top.mccampfire.core.link.bedrock

import top.mccampfire.core.link.room.RoomFraming
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The connection between a player's and the host's Campfire that carries the world description and the
 * signaling of a Bedrock room in both directions. Messages use the request framing of the room service.
 */
internal class BedrockLink(private val socket: Socket, private val input: InputStream) : Closeable {
    private class Message(val kind: String, val body: ByteArray)

    private val outgoing = LinkedBlockingQueue<Message>()

    @Volatile
    private var closed = false

    /** Sends the world description, or an empty one while no world is open. */
    fun sendWorld(worldData: ByteArray?) = send(WorldMessage, worldData ?: ByteArray(0))

    /** Sends the key that names the player in the tunnel. */
    fun sendKey(key: ByteArray) = send(KeyMessage, key)

    /** Sends signaling text from or to the player's game with the network ID [game]. */
    fun sendSignal(game: ULong, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MaxSignal) send(SignalMessage, ByteBuffer.allocate(8 + bytes.size).putLong(game.toLong()).put(bytes).array())
    }

    /** Reads messages on the calling thread until the connection ends, and closes it. */
    fun run(world: (ByteArray) -> Unit, signal: (game: ULong, text: String) -> Unit, key: (ByteArray) -> Unit = {}) {
        try {
            socket.soTimeout = SilenceMillis
            thread(name = "bedrock-link", isDaemon = true) { write() }
            while (!closed) {
                val message = RoomFraming.readRequest(input) ?: return
                val body = message.body
                if (message.kind == WorldMessage && body.size <= BedrockWorld.MaxSize) {
                    world(body)
                } else if (message.kind == SignalMessage && body.size in 9..8 + MaxSignal) {
                    signal(ByteBuffer.wrap(body).getLong().toULong(), String(body, 8, body.size - 8, Charsets.UTF_8))
                } else if (message.kind == KeyMessage && body.size == TunnelKey.Size) {
                    key(body)
                }
            }
        } catch (e: IOException) {
            return
        } finally {
            close()
        }
    }

    override fun close() {
        closed = true
        runCatching { socket.close() }
        outgoing.offer(Message(PingMessage, ByteArray(0)))
    }

    private fun send(kind: String, body: ByteArray) {
        if (!closed) outgoing.offer(Message(kind, body))
    }

    /** Writes the queued messages, and a ping whenever nothing was sent for a while. */
    private fun write() {
        try {
            val output = socket.getOutputStream()
            while (!closed) {
                val message = outgoing.poll(PingMillis, TimeUnit.MILLISECONDS) ?: Message(PingMessage, ByteArray(0))
                if (!closed) RoomFraming.writeRequest(output, message.kind, message.body)
            }
        } catch (e: IOException) {
            close()
        }
    }

    private companion object {
        const val WorldMessage = "world"
        const val SignalMessage = "signal"
        const val KeyMessage = "key"
        const val PingMessage = "ping"

        /** Largest signaling text accepted, in bytes. */
        const val MaxSignal = 48 * 1024

        const val PingMillis = 10_000L

        /** How long the other side may stay silent before the connection counts as lost. */
        const val SilenceMillis = 40_000
    }
}
