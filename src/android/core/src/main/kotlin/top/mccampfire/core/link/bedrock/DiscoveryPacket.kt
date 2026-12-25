package top.mccampfire.core.link.bedrock

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Kinds of discovery packets; the position is the number on the wire. */
internal enum class DiscoveryType { Request, Response, Message, Reliable, Acknowledgement }

/**
 * One packet of the game's LAN discovery port: an HMAC-SHA256 of the payload followed by the payload in AES-ECB.
 * The payload is a length, the type, the sender's network ID, the discovery version and the body.
 */
internal class DiscoveryPacket private constructor(
    val type: DiscoveryType,
    /** Network ID of the sender. */
    val sender: ULong,
    /** Discovery version of the sender; 0 for games that do not know reliable packets. */
    val senderVersion: ULong,
    /** Network ID the packet is meant for; 0 in requests and responses. */
    val recipient: ULong = 0u,
    /** Random number a sender keeps for all of its reliable packets. */
    val nonce: ULong = 0u,
    /** Number of a reliable packet, counted from 1. */
    val sequence: ULong = 0u,
    /** Signaling text of a message or reliable packet. */
    val text: String = "",
    /** World description of a response. */
    val worldData: ByteArray = ByteArray(0),
) {
    companion object {
        /** UDP port of the discovery inside the game. */
        const val GamePort = 7551

        /** Discovery version written in every packet; reliable packets need 1 or later. */
        private const val Version = 1L

        /** Largest text length a message declares. Longer text still follows in full. */
        private const val MaxDeclaredText = 1140

        private const val HeaderSize = 20
        private const val HashSize = 32
        private const val BlockSize = 16

        private val Key: ByteArray =
            MessageDigest.getInstance("SHA-256").digest(buffer(8).putLong(0xDEADBEEFL).array())

        fun request(sender: ULong): ByteArray = seal(payload(DiscoveryType.Request, sender, ByteArray(0)))

        fun response(sender: ULong, worldData: ByteArray): ByteArray {
            val hex = worldData.joinToString("") { "%02x".format(it) }.toByteArray(Charsets.US_ASCII)
            return seal(payload(DiscoveryType.Response, sender, buffer(4 + hex.size).putInt(hex.size).put(hex).array()))
        }

        fun message(sender: ULong, recipient: ULong, text: String): ByteArray = seal(messagePayload(sender, recipient, text))

        fun reliable(sender: ULong, recipient: ULong, nonce: ULong, sequence: ULong, text: String): ByteArray {
            val inner = messagePayload(sender, recipient, text)
            val body = buffer(24 + inner.size)
                .putLong(recipient.toLong()).putLong(nonce.toLong()).putLong(sequence.toLong()).put(inner)
            return seal(payload(DiscoveryType.Reliable, sender, body.array()))
        }

        fun acknowledgement(sender: ULong, reliable: DiscoveryPacket): ByteArray {
            val body = buffer(24)
                .putLong(reliable.sender.toLong()).putLong(reliable.nonce.toLong()).putLong(reliable.sequence.toLong())
            return seal(payload(DiscoveryType.Acknowledgement, sender, body.array()))
        }

        /** Reads a datagram; returns null when it is not a valid discovery packet. */
        fun parse(data: ByteArray, length: Int = data.size): DiscoveryPacket? {
            if (length < HashSize + BlockSize || (length - HashSize) % BlockSize != 0) return null
            return try {
                val payload = cipher(Cipher.DECRYPT_MODE).doFinal(data, HashSize, length - HashSize)
                if (!MessageDigest.isEqual(hash(payload), data.copyOf(HashSize))) return null
                read(ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN))
            } catch (e: GeneralSecurityException) {
                null
            } catch (e: BufferUnderflowException) {
                null
            } catch (e: NumberFormatException) {
                null
            }
        }

        private class Header(val type: Int, val sender: ULong, val version: ULong)

        private fun readHeader(input: ByteBuffer): Header {
            input.getShort()
            return Header(input.getShort().toInt() and 0xFFFF, input.getLong().toULong(), input.getLong().toULong())
        }

        private fun read(input: ByteBuffer): DiscoveryPacket? {
            val header = readHeader(input)
            val type = DiscoveryType.entries.getOrNull(header.type) ?: return null
            return when (type) {
                DiscoveryType.Request -> DiscoveryPacket(type, header.sender, header.version)
                DiscoveryType.Response -> {
                    input.getInt()
                    DiscoveryPacket(type, header.sender, header.version, worldData = fromHex(rest(input).toString(Charsets.US_ASCII)))
                }
                DiscoveryType.Message -> {
                    val recipient = input.getLong().toULong()
                    input.getInt()
                    DiscoveryPacket(type, header.sender, header.version, recipient, text = rest(input).toString(Charsets.UTF_8))
                }
                DiscoveryType.Reliable -> {
                    val recipient = input.getLong().toULong()
                    val nonce = input.getLong().toULong()
                    val sequence = input.getLong().toULong()
                    val inner = readHeader(input)
                    if (inner.type != DiscoveryType.Message.ordinal || inner.sender != header.sender) return null
                    if (input.getLong().toULong() != recipient) return null
                    input.getInt()
                    DiscoveryPacket(type, header.sender, header.version, recipient, nonce, sequence, rest(input).toString(Charsets.UTF_8))
                }
                DiscoveryType.Acknowledgement -> DiscoveryPacket(
                    type, header.sender, header.version, input.getLong().toULong(), input.getLong().toULong(), input.getLong().toULong(),
                )
            }
        }

        private fun rest(input: ByteBuffer): ByteArray = ByteArray(input.remaining()).also { input.get(it) }

        private fun messagePayload(sender: ULong, recipient: ULong, text: String): ByteArray {
            val bytes = text.toByteArray(Charsets.UTF_8)
            val declared = minOf(bytes.size, MaxDeclaredText)
            val body = buffer(12 + bytes.size).putLong(recipient.toLong()).putInt(declared).put(bytes)
            return payload(DiscoveryType.Message, sender, body.array(), HeaderSize + 12 + declared)
        }

        private fun payload(type: DiscoveryType, sender: ULong, body: ByteArray, declaredLength: Int = HeaderSize + body.size): ByteArray =
            buffer(HeaderSize + body.size)
                .putShort(declaredLength.toShort()).putShort(type.ordinal.toShort())
                .putLong(sender.toLong()).putLong(Version).put(body).array()

        private fun buffer(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

        private fun seal(payload: ByteArray): ByteArray = hash(payload) + cipher(Cipher.ENCRYPT_MODE).doFinal(payload)

        private fun hash(payload: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(Key, "HmacSHA256")) }.doFinal(payload)

        private fun cipher(mode: Int): Cipher =
            Cipher.getInstance("AES/ECB/PKCS5Padding").apply { init(mode, SecretKeySpec(Key, "AES")) }

        private fun fromHex(hex: String): ByteArray {
            if (hex.length % 2 != 0) throw NumberFormatException()
            return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
    }
}
