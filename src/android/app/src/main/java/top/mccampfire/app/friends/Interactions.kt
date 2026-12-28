package top.mccampfire.app.friends

import android.content.Context
import org.json.JSONObject
import top.mccampfire.app.R
import top.mccampfire.app.data.AppSettings

internal val AppSettings.interactionNotices
    get() = !interactionsMuted && (commentNotices || likeNotices || followNotices)

internal val AppSettings.anyNotices get() = friendNotices || interactionNotices

internal fun AppSettings.allowsInteraction(tag: String): Boolean = !interactionsMuted && when {
    tag.startsWith("like:") -> likeNotices
    tag.startsWith("follow:") -> followNotices
    else -> commentNotices
}

internal class Interaction(row: JSONObject, friends: FriendCenter) {
    val id = row.getLong("id")
    val seq = row.getLong("seq")
    val post = row.optLong("post")
    val comment = row.optLong("comment")
    val at = row.getLong("at")
    val unread = row.optBoolean("unread")
    val summary = row.optString("summary")
    val original = if (row.isNull("original")) "" else row.optString("original")
    val kind = row.getString("kind")
    private val item = row.optString("object")
    private val count = row.optInt("total")
    private val actors = row.getJSONArray("actors")
    val actor = actors.optJSONObject(0)?.let(friends::person)
    private val second = actors.optJSONObject(1)?.optString("nickname")
    val like get() = kind == "like"
    val follow get() = kind == "follow"
    val mutual = row.optBoolean("mutual")
    val tag get() = when {
        like -> "like:$post"
        follow -> "follow:$id"
        else -> "activity:$id"
    }
    val canReply get() = post > 0 && comment > 0 && (kind == "reply" || kind == "comment" || kind == "mention")

    fun title(context: Context): String {
        val name = actor?.nickname ?: context.getString(R.string.groups_deleted_user)
        val who = when {
            second == null -> name
            count > 2 -> context.getString(R.string.interaction_many, name, second, count)
            else -> context.getString(R.string.interaction_pair, name, second)
        }
        val label = when (kind) {
            "follow" -> R.string.interaction_follow
            "like" -> when (item) {
                "post" -> R.string.interaction_liked_post
                "reply" -> R.string.interaction_liked_reply
                else -> R.string.interaction_liked_comment
            }
            "reply" -> R.string.interaction_reply
            "comment" -> R.string.interaction_comment
            "mention" -> R.string.interaction_mention
            "approved" -> if (item == "post") R.string.interaction_approved_post else R.string.interaction_approved_comment
            else -> if (item == "post") R.string.interaction_removed_post else R.string.interaction_removed_comment
        }
        return context.getString(label, who)
    }
}

internal class InteractionPage(answer: JSONObject, friends: FriendCenter) {
    val revision = answer.getLong("revision")
    val next = answer.optLong("next")
    val messages = answer.getJSONArray("messages").let { array ->
        List(array.length()) { Interaction(array.getJSONObject(it), friends) }
    }
}
