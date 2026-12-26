package top.mccampfire.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import top.mccampfire.app.BuildConfig
import okhttp3.Request
import top.mccampfire.core.ServiceHttp

/** Available application update. */
data class AvailableUpdate(
    val versionName: String,
    val releaseNotes: String,
    val downloadUrl: String,
)

/** Result of an update check. */
sealed interface UpdateResult {
    data class Available(val update: AvailableUpdate) : UpdateResult
    data object UpToDate : UpdateResult
    data object Failed : UpdateResult
}

/** Source of update information. */
fun interface UpdateChecker {
    suspend fun check(currentVersion: String): UpdateResult
}

/** Campfire service settings written at build time. */
object CampfireService {
    /** Base address of the service, or null in builds without one. */
    val baseUrl: String? = BuildConfig.SERVICE_URL.trim().trimEnd('/').takeIf { it.startsWith("https://") || it.startsWith("http://") }

    /** Client name sent with every request. */
    val userAgent: String = "Campfire-Android/" + BuildConfig.VERSION_NAME

    /** Update checker, or null in builds without a service address. */
    val updateChecker: UpdateChecker? = baseUrl?.let { ServiceUpdateChecker(it) }

    /** Address of the source code repository. */
    const val RepositoryUrl = "https://github.com/Nagikun0/Campfire"

    @Volatile var siteKey: String? = null
        private set
    private val manifestLock = Mutex()
    private var recentManifest: String? = null
    private var fetchedAt = 0L
    private const val TimeoutMillis = 8_000

    /** Downloads the Android manifest of the service; null when it cannot be reached. */
    suspend fun fetchManifest(baseUrl: String): String? = withContext(Dispatchers.IO) {
        manifestLock.withLock {
            if (baseUrl == this@CampfireService.baseUrl && recentManifest != null && System.nanoTime() - fetchedAt < 30_000_000_000L)
                return@withLock recentManifest
            downloadManifest(baseUrl)
        }
    }

    private fun downloadManifest(baseUrl: String): String? =
        runCatching {
            val request = Request.Builder().url("$baseUrl/v1/manifest?platform=android")
                .header("Accept", "application/json").header("User-Agent", userAgent).build()
            ServiceHttp.execute(request, TimeoutMillis).use {
                if (it.code != 200) return@use null
                val body = it.body.string()
                if (baseUrl == this.baseUrl) {
                    val value = Json.parseToJsonElement(body).jsonObject["siteKey"] as? JsonPrimitive
                    recentManifest = body
                    fetchedAt = System.nanoTime()
                    siteKey = value?.takeIf { field -> field.isString }?.content?.takeIf { key -> key.matches(Regex("[a-zA-Z0-9_-]+")) }
                }
                body
            }
        }.getOrNull()
}

/** Reads the Android release from the manifest of the Campfire service. */
class ServiceUpdateChecker(private val baseUrl: String) : UpdateChecker {
    override suspend fun check(currentVersion: String): UpdateResult {
        val body = CampfireService.fetchManifest(baseUrl) ?: return UpdateResult.Failed
        return runCatching { parse(body, currentVersion) }.getOrDefault(UpdateResult.Failed)
    }

    private fun parse(body: String, currentVersion: String): UpdateResult {
        val android = Json.parseToJsonElement(body).jsonObject["android"] as? JsonObject ?: return UpdateResult.UpToDate
        val version = android.text("version")
        if (!VersionPattern.matches(version) || !isNewerVersion(version, currentVersion)) return UpdateResult.UpToDate
        val download = (android["downloads"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.firstOrNull { it.startsWith("https://") }
            ?: return UpdateResult.UpToDate
        return UpdateResult.Available(AvailableUpdate(version, android.text("notes"), download))
    }

    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()

    private companion object {
        val VersionPattern = Regex("^\\d+\\.\\d+\\.\\d+$")
    }
}

/** Compares dotted version strings numerically. */
fun isNewerVersion(candidate: String, current: String): Boolean {
    val left = candidate.split(".").map { it.toIntOrNull() ?: 0 }
    val right = current.split(".").map { it.toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(left.size, right.size)) {
        val difference = left.getOrElse(index) { 0 } - right.getOrElse(index) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
