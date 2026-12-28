package top.mccampfire.app.feature.friends

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ListRow
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.forum.Busy
import top.mccampfire.app.feature.forum.forumError
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Group
import top.mccampfire.app.friends.Person
import top.mccampfire.app.friends.SearchResult
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.motion.FadingButton
import top.mccampfire.app.ui.motion.RevealBanner
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search

private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
private const val QueryLimit = 20
private const val OpenMillis = 420L

/** Whether [text] is written like a group number; account IDs start with a letter. */
internal fun isGroupNumber(text: String): Boolean = text.isNotEmpty() && text.length <= 16 && text[0] != '0' && text.all { it in '0'..'9' }

/** Finds users by account ID and groups by number with one field. */
@Composable
fun FriendAddPage(onBack: () -> Unit, onChat: (String) -> Unit) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val field = remember { FocusRequester() }
    var text by rememberSaveable { mutableStateOf("") }
    var searched by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf<SearchResult?>(null) }
    var group by remember { mutableStateOf<Pair<Group, Boolean>?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    val query = text.trim()
    val byNumber = ui.communityVersion > 0 && isGroupNumber(query)
    val online = ui.stage == FriendsStage.Online

    LaunchedEffect(Unit) {
        delay(OpenMillis)
        if (text.isEmpty()) field.requestFocus()
    }

    fun search() {
        if (busy || query.isEmpty()) return
        keyboard?.hide()
        busy = true
        error = null
        person = null
        group = null
        searched = query
        scope.launch {
            if (byNumber) {
                val problem = friends.searchGroup(query) { found, inside -> group = found to inside }
                error = problem?.let { if (it == "not_found" || it == "group_closed") R.string.groups_not_found else forumError(it) }
            } else {
                val found = friends.search(query)
                person = found.takeIf { it.user != null }
                error = found.error?.let(::friendError)
            }
            busy = false
        }
    }

    fun act(user: Person, action: suspend () -> SearchResult) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val done = action()
            error = done.error?.let(::friendError)
            if (done.error == null) person = SearchResult(user = user, relation = done.relation)
            busy = false
        }
    }

    PageFrame(
        title = stringResource(R.string.add_title),
        onBack = onBack,
        bottom = {
            InputField(
                value = text,
                onValueChange = {
                    if (it.trim() != query) {
                        person = null
                        group = null
                        error = null
                        searched = ""
                    }
                    text = it.take(QueryLimit)
                },
                label = stringResource(R.string.add_hint),
                placeholder = true,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                leadingIcon = { Icon(MiuixIcons.Symbol.Search.vector(), null, tint = ZeroTheme.colors.contentMuted, modifier = Modifier.padding(horizontal = 2.dp).size(20.dp)) },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 10.dp).focusRequester(field),
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize().imePadding(), contentPadding = readablePadding(padding, maxWidth)) {
                item(key = "search") {
                    val offered = rememberLastNonNull(query.takeIf { it.isNotEmpty() && it != searched })
                    Reveal(query.isNotEmpty() && query != searched) {
                        ListCard(BlockModifier) {
                            ListRow(
                                title = stringResource(if (byNumber) R.string.add_search_group else R.string.add_search_user, offered.orEmpty()),
                                startAction = { Icon(MiuixIcons.Symbol.Search.vector(), null, tint = ZeroTheme.colors.accent, modifier = Modifier.padding(end = 12.dp).size(20.dp)) },
                                enabled = online && !busy,
                                onClick = { search() },
                            )
                        }
                    }
                }
                item(key = "error") { RevealBanner(error?.let { stringResource(it) }, BlockModifier.fillMaxWidth()) }
                item(key = "busy") { Reveal(busy && person == null && group == null) { Busy() } }
                item(key = "person") {
                    val kept = rememberLastNonNull(person)
                    val user = kept?.user
                    Reveal(person != null) {
                        if (user != null) PersonResult(user, kept.relation, note, { note = it.take(NoteLimit) }, enabled = online && !busy) {
                            when (kept.relation) {
                                "none" -> act(user) { friends.add(user.id, note.trim()) }
                                "received" -> act(user) { SearchResult(error = friends.act("accept", user.id), relation = "friend") }
                                "blocked" -> act(user) {
                                    val problem = friends.act("unblock", user.id)
                                    SearchResult(error = problem, relation = if (friends.state.value.friends.any { it.id == user.id }) "friend" else "none")
                                }
                                "friend" -> onChat(user.id)
                            }
                        }
                    }
                }
                item(key = "group") {
                    val kept = rememberLastNonNull(group)
                    Reveal(group != null) {
                        if (kept != null) {
                            val found = ui.group(kept.first.id) ?: kept.first
                            val inside = kept.second || ui.group(found.id) != null
                            val applied = !inside && found.id in ui.applied
                            ResultCard(
                                name = found.name,
                                detail = stringResource(R.string.groups_number) + " " + kept.first.number + " · " + stringResource(R.string.groups_size, found.size.toString()),
                                picture = { GroupAvatar(found.id, found.avatarTag, 76.dp) },
                                button = stringResource(
                                    when {
                                        inside -> R.string.groups_enter
                                        applied -> R.string.forum_group_applied
                                        found.approval -> R.string.forum_group_apply
                                        else -> R.string.groups_join
                                    },
                                ),
                                enabled = online && !busy && !applied,
                                onClick = {
                                    if (inside) onChat(found.id) else {
                                        busy = true
                                        error = null
                                        scope.launch {
                                            val problem = friends.groupAct("join", found.id, "number" to kept.first.number)
                                            val gone = problem == "group_closed" || problem == "not_found"
                                            if (gone) group = null
                                            error = problem?.let { if (gone) R.string.groups_not_found else forumError(it) }
                                            busy = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                item(key = "own") {
                    Reveal(ui.handle.isNotEmpty() && query.isEmpty()) {
                        ListCard(BlockModifier) {
                            ArrowPreference(
                                title = stringResource(R.string.friends_myhandle, ui.handle),
                                summary = stringResource(R.string.friends_tap_copy),
                                onClick = { copyText(context, ui.handle) },
                            )
                        }
                        Text(
                            text = stringResource(R.string.add_note),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = ZeroTheme.colors.contentMuted,
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonResult(user: Person, relation: String, note: String, onNote: (String) -> Unit, enabled: Boolean, onClick: () -> Unit) {
    ResultCard(
        name = user.nickname,
        detail = when (relation) {
            "self" -> stringResource(R.string.friends_found_self)
            "friend" -> stringResource(R.string.friends_found_friend)
            "received" -> stringResource(R.string.friends_found_received)
            "sent" -> stringResource(R.string.friends_found_sent)
            "blocked" -> stringResource(R.string.friends_found_blocked)
            else -> null
        },
        picture = { PersonAvatar(user, 76.dp) },
        button = when (relation) {
            "none" -> R.string.friends_addbutton
            "received" -> R.string.friends_accept
            "friend" -> R.string.friends_chat
            "blocked" -> R.string.friends_unblock
            else -> null
        }?.let { stringResource(it) },
        enabled = enabled,
        onClick = onClick,
    ) {
        Reveal(relation == "none") {
            InputField(
                value = note,
                onValueChange = onNote,
                label = stringResource(R.string.friends_notehint),
                placeholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
    }
}

/** A found user or group with the button for the next step. */
@Composable
private fun ResultCard(
    name: String,
    detail: String?,
    picture: @Composable () -> Unit,
    button: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Card(modifier = BlockModifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 20.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            picture()
            Text(
                text = name,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                color = ZeroTheme.colors.content,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp),
            )
            val line = rememberLastNonNull(detail)
            Reveal(detail != null) { Text(line.orEmpty(), fontSize = 14.sp, color = ZeroTheme.colors.contentMuted, modifier = Modifier.padding(top = 3.dp)) }
            extra()
            val label = rememberLastNonNull(button)
            Reveal(button != null) {
                Row { FadingButton(label.orEmpty(), onClick, Modifier.fillMaxWidth().padding(top = 16.dp), enabled = enabled, variant = ButtonVariant.Primary) }
            }
        }
    }
}
