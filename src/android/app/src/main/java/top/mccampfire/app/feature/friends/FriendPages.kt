package top.mccampfire.app.feature.friends

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ListRow
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TextField
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.feature.welcome.requestBackgroundRun
import top.mccampfire.app.friends.MessageService
import top.mccampfire.app.friends.Person
import top.mccampfire.app.friends.SearchResult
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.FadingButton
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.Pop
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok

private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
private const val NoteLimit = 50

/** What friends may see, with its label. */
private val ShareChoices = listOf(
    "all" to R.string.friends_share_all,
    "online" to R.string.friends_share_online,
    "none" to R.string.friends_share_none,
)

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

/** Finds a user by account ID and sends a friend request. */
@Composable
fun FriendAddPage(pad: PaddingValues, onChat: (String) -> Unit) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var handle by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun search() {
        if (busy || handle.isBlank()) return
        keyboard?.hide()
        busy = true
        error = null
        result = null
        scope.launch {
            val found = friends.search(handle.trim())
            error = found.error
            result = found.takeIf { it.user != null }
            busy = false
        }
    }

    fun run(action: suspend (Person) -> SearchResult) {
        val user = result?.user ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val done = action(user)
            error = done.error
            if (done.error == null) result = SearchResult(user = user, relation = done.relation)
            busy = false
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize().imePadding(), contentPadding = pad) {
        item {
            Card(modifier = BlockModifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                TextField(
                    value = handle,
                    onValueChange = { handle = it.take(20) },
                    label = stringResource(R.string.friends_handlehint),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                FadingButton(
                    text = stringResource(if (busy && result == null) R.string.friends_searching else R.string.friends_search),
                    onClick = { search() },
                    enabled = !busy && handle.isNotBlank(),
                    variant = ButtonVariant.Primary,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
        item(key = "handle") {
            Reveal(ui.handle.isNotEmpty()) {
                ListCard(BlockModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.friends_myhandle, ui.handle),
                        summary = stringResource(R.string.friends_tap_copy),
                        onClick = { copyText(context, ui.handle) },
                    )
                }
            }
        }
        item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
        item(key = "found") {
            val found = rememberLastNonNull(result)
            val user = found?.user
            val relation = found?.relation
            Reveal(result != null) {
                if (user != null) Card(modifier = BlockModifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                    PersonLine(
                        user,
                        when (relation) {
                            "self" -> stringResource(R.string.friends_found_self)
                            "friend" -> stringResource(R.string.friends_found_friend)
                            "received" -> stringResource(R.string.friends_found_received)
                            "sent" -> stringResource(R.string.friends_found_sent)
                            "blocked" -> stringResource(R.string.friends_found_blocked)
                            else -> null
                        },
                    )
                    Reveal(relation == "none") {
                        TextField(
                            value = note,
                            onValueChange = { note = it.take(NoteLimit) },
                            label = stringResource(R.string.friends_notehint),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                    val label = when (relation) {
                        "none" -> R.string.friends_addbutton
                        "received" -> R.string.friends_accept
                        "friend" -> R.string.friends_chat
                        "blocked" -> R.string.friends_unblock
                        else -> null
                    }
                    val action = rememberLastNonNull(label)
                    Reveal(label != null) {
                        if (action != null) FadingButton(
                            text = stringResource(action),
                            onClick = {
                                when (relation) {
                                    "none" -> run { friends.add(it.id, note.trim()) }
                                    "received" -> run { SearchResult(error = friends.act("accept", it.id), relation = "friend") }
                                    "blocked" -> run { person ->
                                        val problem = friends.act("unblock", person.id)
                                        val known = friends.state.value.friends.any { it.id == person.id }
                                        SearchResult(error = problem, relation = if (known) "friend" else "none")
                                    }
                                    "friend" -> onChat(user.id)
                                }
                            },
                            enabled = !busy,
                            variant = ButtonVariant.Primary,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                }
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

/** Opens the system settings of the permanent notification. */
@RequiresApi(Build.VERSION_CODES.O)
private fun openServiceChannel(context: Context) {
    val page = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, MessageService.ChannelId)
    runCatching { context.startActivity(page) }
}

/** What friends may see, the chat input, notifications and the blocklist. */
@Composable
fun FriendOptionsPage(pad: PaddingValues) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val controller = LocalAppController.current
    val ui by friends.state.collectAsStateWithLifecycle()
    val notices = controller.observe { it.friendNotices }
    val realtime = controller.observe { it.friendRealtime }
    val sendButton = controller.observe { it.chatSendButton }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var exempt by remember { mutableStateOf(true) }
    var clearing by remember { mutableStateOf(false) }
    RefreshFriends(friends)
    LifecycleResumeEffect(Unit) {
        exempt = context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
        onPauseOrDispose { }
    }

    if (clearing) {
        ConfirmDialog(
            title = stringResource(R.string.friends_cleardevice),
            message = stringResource(R.string.friends_confirm_cleardevice),
            confirmText = stringResource(R.string.friends_clear_button),
            onDismiss = { clearing = false },
            onConfirm = {
                clearing = false
                scope.launch {
                    friends.clearDevice()
                    Toast.makeText(context, R.string.friends_devicecleared, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    val list = rememberLazyListState()
    val arrivals = remember(list) { Arrivals(list, first = ui.blocked.map { it.id }) }
    LazyColumn(modifier = Modifier.fillMaxSize(), state = list, contentPadding = pad) {
        item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
        item { SectionTitle(stringResource(R.string.friends_share)) }
        item {
            ListCard(BlockModifier) {
                ShareChoices.forEach { (share, label) ->
                    ListRow(
                        title = stringResource(label),
                        endActions = {
                            Pop(ui.share == share) {
                                Icon(MiuixIcons.Symbol.Ok.vector(), contentDescription = null, tint = ZeroTheme.colors.accent, modifier = Modifier.size(22.dp))
                            }
                        },
                        onClick = { if (ui.share != share) scope.launch { error = friends.setShare(share) } },
                        modifier = Modifier.semantics { selected = ui.share == share },
                    )
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.friends_sharenote),
                fontSize = 13.sp,
                color = ZeroTheme.colors.contentMuted,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
            )
        }
        item { SectionTitle(stringResource(R.string.friends_inputheader)) }
        item {
            ListCard(BlockModifier) {
                SwitchPreference(
                    title = stringResource(R.string.friends_sendbutton),
                    summary = stringResource(R.string.friends_sendbutton_sub),
                    checked = sendButton,
                    onCheckedChange = controller::setChatSendButton,
                )
            }
        }
        item { SectionTitle(stringResource(R.string.friends_noticeheader)) }
        item {
            ListCard(BlockModifier) {
                SwitchPreference(
                    title = stringResource(R.string.friends_noticeoption),
                    checked = notices,
                    onCheckedChange = controller::setFriendNotices,
                )
                SwitchPreference(
                    title = stringResource(R.string.friends_background),
                    summary = stringResource(R.string.friends_background_sub),
                    checked = realtime,
                    onCheckedChange = controller::setFriendRealtime,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Reveal(realtime) {
                    ArrowPreference(
                        title = stringResource(R.string.friends_hide),
                        summary = stringResource(R.string.friends_hide_sub),
                        onClick = { openServiceChannel(context) },
                    )
                }
                Reveal((realtime || notices) && !exempt) {
                    ArrowPreference(
                        title = stringResource(R.string.friends_battery),
                        summary = stringResource(R.string.friends_battery_sub),
                        onClick = { requestBackgroundRun(context) },
                    )
                }
            }
        }
        item(key = "checknote") {
            Reveal(notices && !realtime) {
                Text(
                    text = stringResource(R.string.friends_checknote),
                    fontSize = 13.sp,
                    color = ZeroTheme.colors.contentMuted,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                )
            }
        }
        if (ui.myId.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.friends_history)) }
            item {
                ListCard(BlockModifier) {
                    ArrowPreference(title = stringResource(R.string.friends_cleardevice), onClick = { clearing = true })
                }
            }
        }
        item { SectionTitle(stringResource(R.string.friends_blocklist)) }
        item(key = "noblocked") { RevealBanner(if (ui.blocked.isEmpty()) stringResource(R.string.friends_noblocked) else null, BlockModifier.fillMaxWidth(), danger = false) }
        items(ui.blocked, key = { it.id }) { person ->
            Card(modifier = movingRow().arriving(arrivals, person.id).then(BlockModifier).fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonLine(person, null, Modifier.weight(1f))
                    TextButton(
                        text = stringResource(R.string.friends_unblock),
                        onClick = { scope.launch { error = friends.act("unblock", person.id) } },
                    )
                }
            }
        }
    }
}
