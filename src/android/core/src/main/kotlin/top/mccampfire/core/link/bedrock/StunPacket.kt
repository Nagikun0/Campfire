package top.mccampfire.core.link.bedrock

/** Reads the connectivity checks at the start of a WebRTC connection. */
internal object StunPacket {
    private const val HeaderSize = 20
    private const val UsernameAttribute = 0x0006

    fun isStun(data: ByteArray, length: Int): Boolean =
        length >= HeaderSize && data[0] in 0..3 &&
            data[4] == 0x21.toByte() && data[5] == 0x12.toByte() && data[6] == 0xA4.toByte() && data[7] == 0x42.toByte()

    /** True for a request that expects an answer. */
    fun isRequest(data: ByteArray): Boolean = (data[0].toInt() and 0x01) == 0 && (data[1].toInt() and 0x10) == 0

    /** The 96-bit number that a request and its answer share. */
    fun transactionId(data: ByteArray): String = String(data, 8, 12, Charsets.ISO_8859_1)

    /** The user name "receiver:sender" of a request, or null when there is none. */
    fun username(data: ByteArray, length: Int): String? {
        var at = HeaderSize
        while (at + 4 <= length) {
            val type = short(data, at)
            val size = short(data, at + 2)
            at += 4
            if (at + size > length) return null
            if (type == UsernameAttribute) return String(data, at, size, Charsets.UTF_8)
            at += (size + 3) and 3.inv()
        }
        return null
    }

    private fun short(data: ByteArray, at: Int): Int = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)
}
