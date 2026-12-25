package top.mccampfire.core.link.bedrock

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Turns discovery packets into those of an earlier game. */
internal object DiscoveryPacketVersions {
    private const val HashSize = 32
    private const val VersionOffset = 12

    private val key = MessageDigest.getInstance("SHA-256")
        .digest(byteArrayOf(0xEF.toByte(), 0xBE.toByte(), 0xAD.toByte(), 0xDE.toByte(), 0, 0, 0, 0))

    /** The same packet with 0 as the discovery version. */
    fun erase(packet: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        val payload = cipher.doFinal(packet, HashSize, packet.size - HashSize)
        payload.fill(0, VersionOffset, VersionOffset + 8)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val hash = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(payload)
        return hash + cipher.doFinal(payload)
    }
}
