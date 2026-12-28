package top.mccampfire.app.friends

import android.content.Context
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

internal data class ForumBoard(
    val key: String,
    val icon: String,
    val adminOnly: Boolean = false,
    val zh: String = "",
    val hant: String = "",
    val yue: String = "",
    val en: String = "",
    val short: String = "",
    val shortHant: String = "",
    val shortYue: String = "",
    val shortEn: String = "",
    val inMc: Boolean = false,
) {
    fun title(locale: Locale, compact: Boolean): String {
        val traditional = locale.script == "Hant" || locale.country in listOf("TW", "HK", "MO")
        val (name, brief) = when {
            locale.language == "yue" -> yue to shortYue
            locale.language == "zh" && traditional -> hant to shortHant
            locale.language == "zh" -> zh to short
            else -> en to shortEn
        }
        return if (compact) brief.ifBlank { name.ifBlank { short.ifBlank { zh } } } else name.ifBlank { zh }
    }
}

internal val initialBoards = listOf(
    ForumBoard("link", "game", inMc = true), ForumBoard("help", "help", inMc = true),
    ForumBoard("maps", "map", inMc = true), ForumBoard("chat", "chat", inMc = true),
)

internal fun List<ForumBoard>.writable(staff: Boolean) = filter { !it.adminOnly || staff }

internal const val McFolder = ":mc"

internal class BoardGrid(choices: List<ForumBoard>, includeAll: Boolean) {
    val mc = choices.filter { it.inMc }.map { it.key }
    val outer = buildList {
        if (includeAll) add(ForumFeed.All)
        if (mc.isNotEmpty()) add(McFolder)
        choices.filterNot { it.inMc }.forEach { add(it.key) }
    }
}

/** Public board metadata. Posting rights follow the current account role. */
internal class BoardCatalog(context: Context) {
    private val cache = context.getSharedPreferences("forum_boards", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        cache.getString("list", null)?.let { runCatching { parse(JSONArray(it)) }.getOrNull() } ?: initialBoards,
    )
    val boards = state.asStateFlow()

    fun update(array: JSONArray) {
        val next = runCatching { parse(array) }.getOrNull() ?: return
        if (next == state.value) return
        state.value = next
        cache.edit().putString("list", array.toString()).apply()
    }

    private fun parse(array: JSONArray): List<ForumBoard> = List(array.length()) { i ->
        val row = array.getJSONObject(i)
        ForumBoard(
            row.getString("key"), row.optString("icon"), row.optInt("adminOnly") == 1,
            row.getString("zh"), row.optString("hant"), row.optString("yue"), row.optString("en"),
            row.optString("short"), row.optString("shortHant"), row.optString("shortYue"), row.optString("shortEn"),
            inMc = row.optString("folder") == "mc",
        )
    }
}
