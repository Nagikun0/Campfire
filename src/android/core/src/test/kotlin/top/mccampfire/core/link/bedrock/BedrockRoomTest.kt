package top.mccampfire.core.link.bedrock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.mccampfire.core.link.GameEdition
import top.mccampfire.core.link.LinkError
import top.mccampfire.core.link.LinkLogger
import top.mccampfire.core.link.LinkOptions
import top.mccampfire.core.link.LinkSession
import top.mccampfire.core.link.LinkStage
import top.mccampfire.core.link.LinkState
import top.mccampfire.core.link.LinkStep
import top.mccampfire.core.link.LinkTexts
import top.mccampfire.core.link.room.RoomGate
import top.mccampfire.core.link.room.RoomInfo
import top.mccampfire.core.link.room.RoomProtocol
import top.mccampfire.core.link.room.RoomServer
import top.mccampfire.core.link.runtime.DirectConnector
import top.mccampfire.core.link.runtime.LoopbackV4
import top.mccampfire.core.link.runtime.NatKind
import top.mccampfire.core.link.runtime.NetworkConfig
import top.mccampfire.core.link.runtime.NetworkInfo
import top.mccampfire.core.link.runtime.NetworkPeer
import top.mccampfire.core.link.runtime.NetworkRuntime
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Rooms for Bedrock Edition between two sessions on this computer, with simulated games on both sides. */
class BedrockRoomTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val closeables = CopyOnWriteArrayList<Closeable>()

    @After
    fun tearDown() {
        closeables.asReversed().forEach { runCatching { it.close() } }
        scope.cancel()
    }

    private object Texts : LinkTexts {
        override val defaultLanEntry = "Campfire Room"
        override fun lanStatus(players: Int, latency: String?) = "$players players"
    }

    private object Log : LinkLogger {
        override fun info(message: String) = println("I $message")
        override fun warn(message: String) = println("W $message")
        override fun error(message: String) = println("E $message")
    }

    /** A network on this computer: forwarded UDP ports lead to the same port of the loopback address. */
    private inner class LocalRuntime(private val hostPeer: () -> NetworkPeer?) : NetworkRuntime {
        val started = CopyOnWriteArrayList<NetworkConfig>()
        private var forwards = emptyList<UdpForward>()

        /** Number of packet streams that went through the tunnel. */
        val streams get() = forwards.sumOf { it.streams }

        override fun start(config: NetworkConfig) {
            started += config
            forwards = config.portForwards.map { forward ->
                assertTrue(forward.destination.startsWith(RoomProtocol.HostAddress + ":"))
                UdpForward(forward.bind.substringAfter(':').toInt(), forward.destination.substringAfter(':').toInt())
            }
            closeables += forwards
        }

        override fun stop(instanceName: String) = forwards.forEach { it.close() }

        override fun info(instanceName: String) =
            NetworkInfo(running = true, errorMessage = null, peers = listOfNotNull(hostPeer()), connectedNodes = 1)
    }

    /** Passes datagrams on, with one outgoing port for each sender. */
    private class UdpForward(from: Int, to: Int) : Closeable {
        private val entry = DatagramSocket(InetSocketAddress(LoopbackV4, from))
        private val exits = ConcurrentHashMap<InetSocketAddress, DatagramSocket>()
        val streams get() = exits.size

        init {
            pump(entry) { packet ->
                val sender = packet.socketAddress as InetSocketAddress
                val exit = exits.getOrPut(sender) {
                    DatagramSocket(InetSocketAddress(LoopbackV4, 0)).also { socket ->
                        pump(socket) { entry.send(DatagramPacket(it.data, it.length, sender)) }
                    }
                }
                exit.send(DatagramPacket(packet.data, packet.length, InetSocketAddress(LoopbackV4, to)))
            }
        }

        private fun pump(socket: DatagramSocket, handle: (DatagramPacket) -> Unit) {
            thread(isDaemon = true) {
                val packet = DatagramPacket(ByteArray(65_535), 65_535)
                while (!socket.isClosed) {
                    packet.length = 65_535
                    if (runCatching { socket.receive(packet) }.isFailure) continue
                    runCatching { handle(packet) }
                }
            }
        }

        override fun close() {
            entry.close()
            exits.values.forEach { it.close() }
        }
    }

    /** The discovery port of a simulated game. */
    private abstract inner class SimulatedGame(private val reliable: Boolean = true) : Closeable {
        private val socket = UdpPort.open(LoopbackV4)
        protected val id = NetworkIds.next()
        protected val media = UdpPort.open(java.net.InetAddress.getByAddress(ByteArray(4)))
        private var sequence = 0uL
        val port get() = socket.port

        init {
            closeables += this
        }

        protected fun begin() = socket.receive("game", Log) { data, length, from ->
            val packet = DiscoveryPacket.parse(data, length) ?: return@receive
            if (packet.type == DiscoveryType.Reliable) {
                assertTrue("an earlier game got a packet it does not know", reliable)
                socket.send(DiscoveryPacket.acknowledgement(id, packet), from)
            }
            onPacket(packet, from)
        }

        /** Sends a packet; an earlier game writes 0 as its discovery version. */
        protected fun send(data: ByteArray, to: InetSocketAddress) = socket.send(if (reliable) data else withoutVersion(data), to)

        protected fun signal(to: ULong, address: InetSocketAddress, signal: BedrockSignal) = if (reliable) {
            send(DiscoveryPacket.reliable(id, to, 77u, ++sequence, signal.toString()), address)
        } else {
            send(DiscoveryPacket.message(id, to, signal.toString()), address)
        }

        abstract fun onPacket(packet: DiscoveryPacket, from: InetSocketAddress)

        override fun close() {
            socket.close()
            media.close()
        }
    }

    /** A game with an open world: answers requests and offers, answers connection checks and echoes data. */
    private inner class HostingGame(private val world: ByteArray, reliable: Boolean = true) : SimulatedGame(reliable) {
        private var answered = emptySet<ULong>()

        init {
            media.receive("host media", Log) { data, length, from ->
                val reply = data.copyOf(length)
                if (StunPacket.isStun(data, length)) reply[0] = 1
                media.send(reply, from)
            }
            begin()
        }

        override fun onPacket(packet: DiscoveryPacket, from: InetSocketAddress) {
            if (packet.type == DiscoveryType.Request) send(DiscoveryPacket.response(id, world), from)
            val signal = BedrockSignal.parse(packet.text) ?: return
            if (signal.type != BedrockSignal.Offer || signal.connectionId in answered) return
            answered = answered + signal.connectionId
            assertTrue(SessionDescription.candidates(signal.data).isEmpty())
            val ufrag = "host${signal.connectionId}"
            signal(packet.sender, from, signal.copy(type = BedrockSignal.Answer, data = "v=0\r\na=ice-ufrag:$ufrag\r\n"))
            for (candidate in SessionDescription.localCandidates(media.port, ufrag)) {
                signal(packet.sender, from, BedrockSignal(BedrockSignal.Candidate, signal.connectionId, candidate))
            }
        }
    }

    /** A game of a player: waits for a world, connects to it and exchanges data. */
    private inner class JoiningGame(reliable: Boolean = true) : SimulatedGame(reliable) {
        val worlds = LinkedBlockingQueue<Triple<ULong, InetSocketAddress, BedrockWorld>>()
        val signals = LinkedBlockingQueue<BedrockSignal>()
        private val received = LinkedBlockingQueue<ByteArray>()
        private var probes: Byte = 0

        init {
            media.receive("guest media", Log) { data, length, _ -> received += data.copyOf(length) }
            begin()
        }

        override fun onPacket(packet: DiscoveryPacket, from: InetSocketAddress) {
            if (packet.type == DiscoveryType.Response) worlds += Triple(packet.sender, from, BedrockWorld.parse(packet.worldData)!!)
            BedrockSignal.parse(packet.text)?.let(signals::add)
        }

        fun world(): Triple<ULong, InetSocketAddress, BedrockWorld> {
            worlds.clear()
            return worlds.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("no world in the list")
        }

        /** Connects and returns the address that leads to the hosting game. */
        fun connect(connection: ULong): InetSocketAddress {
            val (world, address, _) = world()
            signals.clear()
            val offer = "v=0\r\na=ice-ufrag:guest\r\na=candidate:1 1 udp 1 127.0.0.1 ${media.port} typ host\r\n"
            signal(world, address, BedrockSignal(BedrockSignal.Offer, connection, offer))
            var remote: InetSocketAddress? = null
            var ufrag: String? = null
            while (remote == null || ufrag == null) {
                val signal = signals.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("no answer from the host")
                assertEquals(connection, signal.connectionId)
                when (signal.type) {
                    BedrockSignal.Answer -> ufrag = SessionDescription.ufrag(signal.data)
                    BedrockSignal.Candidate -> remote = SessionDescription.parseCandidate(signal.data)
                    else -> throw AssertionError(signal.toString())
                }
            }
            val check = BedrockPacketsTest.stunRequest("$ufrag:guest", connection.toInt())
            assertTrue(isAnswered(check, remote, check.copyOf().also { it[0] = 1 }))
            return remote
        }

        /** Sends [data] a few times until [expected] comes back; other datagrams are ignored. */
        fun isAnswered(data: ByteArray, to: InetSocketAddress, expected: ByteArray = data): Boolean {
            repeat(5) {
                media.send(data, to)
                while (true) {
                    val answer = received.poll(200, TimeUnit.MILLISECONDS) ?: break
                    if (answer.contentEquals(expected)) return true
                }
            }
            return false
        }

        fun isConnected(to: InetSocketAddress): Boolean = isAnswered(ByteArray(100) { 23 }.also { it[1] = ++probes }, to)
    }

    /** An earlier game with an open world: answers pings and connection requests, and echoes other packets. */
    private inner class ClassicHostingGame(version: String = "1.21.60") : Closeable {
        private val socket = UdpPort.open(LoopbackV4)
        val port get() = socket.port
        val players = CopyOnWriteArrayList<InetSocketAddress>()
        private val world = "MCPE;Steve;776;$version;1;8;77;Old island;Survival;1;$port;19133;0;".toByteArray()

        init {
            closeables += this
            socket.receive("earlier game", Log) { data, length, from ->
                when {
                    ClassicPacket.isPing(data, length) -> socket.send(ClassicPacket.pong(data, world), from)
                    ClassicPacket.isConnectRequest(data, length) -> {
                        if (from !in players) players += from
                        socket.send(byteArrayOf(6, data[length - 1]), from)
                    }
                    from in players -> socket.send(data.copyOf(length), from)
                }
            }
        }

        override fun close() = socket.close()
    }

    /** An earlier game of a player that looks for LAN worlds at [searchPort], or holds that port itself. */
    private inner class ClassicJoiningGame(private val searchPort: Int, private val own: Boolean = false) : Closeable {
        private val socket = if (own) UdpPort.openExactly(AnyV4, searchPort) else UdpPort.open(AnyV4)
        private val received = LinkedBlockingQueue<Pair<ByteArray, InetSocketAddress>>()
        private var number: Byte = 0

        init {
            closeables += this
            socket.receive("earlier player", Log) { data, length, from -> received += data.copyOf(length) to from }
        }

        /** The world in the LAN list and the address its answer names, or null. */
        fun world(): Pair<BedrockWorld, InetSocketAddress>? {
            repeat(10) {
                received.clear()
                if (!own) socket.send(ClassicPacket.ping(5, 9u), InetSocketAddress(LoopbackV4, searchPort))
                val (data, from) = received.poll(200, TimeUnit.MILLISECONDS) ?: return@repeat
                val world = ClassicPacket.worldData(data, data.size) ?: return@repeat
                assertEquals(from.port.toString(), ClassicPacket.fields(world)[ClassicPacket.PortField])
                return BedrockWorld.parse(world)!! to from
            }
            return null
        }

        fun connect(to: InetSocketAddress): Boolean {
            val magic = ClassicPacket.ping(0, 0u).copyOfRange(9, 25)
            return isAnswered(byteArrayOf(5) + magic + ByteArray(1_100) + byteArrayOf(9), to, byteArrayOf(6, 9))
        }

        fun isConnected(to: InetSocketAddress): Boolean =
            isAnswered(ByteArray(1_200) { 0x84.toByte() }.also { it[1] = ++number }, to)

        /** Sends packets without a pause and returns how many different ones come back. */
        fun burst(to: InetSocketAddress, count: Int): Int {
            received.clear()
            repeat(count) { index -> socket.send(ByteArray(1_200) { 0x84.toByte() }.also { it[1] = index.toByte() }, to) }
            val answers = HashSet<Byte>()
            while (answers.size < count) answers += (received.poll(1, TimeUnit.SECONDS) ?: break).first[1]
            return answers.size
        }

        private fun isAnswered(data: ByteArray, to: InetSocketAddress, expected: ByteArray = data): Boolean {
            repeat(5) {
                socket.send(data, to)
                while (true) {
                    val (answer, from) = received.poll(200, TimeUnit.MILLISECONDS) ?: break
                    if (from == to && answer.contentEquals(expected)) return true
                }
            }
            return false
        }

        override fun close() = socket.close()
    }

    private fun freePort(): Int = UdpPort.open(LoopbackV4).use { it.port }

    private fun withoutVersion(data: ByteArray): ByteArray = DiscoveryPacketVersions.erase(data)

    private val timing = LinkSession.Timing(
        pollMillis = 50, directGraceMillis = 200, connectRoomMillis = 3_000, connectRetryMillis = 100, tickMillis = 100,
        worldWaitMillis = 1_500, reconnectMillis = 3_000, hostGoneMillis = 300, bedrockSilenceMillis = 4_500,
    )

    private fun options(name: String, id: Char) = LinkOptions(
        playerName = name, gameName = null, machineId = id.toString().repeat(32), vendor = "Campfire Android", allowRelay = true,
        hideAddress = false, searchTimeoutSeconds = 5, localPort = 0, lanEntryName = "", nodes = emptyList(),
    )

    private suspend fun LinkSession.reach(test: (LinkState) -> Boolean): LinkState = withTimeout(15_000) { state.first(test) }

    private fun ended(state: LinkState) = state.stage == LinkStage.Ready || state.stage == LinkStage.Failed

    private inner class Room(
        world: ByteArray = BedrockPacketsTest.worldData("1.26.71", "Island", 1, 8),
        room: RoomInfo = RoomInfo.of("Weekend", "", 0),
        reliable: Boolean = true,
        classic: ClassicHostingGame? = null,
        discovery: Boolean = classic == null,
    ) {
        val game = HostingGame(world, reliable)
        val hostRuntime = LocalRuntime { null }
        val host = LinkSession(
            hostRuntime, Texts, Log, scope, timing = timing, connectorFor = { DirectConnector },
            bedrockPort = if (discovery) game.port else freePort(), bedrockClassicPort = classic?.port ?: freePort(),
        )
        val guestRuntime = LocalRuntime {
            NetworkPeer(hostRuntime.started.last().hostname, "127.0.0.1", false, true, 20.0, 0.0, "udp", NatKind.Open)
        }

        init {
            host.hostBedrock(options("Steve", 'a'), room, object : RoomGate {})
            closeables += Closeable { host.stop() }
        }

        fun join(game: SimulatedGame, name: String = "Alex", id: Char = 'b', runtime: LocalRuntime = guestRuntime): LinkSession =
            join(game.port, freePort(), name, id, runtime)

        fun join(port: Int, classicPort: Int, name: String = "Alex", id: Char = 'b', runtime: LocalRuntime = guestRuntime): LinkSession {
            val session = LinkSession(
                runtime, Texts, Log, scope, timing = timing, connectorFor = { DirectConnector }, bedrockPort = port, bedrockClassicPort = classicPort,
            )
            session.join(host.state.value.code!!, options(name, id))
            closeables += Closeable { session.stop() }
            return session
        }
    }

    @Test
    fun aGuestPlaysInTheHostsWorld() = runBlocking {
        val room = Room()
        val hosted = room.host.reach(::ended)
        assertEquals(LinkStage.Ready, hosted.stage)
        assertEquals(GameEdition.Bedrock, hosted.edition)
        assertEquals("1.26.71", hosted.world?.version)
        val config = room.hostRuntime.started.single()
        assertEquals(listOf(config.hostname.removePrefix(RoomProtocol.HostNamePrefix)), config.tcpWhitelist)
        assertEquals(1, config.udpWhitelist.size)

        val game = JoiningGame()
        val guest = room.join(game)
        val joined = guest.reach(::ended)
        assertEquals(LinkStage.Ready, joined.stage)
        assertEquals(GameEdition.Bedrock, joined.edition)
        assertEquals("Weekend", joined.worldEntry)
        assertEquals(0, joined.gamePort)
        assertEquals("Island", guest.reach { it.world != null }.world?.name)
        assertEquals("Weekend", game.world().third.name)
        assertEquals(1, room.guestRuntime.started.size)

        val remote = game.connect(5u)
        val payload = ByteArray(1_200) { (it % 200 + 20).toByte() }
        assertTrue(game.isAnswered(payload, remote))
        val second = game.connect(6u)
        assertNotEquals(remote, second)
        assertTrue(game.isConnected(second))
        assertTrue(game.isConnected(remote))

        room.host.updateRoom(RoomInfo.of("Sunday", "", 0))
        guest.reach { it.worldEntry == "Sunday" }
        withTimeout(5_000) { while (game.world().third.name != "Sunday") delay(50) }

        room.host.removePlayer("b".repeat(32), System.currentTimeMillis() + 60_000)
        assertEquals(LinkError.Removed, guest.reach { it.stage == LinkStage.Failed }.error)
        assertTrue(!game.isConnected(remote))
    }

    @Test
    fun anotherTunnelPortRestartsTheNetworkOnce() = runBlocking {
        runCatching { DatagramSocket(InetSocketAddress(LoopbackV4, RoomServer.PreferredPort)) }.getOrNull()?.let(closeables::add)
        val room = Room()
        room.host.reach(::ended)
        val tunnel = room.hostRuntime.started.single().udpWhitelist.single()
        assertNotEquals(RoomServer.PreferredPort.toString(), tunnel)

        val game = JoiningGame()
        val guest = room.join(game)
        assertEquals(LinkStage.Ready, guest.reach(::ended).stage)
        assertEquals(2, room.guestRuntime.started.size)
        assertTrue(room.guestRuntime.started.last().portForwards.single().destination.endsWith(":$tunnel"))
        assertTrue(game.isConnected(game.connect(5u)))
    }

    @Test
    fun twoGuestsWithTheSameConnectionNumberDoNotMix() = runBlocking {
        val room = Room()
        room.host.reach(::ended)
        val games = List(2) { JoiningGame() }
        val guests = games.mapIndexed { index, game ->
            room.join(game, "Guest$index", 'c' + index, LocalRuntime { room.guestRuntime.info("").peers.single() })
        }
        guests.forEach { assertEquals(LinkStage.Ready, it.reach(::ended).stage) }
        val remotes = games.mapIndexed { index, game -> game.connect((10 + index).toULong()) }
        repeat(20) { round ->
            games.forEachIndexed { index, game ->
                val payload = ByteArray(600) { (30 + index * 50 + round).toByte() }
                assertTrue(game.isAnswered(payload, remotes[index]))
            }
        }
        assertEquals(3, room.host.reach { it.players.size == 3 }.players.size)
    }

    @Test
    fun anEarlierGameWithTheDiscoveryPortPlays() = runBlocking {
        val room = Room(world = BedrockPacketsTest.earlierWorldData(6, "Island", 1, 8), reliable = false)
        val hosted = room.host.reach(::ended)
        assertEquals(BedrockWorld("", "Island", 1, 8), hosted.world)
        val game = JoiningGame(reliable = false)
        assertEquals(LinkStage.Ready, room.join(game).reach(::ended).stage)
        assertEquals("Weekend", game.world().third.name)
        assertTrue(game.isConnected(game.connect(5u)))
    }

    @Test
    fun anEarlierGameWithoutTheDiscoveryPortPlays() = runBlocking {
        val hosting = ClassicHostingGame()
        val room = Room(classic = hosting)
        val hosted = room.host.reach(::ended)
        assertEquals(LinkStage.Ready, hosted.stage)
        assertEquals(BedrockWorld("1.21.60", "Old island", 1, 8), hosted.world)

        val searchPort = freePort()
        val games = List(2) { ClassicJoiningGame(searchPort) }
        val guest = room.join(freePort(), searchPort)
        assertEquals(LinkStage.Ready, guest.reach(::ended).stage)
        assertEquals("1.21.60", guest.reach { it.world != null }.world?.version)
        val addresses = games.map { game ->
            val (world, address) = game.world() ?: throw AssertionError("no world in the list")
            assertEquals("Weekend", world.name)
            assertTrue(game.connect(address))
            address
        }
        repeat(10) { games.zip(addresses).forEach { (game, address) -> assertTrue(game.isConnected(address)) } }
        games.zip(addresses).forEach { (game, address) -> assertEquals(100, game.burst(address, 100)) }
        assertEquals(2, hosting.players.size)
        assertEquals(2 * TunnelLanes.Count, room.guestRuntime.streams)

        room.host.removePlayer("b".repeat(32), System.currentTimeMillis() + 60_000)
        assertEquals(LinkError.Removed, guest.reach { it.stage == LinkStage.Failed }.error)
        assertTrue(games.zip(addresses).none { (game, address) -> game.isConnected(address) })
        assertNull(games.first().world())
    }

    @Test
    fun anEarlierGameThatHoldsTheSearchPortPlays() = runBlocking {
        val room = Room(classic = ClassicHostingGame())
        room.host.reach(::ended)
        val searchPort = freePort()
        val game = ClassicJoiningGame(searchPort, own = true)
        assertEquals(LinkStage.Ready, room.join(freePort(), searchPort).reach(::ended).stage)
        val (world, address) = game.world() ?: throw AssertionError("no world in the list")
        assertEquals("Weekend", world.name)
        assertTrue(game.connect(address))
        assertTrue(game.isConnected(address))
    }

    @Test
    fun theDiscoveryPortIsPreferred() = runBlocking {
        val room = Room(classic = ClassicHostingGame(), discovery = true)
        assertEquals("1.26.71", room.host.reach(::ended).world?.version)
        delay(2_500)
        assertEquals("1.26.71", room.host.state.value.world?.version)
        assertTrue(JoiningGame().let { game -> room.join(game).reach(::ended); game.isConnected(game.connect(5u)) })
    }

    @Test
    fun strangersInTheTunnelReachNothing() = runBlocking {
        val hosting = ClassicHostingGame()
        val room = Room(classic = hosting)
        room.host.reach(::ended)
        val tunnel = InetSocketAddress(LoopbackV4, room.hostRuntime.started.single().udpWhitelist.single().toInt())
        val socket = UdpPort.open(LoopbackV4)
        closeables += socket
        val request = byteArrayOf(5) + ClassicPacket.ping(0, 0u).copyOfRange(9, 25) + ByteArray(20)
        repeat(3) {
            socket.send(request, tunnel)
            socket.send(TunnelKey.packet(TunnelKey.create(), 7u), tunnel)
            socket.send(request, tunnel)
            delay(50)
        }
        assertTrue(hosting.players.isEmpty())
    }

    @Test
    fun theRoomWaitsForAWorldAndClosesAfterIt() = runBlocking {
        val port = UdpPort.open(LoopbackV4).use { it.port }
        val runtime = LocalRuntime { null }
        val waiting = LinkSession(runtime, Texts, Log, scope, timing = timing, bedrockPort = port, bedrockClassicPort = freePort())
        waiting.hostBedrock(options("Steve", 'a'), RoomInfo.of("", "", 0), object : RoomGate {})
        delay(300)
        assertEquals(LinkStep.World, waiting.state.value.step)
        assertTrue(runtime.started.isEmpty())
        waiting.stop()
        assertEquals(LinkStage.Idle, waiting.state.value.stage)

        val room = Room()
        room.host.reach(::ended)
        room.game.close()
        room.host.reach { it.waitingForWorld }
        assertEquals(LinkError.WorldClosed, room.host.reach { it.stage == LinkStage.Failed }.error)
    }
}
