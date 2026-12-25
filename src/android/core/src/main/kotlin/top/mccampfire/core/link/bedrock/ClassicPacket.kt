package top.mccampfire.core.link.bedrock

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pings and answers of games that take players directly at a UDP port, without the discovery port. The answer carries
 * the world description as text with fields separated by semicolons.
 */
internal object ClassicPacket {
    /** UDP port that such a game looks for LAN worlds at. */
    const val GamePort = 19132

    /** Field numbers of the world description. */
    const val OwnerField = 1
    const val VersionField = 3
    const val PlayersField = 4
    const val MaxPlayersField = 5
    const val IdField = 6
    const val NameField = 7
    const val PortField = 10

    private const val PingType: Byte = 0x01
    private const val FirstRequestType: Byte = 0x05
    private const val SecondRequestType: Byte = 0x07
    private const val PongType: Byte = 0x1C

    private const val TimeSize = 8
    private const val PingSize = 1 + TimeSize + 16
    private const val PongHeaderSize = 1 + TimeSize + 8 + 16 + 2

    private val Magic = byteArrayOf(0, -1, -1, 0, -2, -2, -2, -2, -3, -3, -3, -3, 0x12, 0x34, 0x56, 0x78)
    private val Edition = "MCPE;".toByteArray()

    fun ping(time: Long, sender: ULong): ByteArray =
        ByteBuffer.allocate(PingSize + 8).put(PingType).putLong(time).put(Magic).putLong(sender.toLong()).array()

    fun isPing(data: ByteArray, length: Int): Boolean = length >= PingSize && data[0] == PingType && hasMagic(data, length, 1 + TimeSize)

    /** The answer to [ping], or an answer nobody asked for when it is null. */
    fun pong(ping: ByteArray?, worldData: ByteArray): ByteArray {
        val id = fields(worldData).getOrNull(IdField)
        val sender = id?.toULongOrNull()?.toLong() ?: id?.toLongOrNull() ?: 1L
        val time = ping?.let { ByteBuffer.wrap(it).getLong(1) } ?: 0L
        return ByteBuffer.allocate(PongHeaderSize + worldData.size)
            .put(PongType).putLong(time).putLong(sender).put(Magic).putShort(worldData.size.toShort()).put(worldData).array()
    }

    /** The world description in an answer; null for other packets and while no world is open. */
    fun worldData(data: ByteArray, length: Int): ByteArray? {
        if (length < PongHeaderSize || data[0] != PongType || !hasMagic(data, length, PongHeaderSize - 2 - Magic.size)) return null
        val declared = ByteBuffer.wrap(data).getShort(PongHeaderSize - 2).toInt() and 0xFFFF
        return data.copyOfRange(PongHeaderSize, PongHeaderSize + minOf(declared, length - PongHeaderSize)).takeIf(::isWorldData)
    }

    /** Whether a world description belongs to a game that takes players directly. */
    fun isWorldData(data: ByteArray): Boolean = data.size > Edition.size && Edition.indices.all { data[it] == Edition[it] }

    /** Whether the packet asks to open a connection. */
    fun isConnectRequest(data: ByteArray, length: Int): Boolean =
        length > 0 && (data[0] == FirstRequestType || data[0] == SecondRequestType) && hasMagic(data, length, 1)

    /** The fields of a world description, without the backslashes that protect semicolons in names. */
    fun fields(worldData: ByteArray): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        val text = worldData.toString(Charsets.UTF_8)
        var at = 0
        while (at < text.length) {
            if (text[at] == '\\' && text.getOrNull(at + 1) == ';') {
                field.append(text[++at])
            } else if (text[at] == ';') {
                fields += field.toString()
                field.setLength(0)
            } else {
                field.append(text[at])
            }
            at++
        }
        return fields + field.toString()
    }

    fun fromFields(fields: List<String>): ByteArray = fields.joinToString(";") { it.replace(";", "\\;") }.toByteArray(Charsets.UTF_8)

    private fun hasMagic(data: ByteArray, length: Int, offset: Int): Boolean =
        length >= offset + Magic.size && Magic.indices.all { data[offset + it] == Magic[it] }
}

/**
 * Tells the host which player and which connection a lane of the tunnel belongs to. Every player gets a random key over
 * the signaling connection and sends it on every lane together with a number for the connection.
 */
internal object TunnelKey {
    /** Length of a key in bytes. */
    const val Size = 16

    private val Marker = byteArrayOf(0xCA.toByte(), 0x4B, 0x45, 0x59)
    private const val PacketSize = 4 + Size + 8

    fun create(): ByteArray = NetworkIds.bytes(Size)

    /** The tunnel packet that carries [key] and the number of a [connection]. */
    fun packet(key: ByteArray, connection: ULong): ByteArray =
        ByteBuffer.allocate(PacketSize).order(ByteOrder.LITTLE_ENDIAN).put(Marker).put(key).putLong(connection.toLong()).array()

    /** The key and connection number a tunnel packet carries, or null for game packets. */
    fun read(data: ByteArray, length: Int): Named? {
        if (length != PacketSize || !Marker.indices.all { data[it] == Marker[it] }) return null
        val number = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getLong(Marker.size + Size).toULong()
        return Named(data.copyOfRange(Marker.size, Marker.size + Size), number)
    }

    /** What a tunnel packet says about the lane it arrives on. */
    class Named(val key: ByteArray, val connection: ULong)
}
