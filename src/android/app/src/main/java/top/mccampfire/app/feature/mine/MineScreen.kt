package top.mccampfire.app.feature.mine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconHue
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SettingIcon
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.feature.forum.ExperienceCard
import top.mccampfire.app.feature.forum.ForumShelves
import top.mccampfire.app.feature.forum.FollowSheet
import top.mccampfire.app.feature.forum.startForumDraft
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.friends.FollowList
import top.mccampfire.app.friends.FollowStats
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.linksettings.LinkIcons
import top.mccampfire.app.feature.main.MainTab
import top.mccampfire.app.feature.main.ScrollToTopEffect
import top.mccampfire.app.feature.settings.AccountAuthSheets
import top.mccampfire.app.feature.settings.AuthSheet
import top.mccampfire.app.feature.settings.firstAuthSheet
import top.mccampfire.app.feature.settings.ProfileHeader
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.ItemIcon
import top.mccampfire.app.ui.ItemRowIcon
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.PageFrame
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.Settings

private val CardModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

private val PostsIcon = ItemRowIcon(
    SettingIcon({ MiuixIcons.Symbol.Messages.vector() }, { MiuixIcons.Symbol.Messages.vector() }, IconHue.Green),
    R.drawable.item_paper,
)

/**
 * Tab with the account, the activity in the community and the multiplayer pages.
 *
 * @param near True while this tab or one beside it is open; nothing is loaded before that.
 */
@Composable
fun MineScreen(bottomPadding: Dp, near: Boolean, onNavigate: (AppRoute) -> Unit) {
    val context = LocalContext.current
    val container = appContainer()
    val forum = container.forum
    val ui by container.friends.observe { it.account }
    val friendCount by container.friends.observe { it.friends.size }
    val account by AccountService.current.collectAsState()
    val nickname by AccountService.nickname.collectAsState()
    var authSheet by rememberSaveable { mutableStateOf<AuthSheet?>(null) }
    var loads by remember { mutableStateOf(near) }
    if (near) loads = true
    LaunchedEffect(loads) { if (loads) AccountService.request(context.applicationContext, "me") }
    AccountAuthSheets(sheet = authSheet, onSheetChange = { authSheet = it })

    val community = ui.communityVersion > 0 && ui.myId.isNotEmpty()
    val hasProfile = nickname != null && community
    val points by forum.points.collectAsStateWithLifecycle()
    val posts by forum.mine.feed.collectAsStateWithLifecycle()
    val online = loads && ui.stage == FriendsStage.Online
    var social by remember(ui.myId) { mutableStateOf<FollowStats?>(null) }
    var showing by remember(ui.myId) { mutableStateOf<FollowList?>(null) }
    LaunchedEffect(ui.myId, online, hasProfile, ui.interactionRevision) {
        if (hasProfile && online) container.friends.profile(ui.myId) { social = it.social }
    }
    if (hasProfile) showing?.let { kind ->
        FollowSheet(ui.myId, kind, onDismiss = { showing = null }) { onNavigate(AppRoute.UserProfile(it, 0)) }
    }
    LaunchedEffect(ui.myId, online, hasProfile) {
        if (hasProfile && online && !posts.loading && forum.mine.isStale) forum.mine.refresh()
    }
    val openAccount: () -> Unit = {
        if (nickname == null) authSheet = firstAuthSheet(context) else onNavigate(AppRoute.Account)
    }
    val openProfile: () -> Unit = {
        if (hasProfile) onNavigate(AppRoute.UserProfile(ui.myId, 0)) else openAccount()
    }
    val openMine: () -> Unit = { if (hasProfile) onNavigate(AppRoute.ForumMine) else openAccount() }
    val postCount = posts.total.takeIf { hasProfile }

    val listState = rememberLazyListState()
    var topRequests by remember { mutableIntStateOf(0) }
    ScrollToTopEffect(MainTab.Settings) { topRequests++ }
    PageFrame(
        list = listState,
        title = stringResource(R.string.tab_settings),
        bottomInset = bottomPadding,
        topRequests = topRequests,
        onScrollToTop = { listState.animateScrollToItem(0) },
        actions = {
            val colors = ZeroTheme.colors
            val write = stringResource(R.string.forum_new)
            TooltipBox(text = write) {
                BarIconButton(onClick = {
                    startForumDraft(context, ui, { authSheet = firstAuthSheet(context) }) {
                        onNavigate(AppRoute.ForumNew(forum.newDraft(null)))
                    }
                }) {
                    Icon(MiuixIcons.Symbol.Edit.vector(), write, tint = colors.content)
                }
            }
            val options = stringResource(R.string.link_options)
            TooltipBox(text = options) {
                BarIconButton(onClick = { onNavigate(AppRoute.LinkOptions) }) {
                    Icon(MiuixIcons.Symbol.Settings.vector(), options, tint = colors.content)
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = readablePadding(padding, maxWidth)) {
                item(key = "profile") {
                    ProfileHeader(
                        name = nickname,
                        avatar = account?.avatar,
                        level = if (hasProfile) points?.level ?: 0 else 0,
                        subtitle = when {
                            nickname == null -> stringResource(R.string.account_tap_login)
                            hasProfile -> "@" + (account?.handle ?: ui.handle)
                            else -> stringResource(R.string.account_profile)
                        },
                        onClick = openProfile,
                    )
                }
                if (hasProfile) item(key = "stats") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Stat(postCount, stringResource(R.string.mine_posts_stat), openMine)
                        social?.let {
                            Stat(it.followers, stringResource(R.string.followers)) { showing = FollowList.Followers }
                            Stat(it.following, stringResource(R.string.following)) { showing = FollowList.Following }
                        }
                        Stat(friendCount, stringResource(R.string.tab_friends))
                    }
                }
                item(key = "experience") { ExperienceCard(loads) }
                item(key = "shelves") { ForumShelves(loads, onAccount = openAccount, onNavigate = onNavigate) }

                item { SectionTitle(stringResource(R.string.mine_content)) }
                item {
                    ListCard(CardModifier) {
                        ArrowPreference(
                            title = stringResource(R.string.forum_board_mine),
                            startAction = { ItemIcon(PostsIcon) },
                            endActions = { Value(postCount?.toString()) },
                            onClick = openMine,
                        )
                        ui.interactions?.let { count ->
                            ArrowPreference(
                                title = stringResource(R.string.interactions),
                                startAction = { ItemIcon(top.mccampfire.app.feature.settings.NoticeIcon) },
                                endActions = { top.mccampfire.app.feature.friends.UnreadBadge(count) },
                                onClick = { onNavigate(AppRoute.Interactions) },
                            )
                        }
                        ArrowPreference(
                            title = stringResource(R.string.account_profile),
                            startAction = { ItemIcon(LinkIcons.playerName) },
                            onClick = openAccount,
                        )
                        ArrowPreference(
                            title = stringResource(R.string.games_title),
                            startAction = { ItemIcon(LinkIcons.games) },
                            onClick = { onNavigate(AppRoute.GameFolders) },
                        )
                    }
                }

                item { SectionTitle(stringResource(R.string.tab_home)) }
                item {
                    ListCard(CardModifier) {
                        ArrowPreference(
                            title = stringResource(R.string.room_settings),
                            startAction = { ItemIcon(LinkIcons.room) },
                            onClick = { onNavigate(AppRoute.RoomSettings) },
                        )
                        ArrowPreference(
                            title = stringResource(R.string.allowlist),
                            startAction = { ItemIcon(LinkIcons.allowlist) },
                            onClick = { onNavigate(AppRoute.Allowlist) },
                        )
                        ArrowPreference(
                            title = stringResource(R.string.diag_title),
                            startAction = { ItemIcon(LinkIcons.diagnostics) },
                            onClick = { onNavigate(AppRoute.Diagnostics) },
                        )
                        ArrowPreference(
                            title = stringResource(R.string.link_log),
                            startAction = { ItemIcon(LinkIcons.log) },
                            onClick = { onNavigate(AppRoute.LinkLog) },
                        )
                    }
                }
            }
        }
    }
}

/** A large number with its label; opens a page when [onClick] is given. */
@Composable
private fun Stat(value: Int?, label: String, onClick: (() -> Unit)? = null) {
    val colors = ZeroTheme.colors
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(value?.toString() ?: "—", Modifier.alignByBaseline(), fontSize = 22.sp,
            fontWeight = FontWeight.Bold, color = colors.content)
        Text(label, Modifier.alignByBaseline(), fontSize = 13.sp, color = colors.contentMuted)
    }
}

/** Value shown before the arrow of a row. */
@Composable
private fun Value(text: String?) {
    Text(text ?: "—", fontSize = 15.sp, color = ZeroTheme.colors.contentMuted)
}
