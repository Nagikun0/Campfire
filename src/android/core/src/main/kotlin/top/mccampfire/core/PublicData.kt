package top.mccampfire.core

import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal object PublicData {
    private val client = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(3, TimeUnit.SECONDS).build()
    @Volatile var key = ""
    @Volatile var directory: File? = null
    @Volatile private var retry = 0L

    @Synchronized fun write(name: String, value: String, expires: Long) {
        val folder = directory ?: return
        try {
            val tmp = File(folder, "$name.tmp")
            tmp.writeText("$expires\n$value")
            if (!tmp.renameTo(File(folder, name))) tmp.delete()
        } catch (_: java.io.IOException) {
            return
        }
    }

    @Synchronized fun read(name: String): Pair<Long, String>? {
        val folder = directory ?: return null
        return runCatching {
            val file = File(folder, name)
            if (!file.isFile) return null
            val data = file.readText()
            val expires = data.substringBefore('\n').toLong()
            if (expires <= System.currentTimeMillis()) {
                file.delete()
                return null
            }
            expires to data.substringAfter('\n')
        }.getOrNull()
    }

    fun accepts(path: String) = path == "/v1/manifest?platform=android" || path == "/v1/nodes" ||
        path == "/v1/lobby" || path == "/v1/maps/categories"

    private fun integer(bytes: ByteArray): ByteArray {
        val start = bytes.indexOfFirst { it != 0.toByte() }.let { if (it < 0) 31 else it }
        val value = bytes.copyOfRange(start, 32)
        val positive = if (value[0] < 0) byteArrayOf(0) + value else value
        return byteArrayOf(2, positive.size.toByte()) + positive
    }

    fun verify(publicKey: String, header: String, path: String, body: ByteArray) = runCatching {
        val timestamp = header.substringBefore('.')
        require(timestamp.length == 10 && System.currentTimeMillis() / 1000 - timestamp.toLong() in -30L until 3600L)
        val point = Base64.decode(publicKey)
        val raw = Base64.decode(header.substringAfter('.'))
        require(raw.size == 64 && point.size == 65 && point[0] == 4.toByte())
        val prefix = Base64.decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQg==")
        val ec = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(prefix + byteArrayOf(0) + point))
        val pair = integer(raw.copyOfRange(0, 32)) + integer(raw.copyOfRange(32, 64))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(ec)
            update(("$timestamp\n$path\n").toByteArray())
            update(body)
            verify(byteArrayOf(48, pair.size.toByte()) + pair)
        }
    }.getOrDefault(false)

    fun fetch(host: String, path: String): Response? {
        if (key.isEmpty() || !accepts(path) || System.currentTimeMillis() < retry) return null
        try {
            val domain = HttpUrl.Builder().scheme("https").host(host).build()
            val request = Request.Builder().url(domain.resolve(path)!!).build()
            client.newCall(request).execute().use { reply ->
                require(reply.code == 200)
                val body = reply.peekBody(4194305).bytes()
                require(body.size <= 4194304 && verify(key, reply.header("x-campfire-signature").orEmpty(), path, body))
                return reply.newBuilder().body(body.toResponseBody(reply.body.contentType())).build()
            }
        } catch (_: Exception) {
            retry = System.currentTimeMillis() + 300_000
            return null
        }
    }
}
