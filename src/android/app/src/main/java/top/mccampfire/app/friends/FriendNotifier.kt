package top.mccampfire.app.friends

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.edit
import java.util.UUID
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import top.mccampfire.app.MainActivity
import top.mccampfire.app.R
import top.mccampfire.app.data.LocaleHelper
import top.mccampfire.app.data.SettingsRepository

/** A group message in one line, without its sender. */
internal fun messageLine(context: Context, message: ChatMessage): String =
    if (message.isRoom) context.getString(R.string.groups_roomline, roomTitle(context, message)) else message.text

/** Nickname of a group message's sender; deleted accounts share one name. */
internal fun senderName(context: Context, message: ChatMessage): String =
    message.name.ifEmpty { context.getString(R.string.groups_deleted_user) }

/** Name of a shared room. */
internal fun roomTitle(context: Context, message: ChatMessage): String =
    message.text.ifEmpty { context.getString(R.string.groups_roomof, senderName(context, message)) }

/** Shows messages, requests and group invites as notifications. */
class FriendNotifier(private val context: Context, private val settings: SettingsRepository) {
    private val manager = NotificationManagerCompat.from(context)
    private class Line(val text: String, val time: Long, val sender: Person)

    private val pending = mutableMapOf<String, MutableList<Line>>()
    private val waiting = mutableMapOf<String, MutableList<String>>()

    private fun text(): Context = LocaleHelper.wrap(context, settings.settings.value.language)

    private fun open(target: String, request: String = target): PendingIntent = PendingIntent.getActivity(
        context,
        request.hashCode(),
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(ExtraTarget, target),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun builder(target: String) = NotificationCompat.Builder(context, ChannelId)
        .setSmallIcon(R.drawable.ic_stat_campfire)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setDefaults(NotificationCompat.DEFAULT_ALL)
        .setAutoCancel(true)
        .setContentIntent(open(target))

    /** Announces a message; unread ones of the same friend share a notification. */
    fun message(peer: String, nickname: String, avatar: Bitmap?, message: ChatMessage) {
        if (!settings.settings.value.friendNotices) return
        show(peer, conversation(peer, Line(message.text, message.id, sender(peer, nickname, avatar))))
    }

    /** Announces a group message; unread ones of the same group share a notification. */
    fun groupMessage(group: String, name: String, avatar: Bitmap?, senderAvatar: Bitmap?, message: ChatMessage, mentioned: Boolean) {
        if (!settings.settings.value.friendNotices) return
        val text = text()
        val line = messageLine(text, message)
        val shown = if (mentioned) "[" + text.getString(R.string.groups_mentioned) + "] " + line else line
        show(
            group,
            conversation(group, Line(shown, message.id, sender(message.by, senderName(text, message), senderAvatar)), name).setLargeIcon(avatar),
        )
    }

    private fun sender(id: String, nickname: String, avatar: Bitmap?): Person = Person.Builder()
        .setName(nickname.ifEmpty { "Campfire" })
        .setKey(id)
        .apply { if (avatar != null) setIcon(IconCompat.createWithBitmap(avatar)) }
        .build()

    private fun conversation(target: String, line: Line, group: String? = null): NotificationCompat.Builder {
        val recent = pending.getOrPut(target) { mutableListOf() }
        recent += line
        if (recent.size > MaxLines) recent.removeAt(0)
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Campfire").build())
        if (group != null) style.setConversationTitle(group).setGroupConversation(true)
        recent.forEach { style.addMessage(it.text, it.time, it.sender) }
        return builder(target)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setStyle(style)
            .setWhen(line.time)
            .setShowWhen(true)
    }

    /** Announces a friend request. */
    fun request(nickname: String) {
        if (!settings.settings.value.friendNotices) return
        val text = text()
        waiting(TargetRequests, text.getString(R.string.friends_requests), text.getString(R.string.friends_notice_request, nickname))
    }

    /** Announces an invite to a group. */
    fun invite(nickname: String, group: String) {
        if (!settings.settings.value.friendNotices) return
        val text = text()
        waiting(TagInvites, text.getString(R.string.groups_invites), text.getString(R.string.groups_notice_invite, nickname, group))
    }

    /** Announces a request to join a group the user manages. */
    fun joinRequest(nickname: String, group: String) {
        if (!settings.settings.value.friendNotices) return
        val text = text()
        waiting(TagJoins, text.getString(R.string.groups_joinrequests), text.getString(R.string.groups_notice_joinrequest, nickname, group))
    }

    /** Announces that a request of the user was accepted. */
    fun groupJoined(group: String, name: String) = groupEnded(group, name, R.string.groups_notice_joined)

    /** Shows the items of one kind that wait for an answer, one per line. */
    private fun waiting(tag: String, title: String, line: String) {
        val lines = waiting.getOrPut(tag) { mutableListOf() }
        lines.remove(line)
        lines += line
        if (lines.size > MaxLines) lines.removeAt(0)
        val style = NotificationCompat.InboxStyle()
        lines.asReversed().forEach { style.addLine(it) }
        show(
            tag,
            builder(TargetRequests)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setContentTitle(title)
                .setContentText(line)
                .setStyle(style),
        )
    }

    /** Announces that the user is no longer in a group; [message] takes its name. */
    fun groupEnded(group: String, name: String, message: Int) {
        if (!settings.settings.value.friendNotices) return
        val text = text()
        show(
            "ended:$group",
            builder(TargetFriends)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setContentTitle(text.getString(R.string.friends_title))
                .setContentText(text.getString(message, name)),
        )
    }

    /** Announces a new friend. */
    fun accepted(peer: String, nickname: String) {
        if (!settings.settings.value.friendNotices) return
        val text = text()
        show(
            peer,
            builder(peer)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setContentTitle(text.getString(R.string.friends_title))
                .setContentText(text.getString(R.string.friends_notice_accepted, nickname)),
        )
    }

    /** Removes the notification of a chat, or of the requests. */
    fun cancel(target: String) {
        pending.remove(target)
        manager.cancel(target, NotificationId)
        if (target != TargetRequests) return
        waiting.clear()
        manager.cancel(TagInvites, NotificationId)
        manager.cancel(TagJoins, NotificationId)
    }

    /** Removes every notification of the account. */
    fun cancelAll() {
        pending.clear()
        waiting.clear()
        context.getSystemService(NotificationManager::class.java)?.activeNotifications
            ?.filter { it.id == NotificationId }
            ?.forEach { manager.cancel(it.tag, NotificationId) }
    }

    @SuppressLint("MissingPermission")
    private fun show(tag: String, notification: NotificationCompat.Builder) {
        if (manager.areNotificationsEnabled()) manager.notify(tag, NotificationId, notification.build())
    }

    private val tapId by lazy {
        val prefs = context.getSharedPreferences("friends", Context.MODE_PRIVATE)
        prefs.getString("interactionTap", null) ?: UUID.randomUUID().toString().also { prefs.edit { putString("interactionTap", it) } }
    }

    internal fun tap(target: String, user: String): List<Long>? {
        val parts = target.split('/')
        if (parts.size != 7 || parts[1] != user || parts.last() != tapId) return null
        return parts.subList(2, 6).map { it.toLongOrNull() ?: return null }
    }

    internal fun activeInteractions(): Map<String, Long> =
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.id == NotificationId && it.notification.group == InteractionGroup && it.tag != InteractionGroup }
            .associate { it.tag to it.notification.extras.getLong("interactionSeq") }

    internal fun trimInteractions(tags: Collection<String>) {
        tags.forEach { manager.cancel(it, NotificationId) }
        if (activeInteractions().keys.minus(tags.toSet()).size < 2) manager.cancel(InteractionGroup, NotificationId)
    }

    internal fun interaction(user: String, row: Interaction, avatar: Bitmap?, silent: Boolean) {
        val target = "interaction/$user/${row.id}/${row.seq}/${row.post}/${row.comment}/$tapId"
        val channel = when {
            row.follow -> FollowsChannel
            row.like -> LikesChannel
            else -> CommentsChannel
        }
        val localized = text()
        val notice = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_campfire)
            .setLargeIcon(avatar)
            .setContentTitle(row.title(localized))
            .setContentText(if (row.follow && row.mutual) localized.getString(R.string.mutual_follow) else row.summary)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setContentIntent(open(target, row.tag))
            .setAutoCancel(true)
            .setWhen(row.at)
            .setGroup(InteractionGroup)
            .setOnlyAlertOnce(row.like)
            .setPriority(if (row.like) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
        if (row.like || silent) notice.setSilent(true) else notice.setDefaults(NotificationCompat.DEFAULT_ALL)
        notice.extras.putLong("interactionSeq", row.seq)
        show(row.tag, notice)
    }

    internal fun groupInteractions() {
        show(InteractionGroup, NotificationCompat.Builder(context, CommentsChannel)
            .setSmallIcon(R.drawable.ic_stat_campfire)
            .setContentTitle(text().getString(R.string.interactions))
            .setContentIntent(open(TargetInteractions)).setAutoCancel(true)
            .setGroup(InteractionGroup).setGroupSummary(true).setSilent(true))
    }

    companion object {
        /** Extra of the launch intent: the id of a friend or group, [TargetRequests] or [TargetFriends]. */
        const val ExtraTarget = "friends.target"
        const val TargetRequests = "requests"
        const val TargetFriends = "friends"
        const val TargetInteractions = "interactions"
        private const val CommentsChannel = "interactions.comments"
        private const val LikesChannel = "interactions.likes"
        private const val FollowsChannel = "interactions.follows"
        private const val InteractionGroup = "community.interactions"
        private const val TagInvites = "invites"
        private const val TagJoins = "joins"
        private const val ChannelId = "messages"
        private const val NotificationId = 2001
        private const val MaxLines = 6

        /** Creates the notification channel of messages and requests. */
        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val channel = NotificationChannel(ChannelId, context.getString(R.string.friends_channel), NotificationManager.IMPORTANCE_HIGH)
            channel.description = context.getString(R.string.friends_channel_sub)
            channel.enableVibration(true)
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
            val comments = NotificationChannel(CommentsChannel, context.getString(R.string.interaction_comments), NotificationManager.IMPORTANCE_HIGH)
            comments.enableVibration(true)
            val likes = NotificationChannel(LikesChannel, context.getString(R.string.interaction_likes), NotificationManager.IMPORTANCE_LOW)
            likes.setSound(null, null)
            likes.enableVibration(false)
            val follows = NotificationChannel(FollowsChannel, context.getString(R.string.interaction_follows), NotificationManager.IMPORTANCE_DEFAULT)
            context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(comments, likes, follows))
        }
    }
}
