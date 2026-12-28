package top.mccampfire.app.feature.friends

import androidx.compose.foundation.background
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.CardSlice
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.SlicePosition
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.main.MainTab
import top.mccampfire.app.feature.main.ScrollToTopEffect
import top.mccampfire.app.feature.settings.AccountAuthSheets
import top.mccampfire.app.feature.settings.AuthSheet
import top.mccampfire.app.feature.settings.firstAuthSheet
import top.mccampfire.app.friends.Chat
import top.mccampfire.app.friends.Conversation
import top.mccampfire.app.friends.FriendCenter
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.messageLine
import top.mccampfire.app.friends.senderName
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.glass.MenuButton
import top.mccampfire.app.ui.glass.MenuEntry
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.PlainRow
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.glass.plainSeparator
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.PopIn
import top.mccampfire.app.ui.motion.Unfold
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.fadingIn
import top.mccampfire.app.ui.motion.movingRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Tune

private const val RefreshMillis = 60_000L
private const val FilterThreshold = 10

/** How many chats at the top have their stored messages read ahead, and how long after the tab opens. */
private const val ReadyChats = 6
private const val ReadyChatsMillis = 500L
private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

/** Keeps the friend list fresh while [active] and on screen. */
@Composable
internal fun RefreshFriends(friends: FriendCenter, active: Boolean = true) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(friends, active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                friends.refresh()
                delay(RefreshMillis)
            }
        }
    }
}

/** Friends tab: requests, and the friends and groups with their latest message. */
@Composable
fun FriendsScreen(bottomPadding: Dp, active: Boolean, onNavigate: (AppRoute) -> Unit) {
    val friends = appContainer().friends
    val ui by friends.observe { it.overview }
    var sheet by rememberSaveable { mutableStateOf<AuthSheet?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<Conversation?>(null) }
    var deleting by remember { mutableStateOf<Conversation?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    RefreshFriends(friends, active)
    AccountAuthSheets(sheet = sheet, onSheetChange = { sheet = it })
    val signedIn = ui.stage == FriendsStage.Online || ui.stage == FriendsStage.Connecting

    val nearest = remember(ui) { ui.conversations.take(ReadyChats).map { it.id } }
    LaunchedEffect(active, nearest) {
        if (!active) return@LaunchedEffect
        delay(ReadyChatsMillis)
        nearest.forEach { friends.open(it) }
    }

    val listState = rememberLazyListState()
    val firstStage = remember { ui.stage }
    var changed by remember { mutableStateOf(false) }
    if (ui.stage != firstStage) changed = true
    var topRequests by remember { mutableIntStateOf(0) }
    ScrollToTopEffect(MainTab.Friends) { topRequests++ }
    val plain = isPlainStyle()
    PageFrame(
        title = stringResource(R.string.friends_title),
        list = listState,
        plain = plain,
        bottomInset = bottomPadding,
        topRequests = topRequests,
        onScrollToTop = { listState.animateScrollToItem(0) },
        actions = if (!signedIn) {
            null
        } else {
            {
                MenuButton(
                    listOf(
                        MenuEntry(stringResource(R.string.add_title), MiuixIcons.Symbol.Search.vector()) { onNavigate(AppRoute.FriendAdd) },
                        MenuEntry(stringResource(R.string.groups_new), MiuixIcons.Symbol.NewMessage.vector()) { onNavigate(AppRoute.GroupNew) },
                    ),
                ) {
                    Icon(MiuixIcons.Symbol.Add.vector(), contentDescription = stringResource(R.string.groups_add), tint = ZeroTheme.colors.content)
                }
                BarIconButton(onClick = { onNavigate(AppRoute.FriendOptions) }) {
                    Icon(MiuixIcons.Symbol.Tune.vector(), contentDescription = stringResource(R.string.friends_options), tint = ZeroTheme.colors.content)
                }
            }
        },
    ) { padding ->
        val list = remember(ui) { ui.conversations }
        val shown = if (filter.isBlank()) list else list.filter { it.name.contains(filter.trim(), ignoreCase = true) }
        val arrivals = remember(listState) { Arrivals(listState, first = shown.map { it.id }) }
        val late = rememberLate(ui.stage == FriendsStage.Connecting)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = readablePadding(padding, maxWidth)) {
                item(key = "connecting") { Reveal(late && list.isNotEmpty()) { ConnectingLine() } }
                when (ui.stage) {
                    FriendsStage.SignedOut -> item(key = "signedout") {
                        val place = movingRow().fadingIn(changed)
                        if (plain) {
                            PlainEmpty(R.drawable.ic_tab_friends, stringResource(R.string.friends_signedout), place, action = stringResource(R.string.friends_signin)) { sheet = firstAuthSheet(context) }
                        } else ListCard(place.then(BlockModifier)) {
                            ArrowPreference(
                                title = stringResource(R.string.friends_signin),
                                summary = stringResource(R.string.friends_signedout),
                                onClick = { sheet = firstAuthSheet(context) },
                            )
                        }
                    }
                    FriendsStage.Banned -> item(key = "banned") {
                        AccentBanner(stringResource(R.string.friends_banned), movingRow().fadingIn(changed).then(BlockModifier).fillMaxWidth(), danger = true)
                    }
                    else -> {
                        if (list.isEmpty() && late) {
                            item(key = "offline") { LoadFailed("network", movingRow().fadingIn(true)) { friends.retry() } }
                        } else item(key = "requests") {
                            RequestsBlock(plain, movingRow().fadingIn(changed)) {
                                ArrowPreference(
                                    title = stringResource(R.string.groups_pending),
                                    endActions = { UnreadBadge(ui.pending) },
                                    onClick = { onNavigate(AppRoute.FriendRequests) },
                                )
                            }
                        }
                        if (list.size >= FilterThreshold) {
                            item(key = "filter") {
                                InputField(
                                    value = filter,
                                    onValueChange = { filter = it },
                                    label = stringResource(R.string.friends_filter),
                                    placeholder = true,
                                    singleLine = true,
                                    modifier = movingRow().then(BlockModifier).fillMaxWidth(),
                                )
                            }
                        }
                        if (shown.isEmpty() && ui.stage == FriendsStage.Online) {
                            item(key = "empty") {
                                val place = movingRow().fadingIn(true)
                                if (plain) PlainEmpty(R.drawable.ic_tab_friends, stringResource(if (list.isEmpty()) R.string.friends_nofriends else R.string.friends_nomatch), place)
                                else AccentBanner(
                                    stringResource(if (list.isEmpty()) R.string.friends_nofriends else R.string.friends_nomatch),
                                    place.then(BlockModifier).fillMaxWidth(),
                                )
                            }
                        }
                        if (!plain) item(key = "gap") { Spacer(Modifier.padding(top = 6.dp)) }
                        itemsIndexed(shown, key = { _, row -> row.id }) { index, row ->
                            val place = movingRow().arriving(arrivals, row.id)
                            if (plain) PlainRow(
                                modifier = place.background(glassColors().plain),
                                separated = index < shown.lastIndex,
                                lineStart = PlainMargin + 60.dp,
                                onClick = { onNavigate(AppRoute.FriendChat(row.id)) },
                                onLongPress = { held = row },
                            ) {
                                ConversationRow(row, ui.chats[row.id], PlainMargin)
                            } else CardSlice(
                                position = SlicePosition.of(index, shown.size),
                                modifier = place.padding(horizontal = 12.dp).fillMaxWidth(),
                                onClick = { onNavigate(AppRoute.FriendChat(row.id)) },
                                onLongPress = { held = row },
                            ) {
                                ConversationRow(row, ui.chats[row.id])
                            }
                        }
                    }
                }
            }
        }
    }

    held?.let { row ->
        ManagedBottomSheet(onDismiss = { held = null }, title = row.name) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                val former = row.group?.former == true
                val direct = row.person?.direct == true
                ArrowPreference(
                    title = stringResource(when {
                        direct -> R.string.friends_clear
                        former -> R.string.friends_deletechat
                        row.pinned -> R.string.friends_unpin
                        else -> R.string.friends_pin
                    }),
                    onClick = {
                        close {
                            held = null
                            if (former || direct) {
                                deleting = row
                                return@close
                            }
                            scope.launch {
                                friends.pinChat(row.id, !row.pinned)?.let { code ->
                                    Toast.makeText(context, friendError(code), Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                )
            }
        }
    }

    deleting?.let { row ->
        if (row.person?.direct == true) ConfirmDialog(
            title = stringResource(R.string.friends_clear),
            message = stringResource(R.string.friends_confirm_clear, row.name),
            confirmText = stringResource(R.string.friends_clear_button),
            onDismiss = { deleting = null },
        ) {
            deleting = null
            scope.launch {
                friends.clearChat(row.id)?.let { Toast.makeText(context, friendError(it), Toast.LENGTH_SHORT).show() }
            }
        } else DeleteChatDialog(row.name, onDismiss = { deleting = null }) {
            deleting = null
            friends.deleteFormer(row.id)
        }
    }
}

/** The entry above the conversations. */
@Composable
private fun RequestsBlock(plain: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    if (plain) Box(modifier.fillMaxWidth().plainSeparator().padding(horizontal = 4.dp)) { content() } else ListCard(modifier.then(BlockModifier)) { content() }
}

/** Small line shown when connecting takes longer than a moment. */
@Composable
private fun ConnectingLine() {
    Text(
        text = stringResource(R.string.friends_connecting),
        fontSize = 12.sp,
        color = ZeroTheme.colors.contentMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun ConversationRow(row: Conversation, chat: Chat?, margin: Dp = 16.dp) {
    val context = LocalContext.current
    val person = row.person
    val group = row.group
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (person != null) PersonAvatar(person, 48.dp, presence = true)
        if (group != null) GroupAvatar(group.id, group.avatarTag, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f)) {
                    Text(
                        text = row.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = ZeroTheme.colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                    )
                    if (group?.official == true) Badge(stringResource(R.string.groups_official), Modifier.align(Alignment.CenterVertically).padding(start = 6.dp))
                    if (person?.direct == true) Badge(stringResource(R.string.profile_stranger), Modifier.align(Alignment.CenterVertically).padding(start = 6.dp), accent = false)
                    if (group?.canViewMembers == true) {
                        Text(
                            text = "(${group.size})",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = ZeroTheme.colors.content,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp).alignByBaseline(),
                        )
                    }
                }
                PopIn(row.pinned) { Badge(stringResource(R.string.friends_pinned), Modifier.padding(start = 8.dp), accent = false) }
                chat?.last?.let { last ->
                    FadingText(remember(last.id, context) { messageTime(context, last.id, full = false) }, Modifier.padding(start = 8.dp), Alignment.CenterEnd) {
                        Text(text = it, fontSize = 12.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1)
                    }
                }
            }
            val last = chat?.last
            val playing = person != null && person.online && person.activity != null
            val showStatus = group == null || group.former || group.canViewMembers
            if (showStatus) Unfold(playing || last == null) {
                val ink by animatedColor(if (playing) ZeroTheme.colors.accent else ZeroTheme.colors.contentMuted)
                val status = when {
                    person?.direct == true -> stringResource(R.string.profile_chat)
                    person != null -> statusText(person)
                    group?.former == true -> stringResource(R.string.groups_former)
                    else -> stringResource(R.string.groups_size, group?.size.toString())
                }
                FadingText(status, Modifier.padding(top = 2.dp)) { Text(text = it, fontSize = 13.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            val unread = chat?.unread ?: 0
            if (last != null) {
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    PopIn(chat.mentioned) {
                        Text(
                            text = stringResource(R.string.groups_mentioned),
                            fontSize = 13.sp,
                            color = ZeroTheme.colors.danger,
                            maxLines = 1,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                    val line = messageLine(context, last).replace('\n', ' ')
                    FadingText(if (group == null || last.mine) line else stringResource(R.string.groups_says, senderName(context, last), line), Modifier.weight(1f)) {
                        Text(text = it, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val counted = rememberLastNonNull(unread.takeIf { it > 0 })
                    PopIn(unread > 0) { counted?.let { CountBadge(it, Modifier.padding(start = 8.dp), quiet = group?.silent == true && !chat.mentioned) } }
                }
            }
        }
    }
}
