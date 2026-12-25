package top.mccampfire.core.link.bedrock

import java.io.ByteArrayOutputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What a Bedrock Edition world says about itself in the game's LAN list. */
data class BedrockWorld(
    /** The game version, such as "1.26.71", or an empty text when the game does not tell it. */
    val version: String,
    /** The world name without color codes. */
    val name: String,
    val players: Int,
    val maxPlayers: Int,
) {
    companion object {
        /** Largest world description passed on. */
        internal const val MaxSize = 4096

        private const val OldestFormat = 1

        /** Up to this format, texts have a length of one byte and numbers have four bytes. */
        private const val LastFixedFormat = 3

        /** Up to this format, texts have a length of one byte. */
        private const val LastShortTextFormat = 4

        /** From this format on, the description names the game version. */
        private const val VersionedFormat = 7

        private const val MaxText = 1024
        private val FormatCode = Regex("§.")

        /** Reads a world description; returns null for an unknown format. */
        internal fun parse(data: ByteArray): BedrockWorld? =
            if (ClassicPacket.isWorldData(data)) parseClassic(ClassicPacket.fields(data)) else read(ByteBuffer.wrap(data), ::parseBinary)

        private fun parseBinary(input: ByteBuffer): BedrockWorld? {
            val format = input.get().toInt()
            if (format !in OldestFormat..VersionedFormat) return null
            input.order(ByteOrder.LITTLE_ENDIAN)
            val version = plain(skipToName(input, format))
            val name = plain(readString(input, format))
            if (format <= LastFixedFormat) input.getInt() else if (format < VersionedFormat) readInt(input)
            val players = if (format < VersionedFormat) input.getInt() else readInt(input)
            val maxPlayers = if (format < VersionedFormat) input.getInt() else readInt(input)
            return BedrockWorld(version, name, players.coerceAtLeast(0), maxPlayers.coerceAtLeast(0))
        }

        private fun parseClassic(fields: List<String>): BedrockWorld? {
            if (fields.size <= ClassicPacket.MaxPlayersField) return null
            return BedrockWorld(
                version = plain(fields[ClassicPacket.VersionField]),
                name = plain(fields.getOrElse(ClassicPacket.NameField) { "" }).ifEmpty { plain(fields[ClassicPacket.OwnerField]) },
                players = (fields[ClassicPacket.PlayersField].toIntOrNull() ?: 0).coerceAtLeast(0),
                maxPlayers = (fields[ClassicPacket.MaxPlayersField].toIntOrNull() ?: 0).coerceAtLeast(0),
            )
        }

        /** A copy of a world description with another world name; unknown formats stay unchanged. */
        internal fun withName(data: ByteArray, name: String): ByteArray {
            if (parse(data) == null) return data
            if (ClassicPacket.isWorldData(data)) {
                val fields = ClassicPacket.fields(data).toMutableList()
                fields[if (fields.size > ClassicPacket.NameField) ClassicPacket.NameField else ClassicPacket.OwnerField] = name
                return ClassicPacket.fromFields(fields)
            }
            val input = ByteBuffer.wrap(data)
            val format = input.get().toInt()
            skipToName(input, format)
            val result = ByteArrayOutputStream()
            result.write(data, 0, input.position())
            readString(input, format)
            val text = name.toByteArray(Charsets.UTF_8)
            if (format <= LastShortTextFormat) result.write(text.size) else writeUnsigned(result, text.size)
            result.write(text, 0, text.size)
            result.write(data, input.position(), input.remaining())
            return result.toByteArray()
        }

        /** A copy of the description of a game that takes players directly, with another port. */
        internal fun withPort(data: ByteArray, port: Int): ByteArray {
            val fields = ClassicPacket.fields(data).toMutableList()
            if (fields.size <= ClassicPacket.PortField) return data
            fields[ClassicPacket.PortField] = port.toString()
            return ClassicPacket.fromFields(fields)
        }

        /** The text on one line without color codes. */
        fun plain(text: String): String =
            FormatCode.replace(text, "").replace("§", "").replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim()

        private fun read(input: ByteBuffer, block: (ByteBuffer) -> BedrockWorld?): BedrockWorld? = try {
            block(input)
        } catch (e: BufferUnderflowException) {
            null
        } catch (e: NumberFormatException) {
            null
        }

        /** Reads what stands between the format and the world name, and returns the game version or an empty text. */
        private fun skipToName(input: ByteBuffer, format: Int): String {
            readString(input, format)
            if (format < VersionedFormat) return ""
            readInt(input)
            return readString(input, format)
        }

        private fun readString(input: ByteBuffer, format: Int): String {
            val length = if (format <= LastShortTextFormat) input.get().toInt() and 0xFF else readUnsigned(input)
            if (length !in 0..MaxText) throw NumberFormatException()
            return ByteArray(length).also { input.get(it) }.toString(Charsets.UTF_8)
        }

        private fun readInt(input: ByteBuffer): Int {
            val value = readUnsigned(input)
            return (value ushr 1) xor -(value and 1)
        }

        private fun readUnsigned(input: ByteBuffer): Int {
            var value = 0
            for (shift in 0 until 35 step 7) {
                val part = input.get().toInt()
                value = value or ((part and 0x7F) shl shift)
                if (part and 0x80 == 0) return value
            }
            throw NumberFormatException()
        }

        private fun writeUnsigned(target: ByteArrayOutputStream, value: Int) {
            var rest = value
            while (rest > 0x7F) {
                target.write((rest and 0x7F) or 0x80)
                rest = rest ushr 7
            }
            target.write(rest)
        }
    }
}
