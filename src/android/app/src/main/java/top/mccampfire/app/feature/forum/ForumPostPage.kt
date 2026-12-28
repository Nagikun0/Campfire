package top.mccampfire.app.feature.forum

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import top.mccampfire.app.feature.friends.MentionList
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.friends.ForumCenter
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.ReadableContentWidth
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.glass.FloatingPanel
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.glass.PanelMaterial
import com.zeroui.kit.glass.panelSource
import com.zeroui.kit.glass.rememberPanelBackdrop
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.delayedFadeIn
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.ChoiceDialog
import top.mccampfire.app.feature.friends.PersonAvatar
import top.mccampfire.app.feature.friends.ReportDialog
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.frostedShadow
import top.mccampfire.app.feature.friends.messageTime
import top.mccampfire.app.friends.BlockedWords
import top.mccampfire.app.friends.ForumComment
import top.mccampfire.app.friends.ForumItem
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.ForumReplies
import top.mccampfire.app.friends.ForumThread
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Mentions
import top.mccampfire.app.friends.Person
import top.mccampfire.app.friends.RichText
import top.mccampfire.app.friends.canManage
import top.mccampfire.app.friends.isForumStaff
import top.mccampfire.app.friends.limited
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.PlainRow
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.RevealRows
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.Unfold
import top.mccampfire.app.ui.motion.afterEntrance
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow
import top.mccampfire.app.ui.motion.rememberSliding
import top.mccampfire.app.ui.motion.sinking
import top.mccampfire.app.ui.wavyUnderline
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More

private enum class ItemAction { Edit, Pin, Lock, Move, Approve, Remove, Ban, Delete, Report, Block }

/** One post with its comments. */
@Composable
fun ForumPostPage(id: Long, onBack: () -> Unit, onOpenChat: (String) -> Unit, onOpenPost: (Long) -> Unit, onOpenProfile: (String) -> Unit, onEdit: () -> Unit, targetId: Long = 0, answering: Boolean = false) {
    val container = appContainer()
    val forum = container.forum
    val boards by forum.boards.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val reduced = LocalReducedMotion.current
    val glass = rememberPanelBackdrop()
    var barHeight by remember { mutableIntStateOf(0) }
    val ui by container.friends.observe { it.account }
    val opened by forum.thread.collectAsStateWithLifecycle()
    val thread = afterEntrance(opened?.takeIf { it.id == id } ?: forum.previousThread(id) ?: remember(id) { ForumThread(id, loading = true, preview = forum.listed(id)) })
    val post = thread.post
    val card = post ?: thread.preview
    val online = ui.stage == FriendsStage.Online
    var draft by rememberSaveable(id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var reply by remember(id) { mutableStateOf<ForumComment?>(null) }
    var sent by remember(id) { mutableStateOf<Long?>(null) }
    var fresh by remember(id) { mutableStateOf<Long?>(null) }
    val arrivals = remember(id) { Arrivals(listState, if (card == null) emptyList() else listOf("post")) }
    val sliding = rememberSliding(thread.floors.map { it.id })
    var busy by remember { mutableStateOf(false) }
    var joining by remember(id) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var blocked by remember(id) { mutableStateOf(emptyList<String>()) }
    val marked = remember(blocked, draft.text) { BlockedWords.find(draft.text, blocked) }
    var menu by remember { mutableStateOf<ForumItem?>(null) }
    var asking by remember { mutableStateOf<Pair<ItemAction, ForumItem>?>(null) }
    val personSaver = remember {
        listSaver<Person?, Any>(
            save = { if (it == null) emptyList() else listOf(it.id, it.nickname, it.avatarTag, it.role, it.level) },
            restore = { Person(it[0] as String, it[1] as String, it[2] as String, role = it[3] as Int, level = it[4] as Int) },
        )
    }
    var viewing by rememberSaveable(id, ui.myId, stateSaver = personSaver) { mutableStateOf<Person?>(null) }
    val onAuthor: ((Person) -> Unit)? = if (ui.communityVersion > 0) { user ->
        focus.clearFocus()
        viewing = user
    } else null

    var located by rememberSaveable(id, targetId) { mutableStateOf(false) }
    ViewingInteractions(id)
    LifecycleResumeEffect(id) {
        forum.watch(id)
        onPauseOrDispose { forum.unwatch(id) }
    }
    LaunchedEffect(id, online, targetId) { if (online) forum.open(id, targetId) }
    LaunchedEffect(id, targetId, thread) {
        if (targetId == 0L || located || thread.loading || post == null || thread.error != null) return@LaunchedEffect
        val index = thread.floors.indexOfFirst { floor ->
            floor.id == targetId || thread.replies[floor.id]?.comments?.any { it.id == targetId } == true
        }
        if (index < 0) return@LaunchedEffect
        val floor = thread.floors[index]
        val target = if (floor.id == targetId) floor else thread.replies.getValue(floor.id).comments.first { it.id == targetId }
        withFrameNanos { }
        listState.scrollToItem(index + if (post.locked || !post.isPublic) 3 else 2)
        sent = targetId
        fresh = targetId
        if (answering && post.isPublic && (!post.locked || ui.isForumStaff)) {
            reply = target
            withFrameNanos { }
            field.requestFocus()
            keyboard?.show()
        }
        located = true
        delay(1500)
        if (fresh == targetId) fresh = null
    }
    LaunchedEffect(ui.stage) { if (ui.stage == FriendsStage.SignedOut || ui.stage == FriendsStage.Banned) onBack() }

    // Who can be mentioned: the writers in the loaded thread and the friends.
    val friendList by container.friends.observe { it.friends }
    val people = remember(thread, friendList, ui.myId) {
        val writers = thread.floors + thread.replies.values.flatMap { it.comments }
        (listOfNotNull(card?.author) + writers.flatMap { listOfNotNull(it.author, it.replyTo) } + friendList)
            .filter { it.id != ui.myId && it.nickname.isNotBlank() }
            .distinctBy { it.id }
    }

    fun run(action: suspend () -> String?) {
        scope.launch { error = action() }
    }

    fun send() {
        if (busy) return
        busy = true
        error = null
        blocked = emptyList()
        scope.launch {
            val target = reply
            val answer = forum.comment(id, draft.text, target, Mentions.find(draft.text, people))
            busy = false
            error = answer.error
            blocked = answer.blocked
            if (answer.error != null) return@launch
            draft = TextFieldValue()
            reply = null
            focus.clearFocus()
            if (target != null) {
                val now = forum.thread.value ?: return@launch
                sent = now.replies[now.floorOf(target)]?.comments?.lastOrNull { it.author?.id == ui.myId }?.id
                fresh = sent
                return@launch
            }
            fresh = forum.thread.value?.floors?.lastOrNull { it.author?.id == ui.myId }?.id
            withFrameNanos { }
            listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
        }
    }

    val plain = isPlainStyle()
    val base = if (plain) glassColors().plain else ZeroTheme.colors.page
    PageFrame(
        title = card?.let { boardName(it.board) } ?: stringResource(R.string.forum_post),
        list = listState,
        plain = plain,
        onBack = onBack,
        onScrollToTop = { listState.animateScrollToItem(0) },
        actions = post?.let { shown ->
            {
                BarIconButton(onClick = { menu = shown }) {
                    Icon(MiuixIcons.Symbol.More.vector(), contentDescription = stringResource(R.string.friends_more), tint = ZeroTheme.colors.content)
                }
            }
        },
    ) { padding ->
        val canComment = post != null && post.isPublic && (!post.locked || ui.isForumStaff)
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))) {
            BoxWithConstraints(Modifier.fillMaxSize().panelSource(glass).background(base)) {
                val inner = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = if (canComment) with(LocalDensity.current) { barHeight.toDp() } else padding.calculateBottomPadding() + 12.dp,
                )
                LazyColumn(modifier = Modifier.fillMaxSize().foldingTitle(listState), state = listState, contentPadding = readablePadding(inner, maxWidth)) {
                    if (card != null) {
                        if (post != null && (!post.isPublic || post.locked)) {
                            item(key = "state") {
                                val own = post.author?.id == ui.myId
                                AccentBanner(
                                    stringResource(
                                        when {
                                            post.held -> if (own) R.string.forum_held_post else R.string.forum_staff_held_post
                                            post.removed -> if (own) R.string.forum_removed_post else R.string.forum_staff_removed_post
                                            else -> R.string.forum_staff_locked
                                        },
                                    ),
                                    movingRow(sliding).arriving(arrivals, "state").then(ForumBlock).fillMaxWidth(),
                                    danger = post.removed,
                                )
                            }
                        }
                        item(key = "post") {
                            PostBody(card, plain, movingRow(sliding).arriving(arrivals, "post"), onAuthor, onLike = { run { forum.like(card) } }, onSave = { run { forum.save(card) } }, loaded = post != null) {
                                val joined = card.group?.let { ui.group(it.id) }
                                GroupAction(
                                    step = when {
                                        joined != null -> GroupStep.Open
                                        card.group?.id in ui.applied -> GroupStep.Applied
                                        card.group?.approval == true -> GroupStep.Apply
                                        else -> GroupStep.Join
                                    },
                                    busy = joining,
                                    enabled = online && (joined != null || card.isPublic),
                                    onJoin = {
                                        joining = true
                                        error = null
                                        scope.launch {
                                            error = forum.join(card)
                                            joining = false
                                        }
                                    },
                                    onOpen = { joined?.let { onOpenChat(it.id) } },
                                )
                            }
                        }
                    }
                    if (post != null) {
                        item(key = "comments") {
                            val heading = stringResource(R.string.forum_comments, post.comments.toString())
                            val place = movingRow(sliding).arriving(arrivals, "comments")
                            if (plain) {
                                Text(heading, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ZeroTheme.colors.content, modifier = place.padding(start = PlainMargin, top = 18.dp, end = PlainMargin, bottom = 4.dp))
                            } else {
                                SectionTitle(heading, place)
                            }
                        }
                        if (thread.floors.isEmpty() && thread.next == 0L && !thread.loading) {
                            item(key = "empty") {
                                val place = movingRow(sliding).arriving(arrivals, "empty")
                                if (plain) {
                                    Text(stringResource(R.string.forum_nocomments), fontSize = 15.sp, color = ZeroTheme.colors.contentMuted, modifier = place.padding(horizontal = PlainMargin, vertical = 12.dp))
                                } else {
                                    AccentBanner(stringResource(R.string.forum_nocomments), place.then(ForumBlock).fillMaxWidth())
                                }
                            }
                        }
                        items(thread.floors, key = { it.id }) { floor ->
                            FloorCard(
                                plain = plain,
                                separated = floor !== thread.floors.last(),
                                floor = floor,
                                replies = thread.replies[floor.id],
                                canReply = canComment,
                                shown = Shown(sent ?: reply?.id ?: 0, fresh, barHeight, maxHeight) { sent = null },
                                modifier = movingRow(sliding).arriving(arrivals, floor.id),
                                onLike = { item -> run { forum.like(item) } },
                                onReply = { item ->
                                    reply = item
                                    field.requestFocus()
                                    keyboard?.show()
                                },
                                onMenu = { menu = it },
                                onAuthor = onAuthor,
                                onToggle = {
                                    val top = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == floor.id }
                                    if (thread.replies[floor.id]?.open == true && top != null && top.offset < 0) {
                                        scope.launch { if (reduced) listState.scrollToItem(top.index) else listState.animateScrollToItem(top.index) }
                                    }
                                    forum.toggleReplies(floor.id)
                                },
                                onMore = { run { forum.loadReplies(id, floor.id) } },
                            )
                        }
                    }
                    val problem = thread.error
                    when {
                        problem != null && post == null && problem != "network" && problem != "limited" && problem != "unavailable" -> item(key = "gone") {
                            AccentBanner(stringResource(forumError(problem)), ForumBlock.fillMaxWidth(), danger = true)
                        }
                        problem != null -> item(key = "error") {
                            Problem(problem, alone = card == null, modifier = if (card == null) Modifier else Modifier.delayedFadeIn(0)) { if (post == null || thread.next == 0L || !located && targetId > 0) forum.open(id, targetId) else forum.loadMoreComments() }
                        }
                        post == null -> item(key = "loading") { Busy() }
                        thread.loading && thread.next != 0L -> item(key = "more") { Busy() }
                        thread.next != 0L -> item(key = "more") {
                            ListCard(ForumBlock) {
                                ArrowPreference(title = stringResource(R.string.forum_morecomments), onClick = { forum.loadMoreComments() })
                            }
                        }
                    }
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = ReadableContentWidth)
                    .fillMaxWidth()
                    .onSizeChanged { barHeight = it.height }
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val present = if (marked.isNotEmpty()) "text_marked" else error
                val problem = rememberLastNonNull(present)
                Reveal(present != null) {
                    AccentBanner(
                        problem?.let { stringResource(forumError(it)) }.orEmpty(),
                        Modifier.padding(bottom = 8.dp).background(base, RoundedCornerShape(12.dp)).fillMaxWidth(),
                        compact = true,
                        danger = true,
                    )
                }
                if (canComment) MentionList(glass, draft, people, side = 0.dp) { draft = it }
                AnimatedVisibility(
                    visible = canComment,
                    enter = if (reduced) EnterTransition.None else slideInVertically(tween(320)) { it } + fadeIn(tween(220)),
                    exit = if (reduced) ExitTransition.None else slideOutVertically(tween(220)) { it } + fadeOut(tween(160)),
                ) {
                    CommentBar(
                        backdrop = glass,
                        draft = draft,
                        marked = marked,
                        reply = reply,
                        enabled = online && !busy,
                        busy = busy,
                        field = field,
                        onDraftChange = {
                            error = null
                            val kept = it.text.limited(ForumComment.BodyLimit)
                            draft = if (kept == it.text) it else TextFieldValue(kept, TextRange(kept.length))
                        },
                        onCancelReply = { reply = null },
                        onSend = ::send,
                    )
                }
            }
        }
    }

    viewing?.takeIf { ui.communityVersion > 0 }?.let { user ->
        UserSheet(
            initial = user,
            onDismiss = { viewing = null },
            onChat = onOpenChat,
            onHome = {
                forum.keepPosition(id)
                onOpenProfile(it)
            },
            onPost = { target ->
                if (target != id) {
                    forum.keepPosition(id)
                    onOpenPost(target)
                }
            },
            onBlocked = {
                if (post?.author?.id == user.id) onBack()
                if (reply?.author?.id == user.id || thread.floors.any { it.author?.id == user.id && it.id == reply?.let(thread::floorOf) }) reply = null
            },
        )
    }

    menu?.let { item ->
        val mine = item.author?.id == ui.myId
        ManagedBottomSheet(onDismiss = { menu = null }, title = authorName(item.author)) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
                val manages = !mine && ui.canManage(item.author)
                val actions = buildList {
                    if (mine && item is ForumPost && ui.communityVersion > 0 && !item.removed && !item.locked) add(ItemAction.Edit)
                    if (item is ForumPost && (manages || mine && ui.isForumStaff)) addAll(listOf(ItemAction.Pin, ItemAction.Lock, ItemAction.Move))
                    when {
                        mine -> add(ItemAction.Delete)
                        manages -> {
                            if (!item.isPublic) add(ItemAction.Approve)
                            if (!item.removed) add(ItemAction.Remove)
                            if (item.author?.role == 0) add(ItemAction.Ban)
                        }
                        else -> add(ItemAction.Report)
                    }
                    if (!mine && item.author != null) add(ItemAction.Block)
                }
                actions.forEach { action ->
                    ArrowPreference(
                        title = stringResource(
                            when (action) {
                                ItemAction.Edit -> R.string.forum_edit
                                ItemAction.Pin -> if ((item as? ForumPost)?.pinned == true) R.string.forum_staff_unpin else R.string.forum_staff_pin
                                ItemAction.Lock -> if ((item as? ForumPost)?.locked == true) R.string.forum_staff_unlock else R.string.forum_staff_lock
                                ItemAction.Move -> R.string.forum_staff_move
                                ItemAction.Approve -> if (item.held) R.string.forum_staff_approve else R.string.forum_staff_restore
                                ItemAction.Remove -> if (item is ForumPost) R.string.forum_staff_remove_post else R.string.forum_staff_remove_comment
                                ItemAction.Ban -> R.string.forum_staff_ban
                                ItemAction.Delete -> if (item is ForumPost) R.string.forum_delete_post else R.string.forum_delete_comment
                                ItemAction.Report -> R.string.forum_report
                                ItemAction.Block -> R.string.forum_block
                            },
                        ),
                        onClick = {
                            close {
                                menu = null
                                when {
                                    action == ItemAction.Edit && item is ForumPost -> {
                                        forum.revision = ForumCenter.Revision(item)
                                        onEdit()
                                    }
                                    action == ItemAction.Pin && item is ForumPost -> run { forum.pin(item, !item.pinned) }
                                    action == ItemAction.Lock && item is ForumPost -> run { forum.lock(item, !item.locked) }
                                    action == ItemAction.Approve && item is ForumPost -> run { forum.approve(item) }
                                    else -> asking = action to item
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    asking?.let { (action, item) ->
        when (action) {
            ItemAction.Edit, ItemAction.Pin, ItemAction.Lock, ItemAction.Approve -> Unit
            ItemAction.Move -> ChoiceDialog(
                title = stringResource(R.string.forum_staff_move),
                message = stringResource(R.string.forum_staff_move_message),
                options = boards.map { it.key to boardName(it.key) },
                confirmText = stringResource(R.string.forum_staff_move_button),
                chosen = (item as? ForumPost)?.board,
                onDismiss = { asking = null },
            ) { board, _ -> if (item is ForumPost && board != item.board) run { forum.move(item, board) } }
            ItemAction.Remove -> RemoveDialog(item is ForumPost, onDismiss = { asking = null }) { reason, note ->
                run {
                    val floor = reply?.let(thread::floorOf)
                    val problem = forum.remove(item, reason, note)
                    if (problem == null && item is ForumPost) onBack()
                    if (problem == null && item is ForumComment && (reply?.id == item.id || floor == item.id)) reply = null
                    problem
                }
            }
            ItemAction.Ban -> item.author?.let { user ->
                val done = stringResource(R.string.forum_staff_ban_done, user.nickname)
                BanDialog(user, onDismiss = { asking = null }) { days, note ->
                    run {
                        val problem = forum.ban(user.id, days, note)
                        if (problem == null) Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
                        problem
                    }
                }
            }
            ItemAction.Delete -> ConfirmDialog(
                title = stringResource(if (item is ForumPost) R.string.forum_delete_post else R.string.forum_delete_comment),
                message = stringResource(if (item is ForumPost) R.string.forum_confirm_post else R.string.forum_confirm_comment),
                confirmText = stringResource(R.string.forum_delete),
                onDismiss = { asking = null },
                onConfirm = {
                    asking = null
                    run {
                        val floor = reply?.let(thread::floorOf)
                        val problem = forum.delete(item)
                        if (problem == null && item is ForumPost) onBack()
                        if (problem == null && item is ForumComment && (reply?.id == item.id || floor == item.id)) reply = null
                        problem
                    }
                },
            )
            ItemAction.Block -> ConfirmDialog(
                title = stringResource(R.string.forum_block),
                message = stringResource(R.string.forum_confirm_block, item.author?.nickname.orEmpty()),
                confirmText = stringResource(R.string.friends_block_button),
                onDismiss = { asking = null },
                onConfirm = {
                    asking = null
                    val user = item.author?.id.orEmpty()
                    run {
                        val floor = reply?.let(thread::floorOf)
                        val problem = forum.block(user)
                        if (problem == null && post?.author?.id == user) onBack()
                        if (problem == null && (reply?.author?.id == user || thread.floors.any { it.id == floor && it.author?.id == user })) reply = null
                        problem
                    }
                },
            )
            ItemAction.Report -> ReportDialog(
                title = stringResource(R.string.forum_report),
                message = stringResource(R.string.forum_report_message),
                onDismiss = { asking = null },
            ) { reason, note ->
                run {
                    val problem = forum.report(item, reason, note)
                    if (problem == null) Toast.makeText(context, R.string.groups_reported, Toast.LENGTH_SHORT).show()
                    problem
                }
            }
        }
    }
}

/** Part of the page: a card, or in the plain layout content over the full width with a line below it. */
@Composable
internal fun Block(plain: Boolean, modifier: Modifier, card: PaddingValues, flat: PaddingValues, separated: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    if (plain) {
        PlainRow(modifier, separated = separated) { Column(Modifier.padding(flat), content = content) }
    } else {
        Card(modifier = modifier.then(ForumBlock).fillMaxWidth(), contentPadding = card, content = content)
    }
}

/** The whole post. */
@Composable
private fun PostBody(
    post: ForumPost,
    plain: Boolean,
    modifier: Modifier,
    onAuthor: ((Person) -> Unit)?,
    onLike: () -> Unit,
    onSave: () -> Unit,
    loaded: Boolean = true,
    groupAction: @Composable () -> Unit,
) {
    val ui by appContainer().friends.observe { it.account }
    val growing = if (LocalReducedMotion.current) Modifier else Modifier.animateContentSize()
    Block(plain, modifier, PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp), PaddingValues(start = PlainMargin, top = 10.dp, end = PlainMargin, bottom = 4.dp)) {
        AuthorLine(post, 40.dp, onAuthor = onAuthor) { StateBadge(post, Modifier.padding(start = 8.dp)) }
        Spacer(Modifier.height(14.dp))
        SelectionContainer {
            Column(growing) {
                Text(text = post.title, fontSize = if (plain) 22.sp else 19.sp, lineHeight = if (plain) 30.sp else 26.sp, fontWeight = FontWeight.SemiBold, color = ZeroTheme.colors.content)
                Spacer(Modifier.height(8.dp))
                RichBody(remember(post.body, post.style) { RichText.of(post.body, post.style) })
            }
        }
        PostPhotos(post)
        post.group?.let { GroupCard(ui.group(it.id) ?: it, 40.dp, Modifier.padding(top = 14.dp), groupAction) }
        Reveal(loaded) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (post.editedAt > 0) Text(stringResource(R.string.forum_edited), color = ZeroTheme.colors.contentMuted, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                SaveButton(post, onSave)
                LikeButton(post, onLike)
            }
        }
        if (!loaded) Spacer(Modifier.height(10.dp))
    }
}

private enum class GroupStep(val label: Int) {
    Join(R.string.groups_join),
    Apply(R.string.forum_group_apply),
    Applied(R.string.forum_group_applied),
    Open(R.string.forum_group_open),
}

/** Button that joins the group of a post or asks to, or opens its chat for members. */
@Composable
private fun GroupAction(step: GroupStep, busy: Boolean, enabled: Boolean, onJoin: () -> Unit, onOpen: () -> Unit) {
    Swap(step, Modifier.padding(start = 10.dp), Alignment.Center) { shown ->
        val asks = shown == GroupStep.Join || shown == GroupStep.Apply
        var width by remember { mutableIntStateOf(0) }
        Box(contentAlignment = Alignment.Center) {
            TextButton(
                text = if (asks && (busy || shown != step)) "" else stringResource(shown.label),
                onClick = if (shown == GroupStep.Open) onOpen else onJoin,
                enabled = enabled && !busy && shown == step && shown != GroupStep.Applied,
                variant = if (asks) ButtonVariant.Primary else ButtonVariant.Secondary,
                modifier = Modifier.onSizeChanged { if (!busy && shown == step) width = it.width },
                minWidth = maxOf(68.dp, with(LocalDensity.current) { width.toDp() }),
                minHeight = 36.dp,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            )
            if (asks) Swap(busy, alignment = Alignment.Center) { if (it) LoadingIndicator(Modifier.size(18.dp)) }
        }
    }
}

/** The [comment] kept in view above the [covered] pixels at the bottom of a list of the height [space], and the [fresh] one just written. */
private data class Shown(val comment: Long, val fresh: Long?, val covered: Int, val space: Dp, val onSeen: () -> Unit)

/** Time a new reply takes to grow in. */
private const val GrowMillis = 320L

/** Scrolls to the comment [id] when it is the one to show. */
@Composable
private fun Modifier.shownIn(shown: Shown, id: Long): Modifier {
    val place = remember { BringIntoViewRequester() }
    var height by remember { mutableIntStateOf(0) }
    if (shown.comment == id && height > 0) {
        LaunchedEffect(shown.covered, shown.space) {
            withFrameNanos { }
            place.bringIntoView(Rect(0f, 0f, 1f, (height + shown.covered).toFloat()))
            delay(GrowMillis)
            place.bringIntoView(Rect(0f, 0f, 1f, (height + shown.covered).toFloat()))
            shown.onSeen()
        }
    }
    return bringIntoViewRequester(place).onSizeChanged { height = it.height }
}

/** One comment on the post with the replies below it. */
@Composable
private fun FloorCard(
    plain: Boolean,
    separated: Boolean,
    floor: ForumComment,
    replies: ForumReplies?,
    canReply: Boolean,
    shown: Shown,
    onLike: (ForumComment) -> Unit,
    onReply: (ForumComment) -> Unit,
    onMenu: (ForumComment) -> Unit,
    onAuthor: ((Person) -> Unit)?,
    onToggle: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier,
) {
    Block(plain, modifier, PaddingValues(start = 14.dp, top = 12.dp, end = 4.dp, bottom = 4.dp), PaddingValues(start = PlainMargin, top = 14.dp, end = 10.dp, bottom = 2.dp), separated) {
        CommentRow(floor, floor.id, 36.dp, canReply, shown, onLike, onReply, onMenu, onAuthor)
        Column(Modifier.padding(start = FloorIndent)) {
            Unfold(replies?.open == true && replies.comments.isNotEmpty()) {
                RevealRows(replies?.comments.orEmpty(), { it.id }) { CommentRow(it, floor.id, 26.dp, canReply, shown, onLike, onReply, onMenu, onAuthor) }
            }
            val footer = when {
                replies?.loading == true -> FloorFooter.Loading
                replies?.open == true && replies.comments.isNotEmpty() -> if (replies.next != 0L || !replies.loaded && floor.replies > replies.comments.size) FloorFooter.More else FloorFooter.Hide
                floor.replies > 0 -> FloorFooter.Show
                else -> FloorFooter.None
            }
            Swap(footer) { state ->
                when (state) {
                    FloorFooter.Loading -> Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) { LoadingIndicator(Modifier.size(20.dp)) }
                    FloorFooter.More -> Row {
                        FloorAction(stringResource(R.string.forum_replies_more), onMore)
                        FloorAction(stringResource(R.string.forum_replies_hide), onToggle)
                    }
                    FloorFooter.Hide -> FloorAction(stringResource(R.string.forum_replies_hide), onToggle)
                    FloorFooter.Show -> FloorAction(stringResource(R.string.forum_replies_show, floor.replies.toString()), onToggle)
                    FloorFooter.None -> Spacer(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** What stands below the replies of a floor. */
private enum class FloorFooter { None, Show, Loading, More, Hide }

/** Where the text of a floor and its replies start. */
private val FloorIndent = 46.dp

/** Text button under a floor. */
@Composable
private fun FloorAction(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 40.dp)
            .padding(end = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.accent, maxLines = 1)
    }
}

/** One comment on [floor]: the floor itself or a reply. */
@Composable
private fun CommentRow(
    comment: ForumComment,
    floor: Long,
    avatar: Dp,
    canReply: Boolean,
    shown: Shown,
    onLike: (ForumComment) -> Unit,
    onReply: (ForumComment) -> Unit,
    onMenu: (ForumComment) -> Unit,
    onAuthor: ((Person) -> Unit)?,
) {
    val colors = ZeroTheme.colors
    if (comment.gone) {
        Text(
            text = stringResource(R.string.forum_comment_gone),
            fontSize = 14.sp,
            color = colors.contentMuted,
            modifier = Modifier.padding(start = FloorIndent, top = 4.dp, bottom = 8.dp),
        )
        return
    }
    val context = LocalContext.current
    Row(Modifier.shownIn(shown, comment.id).flashing(shown.fresh == comment.id, colors.accent).fillMaxWidth()
        .then(if (canReply && comment.isPublic) Modifier.clickable(onClickLabel = stringResource(R.string.forum_reply)) { onReply(comment) } else Modifier)) {
        PersonAvatar(comment.author ?: Person("", ""), avatar, modifier = Modifier.padding(top = 2.dp).authorTap(comment.author, onAuthor) { onMenu(comment) })
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val name = authorName(comment.author)
                val answered = comment.replyId != 0L && comment.replyId != floor
                Text(
                    text = name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).authorTap(comment.author, onAuthor) { onMenu(comment) },
                )
                if (onAuthor != null) LevelBadge(comment.author)
                RoleBadge(comment.author)
                if (answered) {
                    Text(" ▸ ", fontSize = 13.sp, color = colors.contentMuted)
                    Text(
                        authorName(comment.replyTo), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        color = colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).authorTap(comment.replyTo, onAuthor) { onMenu(comment) },
                    )
                }
                StateBadge(comment, Modifier.padding(start = 8.dp))
            }
            SelectionContainer(Modifier.padding(top = 2.dp, end = 10.dp)) {
                BasicText(text = mentionText(comment, onAuthor), style = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = colors.content))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = remember(comment.at, context) { messageTime(context, comment.at, full = true) },
                    fontSize = 12.sp,
                    color = colors.contentMuted,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                LikeButton(comment, { onLike(comment) })
                IconButton(onClick = { onMenu(comment) }) {
                    Icon(
                        MiuixIcons.Symbol.More.vector(),
                        contentDescription = stringResource(R.string.friends_more),
                        tint = colors.contentMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** The text of [comment] with the mentioned names marked; a tap on one opens that account. */
@Composable
private fun mentionText(comment: ForumComment, onAuthor: ((Person) -> Unit)?): AnnotatedString {
    val accent = ZeroTheme.colors.accent
    val open by rememberUpdatedState(onAuthor)
    return remember(comment.body, comment.mentions, accent) {
        buildAnnotatedString {
            append(comment.body)
            for (person in comment.mentions) {
                if (person.nickname.isEmpty()) continue
                var at = comment.body.indexOf(person.nickname, 1)
                while (at > 0) {
                    if (comment.body[at - 1] in "@＠") {
                        val link = LinkAnnotation.Clickable(person.id, TextLinkStyles(SpanStyle(color = accent))) { open?.invoke(person) }
                        addLink(link, at - 1, at + person.nickname.length)
                    }
                    at = comment.body.indexOf(person.nickname, at + 1)
                }
            }
        }
    }
}

/** Height of the comment bar with one line. */
private val BarHeight = 52.dp
private val SendSize = 38.dp

/** Lines of a comment shown at the same time. */
private const val CommentLines = 5

/** Floating field for a new comment with the comment it answers. */
@Composable
private fun CommentBar(
    backdrop: PanelBackdrop,
    draft: TextFieldValue,
    marked: List<IntRange>,
    reply: ForumComment?,
    enabled: Boolean,
    busy: Boolean,
    field: FocusRequester,
    onDraftChange: (TextFieldValue) -> Unit,
    onCancelReply: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val shape = RoundedCornerShape(BarHeight / 2)
    val edge = if (backdrop.material == PanelMaterial.Solid) Modifier.border(1.dp, colors.content.copy(alpha = 0.08f), shape) else Modifier
    FloatingPanel(backdrop, Modifier.frostedShadow(backdrop, BarHeight / 2).fillMaxWidth(), cornerRadius = BarHeight / 2) {
        Column(edge.clip(shape).pointerInput(Unit) { detectTapGestures { field.requestFocus() } }) {
            val target = rememberLastNonNull(reply)
            Reveal(reply != null) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.forum_replyto, authorName(target?.author)),
                        fontSize = 13.sp,
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(role = Role.Button, onClick = onCancelReply)
                            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = stringResource(R.string.cancel), fontSize = 13.sp, color = colors.accent, maxLines = 1)
                    }
                }
            }
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            Row(Modifier.heightIn(min = BarHeight).padding(end = 6.dp), verticalAlignment = Alignment.Bottom) {
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    textStyle = fieldStyle(16.sp, 22.sp, colors.content),
                    cursorBrush = SolidColor(colors.accent),
                    onTextLayout = { layout = it },
                    modifier = Modifier
                        .weight(1f)
                        .align(Alignment.CenterVertically)
                        .padding(start = 20.dp, top = 6.dp, bottom = 6.dp)
                        .heightIn(max = with(LocalDensity.current) { 22.sp.toDp() } * CommentLines + 12.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp)
                        .focusRequester(field),
                    decorationBox = { inner ->
                        Box(Modifier.wavyUnderline(marked) { layout }) {
                            if (draft.text.isEmpty()) BasicText(stringResource(R.string.forum_commenthint), style = fieldStyle(16.sp, 22.sp, colors.contentMuted), maxLines = 1)
                            inner()
                        }
                    },
                )
                val ready = enabled && draft.text.isNotBlank()
                val source = remember { MutableInteractionSource() }
                val fill by animatedColor(if (ready || busy) colors.accent else colors.content.copy(alpha = 0.1f))
                val tint by animatedColor(if (ready || busy) colors.onAccent else colors.contentMuted)
                Box(
                    modifier = Modifier
                        .padding(start = 8.dp, bottom = (BarHeight - SendSize) / 2)
                        .sinking(source)
                        .size(SendSize)
                        .clip(CircleShape)
                        .background(fill)
                        .clickable(source, LocalIndication.current, enabled = ready, role = Role.Button, onClick = onSend),
                    contentAlignment = Alignment.Center,
                ) {
                    Swap(busy, alignment = Alignment.Center) { sending ->
                        if (sending) {
                            LoadingIndicator(Modifier.size(20.dp))
                        } else {
                            Icon(painterResource(R.drawable.ic_arrow_up), contentDescription = stringResource(R.string.forum_send), tint = tint, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}
