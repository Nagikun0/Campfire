package top.mccampfire.core.link.bedrock

import top.mccampfire.core.link.runtime.parseIpv4
import java.net.InetSocketAddress

/** One signaling message of the game: "TYPE connectionId data". */
internal data class BedrockSignal(val type: String, val connectionId: ULong, val data: String) {
    override fun toString(): String = "$type $connectionId $data"

    companion object {
        const val Offer = "CONNECTREQUEST"
        const val Answer = "CONNECTRESPONSE"
        const val Candidate = "CANDIDATEADD"
        const val Error = "CONNECTERROR"

        private val Types = setOf(Offer, Answer, Candidate, Error)

        /** Reads a message; returns null for an unknown type or a malformed text. */
        fun parse(text: String): BedrockSignal? {
            val parts = text.split(' ', limit = 3)
            if (parts.size != 3 || parts[0] !in Types || !parts[1].all { it in '0'..'9' }) return null
            return BedrockSignal(parts[0], parts[1].toULongOrNull() ?: return null, parts[2])
        }

        /** A short form for the log without keys or addresses. */
        fun describe(text: String): String {
            val signal = parse(text) ?: return "unknown text"
            return "${signal.type} ${signal.connectionId}" + if (signal.type == Error) " (code ${signal.data})" else ""
        }
    }
}

/** Reads and changes the connection addresses in session descriptions. */
internal object SessionDescription {
    private const val CandidateLine = "a=candidate:"
    private const val EndLine = "a=end-of-candidates"
    private const val UfragLine = "a=ice-ufrag:"

    /** The name the sender's connection checks are addressed to, or null when there is none. */
    fun ufrag(description: String): String? =
        lines(description).filter { it.startsWith(UfragLine) }.map { it.removePrefix(UfragLine).trim() }.firstOrNull { it.isNotEmpty() }

    fun candidates(description: String): List<String> = lines(description).filter { it.startsWith(CandidateLine) }.map { it.substring(2) }

    /** The description without any connection address. */
    fun withoutCandidates(description: String): String =
        lines(description).filterNot { it.startsWith(CandidateLine) || it == EndLine }.joinToString("") { it + "\r\n" }

    /** The IPv4 address of a UDP candidate, or null for any other candidate. */
    fun parseCandidate(candidate: String): InetSocketAddress? {
        val parts = candidate.split(' ')
        if (parts.size < 8 || !parts[2].equals("udp", ignoreCase = true)) return null
        val address = parseIpv4(parts[4]) ?: return null
        val port = parts[5].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return InetSocketAddress(address, port)
    }

    /** Candidates for a UDP port of this device, one for every network address. */
    fun localCandidates(port: Int, ufrag: String): List<String> = LocalAddresses.all().mapIndexed { position, address ->
        val index = position + 1
        val priority = (126L shl 24) or ((65535L - index) shl 8) or 255
        "candidate:$index 1 udp $priority ${address.hostAddress} $port typ host generation 0 ufrag $ufrag network-id $index network-cost 10"
    }

    private fun lines(description: String): List<String> = description.split('\n').map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
}
