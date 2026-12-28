package top.mccampfire.app.feature.forum

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconHue
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.SettingIcon
import com.zeroui.kit.components.SettingIconStyle
import com.zeroui.kit.components.Text
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.ExperienceBar
import top.mccampfire.app.ui.ItemIcon
import top.mccampfire.app.ui.ItemRowIcon
import top.mccampfire.app.ui.PixelImage
import top.mccampfire.app.ui.motion.RollingText
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.NotesFill
import top.yukonga.miuix.kmp.icon.symbol.Refresh

private val DraftsIcon = ItemRowIcon(
    SettingIcon({ MiuixIcons.Symbol.Notes.vector() }, { MiuixIcons.Symbol.NotesFill.vector() }, IconHue.Blue),
    R.drawable.item_writable_book,
)

/** Space between the edge of an icon and its drawing. */
private val IconInset = 2.5.dp

private val CardMargin = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)

/** Card with the daily check-in and the experience bar. */
@Composable
internal fun ExperienceCard(loads: Boolean) {
    val container = appContainer()
    val ui by container.friends.observe { it.account }
    val forum = container.forum
    val status by forum.points.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(ui.myId) { mutableStateOf(false) }
    var failed by remember(ui.myId) { mutableStateOf(false) }
    if (ui.communityVersion == 0 || ui.myId.isEmpty()) return
    val online = loads && ui.stage == FriendsStage.Online
    suspend fun load(claim: Boolean) {
        if (busy) return
        busy = true
        try {
            val error = forum.checkIn(claim)
            failed = error != null && !claim
            if (error != null && claim) Toast.makeText(context, forumError(error), Toast.LENGTH_SHORT).show()
        } finally {
            busy = false
        }
    }
    LaunchedEffect(ui.myId, online) {
        while (online) {
            load(false)
            delay(86_400_000L - (System.currentTimeMillis() + 28_800_000L) % 86_400_000L + 1000L)
        }
    }
    val value = status
    val next = value?.next
    val checked = value?.checked == true
    Card(CardMargin, contentPadding = PaddingValues(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    stringResource(R.string.profile_points),
                    fontSize = 15.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content,
                )
                Text(
                    if (value == null) "—" else stringResource(R.string.points_streak, value.streak),
                    Modifier.padding(top = 2.dp), fontSize = 12.sp, color = ZeroTheme.colors.contentMuted,
                )
            }
            CheckInButton(
                done = checked && !failed,
                failed = failed,
                enabled = online && !busy && (failed || value != null && !checked),
            ) { scope.launch { load(!failed) } }
        }
        val fraction = when {
            value == null -> 0f
            next == null -> 1f
            else -> ((value.points - value.start).toFloat() / (next - value.start).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        val amount = when {
            value == null -> ""
            next == null -> "${value.points}"
            else -> "${value.points}/$next"
        }
        val description = when {
            value == null -> "—"
            next == null -> stringResource(R.string.points_max, value.points)
            else -> stringResource(R.string.points_progress, value.points, next)
        }
        Spacer(Modifier.height(6.dp))
        ExperienceBar(fraction, amount, description, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            LevelMark(value?.level ?: 0)
            if (value != null && next != null) LevelMark(value.level + 1)
        }
    }
}

/** Pill that claims the experience of the day, or retries when the state did not load. */
@Composable
private fun CheckInButton(done: Boolean, failed: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = ZeroTheme.colors
    val tone = if (done) colors.contentMuted else colors.accent
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = 0.12f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (failed) Icon(MiuixIcons.Symbol.Refresh.vector(), null, Modifier.size(18.dp), tint = tone)
        else PixelImage(
            ImageBitmap.imageResource(if (done) R.drawable.checkin_empty else R.drawable.checkin_experience),
            18.dp,
        )
        val label = when {
            failed -> R.string.lobby_retry
            done -> R.string.points_checked
            else -> R.string.points_check
        }
        Text(stringResource(label), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = tone)
    }
}

/** Cards that open the saved posts and the drafts. */
@Composable
internal fun ForumShelves(loads: Boolean, onAccount: () -> Unit, onNavigate: (AppRoute) -> Unit) {
    val container = appContainer()
    val saved = container.forum.saved
    val ui by container.friends.observe { it.account }
    val drafts by container.forum.drafts.collectAsStateWithLifecycle()
    val feed by saved.feed.collectAsStateWithLifecycle()
    val star = ImageVector.vectorResource(R.drawable.ic_forum_save)
    val filledStar = ImageVector.vectorResource(R.drawable.ic_forum_saved)
    val savedIcon = remember(star, filledStar) {
        ItemRowIcon(SettingIcon({ star }, { filledStar }, IconHue.Orange), R.drawable.item_nether_star)
    }
    val online = ui.stage == FriendsStage.Online
    val signedIn = online || ui.stage == FriendsStage.Connecting
    LaunchedEffect(loads, online, ui.myId) {
        if (loads && online && !feed.loading && saved.isStale) saved.refresh()
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ShelfCard(
            savedIcon, stringResource(R.string.forum_saved), stringResource(R.string.forum_saved_sub),
            feed.total.takeIf { signedIn }, Modifier.weight(1f),
        ) { if (signedIn) onNavigate(AppRoute.ForumSaved) else onAccount() }
        ShelfCard(
            DraftsIcon, stringResource(R.string.forum_drafts), stringResource(R.string.forum_drafts_sub),
            drafts?.size.takeIf { signedIn }, Modifier.weight(1f),
        ) { if (signedIn) onNavigate(AppRoute.ForumDrafts) else onAccount() }
    }
}

/** Card with an icon, a title, a [count] when it is known, and a line under them. */
@Composable
private fun ShelfCard(icon: ItemRowIcon, title: String, summary: String, count: Int?, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        pressFeedbackType = PressFeedback.Sink,
        showIndication = true,
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ItemIcon(icon, IconInset)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title, modifier = Modifier.weight(1f).padding(end = 4.dp), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, color = ZeroTheme.colors.content, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    RollingText(count?.toString() ?: "—", alignment = Alignment.Center) {
                        Text(text = it, fontSize = 15.sp, color = ZeroTheme.colors.contentMuted)
                    }
                }
                Text(
                    text = summary, modifier = Modifier.padding(top = 3.dp), fontSize = 12.sp,
                    color = ZeroTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
