package top.mccampfire.app.feature.forum

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.Button
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.theme.isMaterial
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.NoteLimit
import top.mccampfire.app.feature.friends.PersonAvatar
import top.mccampfire.app.feature.friends.ReportDialog
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.messageTime
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.FollowList
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Person
import top.mccampfire.app.friends.PublicProfile
import top.mccampfire.app.ui.glass.ExpandingSheet
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.PlainRow
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.isPlainStyle
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Settings

private enum class ProfileMenu { More, Block, Report, Request, Accept, Unblock, Unfollow }

@Composable
internal fun UserProfilePage(
    user: String, onBack: () -> Unit, onChat: (String) -> Unit, onPost: (Long) -> Unit,
    onMine: () -> Unit, onAccount: () -> Unit, onProfile: (String) -> Unit,
) {
    UserProfile(Person(user, ""), onBack, onChat, onPost, onBack, onProfile, onMine = onMine, onAccount = onAccount)
}

@Composable
internal fun UserSheet(
    initial: Person,
    onDismiss: () -> Unit,
    onChat: (String) -> Unit,
    onPost: (Long) -> Unit,
    onBlocked: () -> Unit,
    onHome: (String) -> Unit,
    management: (@Composable ((() -> Unit) -> Unit) -> Unit)? = null,
) = UserProfile(initial, onDismiss, onChat, onPost, onBlocked, onHome, management)

/** The profile sheet and the full page share actions and public data. */
@Composable
private fun UserProfile(
    initial: Person,
    onDismiss: () -> Unit,
    onChat: (String) -> Unit,
    onPost: (Long) -> Unit,
    onBlocked: () -> Unit,
    onHome: (String) -> Unit,
    management: (@Composable ((() -> Unit) -> Unit) -> Unit)? = null,
    onMine: (() -> Unit)? = null,
    onAccount: (() -> Unit)? = null,
) {
    val container = appContainer()
    val friends = container.friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user = initial.id
    val own = user == ui.myId
    val page = onMine != null
    var showing by remember(user, ui.myId) { mutableStateOf<FollowList?>(null) }
    val preview = remember(user, ui.myId) { if (page) container.forum.takeProfile(user) else null }
    val known = remember(user, ui.myId) { preview ?: container.forum.cachedProfile(user) }
    var renewing by remember(user, ui.myId) { mutableStateOf(preview == null && known != null) }
    var show by remember { mutableStateOf(true) }
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    var profile by remember(user, ui.myId) { mutableStateOf(known?.first) }
    var feed by remember(user, ui.myId) { mutableStateOf(known?.second ?: ForumFeed()) }
    var failure by remember(user, ui.myId) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember(user, ui.myId) { mutableStateOf<ProfileMenu?>(null) }
    val online = ui.stage == FriendsStage.Online
    val person = profile?.person ?: initial

    fun dismissSheet(then: (() -> Unit)? = null) {
        if (page) {
            (then ?: onDismiss)()
        } else if (show) {
            after = then
            show = false
        }
    }

    fun load() {
        if (feed.loading) return
        feed = feed.copy(loading = true, error = null)
        scope.launch {
            val page = container.forum.authorPosts(user, feed)
            if (page.error == "closed") profile = profile?.copy(forumOpen = false)
            if (page.error == "not_found") failure = page.error
            feed = page
        }
    }

    LaunchedEffect(user, ui.myId, retry, online, ui.interactionRevision) {
        if (!online) {
            failure = if (profile == null) "network" else null
            return@LaunchedEffect
        }
        failure = null
        failure = friends.profile(user) { profile = it }?.takeIf { profile == null || it == "not_found" || it == "deleted" }
        if (failure != null || profile?.forumOpen != true) return@LaunchedEffect
        if (feed.posts == null) {
            load()
        } else if (renewing) {
            renewing = false
            val first = container.forum.authorPosts(user, ForumFeed())
            if (first.error == null) feed = first
        }
    }
    LaunchedEffect(profile, feed) { profile?.let { container.forum.keepProfile(it, feed) } }

    fun act(action: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()?.let { Toast.makeText(context, forumError(it), Toast.LENGTH_SHORT).show() }
            } finally {
                busy = false
            }
        }
    }

    val relation = profile?.relation
    val problem = failure
    val more = !own && profile != null && problem == null
    val plain = isPlainStyle()
    fun openChat() = dismissSheet { onChat(user) }

    fun connect(note: String, chat: Boolean) = act {
        when (relation) {
            "received", "blocked" -> {
                val error = friends.act(if (relation == "received") "accept" else "unblock", user)
                if (error == null) {
                    if (chat && relation == "received") openChat() else retry++
                }
                error
            }
            else -> {
                val result = friends.add(user, note)
                if (result.error == null) {
                    profile = profile?.copy(relation = result.relation, canChat = result.relation == "friend" || profile?.canChat == true)
                    if (chat && result.relation == "friend") openChat()
                }
                result.error
            }
        }
    }

    fun changeFollow(follow: Boolean) = act {
        friends.setFollow(user, follow) { profile = profile?.copy(social = it) }
    }

    val actions: @Composable () -> Unit = {
        ProfileActions(
            own = own, relation = relation, enabled = online && !busy && profile != null,
            follows = profile?.social?.follows,
            mutual = profile?.social?.mutual == true,
            onFollow = {
                if (profile?.social?.mutual == true) menu = ProfileMenu.Unfollow
                else changeFollow(profile?.social?.follows != true)
            },
            onConnect = {
                if (relation == "blocked") menu = ProfileMenu.Unblock
                else if (relation == "received") connect("", false)
                else menu = ProfileMenu.Request
            },
            onChat = {
                when {
                    relation == "blocked" -> menu = ProfileMenu.Unblock
                    profile?.canChat == true -> openChat()
                    relation == "received" -> menu = ProfileMenu.Accept
                    relation == "sent" -> Toast.makeText(context, R.string.profile_wait, Toast.LENGTH_SHORT).show()
                    else -> menu = ProfileMenu.Request
                }
            },
            onHome = if (page) null else {
                {
                    profile?.let { container.forum.passProfile(it, feed) }
                    dismissSheet { onHome(user) }
                }
            },
        )
    }

    val identity: @Composable () -> Unit = {
        Identity(person, profile, own) { showing = it }
    }

    fun LazyListScope.rows(previewCount: Int? = null) {
        item("profile") {
            when (problem) {
                null -> {
                    if (page && !plain) Card(ForumBlock.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { identity() }
                    else identity()
                    if (page && !own || management != null) actions()
                }
                "deleted", "not_found" -> Text(
                    stringResource(if (problem == "deleted") R.string.groups_deleted_user else R.string.friends_error_not_found),
                    Modifier.fillMaxWidth().padding(vertical = 48.dp), textAlign = TextAlign.Center, color = ZeroTheme.colors.contentMuted,
                )
                else -> Problem(problem, alone = false) { friends.retry(); retry++ }
            }
        }
        if (management != null) item("management") {
            Column { management { action -> dismissSheet(action) } }
        }
        if (problem == null && profile?.forumOpen != false) {
            if (own && onMine != null && ui.communityVersion > 0 && profile?.forumOpen == true) {
                item("mine") { MyPostsEntry(plain, onMine) }
            }
            item("heading") {
                Text(
                    stringResource(if (own) R.string.profile_own else R.string.profile_posts),
                    Modifier.padding(start = PlainMargin, top = 14.dp, end = PlainMargin, bottom = 6.dp),
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ZeroTheme.colors.content,
                )
            }
            val posts = if (previewCount == null) feed.posts else feed.posts?.take(previewCount)
            items(posts.orEmpty(), key = { it.id }) { post ->
                val open = { dismissSheet { onPost(post.id) } }
                when {
                    !page -> ProfilePost(post, open)
                    plain -> PostRow(post, true, post !== posts?.lastOrNull(), Modifier, open)
                    else -> PostCard(post, true, Modifier, open)
                }
            }
            item("footer") {
                when {
                    feed.error != null -> Problem(feed.error.orEmpty(), alone = false) { load() }
                    posts == null || feed.loading -> Placeholder()
                    posts.isEmpty() -> Text(
                        stringResource(R.string.forum_empty), Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        fontSize = 14.sp, color = ZeroTheme.colors.contentMuted, textAlign = TextAlign.Center,
                    )
                    previewCount == null && feed.next != 0L -> ArrowPreference(title = stringResource(R.string.profile_load_more), onClick = ::load)
                }
            }
        }
    }
    if (page) {
        val list = rememberLazyListState()
        PageFrame(
            title = stringResource(R.string.profile_page), list = list, plain = plain, onBack = onDismiss,
            onScrollToTop = { list.animateScrollToItem(0) },
            actions = when {
                own && onAccount != null -> ({
                    BarIconButton(onClick = onAccount) {
                        Icon(MiuixIcons.Symbol.Settings.vector(), stringResource(R.string.account_profile), tint = ZeroTheme.colors.content)
                    }
                })
                more -> ({
                    BarIconButton(onClick = { menu = ProfileMenu.More }) {
                        Icon(MiuixIcons.Symbol.More.vector(), stringResource(R.string.friends_more), tint = ZeroTheme.colors.content)
                    }
                })
                else -> null
            },
        ) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().foldingTitle(list), state = list,
                    contentPadding = readablePadding(padding, maxWidth),
                ) { rows() }
            }
        }
    } else ExpandingSheet(
        show = show,
        title = stringResource(R.string.profile_title),
        onDismissRequest = { dismissSheet() },
        onDismissFinished = {
            onDismiss()
            after?.invoke()
        },
        start = { SheetIcon(false) { dismissSheet() } },
        end = { if (more) SheetIcon(true) { menu = ProfileMenu.More } },
    ) { size, expanded ->
        Column(size.fillMaxWidth().then(if (isMaterial()) Modifier else Modifier.navigationBarsPadding())) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val count = if (expanded) null else ((maxHeight - 205.dp) / 52.dp).toInt().coerceIn(1, 3)
                LazyColumn(Modifier.fillMaxSize()) { rows(count) }
            }
            if (problem == null && management == null) actions()
        }
    }

    showing?.let { kind ->
        FollowSheet(user, kind, onDismiss = { showing = null }, onUnavailable = {
            profile = profile?.copy(social = null)
            retry++
        }) { target -> dismissSheet { onHome(target) } }
    }
    when (menu) {
        ProfileMenu.Unfollow -> ConfirmDialog(
            title = stringResource(R.string.unfollow),
            message = stringResource(R.string.unfollow_confirm, person.nickname),
            confirmText = stringResource(R.string.unfollow), onDismiss = { menu = null },
            onConfirm = { menu = null; changeFollow(false) },
        )
        ProfileMenu.Request -> ManagedDialog(
            onDismiss = { menu = null }, title = stringResource(R.string.friends_add),
            summary = stringResource(if (profile?.canChat == true) R.string.profile_request else R.string.profile_private, person.nickname),
        ) {
            val note = rememberTextFieldState()
            InputField(
                state = note, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                inputTransformation = InputTransformation.maxLengthTrim(NoteLimit),
                lineLimits = TextFieldLineLimits.SingleLine, label = stringResource(R.string.friends_notehint),
            )
            DialogButtons(
                confirmText = stringResource(R.string.profile_send),
                onConfirm = { close { menu = null; connect(note.text.toString().trim(), true) } },
                onCancel = { close { menu = null } },
            )
        }
        ProfileMenu.Accept, ProfileMenu.Unblock -> ConfirmDialog(
            title = stringResource(if (relation == "blocked") R.string.friends_unblock else R.string.profile_accept),
            message = stringResource(if (relation == "blocked") R.string.profile_unblock else R.string.profile_accept_chat, person.nickname),
            confirmText = stringResource(if (relation == "blocked") R.string.friends_unblock else R.string.friends_accept),
            onDismiss = { menu = null },
            onConfirm = { menu = null; connect("", true) },
        )
        ProfileMenu.More -> ManagedBottomSheet(onDismiss = { menu = null }, title = person.nickname) {
            Column(Modifier.navigationBarsPadding()) {
                if (relation != "blocked") ArrowPreference(
                    title = stringResource(R.string.forum_block),
                    onClick = { close { menu = ProfileMenu.Block } },
                )
                ArrowPreference(title = stringResource(R.string.forum_report), onClick = { close { menu = ProfileMenu.Report } })
            }
        }
        ProfileMenu.Block -> ConfirmDialog(
            title = stringResource(R.string.forum_block),
            message = stringResource(R.string.forum_confirm_block, person.nickname),
            confirmText = stringResource(R.string.friends_block_button),
            onDismiss = { menu = null },
            onConfirm = {
                menu = null
                act {
                    val error = container.forum.block(user)
                    if (error == null) dismissSheet(onBlocked)
                    error
                }
            },
        )
        ProfileMenu.Report -> ReportDialog(
            title = stringResource(R.string.forum_report),
            message = stringResource(R.string.profile_report, person.nickname),
            onDismiss = { menu = null },
        ) { reason, note ->
            act {
                val error = friends.reportProfile(user, reason, note)
                if (error == null) Toast.makeText(context, R.string.groups_reported, Toast.LENGTH_SHORT).show()
                error
            }
        }
        null -> Unit
    }
}

@Composable
internal fun SheetIcon(more: Boolean, onClick: () -> Unit) {
    val colors = ZeroTheme.colors
    val inset = if (isMaterial()) 12.dp else 16.dp
    IconButton(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = inset).size(40.dp),
        backgroundColor = if (isGlassStyle()) glassColors().control else colors.content.copy(alpha = 0.06f),
        cornerRadius = 20.dp,
    ) {
        if (more) Icon(MiuixIcons.Symbol.More.vector(), stringResource(R.string.friends_more), tint = colors.content, modifier = Modifier.size(22.dp).rotate(90f))
        else Icon(painterResource(R.drawable.ic_cross), stringResource(R.string.close), tint = colors.content, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun MyPostsEntry(plain: Boolean, onClick: () -> Unit) {
    val container = appContainer()
    val mine = container.forum.mine
    val feed by mine.feed.collectAsStateWithLifecycle()
    val ui by container.friends.state.collectAsStateWithLifecycle()
    LaunchedEffect(ui.myId, ui.stage) {
        if (ui.stage == FriendsStage.Online && !feed.loading && mine.isStale) mine.refresh()
    }
    val row: @Composable () -> Unit = {
        ArrowPreference(
            title = stringResource(R.string.forum_board_mine),
            startAction = { Icon(MiuixIcons.Symbol.Messages.vector(), null, tint = ZeroTheme.colors.content, modifier = Modifier.size(22.dp)) },
            endActions = { Text(feed.total?.toString() ?: "—", color = ZeroTheme.colors.contentMuted) },
            onClick = onClick,
        )
    }
    if (plain) row() else Card(ForumBlock.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { row() }
}

@Composable
private fun Identity(person: Person, profile: PublicProfile?, own: Boolean, onList: (FollowList) -> Unit) {
    val colors = ZeroTheme.colors
    val locale = LocalConfiguration.current.locales[0]
    val joined = remember(locale, profile?.joined) {
        profile?.let { DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(it.joined)) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = PlainMargin, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(person, 80.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(person.nickname, Modifier.weight(1f, fill = false), fontSize = 24.sp, lineHeight = 30.sp,
                        fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LevelBlock(person.level, 23)
                }
                Text(profile?.let { "@" + it.handle } ?: "—", Modifier.padding(vertical = 3.dp), fontSize = 15.sp,
                    color = colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LevelMark(person.level)
                    RoleBadge(person)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Fact(R.string.profile_joined, joined)
            Fact(R.string.profile_count, profile?.posts?.toString())
            Fact(R.string.profile_points, profile?.points?.toString())
        }
        profile?.social?.let { stats ->
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                FollowCount(R.string.followers, stats.followers, own || stats.showFollowers) { onList(FollowList.Followers) }
                FollowCount(R.string.following, stats.following, own || stats.showFollowing) { onList(FollowList.Following) }
            }
        }
    }
}

@Composable
private fun FollowCount(label: Int, count: Int?, visible: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.heightIn(min = 44.dp).clickable {
        if (visible) onClick() else Toast.makeText(context, R.string.follow_hidden, Toast.LENGTH_SHORT).show()
    }, contentAlignment = Alignment.Center) {
        Fact(label, count?.toString())
    }
}

@Composable
internal fun FollowSheet(
    user: String, kind: FollowList, onDismiss: () -> Unit, onUnavailable: () -> Unit = {}, onProfile: (String) -> Unit,
) {
    val friends = appContainer().friends
    val followers = kind == FollowList.Followers
    var people by remember(user, kind) { mutableStateOf(emptyList<Person>()) }
    var next by remember(user, kind) { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var request by remember { mutableIntStateOf(0) }
    LaunchedEffect(user, kind, request) {
        loading = true
        val page = friends.followList(user, kind, next)
        error = page.error
        if (page.error == null) {
            people = (people + page.users).distinctBy { it.id }
            next = page.next
        } else if (page.error == "not_found") {
            people = emptyList()
            next = 0
            onUnavailable()
        }
        loading = false
    }
    ManagedBottomSheet(
        onDismiss = onDismiss, title = stringResource(if (followers) R.string.followers else R.string.following),
    ) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(max = 460.dp)) {
            items(people, key = { it.id }) { member ->
                Row(
                    Modifier.fillMaxWidth().clickable { close { onDismiss(); onProfile(member.id) } }
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PersonAvatar(member, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(member.nickname, Modifier.weight(1f), fontSize = 16.sp, color = ZeroTheme.colors.content,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    RoleBadge(member)
                    if (member.mutual) Text(stringResource(R.string.mutual_follow), color = ZeroTheme.colors.accent, fontSize = 14.sp)
                }
            }
            item {
                val message = when {
                    loading -> R.string.loading
                    error == "not_found" -> R.string.follow_unavailable
                    error != null -> null
                    people.isEmpty() -> if (followers) R.string.followers_empty else R.string.following_empty
                    else -> null
                }
                when {
                    message != null -> Text(stringResource(message), Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = TextAlign.Center, color = ZeroTheme.colors.contentMuted)
                    error != null -> Problem(error!!, alone = false) { request++ }
                    next > 0 -> ArrowPreference(title = stringResource(R.string.profile_load_more), onClick = { request++ })
                }
            }
        }
    }
}

@Composable
private fun Fact(label: Int, value: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(label), fontSize = 14.sp, color = ZeroTheme.colors.contentMuted)
        Text(value ?: "—", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content)
    }
}

@Composable
private fun ProfileActions(
    own: Boolean, relation: String?, enabled: Boolean, onConnect: () -> Unit, onChat: () -> Unit, onHome: (() -> Unit)?,
    follows: Boolean?, mutual: Boolean, onFollow: () -> Unit,
) {
    val connect = !own && relation != "friend"
    val follow = if (own || relation == "blocked" || follows == null) null
        else if (mutual) R.string.mutual_follow else if (follows) R.string.unfollow else R.string.follow
    val label = when (relation) {
        "sent" -> R.string.profile_sent
        "received" -> R.string.profile_accept
        "blocked" -> R.string.friends_unblock
        else -> R.string.friends_add
    }
    Column(
        Modifier.fillMaxWidth().padding(start = PlainMargin, end = PlainMargin, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!own) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (connect) ActionButton(
                label, Modifier.weight(1f), enabled && relation != "sent", relation != "sent", onConnect,
            )
            if (relation != "blocked") ActionButton(
                R.string.profile_chat, Modifier.weight(1f), enabled, !connect || relation == "sent", onChat,
            )
            if (!connect && follow != null) ActionButton(follow, Modifier.weight(1f), enabled, false, onFollow)
        }
        if (onHome != null || connect && follow != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (connect && follow != null) ActionButton(follow, Modifier.weight(1f), enabled, false, onFollow)
            if (onHome != null) ActionButton(R.string.profile_home, Modifier.weight(1f), enabled, own, onHome)
        }
    }
}

@Composable
private fun ActionButton(label: Int, modifier: Modifier, enabled: Boolean, primary: Boolean, onClick: () -> Unit) {
    val colors = ZeroTheme.colors
    val icon = Modifier.size(21.dp)
    Button(
        onClick = onClick, modifier = modifier.heightIn(min = 50.dp), enabled = enabled,
        variant = if (primary) ButtonVariant.Primary else ButtonVariant.Secondary,
        containerColor = if (primary || isMaterial()) Color.Unspecified else colors.content.copy(alpha = if (ZeroTheme.isDark) 0.13f else 0.065f),
        contentColor = if (primary || isMaterial()) Color.Unspecified else colors.accent,
        cornerRadius = 26.dp, insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
    ) {
        when (label) {
            R.string.profile_chat -> Icon(MiuixIcons.Symbol.Messages.vector(), null, modifier = icon)
            R.string.profile_home -> Icon(painterResource(R.drawable.ic_person), null, modifier = icon)
            R.string.friends_add -> Icon(MiuixIcons.Symbol.Add.vector(), null, modifier = icon)
        }
        if (label == R.string.profile_chat || label == R.string.profile_home || label == R.string.friends_add) Spacer(Modifier.width(7.dp))
        Text(stringResource(label), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Placeholder() {
    val tint = ZeroTheme.colors.contentMuted.copy(alpha = 0.1f)
    Column(Modifier.padding(horizontal = PlainMargin, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.fillMaxWidth(0.72f).height(16.dp).background(tint, CircleShape))
        Spacer(Modifier.fillMaxWidth(0.4f).height(12.dp).background(tint, CircleShape))
    }
}

@Composable
private fun ProfilePost(post: ForumPost, onClick: () -> Unit) {
    val context = LocalContext.current
    PlainRow(separated = false, onClick = onClick) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = PlainMargin), verticalAlignment = Alignment.CenterVertically) {
            Text(post.title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp, color = ZeroTheme.colors.content,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(12.dp))
            Text(remember(context, post.at) { messageTime(context, post.at, false) }, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted)
        }
    }
}
