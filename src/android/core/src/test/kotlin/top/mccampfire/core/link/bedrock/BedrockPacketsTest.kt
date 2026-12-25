package top.mccampfire.core.link.bedrock

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class BedrockPacketsTest {
    private val sender = 16045690984503098046uL
    private val recipient = 1311768467463790320uL

    private fun hex(data: ByteArray) = data.joinToString("") { "%02x".format(it) }

    private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private val requestHex = "70393e7101bc259405ce7063a5d444c22f2d9ea0fe5441e8223264efc1954c2ab65595d0ceaf7401ccbe69b5b9c7a142ff0f8709e13bf6858e2051c321db615e"
    private val responseHex = "896c4f236f298e54ff6533bdf247ce9d5c130aa8226f95deb00ae669ae9cc8578670aa7675379735d2f858d4619591e71758161d28516a958ddf8a9a9ec073a7" +
        "16b068801060a3aa8ddf5c00d45f5592"
    private val messageHex = "a2b08e179fedc21edc05faf17d435f8436024bade3f27f972c3c362493d8bbcacd5501c26aad024aafb45f784f2976b42e9f5f6f0c41c50190dbe38769929113" +
        "3af73a31c8ad3b6e871e9b95bb33105616b068801060a3aa8ddf5c00d45f5592"
    private val reliableHex = "4ea12efe9d8a988d2849e3ecc02fd2b3246139f4ea56aecdfc87489f6ae0f573509591c52773c7c278fe111ed5af129499b5218848947ff54cd1d6f7077c294b" +
        "46e55fa9e0743025996bec59513c377117edf5effeaba26bfb41592f0a363deb31522b1b6d0d8e2eadbfb1ebf55549db8f252424d806d69c11bc497a9398dc77" +
        "3adbbc9e73045aff399785106570e61e"
    private val ackHex = "b92386f1a9e05b85cd4081031c560073ae5848eb5d8f9768fa4cd4e31116d6da1c0a999e75e28d9c79807ddd796ea3cd1cae1b8b710ba93b7ade9948a1414c67" +
        "175cc03f8de77b4ee98de6fc91651d20"

    @Test
    fun packetsAreTheSameAsOnTheDesktop() {
        assertEquals(requestHex, hex(DiscoveryPacket.request(sender)))
        assertEquals(responseHex, hex(DiscoveryPacket.response(sender, byteArrayOf(7, 1, 2, -1))))
        assertEquals(messageHex, hex(DiscoveryPacket.message(sender, recipient, "CONNECTERROR 5 1")))
        val reliable = DiscoveryPacket.reliable(sender, recipient, 9u, 3u, "CANDIDATEADD 5 candidate:1")
        assertEquals(reliableHex, hex(reliable))
        assertEquals(ackHex, hex(DiscoveryPacket.acknowledgement(recipient, DiscoveryPacket.parse(reliable)!!)))
    }

    @Test
    fun packetsAreReadBack() {
        val response = DiscoveryPacket.parse(bytes(responseHex))!!
        assertEquals(DiscoveryType.Response, response.type)
        assertEquals(sender, response.sender)
        assertArrayEquals(byteArrayOf(7, 1, 2, -1), response.worldData)

        val reliable = DiscoveryPacket.parse(bytes(reliableHex))!!
        assertEquals(DiscoveryType.Reliable, reliable.type)
        assertEquals(listOf(recipient, 9uL, 3uL), listOf(reliable.recipient, reliable.nonce, reliable.sequence))
        assertEquals("CANDIDATEADD 5 candidate:1", reliable.text)

        val ack = DiscoveryPacket.parse(bytes(ackHex))!!
        assertEquals(DiscoveryType.Acknowledgement, ack.type)
        assertEquals(listOf(sender, 9uL, 3uL), listOf(ack.recipient, ack.nonce, ack.sequence))
    }

    @Test
    fun longTextArrivesInFull() {
        val text = "CONNECTREQUEST 1 " + "x".repeat(5_000)
        assertEquals(text, DiscoveryPacket.parse(DiscoveryPacket.reliable(sender, recipient, 1u, 1u, text))!!.text)
    }

    @Test
    fun damagedPacketsAreIgnored() {
        val data = bytes(messageHex)
        assertNull(DiscoveryPacket.parse(data, 40))
        assertNull(DiscoveryPacket.parse(ByteArray(64)))
        data[0] = (data[0] + 1).toByte()
        assertNull(DiscoveryPacket.parse(data))
    }

    @Test
    fun signalsAreParsed() {
        val signal = BedrockSignal.parse("CONNECTREQUEST 18446744073709551615 v=0 a b")!!
        assertEquals(BedrockSignal(BedrockSignal.Offer, ULong.MAX_VALUE, "v=0 a b"), signal)
        assertEquals("CONNECTREQUEST 18446744073709551615 v=0 a b", signal.toString())
        assertNull(BedrockSignal.parse("OTHER 1 x"))
        assertNull(BedrockSignal.parse("CONNECTERROR +1 x"))
        assertNull(BedrockSignal.parse("CONNECTERROR 1"))
        assertEquals("CONNECTERROR 7 (code 12)", BedrockSignal.describe("CONNECTERROR 7 12"))
        assertEquals("CONNECTREQUEST 7", BedrockSignal.describe("CONNECTREQUEST 7 secret"))
    }

    @Test
    fun descriptionsLoseTheirAddresses() {
        val sdp = "v=0\r\na=ice-ufrag:AbC1\r\na=candidate:1 1 udp 2130706431 192.168.1.5 50000 typ host\r\na=end-of-candidates\r\na=mid:0\r\n"
        assertEquals("AbC1", SessionDescription.ufrag(sdp))
        assertEquals("v=0\r\na=ice-ufrag:AbC1\r\na=mid:0\r\n", SessionDescription.withoutCandidates(sdp))
        val address = SessionDescription.parseCandidate(SessionDescription.candidates(sdp).single())!!
        assertEquals("192.168.1.5:50000", address.address.hostAddress + ":" + address.port)
        assertNull(SessionDescription.parseCandidate("candidate:1 1 tcp 1 192.168.1.5 9 typ host"))
        assertNull(SessionDescription.parseCandidate("candidate:1 1 udp 1 fe80::1 50000 typ host"))
        assertNull(SessionDescription.parseCandidate("candidate:1 1 udp 1 name.local 50000 typ host"))
        SessionDescription.localCandidates(1234, "u").forEach { assertEquals(1234, SessionDescription.parseCandidate(it)!!.port) }
    }

    @Test
    fun connectionChecksAreRecognised() {
        val check = stunRequest("host:guest")
        assertTrue(StunPacket.isStun(check, check.size))
        assertTrue(StunPacket.isRequest(check))
        assertEquals("host:guest", StunPacket.username(check, check.size))
        val answer = check.copyOf().also { it[0] = 1 }
        assertFalse(StunPacket.isRequest(answer))
        assertEquals(StunPacket.transactionId(check), StunPacket.transactionId(answer))
        assertFalse(StunPacket.isStun(ByteArray(40) { 23 }, 40))
        assertNull(StunPacket.username(check, 24))
    }

    @Test
    fun worldsAreReadAndRenamed() {
        val data = worldData("1.26.71", "§aMy §lworld", 2, 8)
        assertEquals(BedrockWorld("1.26.71", "My world", 2, 8), BedrockWorld.parse(data))
        val renamed = BedrockWorld.withName(data, "周末房间")
        assertEquals(BedrockWorld("1.26.71", "周末房间", 2, 8), BedrockWorld.parse(renamed))
        assertArrayEquals(byteArrayOf(1, 2, 3), renamed.takeLast(3).toByteArray())
        val unknown = byteArrayOf(9, 1, 2)
        assertNull(BedrockWorld.parse(unknown))
        assertArrayEquals(unknown, BedrockWorld.withName(unknown, "x"))
        assertNull(BedrockWorld.parse(data.copyOf(6)))
    }

    @Test
    fun earlierWorldFormatsAreReadAndRenamed() {
        for (format in 2..6) {
            val data = earlierWorldData(format, "Island", 2, 8)
            assertEquals("format $format", BedrockWorld("", "Island", 2, 8), BedrockWorld.parse(data))
            val long = "周末房间".repeat(12)
            val renamed = BedrockWorld.withName(data, long)
            assertEquals("format $format", BedrockWorld("", long, 2, 8), BedrockWorld.parse(renamed))
            assertArrayEquals(data.takeLast(8).toByteArray(), renamed.takeLast(8).toByteArray())
            assertNull(BedrockWorld.parse(data.copyOf(10)))
        }
    }

    @Test
    fun worldsOfRealServersAreRead() {
        val format5 = bytes("05054f776e65720f576f726c6420312e32362e33362e31000000000009000000000000010408")
        val format6 = bytes("06054f776e65720f576f726c6420312e32362e34352e310000000000090000000000000110363535316433616137633035663439620408")
        val format7 = bytes("07054f776e6572a22207312e32362e35320f576f726c6420312e32362e35322e3300120000000001106461353462616637353537323533643308")
        assertEquals(BedrockWorld("", "World 1.26.36.1", 0, 9), BedrockWorld.parse(format5))
        assertEquals(BedrockWorld("", "World 1.26.45.1", 0, 9), BedrockWorld.parse(format6))
        assertEquals(BedrockWorld("1.26.52", "World 1.26.52.3", 0, 9), BedrockWorld.parse(format7))
        for (data in listOf(format5, format6, format7)) {
            assertArrayEquals(data, BedrockWorld.withName(BedrockWorld.withName(data, "Room"), BedrockWorld.parse(data)!!.name))
        }
    }

    @Test
    fun worldsOfPingsAreReadAndRenamed() {
        val text = "MCPE;§aSteve;898;1.21.132;2;9;13811215495131557405;Sea\\;side;Survival;1;19132;19133;0;"
        val data = text.toByteArray()
        assertEquals(BedrockWorld("1.21.132", "Sea;side", 2, 9), BedrockWorld.parse(data))
        val renamed = BedrockWorld.withPort(BedrockWorld.withName(data, "A;B"), 5000)
        assertEquals("MCPE;§aSteve;898;1.21.132;2;9;13811215495131557405;A\\;B;Survival;1;5000;19133;0;", renamed.toString(Charsets.UTF_8))
        assertEquals(BedrockWorld("1.1.5", "Steve", 1, 5), BedrockWorld.parse("MCPE;Steve;113;1.1.5;1;5".toByteArray()))
        assertNull(BedrockWorld.parse("MCPE;Steve".toByteArray()))
        assertNull(BedrockWorld.parse("MCEE;Steve;1;1;1;1".toByteArray()))
    }

    @Test
    fun pingsAndAnswersMatchARealServer() {
        val ping = ClassicPacket.ping(0xABC, 0x0102030405060708uL)
        assertEquals("010000000000000abc00ffff00fefefefefdfdfdfd123456780102030405060708", hex(ping))
        assertTrue(ClassicPacket.isPing(ping, ping.size))
        assertFalse(ClassicPacket.isPing(ping, 20))
        val world = "MCPE;Owner;898;1.21.132;0;9;13811215495131557405;World 1.21.132.3;Survival;1;19132;19133;0;".toByteArray()
        val pong = ClassicPacket.pong(ping, world)
        assertEquals("1c0000000000000abcbfab4b515fafee1d00ffff00fefefefefdfdfdfd12345678005b", hex(pong.copyOf(35)))
        assertArrayEquals(world, ClassicPacket.worldData(pong, pong.size))
        assertNull(ClassicPacket.worldData(pong.copyOf(35), 35))
        assertNull(ClassicPacket.worldData(ping, ping.size))
        val open = byteArrayOf(5) + ping.copyOfRange(9, 25) + ByteArray(40)
        assertTrue(ClassicPacket.isConnectRequest(open, open.size))
        assertFalse(ClassicPacket.isConnectRequest(ping, ping.size))
    }

    @Test
    fun tunnelKeysAreTold() {
        val packet = TunnelKey.packet(ByteArray(TunnelKey.Size) { it.toByte() }, 0xF102030405060708uL)
        assertEquals("ca4b4559000102030405060708090a0b0c0d0e0f08070605040302f1", hex(packet))
        val key = TunnelKey.create()
        val named = TunnelKey.read(TunnelKey.packet(key, ULong.MAX_VALUE), packet.size)!!
        assertArrayEquals(key, named.key)
        assertEquals(ULong.MAX_VALUE, named.connection)
        assertNull(TunnelKey.read(packet, packet.size - 1))
        assertNull(TunnelKey.read(ByteArray(packet.size), packet.size))
    }

    @Test
    fun aSeriesOfPacketsUsesAllLanes() {
        val lanes = TunnelLanes<Int>()
        assertNull(lanes.next())
        repeat(TunnelLanes.Count) { assertTrue(lanes.add(it)) }
        assertFalse(lanes.add(0))
        assertFalse(lanes.add(TunnelLanes.Count))
        assertEquals((0 until TunnelLanes.Count).toList(), lanes.all())

        var now = 1_000_000_000L
        val series = List(TunnelLanes.Count * TunnelLanes.Series + 1) { lanes.next(now) }
        assertEquals(List(series.size) { it / TunnelLanes.Series % TunnelLanes.Count }, series)
        val single = List(20) {
            now += 10_000_000
            lanes.next(now)
        }
        assertEquals(setOf(0), single.toSet())
    }

    companion object {
        /** A connection check with the user name [username]. */
        fun stunRequest(username: String, transaction: Int = 1): ByteArray {
            val name = username.toByteArray()
            val padded = (name.size + 3) and 3.inv()
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0, 1, 0, (4 + padded).toByte(), 0x21, 0x12, 0xA4.toByte(), 0x42))
            out.write(ByteArray(12) { (transaction + it).toByte() })
            out.write(byteArrayOf(0, 6, 0, name.size.toByte()))
            out.write(name.copyOf(padded))
            return out.toByteArray()
        }

        /** A world description of an earlier game that has the discovery port. */
        fun earlierWorldData(format: Int, name: String, players: Int, maxPlayers: Int): ByteArray {
            val out = ByteArrayOutputStream()
            fun text(value: String) {
                val bytes = value.toByteArray()
                out.write(bytes.size)
                out.write(bytes)
            }
            fun number(value: Int) = repeat(4) { out.write(value ushr (8 * it)) }
            out.write(format)
            text("Host")
            text(name)
            if (format <= 3) number(0) else out.write(0)
            number(players)
            number(maxPlayers)
            out.write(byteArrayOf(0, 0))
            if (format >= 5) out.write(byteArrayOf(1, 1))
            if (format >= 6) text("00112233")
            if (format <= 3) number(2) else out.write(byteArrayOf(4, 8))
            return out.toByteArray()
        }

        /** A world description as the game sends it. */
        fun worldData(version: String, name: String, players: Int, maxPlayers: Int): ByteArray {
            val out = ByteArrayOutputStream()
            fun text(value: String) {
                val bytes = value.toByteArray()
                out.write(bytes.size)
                out.write(bytes)
            }
            out.write(7)
            text("Host")
            out.write(byteArrayOf(0xA6.toByte(), 0x23))
            text(version)
            text(name)
            out.write(players * 2)
            out.write(maxPlayers * 2)
            out.write(byteArrayOf(1, 2, 3))
            return out.toByteArray()
        }
    }
}
