package top.mccampfire.app.feature.friends

import android.widget.Toast
import top.mccampfire.app.navigation.AppRoute
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.BackButton
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.Scaffold
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TopAppBar
import com.zeroui.kit.glass.BlurredTopBar
import com.zeroui.kit.glass.FloatingPanel
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.glass.PanelMaterial
import com.zeroui.kit.glass.panelSource
import com.zeroui.kit.glass.rememberPanelBackdrop
import com.zeroui.kit.glass.rememberTopBarBackdrop
import com.zeroui.kit.glass.topBarBlurSource
import com.zeroui.kit.glass.topBarColor
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.delayedFadeIn
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.LocalTopBarStyle
import com.zeroui.kit.theme.TopBarStyle
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.theme.isMaterial
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.friends.BlockedWords
import top.mccampfire.app.friends.Chat
import top.mccampfire.app.friends.ChatMessage
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Mentions
import top.mccampfire.app.friends.Person
import top.mccampfire.app.friends.SendState
import top.mccampfire.app.friends.Stickers
import top.mccampfire.app.friends.roomTitle
import top.mccampfire.app.friends.senderName
import top.mccampfire.app.ui.glass.BarBackButton
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.GlassScroll
import top.mccampfire.app.ui.glass.GlassTopBar
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.rememberPageBackdrop
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.PopIn
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.Unfold
import top.mccampfire.app.ui.motion.afterEntrance
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.movingRow
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.app.ui.motion.rememberSliding
import top.mccampfire.app.ui.motion.sinking
import top.mccampfire.app.friends.MessageReply
import top.mccampfire.app.ui.wavyUnderline
import top.mccampfire.core.link.LinkRole
import top.mccampfire.core.link.LinkStage
import top.mccampfire.core.link.RoomCode
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Share

private const val MessageLimit = 500
private const val RoomNameLimit = 40
private const val GapMillis = 5 * 60_000L

/** Height of the input bar with one line. */
private val BarHeight = 52.dp
private val SendSize = 38.dp

/** Longest wait for a keyboard to start coming up, and for it to arrive. */
private const val KeyboardStartMillis = 250L
private const val KeyboardMillis = 700L

private enum class ChatAction(val label: Int, val confirm: Int, val button: Int) {
    Clear(R.string.friends_clear, R.string.friends_confirm_clear, R.string.friends_clear_button),
    Block(R.string.friends_block, R.string.friends_confirm_block, R.string.friends_block_button),
    Remove(R.string.friends_remove, R.string.friends_confirm_remove, R.string.friends_remove_button),
}

/** Chat with one friend or in one group. */
@Composable
fun ChatPage(peer: String, onBack: () -> Unit, onInfo: () -> Unit, onRoom: () -> Unit, onNavigate: (AppRoute) -> Unit) {
    val context = LocalContext.current
    val container = appContainer()
    val friends = container.friends
    val ui by friends.observe(peer) { it.only(peer) }
    val listed = ui.friends.firstOrNull { it.id == peer } ?: ui.direct.firstOrNull { it.id == peer }
    var remembered by remember(peer) { mutableStateOf(listed) }
    if (listed != null && listed != remembered) remembered = listed
    val person = listed ?: remembered
    val group = ui.group(peer) ?: ui.formerGroup(peer)
    val former = group?.former == true
    LaunchedEffect(peer, ui.stage, ui.communityVersion) {
        if (ui.stage == FriendsStage.Online && ui.communityVersion > 0 && group == null && person == null) {
            friends.profile(peer) { remembered = it.person.copy(direct = it.relation != "friend") }
        }
    }
    val members = ui.members[peer].orEmpty()
    val room by container.link.state.collectAsStateWithLifecycle()
    val hosted = room.code.takeIf { group != null && !former && !group.isSilenced && room.stage == LinkStage.Ready && room.role == LinkRole.Host }
    var sharing by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf<RoomCode?>(null) }
    var draft by rememberSaveable(peer, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val chat = afterEntrance(ui.chats[peer] ?: Chat())
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<ChatAction?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val backdrop = rememberTopBarBackdrop()
    val glass = rememberPanelBackdrop()
    val sendButton = LocalAppController.current.observe { it.chatSendButton }
    val mutedAlone = group != null && rememberMuted(group.mutedUntil)
    val muted = former || mutedAlone || group?.isSilenced == true
    var reporting by remember(peer) { mutableStateOf<Long?>(null) }
    var showOnline by remember(peer, ui.myId) { mutableStateOf(false) }
    var onlineCount by remember(peer, ui.myId, ui.stage, former) { mutableStateOf<Int?>(null) }
    var onlinePeople by remember(peer, ui.myId, ui.stage, former, showOnline) { mutableStateOf<List<Person>?>(null) }
    var onlineFailed by remember(peer, ui.myId, showOnline) { mutableStateOf(false) }
    if (group != null && !former && ui.stage == FriendsStage.Online) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle, peer, ui.myId, ui.share, showOnline) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    while (true) {
                        val status = friends.onlineMembers(peer, showOnline)
                        onlineCount = status?.first
                        onlineFailed = status == null
                        onlinePeople = status?.second
                        delay(30_000)
                    }
                } finally {
                    onlinePeople = null
                    onlineCount = null
                }
            }
        }
        if (showOnline) ManagedBottomSheet(onDismiss = { showOnline = false }, title = stringResource(R.string.groups_online_members)) {
            val online = onlinePeople
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(bottom = 18.dp)) {
                when {
                    onlineFailed -> item { Text(stringResource(friendError("network")), Modifier.padding(18.dp)) }
                    online == null -> item { Text(stringResource(R.string.friends_connecting), Modifier.padding(18.dp)) }
                    online.isEmpty() -> item { Text(stringResource(R.string.groups_online_count, 0), Modifier.padding(18.dp)) }
                    else -> items(online, key = { it.id }) { member ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            PersonAvatar(member, 32.dp)
                            Text(member.nickname, Modifier.padding(start = 12.dp), color = ZeroTheme.colors.content)
                        }
                    }
                }
            }
        }
    }
    val onlineLine: @Composable () -> Unit = {
        onlineCount?.let { count ->
            Row(
                Modifier.fillMaxWidth().clickable { showOnline = true }
                    .padding(start = if (isMaterial()) 56.dp else 0.dp, bottom = 6.dp, top = 2.dp),
                horizontalArrangement = if (isMaterial()) Arrangement.Start else Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(if (count > 0) ZeroTheme.colors.accent else ZeroTheme.colors.contentMuted, CircleShape))
                Text(stringResource(R.string.groups_online_count, count), Modifier.padding(start = 5.dp), fontSize = 12.sp, color = ZeroTheme.colors.contentMuted)
            }
        }
    }
    var target by remember { mutableStateOf<MessageTarget?>(null) }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    val panel = panelOpen && !muted
    var barHeight by remember { mutableIntStateOf(0) }
    val typing = remember { mutableStateOf(false) }
    val below = rememberRoomBelow(panel, typing)

    BackHandler(enabled = panel) { panelOpen = false }

    var replying by remember(peer) { mutableStateOf<MessageReply?>(null) }
    var noticeHeight by remember(peer) { mutableIntStateOf(0) }
    fun send() {
        val text = draft.text.trim()
        if (text.isEmpty()) return
        friends.send(peer, text, reply = replying)
        replying = null
        draft = TextFieldValue()
    }

    LifecycleResumeEffect(peer) {
        friends.setViewing(peer)
        onPauseOrDispose { friends.endViewing(peer) }
    }
    RefreshFriends(friends)
    LaunchedEffect(peer, ui.myId, chat.opened) { if (!chat.opened) friends.open(peer) }
    LaunchedEffect(peer, ui.stage, chat.loaded) {
        if (ui.stage != FriendsStage.Online) return@LaunchedEffect
        if (!chat.loaded) error = friends.load(peer) else if (error == "network") error = null
    }
    val connecting = rememberLate(ui.stage == FriendsStage.Connecting)

    if (group != null) LaunchedEffect(peer, ui.stage, group.role) { friends.loadMembers(peer) }

    fun enter(code: RoomCode) {
        container.link.join(code)
        onRoom()
    }

    fun join(message: ChatMessage) {
        val code = RoomCode.find(message.extra) ?: return
        when {
            !room.isActive -> enter(code)
            room.code == code -> onRoom()
            else -> switching = code
        }
    }

    val onJoin by rememberUpdatedState(::join)
    val isGroup = group != null
    val myself = Person(ui.myId, stringResource(R.string.friends_me))
    var selected by remember(peer) { mutableStateOf<Person?>(null) }
    val profiles = isGroup && ui.communityVersion > 0
    if (group != null && profiles) GroupDialogs(
        group, selected, { selected = null }, onNavigate,
        toast = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
        run = { action -> scope.launch { error = action() } },
    )
    val rows = remember(peer, isGroup, group?.canViewMembers, person, members, context, ui.myId, profiles) {
        val mention: (String) -> Unit = { name -> draft = draft.inserted("@$name ") }
        MessageRows(
            stickers = container.stickers,
            names = members.associate { it.person.id to it.person.nickname },
            sender = { message ->
                if (isGroup) members.firstOrNull { it.person.id == message.by }?.person ?: Person(message.by, senderName(context, message)) else person
            },
            onAgain = { friends.send(peer, it.text, it) },
            onProfile = if (profiles) ({ selected = it }) else null,
            self = if (profiles) members.firstOrNull { it.person.id == ui.myId }?.person ?: myself else null,
            onMention = mention.takeIf { group?.canViewMembers == true },
            showSender = isGroup && !former,
            onJoin = { onJoin(it) },
            myId = ui.myId,
            onReact = { message, name -> scope.launch { friends.react(peer, message.id, name)?.let { error = it } } },
            onMenu = { message, bounds -> target = MessageTarget(message, bounds) },
        )
    }

    val glassStyle = isGlassStyle()
    val layer = rememberPageBackdrop(ZeroTheme.colors.page)
    val covered = remember { GlassScroll(Float.MAX_VALUE) }
    val title = group?.chatTitle ?: person?.nickname.orEmpty()
    val actions: @Composable RowScope.() -> Unit = {
        PopIn(hosted != null) {
            BarIconButton(onClick = { sharing = true }) {
                Icon(
                    MiuixIcons.Symbol.Share.vector(),
                    contentDescription = stringResource(R.string.groups_shareroom),
                    tint = ZeroTheme.colors.content,
                )
            }
        }
        BarIconButton(onClick = { if (group != null && !former) onInfo() else menu = true }) {
            Icon(MiuixIcons.Symbol.More.vector(), contentDescription = stringResource(if (group != null && !former) R.string.groups_info else R.string.friends_more), tint = ZeroTheme.colors.content)
        }
    }

    Scaffold(
        topBar = {
            if (glassStyle) GlassTopBar(
                title = title,
                scroll = covered,
                backdrop = layer,
                subtitle = when {
                    connecting -> stringResource(R.string.friends_connecting)
                    person?.direct == true -> stringResource(R.string.profile_stranger)
                    person != null -> statusText(person)
                    else -> ""
                },
                leading = { BarBackButton(onBack) },
                actions = actions,
                bottom = {
                    onlineLine()
                    Reveal(group?.official == true) {
                        Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) { Badge(stringResource(R.string.groups_official)) }
                    }
                },
            ) else BlurredTopBar(backdrop, null) {
                CompositionLocalProvider(LocalTopBarStyle provides TopBarStyle.Compact) {
                    val status = when {
                        connecting -> stringResource(R.string.friends_connecting)
                        person?.direct == true -> stringResource(R.string.profile_stranger)
                        person != null -> statusText(person)
                        else -> ""
                    }
                    Column {
                        TopAppBar(
                            title = title,
                            subtitle = status,
                            color = topBarColor(backdrop),
                            backdrop = backdrop,
                            navigationIcon = { BackButton(onBack) },
                            actions = actions,
                        )
                        onlineLine()
                        Reveal(group?.official == true) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(topBarColor(backdrop))
                                    .padding(start = if (isMaterial()) 56.dp else 0.dp, bottom = 6.dp),
                                contentAlignment = if (isMaterial()) Alignment.CenterStart else Alignment.Center,
                            ) {
                                Badge(stringResource(R.string.groups_official))
                            }
                        }
                        val line = rememberLastNonNull(status.takeIf { it.isNotEmpty() })
                        Reveal(isMaterial() && status.isNotEmpty()) {
                            FadingText(
                                text = line.orEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ZeroTheme.colors.page)
                                    .padding(start = 56.dp, end = 16.dp, bottom = 8.dp),
                            ) { Text(text = it, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted) }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().then(if (glassStyle) Modifier.layerBackdrop(layer) else Modifier.topBarBlurSource(backdrop)).panelSource(glass).background(ZeroTheme.colors.page)) {
                    MessageList(
                        chat = chat,
                        online = ui.stage == FriendsStage.Online,
                        rows = rows,
                        topPadding = padding.calculateTopPadding(),
                        bannerHeight = with(LocalDensity.current) { noticeHeight.toDp() },
                        bottomPadding = with(LocalDensity.current) { barHeight.toDp() },
                        onOlder = { friends.load(peer, older = true) },
                    )
                }
                Column(Modifier.fillMaxWidth().padding(top = padding.calculateTopPadding()).onSizeChanged { noticeHeight = it.height }) {
                    if (group != null && !former) NoticeStrip(ui.myId, group, glass) { onNavigate(AppRoute.GroupNotice(peer)) }
                    RevealBanner(error?.let { stringResource(friendError(it)) }, Modifier.padding(12.dp).fillMaxWidth())
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    if (group != null) {
                        MentionList(glass, draft, if (muted || group?.canViewMembers != true) emptyList() else members.map { it.person }.filter { it.id != ui.myId }) { draft = it }
                    }
                    ChatBar(
                        backdrop = glass,
                        closed = group != null && muted,
                        modifier = Modifier.onSizeChanged { barHeight = it.height }.above(below).padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { closed ->
                        if (closed) {
                            MutedNote(
                                when {
                                    former -> stringResource(R.string.groups_former)
                                    mutedAlone -> stringResource(R.string.groups_muteduntil, messageTime(LocalContext.current, group?.mutedUntil ?: 0, full = true))
                                    else -> stringResource(R.string.groups_allmuted)
                                },
                            )
                        } else {
                            Column {
                                val lastReply = rememberLastNonNull(replying)
                                Reveal(replying != null) { lastReply?.let { ReplyStrip(it) { replying = null } } }
                                ChatInput(
                                    stickers = container.stickers,
                                    draft = draft,
                                    panel = panel,
                                    sendButton = sendButton,
                                    onDraftChange = { draft = it },
                                    onPanelChange = { panelOpen = it },
                                    onFocus = {
                                        typing.value = it
                                        if (it) panelOpen = false
                                    },
                                    onSend = ::send,
                                )
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().clipToBounds().filling(below)) {
                if (below.showsPanel) StickerPanel(
                    stickers = container.stickers,
                    canDelete = draft.text.isNotEmpty(),
                    canSend = draft.text.isNotBlank(),
                    onPick = { name -> draft = draft.inserted("[$name]") },
                    onDelete = { draft = draft.backspaced(container.stickers::exists) },
                    onSend = ::send,
                )
            }
        }
    }

    target?.let { chosen ->
        val message = chat.messages.firstOrNull { it.mine == chosen.message.mine && it.key == chosen.message.key }
        if (message == null) {
            LaunchedEffect(chosen) { target = null }
        } else {
            MessageMenu(
                target = remember(chosen, message) { MessageTarget(message, chosen.bounds) },
                backdrop = glass,
                stickers = container.stickers,
                myId = ui.myId,
                canReact = message.state == SendState.Sent && !mutedAlone && !former,
                personOf = { id -> members.firstOrNull { it.person.id == id }?.person ?: person?.takeIf { it.id == id } ?: myself.takeIf { id == ui.myId } },
                onReact = { name -> rows.onReact(message, name) },
                onReply = if (group != null && !muted && message.state == SendState.Sent) ({
                    replying = MessageReply(message.id, message.by, rows.names[message.by] ?: message.name, message.text.replace('\n', ' ').take(100))
                }) else null,
                onReport = if (!message.mine && !former && message.state == SendState.Sent) ({ reporting = message.id }) else null,
                onCopy = if (message.isRoom) null else ({ copyText(context, message.text) }),
                onDismiss = { target = null },
            )
        }
    }
    reporting?.let { id ->
        ReportDialog(
            title = stringResource(R.string.groups_message_report),
            message = stringResource(R.string.groups_message_evidence),
            onDismiss = { reporting = null },
        ) { reason, note ->
            reporting = null
            scope.launch {
                error = friends.reportMessage(peer, isGroup, id, reason, note)
                if (error == null) Toast.makeText(context, R.string.groups_reported, Toast.LENGTH_SHORT).show()
            }
        }
    }
    if (menu && former) {
        ManagedBottomSheet(onDismiss = { menu = false }, title = group?.name) {
            Column(Modifier.padding(bottom = 24.dp)) {
                ArrowPreference(
                    title = stringResource(R.string.friends_deletechat),
                    onClick = {
                        close {
                            menu = false
                            deleting = true
                        }
                    },
                )
            }
        }
    }
    if (deleting && former) {
        DeleteChatDialog(group?.name.orEmpty(), onDismiss = { deleting = false }) {
            deleting = false
            friends.deleteFormer(peer)
        }
    }
    if (menu && !former) {
        ManagedBottomSheet(onDismiss = { menu = false }, title = person?.nickname) {
            Column(Modifier.padding(bottom = 24.dp)) {
                val pinned = person?.pinned == true
                if (person?.direct != true) ArrowPreference(
                    title = stringResource(if (pinned) R.string.friends_unpin else R.string.friends_pin),
                    onClick = {
                        close {
                            menu = false
                            scope.launch { error = friends.pinChat(peer, !pinned) }
                        }
                    },
                )
                ChatAction.entries.forEach { action ->
                    if (person?.direct == true && action == ChatAction.Remove) return@forEach
                    ArrowPreference(
                        title = stringResource(action.label),
                        onClick = {
                            close {
                                menu = false
                                asking = action
                            }
                        },
                    )
                }
            }
        }
    }
    asking?.let { action ->
        ConfirmDialog(
            title = stringResource(action.label),
            message = stringResource(action.confirm, person?.nickname.orEmpty()),
            confirmText = stringResource(action.button),
            onDismiss = { asking = null },
            onConfirm = {
                asking = null
                scope.launch {
                    error = when (action) {
                        ChatAction.Clear -> friends.clearChat(peer)
                        ChatAction.Block -> friends.act("block", peer)
                        ChatAction.Remove -> friends.act("remove", peer)
                    }
                    if (error == null && action != ChatAction.Clear) onBack()
                }
            },
        )
    }
    if (sharing && hosted != null) {
        ConfirmDialog(
            title = stringResource(R.string.groups_shareroom),
            message = stringResource(R.string.groups_confirm_room, group?.name.orEmpty()),
            confirmText = stringResource(R.string.friends_send),
            onDismiss = { sharing = false },
            onConfirm = {
                sharing = false
                friends.send(peer, room.room?.name.orEmpty().trim().take(RoomNameLimit), room = hosted)
            },
        )
    }
    switching?.let { code ->
        ConfirmDialog(
            title = stringResource(R.string.groups_switch),
            message = stringResource(if (room.role == LinkRole.Host) R.string.groups_switch_close else R.string.groups_switch_leave),
            confirmText = stringResource(R.string.groups_switch_button),
            onDismiss = { switching = null },
            onConfirm = {
                switching = null
                enter(code)
            },
        )
    }
}

/** Asks before the chat of a group the user is no longer in is deleted. */
@Composable
internal fun DeleteChatDialog(name: String, onDismiss: () -> Unit, onDelete: () -> Unit) = ConfirmDialog(
    title = stringResource(R.string.friends_deletechat),
    message = stringResource(R.string.friends_confirm_deletechat, name),
    confirmText = stringResource(R.string.friends_deletechat_button),
    onDismiss = onDismiss,
    onConfirm = onDelete,
)

/** Whether a mute until [end] is still running. */
@Composable
private fun rememberMuted(end: Long): Boolean {
    var muted by remember(end) { mutableStateOf(end > System.currentTimeMillis()) }
    LaunchedEffect(end) {
        delay((end - System.currentTimeMillis()).coerceAtLeast(0))
        muted = false
    }
    return muted
}

/** The text with [added] in place of the selection. */
private fun TextFieldValue.inserted(added: String): TextFieldValue {
    val start = selection.min
    if (text.length + added.length > MessageLimit) return this
    return TextFieldValue(text.replaceRange(start, selection.max, added), TextRange(start + added.length))
}

/** Members that fit the name typed after an @ sign. */
@Composable
internal fun MentionList(backdrop: PanelBackdrop, draft: TextFieldValue, people: List<Person>, side: Dp = 12.dp, onPick: (TextFieldValue) -> Unit) {
    val cursor = draft.selection.start
    val typed = if (draft.selection.collapsed) Mentions.typed(draft.text, cursor) else null
    val found = remember(typed, people) { if (typed == null) emptyList() else people.filter { it.nickname.contains(typed, ignoreCase = true) } }
    val shown = rememberLastNonNull(found.takeIf { it.isNotEmpty() })
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        visible = found.isNotEmpty(),
        enter = if (still) EnterTransition.None else fadeIn(tween(160)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 5 },
        exit = if (still) ExitTransition.None else fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 8 },
        label = "mentions",
    ) {
        FloatingPanel(backdrop, Modifier.padding(horizontal = side).padding(top = 16.dp).frostedShadow(backdrop, 20.dp).fillMaxWidth(), cornerRadius = 20.dp) {
            LazyColumn(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(ZeroTheme.colors.card.copy(alpha = 0.6f))
                    .animateContentSize(if (still) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), Alignment.TopStart)
                    .heightIn(max = 224.dp),
            ) {
                items(shown.orEmpty(), key = { it.id }) { person ->
                    Row(
                        modifier = movingRow()
                            .fillMaxWidth()
                            .clickable(enabled = typed != null) {
                                onPick(draft.copy(selection = TextRange(cursor - typed.orEmpty().length - 1, cursor)).inserted("@${person.nickname} "))
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PersonAvatar(person, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(text = person.nickname, fontSize = 15.sp, color = ZeroTheme.colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private const val NewMessages = 3
private const val NewMillis = 700L

private val ChatMessage.rowKey: String get() = (if (mine) "m" else "o") + key

/** Knows which messages have only just come in at the end of a chat. */
private class Incoming {
    private var newest: String? = null
    private var ready = false
    private val since = HashMap<String, Long>()

    /** Takes in the [messages], newest first; [loaded] is true once the chat is complete. */
    fun follow(messages: List<ChatMessage>, loaded: Boolean) {
        val before = newest
        val added = if (before == null) messages.size else messages.indexOfFirst { it.rowKey == before }
        if ((before != null || ready) && added in 1..NewMessages) {
            val now = System.currentTimeMillis()
            messages.take(added).forEach { since[it.rowKey] = now }
        }
        newest = messages.firstOrNull()?.rowKey
        ready = loaded
    }

    fun isNew(message: ChatMessage): Boolean = since[message.rowKey]?.let { System.currentTimeMillis() - it < NewMillis } == true
}

/** Lets a [fresh] message grow out of the lower corner on its side. */
@Composable
private fun Modifier.comingIn(fresh: Boolean, mine: Boolean): Modifier {
    val still = LocalReducedMotion.current
    val grows = remember { fresh && !still }
    if (!grows) return this
    val right = mine == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    val level = remember { Animatable(0f) }
    LaunchedEffect(level) { level.animateTo(1f, spring(0.74f, 340f)) }
    return graphicsLayer {
        val scale = 0.7f + 0.3f * level.value
        scaleX = scale
        scaleY = scale
        alpha = (level.value * 1.8f).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(if (right) 1f else 0f, 1f)
    }
}

/** What the rows of a chat need to show and do. */
private class MessageRows(
    val stickers: Stickers,
    val names: Map<String, String>,
    val sender: (ChatMessage) -> Person?,
    val onAgain: (ChatMessage) -> Unit,
    /** Mentions a member by name; null in a chat with a friend. */
    val onMention: ((String) -> Unit)?,
    val showSender: Boolean,
    val onProfile: ((Person) -> Unit)?,
    val self: Person?,
    val onJoin: (ChatMessage) -> Unit,
    val myId: String,
    val onReact: (ChatMessage, String) -> Unit,
    /** Opens the menu of a message drawn at the given place. */
    val onMenu: (ChatMessage, Rect) -> Unit,
)

@Composable
private fun MessageList(
    chat: Chat,
    online: Boolean,
    rows: MessageRows,
    topPadding: Dp,
    bannerHeight: Dp,
    bottomPadding: Dp,
    onOlder: suspend () -> String?,
) {
    val state = rememberLazyListState()
    val messages = remember(chat.messages) { chat.messages.asReversed() }
    val newest = messages.firstOrNull()
    val tracker = remember { Incoming() }
    val incoming = remember(messages, chat.loaded) { tracker.apply { follow(messages, chat.loaded) } }
    val sliding = rememberSliding(remember(messages) { messages.map { it.rowKey } })
    val still = LocalReducedMotion.current
    val shown = animateFloatAsState(if (messages.isEmpty()) 0f else 1f, if (still) snap() else tween(220), label = "messages")
    var placed by remember { mutableStateOf(messages.isNotEmpty()) }
    LaunchedEffect(newest?.key) {
        when {
            newest == null -> Unit
            !placed -> {
                placed = true
                state.scrollToItem(0)
            }
            newest.mine || state.firstVisibleItemIndex <= 2 -> state.animateScrollToItem(0)
        }
    }
    val older = chat.stored || chat.more && online && chat.loaded
    var jump by remember { mutableStateOf<Long?>(null) }
    var flash by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(jump, older, messages.size) {
        val id = jump ?: return@LaunchedEffect
        val index = messages.indexOfFirst { it.id == id }
        if (index >= 0) {
            state.scrollToItem(index)
            flash = id
            jump = null
        } else if (!older || onOlder() != null) jump = null
    }
    LaunchedEffect(flash) { if (flash != null) { delay(650); flash = null } }
    LaunchedEffect(state, older, messages.size) {
        if (!older) return@LaunchedEffect
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= messages.size - 4 }
            .distinctUntilChanged()
            .collect { if (it) onOlder() }
    }
    LazyColumn(
        state = state,
        reverseLayout = true,
        modifier = Modifier.fillMaxSize().padding(top = if (bannerHeight > 0.dp) topPadding + bannerHeight else 0.dp).graphicsLayer { alpha = shown.value },
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = if (bannerHeight > 0.dp) 8.dp else topPadding + 8.dp, bottom = bottomPadding),
    ) {
        itemsIndexed(messages, key = { _, message -> message.rowKey }) { index, message ->
            val previous = messages.getOrNull(index + 1)
            val fresh = remember { incoming.isNew(message) }
            Column(
                modifier = movingRow(sliding).fillMaxWidth().comingIn(fresh, message.mine).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (previous == null || message.id - previous.id > GapMillis) TimeLabel(message.id)
                if (message.isNote) NoteRow(message) else MessageRow(message, rows, message.id == flash) { jump = it }
            }
        }
        if (older || messages.isEmpty() && !chat.loaded && (online || !chat.opened || chat.last != null)) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.delayedFadeIn()) }
            }
        }
    }
}

@Composable
private fun TimeLabel(millis: Long) {
    val context = LocalContext.current
    Text(
        text = remember(millis, context) { messageTime(context, millis, full = true) },
        fontSize = 12.sp,
        color = ZeroTheme.colors.contentMuted,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

/** A line about the group itself. */
@Composable
private fun NoteRow(message: ChatMessage) {
    val label = when (message.type) {
        "create" -> R.string.groups_note_create
        "join" -> R.string.groups_note_join
        "leave" -> R.string.groups_note_leave
        "remove" -> R.string.groups_note_remove
        "rename" -> R.string.groups_note_rename
        "owner" -> R.string.groups_note_owner
        "muteall" -> R.string.groups_note_muteall
        "unmuteall" -> R.string.groups_note_unmuteall
        else -> null
    }
    Text(
        text = if (label == null) message.text else stringResource(label, senderName(LocalContext.current, message), message.text),
        fontSize = 12.sp,
        color = ZeroTheme.colors.contentMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

/** A shared room with the button to join it. */
@Composable
private fun RoomCard(message: ChatMessage, modifier: Modifier, onJoin: () -> Unit) {
    Card(modifier = modifier.width(230.dp), contentPadding = PaddingValues(14.dp)) {
        Text(text = stringResource(R.string.groups_room), fontSize = 12.sp, color = ZeroTheme.colors.contentMuted)
        Text(
            text = roomTitle(LocalContext.current, message),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = ZeroTheme.colors.content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (!message.mine && remember(message.extra) { RoomCode.find(message.extra) } != null) {
            TextButton(
                text = stringResource(R.string.groups_joinroom),
                onClick = onJoin,
                variant = ButtonVariant.Primary,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
    }
}

/** Keeps where a message is drawn. */
private class PlaceHolder {
    var coordinates: LayoutCoordinates? = null
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(message: ChatMessage, rows: MessageRows, flash: Boolean, jump: (Long) -> Unit) {
    val stickers = rows.stickers
    val person = if (message.mine) null else rows.sender(message)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val parts = remember(message.text) { stickers.split(message.text) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start,
    ) {
        if (person != null) {
            val mention = if (rows.onMention == null && rows.onProfile == null) Modifier else Modifier.clip(CircleShape).combinedClickable(
                onLongClickLabel = "@" + person.nickname,
                onLongClick = rows.onMention?.let { mention ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        mention(person.nickname)
                    }
                },
                onClick = { rows.onProfile?.invoke(person) },
            )
            PersonAvatar(person, 36.dp, modifier = mention)
            Spacer(Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f, fill = false), horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start) {
            if (person != null && rows.showSender) {
                Text(
                    text = person.nickname,
                    fontSize = 12.sp,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 240.dp).padding(bottom = 3.dp),
                )
            }
            val place = remember { PlaceHolder() }
            val menu = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                place.coordinates?.takeIf { it.isAttached }?.let { rows.onMenu(message, it.boundsInRoot()) }
            }
            val press = Modifier.onGloballyPositioned { place.coordinates = it }.combinedClickable(
                interactionSource = null,
                indication = null,
                onLongClickLabel = stringResource(R.string.friends_reactions),
                onLongClick = { menu() },
                onDoubleClick = if (message.state == SendState.Sent) ({ rows.onReact(message, DefaultReaction) }) else null,
                onClick = {},
            )
            val solid by animateFloatAsState(if (message.state == SendState.Sending) 0.6f else 1f, if (LocalReducedMotion.current) snap() else tween(200), label = "sent")
            val highlight by animatedColor(if (flash) ZeroTheme.colors.accent.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
            val faded = Modifier.graphicsLayer { alpha = solid }.background(highlight, CircleShape)
            val single = parts.singleOrNull()?.sticker
            if (message.isRoom) {
                RoomCard(message, faded.then(press)) { rows.onJoin(message) }
            } else if (single != null && message.reply == null) {
                StickerImage(single, faded.then(press).size(80.dp))
            } else {
                val shape = RoundedCornerShape(
                    topStart = if (message.mine) 18.dp else 4.dp,
                    topEnd = if (message.mine) 4.dp else 18.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp,
                )
                val accent = ZeroTheme.colors.accent
                val text = remember(parts, rows.names, accent, message.mine) {
                    buildAnnotatedString {
                        parts.forEach { part ->
                            if (part.sticker != null) appendInlineContent(part.sticker, "[" + part.sticker + "]") else append(part.text)
                        }
                        if (!message.mine && message.text.any { it in "@＠" }) {
                            val value = message.text
                            for (name in rows.names.values) {
                                if (name.isBlank()) continue
                                var at = value.indexOf(name, 1)
                                while (at > 0) {
                                    val end = at + name.length
                                    val next = value.getOrNull(end)
                                    if (value[at - 1] in "@＠" && (next == null || next.isWhitespace() || next == '[')) {
                                        addStyle(androidx.compose.ui.text.SpanStyle(color = accent), at - 1, end)
                                    }
                                    at = value.indexOf(name, at + 1)
                                }
                            }
                        }
                    }
                }
                val inline = remember(parts) {
                    parts.mapNotNull { it.sticker }.distinct().associateWith { name ->
                        InlineTextContent(Placeholder(1.5.em, 1.5.em, PlaceholderVerticalAlign.TextCenter)) {
                            StickerImage(name, Modifier.fillMaxSize().padding(1.dp))
                        }
                    }
                }
                val marked = remember(message.text, message.blocked) { BlockedWords.find(message.text, message.blocked) }
                var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                val filled = message.mine && marked.isEmpty()
                val base = if (filled) accent else ZeroTheme.colors.card
                val fill by animatedColor(if (flash) androidx.compose.ui.graphics.lerp(base, if (filled) ZeroTheme.colors.onAccent else accent, 0.28f) else base)
                Column(Modifier.graphicsLayer { alpha = solid }.widthIn(max = 280.dp).clip(shape).background(fill)
                    .then(press).padding(horizontal = 14.dp, vertical = 9.dp)) {
                    message.reply?.let { reply ->
                        Quoted(reply, filled, rows.names[reply.by] ?: reply.name) { jump(reply.id) }
                    }
                    BasicText(
                        text = text, inlineContent = inline, onTextLayout = { layout = it },
                        style = TextStyle(color = if (filled) ZeroTheme.colors.onAccent else ZeroTheme.colors.content,
                            fontSize = 16.sp, lineHeight = 23.sp),
                        modifier = Modifier.wavyUnderline(marked) { layout },
                    )
                }
            }
            val reactions = rememberLastNonNull(message.reactions.takeIf { it.isNotEmpty() })
            Unfold(message.reactions.isNotEmpty()) {
                ReactionRow(message.reactions.ifEmpty { reactions.orEmpty() }, rows.myId, message.mine, onReact = { rows.onReact(message, it) }, onMenu = { menu() })
            }
            val failure = rememberLastNonNull(message.error)
            Unfold(message.state == SendState.Failed) {
                Row(Modifier.widthIn(max = 280.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(friendError(if (message.blocked.isNotEmpty()) "text_marked" else failure.orEmpty())),
                        fontSize = 12.sp,
                        color = ZeroTheme.colors.danger,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (message.blocked.isEmpty()) {
                        Text(
                            text = stringResource(R.string.friends_again),
                            fontSize = 12.sp,
                            color = ZeroTheme.colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { rows.onAgain(message) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        if (message.mine && rows.self != null) {
            Spacer(Modifier.width(8.dp))
            PersonAvatar(rows.self, 36.dp, modifier = Modifier.clip(CircleShape).clickable { rows.onProfile?.invoke(rows.self) })
        }
    }
}

/** Room below the chat for the keyboard or the sticker panel, whichever is taller at the moment. */
@Stable
private class RoomBelow(private val keyboard: WindowInsets, private val navigation: WindowInsets) {
    /** How far the panel is open, from 0 to 1. */
    val level = Animatable(0f)
    val showsPanel by derivedStateOf { level.value > 0f }

    fun panelHeight(density: Density): Int = with(density) { StickerPanelHeight.roundToPx() } + navigation.getBottom(density)

    fun height(density: Density): Int = maxOf(keyboard.getBottom(density), (panelHeight(density) * level.value).roundToInt())

    /** What the navigation bar covers above this room. */
    fun navigation(density: Density): Int = (navigation.getBottom(density) - height(density)).coerceAtLeast(0)
}

/** Opens and closes the room of the sticker [panel]. A keyboard on its way up takes the place of the panel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberRoomBelow(panel: Boolean, typing: State<Boolean>): RoomBelow {
    val keyboard = WindowInsets.ime
    val coming = WindowInsets.imeAnimationTarget
    val navigation = WindowInsets.navigationBars
    val density = LocalDensity.current
    val still = LocalReducedMotion.current
    val room = remember(keyboard, navigation) { RoomBelow(keyboard, navigation) }
    LaunchedEffect(room, panel) {
        val full = room.panelHeight(density)
        val motion: AnimationSpec<Float> = if (still) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)
        if (panel) {
            val covered = (keyboard.getBottom(density) / full.toFloat()).coerceAtMost(1f)
            if (covered > room.level.value) room.level.snapTo(covered)
            room.level.animateTo(1f, motion)
        } else if (room.level.value > 0f) {
            if (typing.value) {
                val target = withTimeoutOrNull(KeyboardStartMillis) { snapshotFlow { coming.getBottom(density) }.first { it > 0 } }
                if (target != null) withTimeoutOrNull(KeyboardMillis) { snapshotFlow { keyboard.getBottom(density) }.first { it >= minOf(full, target) } }
            }
            if (keyboard.getBottom(density) >= full) room.level.snapTo(0f) else room.level.animateTo(0f, motion)
        }
    }
    return room
}

/** Takes the height of [room]; the content keeps the height of the open panel and moves with the upper edge. */
private fun Modifier.filling(room: RoomBelow): Modifier = layout { measurable, constraints ->
    val full = room.panelHeight(this)
    val content = measurable.measure(constraints.copy(minHeight = full, maxHeight = full))
    layout(content.width, room.height(this)) { content.place(0, 0) }
}

/** Keeps the element clear of the navigation bar as long as [room] does not. */
private fun Modifier.above(room: RoomBelow): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    layout(content.width, content.height + room.navigation(this)) { content.place(0, 0) }
}

/** Edge that sets a solid bar apart from the messages; none on glass. */
@Composable
private fun Modifier.barEdge(backdrop: PanelBackdrop): Modifier =
    if (backdrop.material != PanelMaterial.Solid) this else border(1.dp, ZeroTheme.colors.content.copy(alpha = 0.08f), RoundedCornerShape(BarHeight / 2))

/** Soft shadow under a frosted panel; the other materials draw their own. */
@Composable
internal fun Modifier.frostedShadow(backdrop: PanelBackdrop, cornerRadius: Dp): Modifier {
    if (backdrop.material != PanelMaterial.Frosted) return this
    val color = Color.Black.copy(alpha = if (ZeroTheme.isDark) 0.45f else 0.12f)
    return shadow(16.dp, RoundedCornerShape(cornerRadius), ambientColor = color, spotColor = color)
}

/** Floating bar below the messages. It stays in place while its content changes with [closed]. */
@Composable
private fun ChatBar(backdrop: PanelBackdrop, closed: Boolean, modifier: Modifier = Modifier, content: @Composable (Boolean) -> Unit) {
    FloatingPanel(backdrop, modifier.frostedShadow(backdrop, BarHeight / 2).fillMaxWidth(), cornerRadius = BarHeight / 2) {
        Swap(closed, Modifier.fillMaxWidth().barEdge(backdrop).clip(RoundedCornerShape(BarHeight / 2)), Alignment.BottomCenter, content = content)
    }
}

/** Shown in place of the input; [text] tells why the user cannot write. */
@Composable
private fun MutedNote(text: String) {
    Box(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(horizontal = 20.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        FadingText(text, alignment = Alignment.Center) {
            Text(text = it, fontSize = 15.sp, color = ZeroTheme.colors.contentMuted, textAlign = TextAlign.Center)
        }
    }
}

/** Input field, sticker button and, with [sendButton], a send button. */
@Composable
private fun ChatInput(
    stickers: Stickers,
    draft: TextFieldValue,
    panel: Boolean,
    sendButton: Boolean,
    onDraftChange: (TextFieldValue) -> Unit,
    onPanelChange: (Boolean) -> Unit,
    onFocus: (Boolean) -> Unit,
    onSend: () -> Unit,
) {
    val still = LocalReducedMotion.current
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    Row(
        modifier = Modifier
            .animateContentSize(if (still) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), Alignment.BottomStart)
            .pointerInput(Unit) { detectTapGestures { field.requestFocus() } }
            .heightIn(min = BarHeight)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        StickerField(
            stickers = stickers,
            value = draft,
            onValueChange = { next ->
                if (next.text.length <= MessageLimit) onDraftChange(removeSticker(draft, next, stickers::exists))
            },
            hint = stringResource(R.string.friends_inputhint),
            enterSends = !sendButton,
            onSend = onSend,
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterVertically)
                .padding(start = 20.dp, top = 12.dp, bottom = 12.dp)
                .focusRequester(field)
                .onFocusChanged { onFocus(it.isFocused) },
        )
        IconButton(
            onClick = {
                if (!panel) focus.clearFocus()
                onPanelChange(!panel)
            },
            minHeight = BarHeight,
            minWidth = 46.dp,
        ) {
            Icon(
                painterResource(R.drawable.ic_sticker),
                contentDescription = stringResource(R.string.friends_stickers),
                tint = animatedColor(if (panel) ZeroTheme.colors.accent else ZeroTheme.colors.content).value,
                modifier = Modifier.size(26.dp).popping(panel),
            )
        }
        PopIn(sendButton && !panel) { SendArrow(enabled = draft.text.isNotBlank(), onSend = onSend) }
    }
}

/** Round send button with an arrow. */
@Composable
private fun SendArrow(enabled: Boolean, onSend: () -> Unit) {
    val colors = ZeroTheme.colors
    val source = remember { MutableInteractionSource() }
    val fill by animatedColor(if (enabled) colors.accent else colors.content.copy(alpha = 0.1f))
    Box(
        modifier = Modifier
            .padding(start = 2.dp, end = 2.dp, bottom = (BarHeight - SendSize) / 2)
            .size(SendSize)
            .sinking(source)
            .popping(enabled)
            .clip(CircleShape)
            .background(fill)
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onSend),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_arrow_up),
            contentDescription = stringResource(R.string.friends_send),
            tint = animatedColor(if (enabled) colors.onAccent else colors.contentMuted).value,
            modifier = Modifier.size(22.dp),
        )
    }
}
