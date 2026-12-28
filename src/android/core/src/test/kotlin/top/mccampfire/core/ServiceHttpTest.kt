package top.mccampfire.core

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlin.io.encoding.Base64
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceHttpTest {
    @Test fun handshakeOrderAndFallback() {
        val calls = mutableListOf<String>()
        val result = ServiceHttp.rank(listOf("slow", "offline", "fast")) {
            calls.add(it)
            when (it) { "slow" -> 200L; "fast" -> 41L; else -> Long.MAX_VALUE }
        }
        assertEquals(listOf("slow", "offline", "fast"), calls)
        assertEquals(listOf("fast", "slow"), result.map { it.first })
        assertTrue(ServiceHttp.rank(listOf("offline")) { Long.MAX_VALUE }.isEmpty())
    }

    @Test fun socketRejectionsKeepTheRouteUnlessTheTicketWasRejected() {
        fun check(code: Int, body: String, result: ServiceHttp.SocketFailure, relayed: Boolean = true) {
            Response.Builder().request(Request.Builder().url("https://campfire.test/v1/friends/connect").build())
                .protocol(Protocol.HTTP_1_1).code(code).message("test").body(body.toResponseBody()).build().use {
                    assertEquals(result, ServiceHttp.socketFailure(it, relayed))
                    assertEquals(body, it.body.string())
                }
        }
        val relay = """{"error":"relay"}"""
        check(401, "", ServiceHttp.SocketFailure.KeepRoute)
        check(429, "", ServiceHttp.SocketFailure.KeepRoute)
        check(403, """{"error":"banned"}""", ServiceHttp.SocketFailure.KeepRoute)
        check(403, relay, ServiceHttp.SocketFailure.KeepRoute, relayed = false)
        check(403, relay, ServiceHttp.SocketFailure.RefreshTicket)
        check(502, "", ServiceHttp.SocketFailure.Network)
        assertEquals(ServiceHttp.SocketFailure.Network, ServiceHttp.socketFailure(null, true))
    }

    @Test fun signedDataIsBoundToPathBodyAndTime() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val encoded = pair.public.encoded
        val key = Base64.encode(encoded.copyOfRange(encoded.size - 65, encoded.size))
        val path = "/v1/manifest?platform=android"
        val body = """{"name":"测试"}""".toByteArray()
        val now = System.currentTimeMillis() / 1000
        fun header(time: Long): String {
            val signature = Signature.getInstance("SHA256withECDSAinP1363Format").run {
                initSign(pair.private)
                update("$time\n$path\n".toByteArray())
                update(body)
                sign()
            }
            return "$time." + Base64.encode(signature)
        }
        val good = header(now)
        assertTrue(PublicData.verify(key, good, path, body))
        assertTrue(PublicData.verify(key, header(now + 1), path, body))
        assertFalse(PublicData.verify(key, good, "/v1/nodes", body))
        assertFalse(PublicData.verify(key, good, path, body + 0.toByte()))
        assertFalse(PublicData.verify(key, header(now - 3601), path, body))
        assertFalse(PublicData.verify(key, header(now + 120), path, body))
        assertFalse(PublicData.verify("", good, path, body))
        assertFalse(PublicData.verify(key, "", path, body))
    }

    @Test fun routeByNetworkCountry() {
        fun ticket(country: String): String {
            val data = """{"country":"$country","region":"测试"}"""
            return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(data.encodeToByteArray()) + ".test"
        }
        assertTrue(ServiceHttp.eligible(0, ticket("CN")))
        for (country in listOf("HK", "MO", "TW", "US", "JP", "XX", "T1", "")) {
            assertFalse(ServiceHttp.eligible(0, ticket(country)))
            assertTrue(ServiceHttp.eligible(1, ticket(country)))
        }
        assertFalse(ServiceHttp.eligible(2, ticket("CN")))
        for (bad in listOf("", "no-signature", "!.test", "e30.test", "YWJj.test", "a".repeat(2050))) {
            assertFalse(ServiceHttp.eligible(0, bad))
        }
    }

    @Test fun routingThresholds() {
        assertTrue(ServiceHttp.preferRelay(100, 85))
        assertTrue(ServiceHttp.preferRelay(100, 100))
        assertTrue(ServiceHttp.preferRelay(100, 130))
        assertTrue(ServiceHttp.preferRelay(400, 500))
        assertFalse(ServiceHttp.preferRelay(100, 131))
        assertFalse(ServiceHttp.preferRelay(70, 300))
        assertTrue(ServiceHttp.preferRelay(250, 125))
        assertTrue(ServiceHttp.preferRelay(Long.MAX_VALUE, 450))
        assertFalse(ServiceHttp.preferRelay(450, Long.MAX_VALUE))
        assertFalse(ServiceHttp.preferRelay(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test fun writeBodyIsSingleUse() {
        assertTrue(ServiceHttp.body("{}").isOneShot())
    }
}
