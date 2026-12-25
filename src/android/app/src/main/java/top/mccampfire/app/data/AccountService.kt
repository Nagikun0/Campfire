package top.mccampfire.app.data

import android.content.Context
import android.os.Build
import top.mccampfire.app.BuildConfig
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.mccampfire.app.feature.settings.languageOf
import top.mccampfire.app.friends.ChatStore
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

/** [deletionAt] is when the account will be deleted, in seconds, or 0 without a request. */
internal class AccountProfile(val id: String, val handle: String, val nickname: String, val avatar: String,
    val createdAt: Long, val email: String, val reset: DeviceReset?, val deletionAt: Long)

/** A password reset requested on a signed-in device; times are in seconds. */
internal class DeviceReset(val readyAt: Long, val ready: Boolean, val current: Boolean) {
    val closesAt: Long get() = readyAt + 7 * 86_400
}

internal class LoginDevice(val id: String, val platform: String, val createdAt: Long, val current: Boolean,
    val model: String, val os: String, val app: String, val place: String)

internal class AccountResult(
    val user: AccountProfile? = null,
    val error: String? = null,
    val hasSession: Boolean = user != null,
    val regionChanged: Boolean = false,
    val devices: List<LoginDevice> = emptyList(),
    val siteKey: String = "",
    val resendAfter: Int = 0,
)

internal object AccountService {
    private const val Alias = "campfire.account"
    private val guestActions = setOf("login", "register", "reset", "captcha", "reset_code")
    private val signInActions = setOf("login", "register", "reset", "password", "device_reset_finish")
    private val mutex = Mutex()
    private val profile = MutableStateFlow<AccountProfile?>(null)
    val current = profile.asStateFlow()
    private val names = MutableStateFlow<String?>(null)

    /** Nickname of the signed-in account, kept on this device; null when signed out. */
    val nickname = names.asStateFlow()
    private val sessions = MutableStateFlow(0)

    /** Goes up by one after each sign-in, sign-out or expired session. */
    val session = sessions.asStateFlow()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(Alias, null) as? SecretKey)?.let { return it }
        val params = KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(params) }.generateKey()
    }

    private fun save(file: AtomicFile, origin: String, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(origin.toByteArray())
        val data = cipher.iv + cipher.doFinal(token.toByteArray())
        val output = file.startWrite()
        try {
            output.write(data)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    private fun load(file: AtomicFile, origin: String): String? {
        if (!file.baseFile.exists()) return null
        val data = file.readFully()
        if (data.size < 28) throw GeneralSecurityException()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(origin.toByteArray())
        return cipher.doFinal(data, 12, data.size - 12).decodeToString()
    }

    private fun sessionFile(context: Context) = File(context.noBackupFilesDir, "account.bin")

    /** True when a session is saved on this device. */
    fun hasSession(context: Context): Boolean = CampfireService.baseUrl != null && sessionFile(context).exists()

    private fun nameFile(context: Context) = AtomicFile(File(context.noBackupFilesDir, "account.name"))

    /** Reads the nickname kept on this device. */
    fun restore(context: Context) {
        names.value = if (sessionFile(context).exists()) {
            runCatching { nameFile(context).readFully().decodeToString() }.getOrNull()?.ifEmpty { null }
        } else {
            null
        }
    }

    /** Keeps the current nickname of the account [token] belongs to. */
    suspend fun learn(context: Context, token: String, nickname: String) {
        if (names.value == nickname) return
        withContext(Dispatchers.IO) {
            mutex.withLock { if (publishingToken(context) == token) keep(context, nickname) }
        }
    }

    private fun keep(context: Context, nickname: String?) {
        if (names.value == nickname) return
        names.value = nickname
        val file = nameFile(context)
        if (nickname == null) {
            file.delete()
            return
        }
        val output = try {
            file.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            output.write(nickname.toByteArray())
            file.finishWrite(output)
        } catch (_: IOException) {
            file.failWrite(output)
        }
    }

    internal fun publishingToken(context: Context): String? {
        val origin = CampfireService.baseUrl?.takeIf { it.startsWith("https://") } ?: return null
        return runCatching { load(AtomicFile(sessionFile(context)), origin) }.getOrNull()
    }

    private fun mailLanguage(context: Context): String =
        Telemetry.language(languageOf(context)).let { if (it == "zh-HK") "yue" else it }

    private fun post(context: Context, origin: String, action: String, fields: JSONObject, token: String?): JSONObject {
        val connection = URL("$origin/v1/account/$action").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("X-Campfire-Platform", "android")
            connection.setRequestProperty("X-Campfire-Install", LinkIdentity(context).lobbyId)
            fields.put("lang", mailLanguage(context))
            if (action in signInActions) {
                fields.put("model", Build.MODEL.take(64)).put("os", "Android " + Build.VERSION.RELEASE)
                    .put("app", BuildConfig.VERSION_NAME)
            }
            connection.setRequestProperty("Content-Type", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(fields.toString().toByteArray()) }
            val success = connection.responseCode in 200..299
            val stream = if (success) connection.inputStream else connection.errorStream
            val json = JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
            if (!success && !json.has("error")) json.put("error", "unavailable")
            return json
        } finally {
            connection.disconnect()
        }
    }

    suspend fun request(context: Context, action: String, fields: JSONObject = JSONObject()): AccountResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val result = perform(context, action, fields)
                if (result.user != null || !result.hasSession) profile.value = result.user
                if (result.user != null) keep(context, result.user.nickname) else if (!sessionFile(context).exists()) keep(context, null)
                result
            }
        }

    private fun perform(context: Context, action: String, fields: JSONObject): AccountResult {
        val origin = CampfireService.baseUrl?.takeIf { it.startsWith("https://") }
            ?: return AccountResult(error = "unavailable")
        val file = AtomicFile(sessionFile(context))
        val authorized = action !in guestActions
        val token = try {
            if (authorized) load(file, origin) else null
        } catch (_: GeneralSecurityException) {
            file.delete()
            sessions.value++
            return AccountResult(error = "expired")
        } catch (_: IOException) {
            return AccountResult(error = "storage")
        }
        if (authorized && token == null) return AccountResult(error = if (action == "me") null else "expired")
        val json = try {
            post(context, origin, action, fields, token)
        } catch (_: IOException) {
            JSONObject().put("error", "network")
        } catch (_: Exception) {
            JSONObject().put("error", "unavailable")
        }
        val error = json.optString("error").ifEmpty { null }
        if (error == "expired" || (error == "banned" && authorized) || action == "logout" || (action == "logout_all" && json.optBoolean("ok"))) {
            file.delete()
            if (file.baseFile.exists()) return AccountResult(error = "storage", hasSession = true)
            sessions.value++
            val message = if (action == "logout" && !json.optBoolean("ok") && error != "expired") "local" else error
            return AccountResult(error = message)
        }
        if (error != null) return AccountResult(error = error, hasSession = token != null)
        if (action == "captcha") {
            val key = json.optString("siteKey")
            return if (key.matches(Regex("[\\w-]+"))) AccountResult(siteKey = key) else AccountResult(error = "unavailable")
        }
        if (action == "reset_code") return AccountResult(resendAfter = json.optInt("resendAfter"))
        val profile = try {
            val user = json.getJSONObject("user")
            AccountProfile(user.getString("id"), user.getString("handle"), user.getString("nickname"), user.optString("avatar"),
                user.optLong("createdAt"), user.optString("email"), json.optJSONObject("reset")?.let {
                    DeviceReset(it.getLong("readyAt"), it.getBoolean("ready"), it.getBoolean("current"))
                }, json.optJSONObject("deletion")?.getLong("dueAt") ?: 0)
        } catch (_: Exception) {
            return AccountResult(error = "unavailable", hasSession = token != null)
        }
        if (action in signInActions) {
            try {
                val fresh = json.getString("token")
                save(file, origin, fresh)
                ChatStore.remember(context, fresh, profile.id)
                sessions.value++
            } catch (_: Exception) {
                return AccountResult(error = "storage")
            }
        }
        val devices = json.optJSONArray("sessions")
        val list = (0 until (devices?.length() ?: 0)).mapNotNull { index ->
            val row = devices?.optJSONObject(index) ?: return@mapNotNull null
            LoginDevice(row.optString("id"), row.optString("platform"), row.optLong("createdAt"), row.optBoolean("current"),
                row.optString("model"), row.optString("os"), row.optString("app"), row.optString("place"))
        }
        return AccountResult(profile, regionChanged = json.optBoolean("regionChanged"), devices = list,
            resendAfter = json.optInt("resendAfter"))
    }
}
