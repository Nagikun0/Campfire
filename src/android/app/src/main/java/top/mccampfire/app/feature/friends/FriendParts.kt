package top.mccampfire.app.feature.friends

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import top.mccampfire.app.CampfireApp
import top.mccampfire.app.R
import top.mccampfire.app.core.AppContainer
import top.mccampfire.app.friends.Activity
import top.mccampfire.app.friends.FriendCenter
import top.mccampfire.app.friends.FriendsUi
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.camp.CampOut
import top.mccampfire.app.ui.motion.FadeOver
import top.mccampfire.app.ui.motion.Pop
import top.mccampfire.app.ui.motion.RollingText
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.fadingIn

/** The dependency container of the app. */
@Composable
internal fun appContainer(): AppContainer = (LocalContext.current.applicationContext as CampfireApp).container

/** The part of the friend state that [pick] takes; a change of anything else goes unnoticed. */
@Composable
internal fun <T> FriendCenter.observe(vararg keys: Any?, pick: (FriendsUi) -> T): State<T> {
    val part = remember(this, *keys) { state.map(pick).distinctUntilChanged() }
    return part.collectAsStateWithLifecycle(remember(this, *keys) { pick(state.value) })
}

/** Text of an unread count. */
internal fun unreadText(count: Int): String = if (count > 99) "99+" else count.toString()

/** Pill with a number; red unless it is [quiet]. */
@Composable
internal fun CountBadge(count: Int, modifier: Modifier = Modifier, quiet: Boolean = false) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
            .background(animatedColor(if (quiet) ZeroTheme.colors.contentMuted else ZeroTheme.colors.danger).value, CircleShape)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        RollingText(unreadText(count), alignment = Alignment.Center) { text ->
            Text(
                text = text,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (quiet) ZeroTheme.colors.card else ZeroTheme.colors.onDanger,
                maxLines = 1,
            )
        }
    }
}

/** A [CountBadge] that pops in and shrinks away with the first and the last entry. */
@Composable
internal fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    val shown = rememberLastNonNull(count.takeIf { it > 0 })
    Pop(count > 0, modifier) { shown?.let { CountBadge(it) } }
}

/** Round picture of a user or group; [placeholder] is shown without one. */
@Composable
private fun RoundAvatar(id: String, tag: String, size: Dp, placeholder: Int, modifier: Modifier = Modifier) {
    val friends = appContainer().friends
    val image by remember(friends, id) { derivedStateOf { friends.avatars[id] } }
    FadeOver(image.takeIf { tag.isNotEmpty() }, modifier.size(size).clip(CircleShape)) { picture ->
        if (picture != null) {
            Image(picture, contentDescription = null, modifier = Modifier.fillMaxSize())
        } else {
            Image(painterResource(placeholder), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Avatar of a group. */
@Composable
internal fun GroupAvatar(id: String, tag: String, size: Dp, modifier: Modifier = Modifier) =
    RoundAvatar(id, tag, size, R.drawable.avatar_group, modifier)

/** Avatar of a user; [presence] adds a dot while the user is online. */
@Composable
internal fun PersonAvatar(person: Person, size: Dp, presence: Boolean = false, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(size)) {
        RoundAvatar(person.id, person.avatarTag, size, R.drawable.avatar_default)
        if (presence) Pop(person.online, Modifier.align(Alignment.BottomEnd)) {
            Box(
                Modifier
                    .size(size * 0.28f)
                    .background(ZeroTheme.colors.success, CircleShape)
                    .border(2.dp, ZeroTheme.colors.card, CircleShape),
            )
        }
    }
}

/** What a user is doing, or whether they are online. */
@Composable
internal fun statusText(person: Person): String = person.activity.takeIf { person.online }?.let { activityText(it) }
    ?: stringResource(if (person.online) R.string.friends_online else R.string.friends_offline)

@Composable
private fun activityText(activity: Activity): String? {
    val (plain, detailed) = when (activity.kind) {
        "game" -> R.string.friends_playingplain to R.string.friends_playing
        "host" -> R.string.friends_hostingplain to R.string.friends_hosting
        "guest" -> R.string.friends_inroomplain to R.string.friends_inroom
        else -> return null
    }
    return if (activity.detail.isEmpty()) stringResource(plain) else stringResource(detailed, activity.detail)
}

/** One sticker picture. */
@Composable
internal fun StickerImage(name: String, modifier: Modifier = Modifier) {
    val stickers = appContainer().stickers
    key(name) {
        val ready = remember { stickers.cached(name) }
        val image by produceState(ready) { if (value == null) value = stickers.load(name) }
        image?.let { Image(it, contentDescription = name, modifier = modifier.fadingIn(ready == null)) } ?: Box(modifier)
    }
}

/** Date formats by language, time zone and pattern. Used on the main thread. */
private object TimeFormats {
    private val known = HashMap<String, SimpleDateFormat>()

    fun format(locale: Locale, skeleton: String, millis: Long): String =
        known.getOrPut(locale.toLanguageTag() + TimeZone.getDefault().id + skeleton) {
            SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
        }.format(Date(millis))
}

/** Time of a message: the hour today, otherwise the day; [full] adds the hour to the day. */
internal fun messageTime(context: Context, millis: Long, full: Boolean): String {
    val locale = context.resources.configuration.locales[0]
    fun format(skeleton: String) = TimeFormats.format(locale, skeleton, millis)
    val time = format(if (DateFormat.is24HourFormat(context)) "Hm" else "hma")
    if (DateUtils.isToday(millis)) return time
    val day = if (DateUtils.isToday(millis + DateUtils.DAY_IN_MILLIS)) {
        context.getString(R.string.friends_yesterday)
    } else {
        val sameYear = Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)
        format(if (sameYear) "MMMd" else "yMMMd")
    }
    return if (full) "$day $time" else day
}

/** Text of an error code of the friend service. */
internal fun friendError(error: String): Int = when (error) {
    "network" -> R.string.friends_error_network
    "limited" -> R.string.friends_error_limited
    "text_blocked" -> R.string.friends_error_text_blocked
    "text_marked" -> R.string.friends_error_text_marked
    "long" -> R.string.friends_error_long
    "not_friend" -> R.string.friends_error_not_friend
    "blocked" -> R.string.friends_error_blocked
    "refused" -> R.string.friends_error_refused
    "self" -> R.string.friends_error_self
    "friend_banned" -> R.string.friends_error_friend_banned
    "friends_full" -> R.string.friends_error_friends_full
    "request_gone" -> R.string.friends_error_request_gone
    "not_found" -> R.string.friends_error_not_found
    "handle" -> R.string.friends_error_handle
    "group_name" -> R.string.friends_error_group_name
    "groups_full" -> R.string.friends_error_groups_full
    "owner_full" -> R.string.friends_error_owner_full
    "member_full" -> R.string.friends_error_member_full
    "apply_gone" -> R.string.friends_error_apply_gone
    "group_full" -> R.string.friends_error_group_full
    "invite_gone" -> R.string.friends_error_invite_gone
    "not_member" -> R.string.friends_error_not_member
    "member_gone" -> R.string.friends_error_member_gone
    "no_right" -> R.string.friends_error_no_right
    "owner_leave" -> R.string.friends_error_owner_leave
    "muted" -> R.string.friends_error_muted
    "all_muted" -> R.string.friends_error_all_muted
    "nickname", "nickname_blocked", "name_private" -> R.string.social_invalid_name
    "message_gone" -> R.string.friends_error_message_gone
    "group_busy" -> R.string.friends_error_group_busy
    "group_banned" -> R.string.friends_error_group_banned
    "avatar" -> R.string.friends_error_avatar
    else -> R.string.friends_error_unavailable
}

private const val LateMillis = 3_000L

/** Replaces a page whose content could not be loaded; [error] picks the words. */
@Composable
internal fun LoadFailed(error: String, modifier: Modifier = Modifier, message: Int = friendError(error), onRetry: () -> Unit) {
    val (title, text) = when (error) {
        "network" -> R.string.offline_title to R.string.offline_text
        "unavailable" -> R.string.service_down_title to R.string.service_down_text
        else -> R.string.load_failed_title to message
    }
    CampOut(stringResource(title), stringResource(text), modifier, onRetry)
}

/** Whether [active] has lasted longer than a moment. */
@Composable
internal fun rememberLate(active: Boolean): Boolean {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        late = false
        if (active) {
            delay(LateMillis)
            late = true
        }
    }
    return active && late
}
