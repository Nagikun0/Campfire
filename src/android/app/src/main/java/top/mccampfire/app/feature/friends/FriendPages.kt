package top.mccampfire.app.feature.friends

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.FadingButton
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow

private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
internal const val NoteLimit = 50

/** Copies [text] and confirms it. */
internal fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Campfire", text))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, R.string.friends_copied, Toast.LENGTH_SHORT).show()
}

/** Avatar, nickname and one line of detail. */
@Composable
internal fun PersonLine(person: Person, detail: String?, modifier: Modifier = Modifier) =
    NameLine(person.nickname, detail, modifier) { PersonAvatar(person, 44.dp) }

/** A picture, a name and one line of detail. */
@Composable
private fun NameLine(name: String, detail: String?, modifier: Modifier = Modifier, avatar: @Composable () -> Unit) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        avatar()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = ZeroTheme.colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val line = rememberLastNonNull(detail?.takeIf { it.isNotEmpty() })
            Reveal(!detail.isNullOrEmpty()) {
                FadingText(line.orEmpty(), Modifier.padding(top = 2.dp)) { Text(text = it, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted) }
            }
        }
    }
}

/** Friend requests and group invites waiting for an answer. */
@Composable
fun FriendRequestsPage(pad: PaddingValues) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    RefreshFriends(friends)

    fun run(action: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = action()
            busy = false
        }
    }

    // The list stays at its top while entries come and go.
    val list = rememberLazyListState()
    DisposableEffect(ui.joinRequests, ui.invites, ui.requests) {
        if (!list.canScrollBackward) list.requestScrollToItem(0)
        onDispose { }
    }

    val arrivals = remember(list) {
        val rows = ui.joinRequests.map { it.id } + ui.invites.map { it.id } + ui.requests.map { it.id }
        val headings = buildList {
            if (ui.pending == 0) add("none")
            if (ui.joinRequests.isNotEmpty()) add("joins")
            if (ui.invites.isNotEmpty()) add("invites")
            if (ui.requests.isNotEmpty()) add("friends")
        }
        Arrivals(list, first = rows + headings)
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), state = list, contentPadding = pad) {
        item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
        if (ui.pending == 0) {
            item(key = "none") { AccentBanner(stringResource(R.string.friends_norequests), movingRow().arriving(arrivals, "none").then(BlockModifier).fillMaxWidth()) }
        }
        if (ui.joinRequests.isNotEmpty()) item(key = "joins") { SectionTitle(stringResource(R.string.groups_joinrequests), movingRow().arriving(arrivals, "joins")) }
        items(ui.joinRequests, key = { it.id }) { request ->
            Card(modifier = movingRow().arriving(arrivals, request.id).then(BlockModifier).fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                PersonLine(request.person, stringResource(R.string.groups_joinrequest, request.groupName))
                AnswerButtons(
                    accept = R.string.friends_accept,
                    enabled = !busy,
                    onDecline = { run { friends.groupAct("refuse", request.group, "user" to request.person.id) } },
                    onAccept = { run { friends.groupAct("approve", request.group, "user" to request.person.id) } },
                )
            }
        }
        if (ui.invites.isNotEmpty()) item(key = "invites") { SectionTitle(stringResource(R.string.groups_invites), movingRow().arriving(arrivals, "invites")) }
        items(ui.invites, key = { it.id }) { invite ->
            Card(modifier = movingRow().arriving(arrivals, invite.id).then(BlockModifier).fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                NameLine(
                    invite.name,
                    stringResource(R.string.groups_invitefrom, invite.sender) + " · " +
                        stringResource(R.string.groups_size, invite.size.toString()),
                ) { GroupAvatar(invite.id, invite.avatarTag, 44.dp) }
                AnswerButtons(
                    accept = R.string.groups_join,
                    enabled = !busy,
                    onDecline = { run { friends.groupAct("decline", invite.id) } },
                    onAccept = { run { friends.groupAct("accept", invite.id) } },
                )
            }
        }
        if (ui.requests.isNotEmpty()) item(key = "friends") { SectionTitle(stringResource(R.string.friends_requests), movingRow().arriving(arrivals, "friends")) }
        items(ui.requests, key = { it.id }) { person ->
            Card(modifier = movingRow().arriving(arrivals, person.id).then(BlockModifier).fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                PersonLine(person, person.note)
                AnswerButtons(
                    accept = R.string.friends_accept,
                    enabled = !busy,
                    onDecline = { run { friends.act("decline", person.id) } },
                    onAccept = { run { friends.act("accept", person.id) } },
                )
            }
        }
    }
}

/** Buttons that turn a request or an invite down, or accept it. */
@Composable
private fun AnswerButtons(accept: Int, enabled: Boolean, onDecline: () -> Unit, onAccept: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FadingButton(
            text = stringResource(R.string.friends_decline),
            onClick = onDecline,
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        FadingButton(
            text = stringResource(accept),
            onClick = onAccept,
            enabled = enabled,
            variant = ButtonVariant.Primary,
            modifier = Modifier.weight(1f),
        )
    }
}
