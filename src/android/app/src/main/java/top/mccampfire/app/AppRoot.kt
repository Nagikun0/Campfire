package top.mccampfire.app

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.motion.ZeroMotion
import com.zeroui.kit.navigation.PageTransition
import com.zeroui.kit.navigation.ZeroNavHost
import com.zeroui.kit.navigation.page
import com.zeroui.kit.navigation.pushUnique
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import top.mccampfire.app.feature.forum.ForumDraftsPage
import top.mccampfire.app.feature.forum.ForumNewPage
import top.mccampfire.app.feature.forum.ForumPostPage
import top.mccampfire.app.feature.forum.UserProfilePage
import top.mccampfire.app.feature.forum.ForumSavedPage
import top.mccampfire.app.feature.forum.ForumStaffPage
import top.mccampfire.app.feature.friends.ChatPage
import top.mccampfire.app.feature.friends.FriendAddPage
import top.mccampfire.app.feature.friends.FriendOptionPage
import top.mccampfire.app.feature.friends.FriendOptionsPage
import top.mccampfire.app.feature.friends.FriendRequestsPage
import top.mccampfire.app.feature.friends.GroupInfoPage
import top.mccampfire.app.feature.friends.GroupInvitePage
import top.mccampfire.app.feature.friends.GroupManagePage
import top.mccampfire.app.feature.friends.GroupMembersPage
import top.mccampfire.app.feature.friends.title
import top.mccampfire.app.feature.linksettings.AllowlistPage
import top.mccampfire.app.feature.linksettings.DiagnosticsPage
import top.mccampfire.app.feature.linksettings.GameFoldersPage
import top.mccampfire.app.feature.linksettings.LinkLogPage
import top.mccampfire.app.feature.linksettings.LinkOptionsPage
import top.mccampfire.app.feature.linksettings.NodesPage
import top.mccampfire.app.feature.lobby.LobbyPublishPage
import top.mccampfire.app.feature.lobby.LobbyRoomPage
import top.mccampfire.app.feature.main.MainScreen
import top.mccampfire.app.feature.room.HostPage
import top.mccampfire.app.feature.room.JoinPage
import top.mccampfire.app.feature.room.RoomPage
import top.mccampfire.app.feature.room.RoomSettingsPage
import top.mccampfire.app.feature.settings.AboutPage
import top.mccampfire.app.ui.glass.PageSheetHost
import top.mccampfire.app.feature.settings.AccountPage
import top.mccampfire.app.feature.settings.AppSettingsPage
import top.mccampfire.app.feature.settings.ContributorsPage
import top.mccampfire.app.feature.settings.GlassIntensityPage
import top.mccampfire.app.feature.settings.HomeBackgroundPage
import top.mccampfire.app.feature.settings.LicensesPage
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.NavTabsPage
import top.mccampfire.app.feature.settings.ThemeSettingsPage
import top.mccampfire.app.feature.setup.AppearanceSetup
import top.mccampfire.app.feature.support.SupportPage
import top.mccampfire.app.feature.welcome.WelcomeScreen
import top.mccampfire.app.friends.FriendNotifier
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.navigation.chatId
import top.mccampfire.app.navigation.pageSwap
import top.mccampfire.app.navigation.rememberPageSwap
import top.mccampfire.app.ui.glass.PageFrame
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.nav.core.NavController
import top.yukonga.miuix.kmp.nav.core.rememberNavController

/** What the app shows at its root. */
private enum class RootStage { Welcome, Look, Main }

/** Chooses between the welcome flow, the appearance setup and the main navigation graph. */
@Composable
fun AppRoot(welcomeCompleted: Boolean, lookChosen: Boolean, pageTransition: PageTransition) {
    val context = LocalContext.current
    var permitted by remember { mutableStateOf(requiredPermissionsGranted(context)) }
    LifecycleResumeEffect(Unit) {
        permitted = requiredPermissionsGranted(context)
        onPauseOrDispose { }
    }
    AnimatedContent(
        targetState = when {
            !welcomeCompleted || !permitted -> RootStage.Welcome
            !lookChosen -> RootStage.Look
            else -> RootStage.Main
        },
        transitionSpec = { ZeroMotion.crossFade() },
        label = "appRoot",
    ) { stage ->
        when (stage) {
            RootStage.Welcome -> WelcomeScreen()
            RootStage.Look -> AppearanceSetup(onDone = LocalAppController.current::finishSetup)
            RootStage.Main -> PageSheetHost { AppNavGraph(pageTransition) }
        }
    }
}

/** True when the permissions the welcome flow requires are all granted. */
private fun requiredPermissionsGranted(context: android.content.Context): Boolean {
    val notifications = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    return notifications && top.mccampfire.app.link.LocalNetwork.isGranted(context)
}

@Composable
private fun AppNavGraph(pageTransition: PageTransition) {
    val controller = rememberNavController<AppRoute>(AppRoute.Main)
    val swap = rememberPageSwap(controller)
    val friends = (LocalContext.current.applicationContext as CampfireApp).container.friends
    val target by friends.target.collectAsStateWithLifecycle()
    val stage by remember(friends) { friends.state.map { it.stage }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(friends) { friends.state.value.stage })
    LaunchedEffect(target, stage) {
        val wanted = target ?: return@LaunchedEffect
        if (wanted.startsWith("interaction/")) {
            if (stage != top.mccampfire.app.friends.FriendsStage.Online) return@LaunchedEffect
            friends.openTarget(null)
            val message = friends.notificationTarget(wanted) ?: return@LaunchedEffect
            if (message.post > 0) controller.pushUnique(AppRoute.ForumPost(message.post, comment = message.comment))
            else controller.pushUnique(AppRoute.Interactions)
            return@LaunchedEffect
        }
        friends.openTarget(null)
        when (wanted) {
            FriendNotifier.TargetInteractions -> controller.pushUnique(AppRoute.Interactions)
            FriendNotifier.TargetRequests -> controller.pushUnique(AppRoute.FriendRequests)
            FriendNotifier.TargetFriends -> Unit
            else -> {
                val others = controller.backStack.takeLastWhile { page -> (page as? AppRoute)?.chatId.let { it != null && it != wanted } }
                if (others.size == 1) {
                    swap.replaceTop(AppRoute.FriendChat(wanted))
                } else {
                    repeat(others.size) { controller.pop() }
                    controller.openChat(wanted)
                }
            }
        }
    }
    val groups by remember(friends) { friends.state.map { it.groupChats }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(friends) { friends.state.value.groupChats })
    val former by remember(friends) { friends.state.map { ui -> ui.former.map { it.id } }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(emptyList())
    var known by remember { mutableStateOf(groups) }
    LaunchedEffect(groups, former) {
        val gone = known - groups.toSet()
        known = groups
        while ((controller.backStack.lastOrNull() as? AppRoute)?.chatId in gone) controller.pop()
        while ((controller.backStack.lastOrNull() as? AppRoute).let { it !is AppRoute.FriendChat && it?.chatId in former }) controller.pop()
    }
    ZeroNavHost(
        controller = controller,
        modifier = Modifier.pageSwap(swap, pageTransition),
        transition = pageTransition,
    ) {
        page<AppRoute.Main>(controller) {
            MainScreen(
                isActive = controller.backStack.size == 1,
                onNavigate = { route -> controller.pushUnique(route) },
            )
        }
        page<AppRoute.Join>(controller) {
            val link = (LocalContext.current.applicationContext as CampfireApp).container.link
            SettingsPage(controller, R.string.join_title) { padding ->
                JoinPage(
                    pad = padding,
                    onJoin = { code ->
                        link.join(code)
                        swap.replaceTop(AppRoute.Room)
                    },
                )
            }
        }
        page<AppRoute.Host>(controller) {
            val link = (LocalContext.current.applicationContext as CampfireApp).container.link
            SettingsPage(controller, R.string.host_title) { padding ->
                HostPage(
                    pad = padding,
                    onHost = { port ->
                        link.host(port)
                        swap.replaceTop(AppRoute.Room)
                    },
                    onHostBedrock = {
                        link.hostBedrock()
                        swap.replaceTop(AppRoute.Room)
                    },
                )
            }
        }
        page<AppRoute.Room>(controller) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.room_title, snackbar) { padding ->
                RoomPage(
                    pad = padding,
                    onBack = { controller.pop() },
                    onOpenLog = { controller.pushUnique(AppRoute.LinkLog) },
                    onRoomSettings = { controller.pushUnique(AppRoute.RoomSettings) },
                    onLobbyPublish = { controller.pushUnique(AppRoute.LobbyPublish) },
                    onDiagnostics = { controller.pushUnique(AppRoute.Diagnostics) },
                    onGameFolders = { controller.pushUnique(AppRoute.GameFolders) },
                    toast = { message -> scope.launch { snackbar.showSnackbar(message) } },
                )
            }
        }
        page<AppRoute.RoomSettings>(controller) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.room_settings, snackbar) { padding ->
                RoomSettingsPage(padding, toast = { message -> scope.launch { snackbar.showSnackbar(message) } })
            }
        }
        page<AppRoute.LobbyPublish>(controller) {
            SettingsPage(controller, R.string.lobby_publish) { padding ->
                LobbyPublishPage(padding, onRoomSettings = { controller.pushUnique(AppRoute.RoomSettings) })
            }
        }
        page<AppRoute.Allowlist>(controller) {
            SettingsPage(controller, R.string.allowlist) { padding -> AllowlistPage(padding) }
        }
        page<AppRoute.GameFolders>(controller) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.games_title, snackbar) { padding ->
                GameFoldersPage(padding, toast = { message -> scope.launch { snackbar.showSnackbar(message) } })
            }
        }
        page<AppRoute.Diagnostics>(controller) {
            SettingsPage(controller, R.string.diag_title) { padding -> DiagnosticsPage(padding) }
        }
        page<AppRoute.FriendChat>(controller) { route ->
            ChatPage(
                peer = route.id,
                onBack = { controller.pop() },
                onInfo = { controller.pushUnique(AppRoute.GroupInfo(route.id)) },
                onNavigate = { target -> if (target is AppRoute.FriendChat) controller.openChat(target.id) else controller.pushUnique(target) },
                onRoom = { controller.pushUnique(AppRoute.Room) },
            )
        }
        page<AppRoute.GroupNew>(controller) {
            SettingsPage(controller, R.string.groups_new) { padding ->
                GroupInvitePage(padding, group = null, onDone = { group -> swap.replaceTop(AppRoute.FriendChat(group)) })
            }
        }
        page<AppRoute.GroupInvite>(controller) { route ->
            val context = LocalContext.current
            SettingsPage(controller, R.string.groups_choose) { padding ->
                GroupInvitePage(padding, group = route.id, onDone = {
                    Toast.makeText(context, R.string.groups_invited, Toast.LENGTH_SHORT).show()
                    controller.pop()
                })
            }
        }
        page<AppRoute.GroupNotice>(controller) { route ->
            top.mccampfire.app.feature.friends.GroupNoticePage(route.id) { controller.pop() }
        }
        page<AppRoute.GroupInfo>(controller) { route ->
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.groups_info, snackbar) { padding ->
                GroupInfoPage(
                    pad = padding,
                    id = route.id,
                    onInvite = { controller.pushUnique(AppRoute.GroupInvite(route.id)) },
                    onNavigate = { target -> if (target is AppRoute.FriendChat) controller.openChat(target.id) else controller.pushUnique(target) },
                    toast = { message -> scope.launch { snackbar.showSnackbar(message) } },
                )
            }
        }
        page<AppRoute.GroupMembers>(controller) { route ->
            val context = LocalContext.current
            GroupMembersPage(
                id = route.id,
                onBack = { controller.pop() },
                onInvite = { controller.pushUnique(AppRoute.GroupInvite(route.id)) },
                onNavigate = { target -> if (target is AppRoute.FriendChat) controller.openChat(target.id) else controller.pushUnique(target) },
                toast = { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() },
            )
        }
        page<AppRoute.GroupManage>(controller) { route ->
            SettingsPage(controller, R.string.group_manage) { padding -> GroupManagePage(padding, route.id, onBack = { controller.pop() }) }
        }
        page<AppRoute.FriendAdd>(controller) {
            FriendAddPage(onBack = { controller.pop() }, onChat = { peer -> swap.replaceTop(AppRoute.FriendChat(peer)) })
        }
        page<AppRoute.FriendRequests>(controller) {
            SettingsPage(controller, R.string.groups_pending) { padding -> FriendRequestsPage(padding) }
        }
        page<AppRoute.FriendOptions>(controller) {
            SettingsPage(controller, R.string.friends_options) { padding -> FriendOptionsPage(padding, onNavigate = { controller.pushUnique(it) }) }
        }
        page<AppRoute.FriendOption>(controller) { route ->
            SettingsPage(controller, route.section.title) { padding -> FriendOptionPage(padding, route.section) }
        }
        page<AppRoute.Interactions>(controller) {
            top.mccampfire.app.feature.forum.InteractionPageScreen({ controller.pop() }, { controller.pushUnique(it) })
        }
        page<AppRoute.ForumPost>(controller) { route ->
            ForumPostPage(
                id = route.id,
                targetId = route.comment,
                answering = route.reply,
                onBack = { controller.pop() },
                onOpenChat = { controller.openChat(it) },
                onOpenPost = { id -> controller.pushUnique(AppRoute.ForumPost(id, route.depth + 1)) },
                onOpenProfile = { user -> controller.pushUnique(AppRoute.UserProfile(user, route.depth)) },
                onEdit = { controller.pushUnique(AppRoute.ForumEdit(route.id)) },
            )
        }
        page<AppRoute.UserProfile>(controller) { route ->
            UserProfilePage(
                user = route.user,
                onProfile = { controller.pushUnique(AppRoute.UserProfile(it, route.depth + 1)) },
                onBack = { controller.pop() },
                onChat = { controller.openChat(it) },
                onPost = { controller.pushUnique(AppRoute.ForumPost(it, route.depth + 1)) },
                onMine = { controller.pushUnique(AppRoute.ForumMine) },
                onAccount = { controller.pushUnique(AppRoute.Account) },
            )
        }
        page<AppRoute.ForumDrafts>(controller) {
            ForumDraftsPage(onBack = { controller.pop() }, onOpen = { controller.pushUnique(AppRoute.ForumNew(it)) })
        }
        page<AppRoute.ForumSaved>(controller) {
            ForumSavedPage(onBack = { controller.pop() }, onOpen = { controller.pushUnique(AppRoute.ForumPost(it)) })
        }
        page<AppRoute.ForumMine>(controller) {
            ForumSavedPage(mine = true, onBack = { controller.pop() }, onOpen = { controller.pushUnique(AppRoute.ForumPost(it)) })
        }
        page<AppRoute.ForumEdit>(controller) { route ->
            ForumNewPage(id = "", editing = route.post, onBack = { controller.pop() }, onDone = { controller.pop() })
        }
        page<AppRoute.ForumStaff>(controller) {
            ForumStaffPage(onBack = { controller.pop() }, onOpen = { controller.pushUnique(AppRoute.ForumPost(it)) })
        }
        page<AppRoute.ForumNew>(controller) { route ->
            ForumNewPage(
                id = route.draft,
                onBack = { controller.pop() },
                onDone = { post -> swap.replaceTop(AppRoute.ForumPost(post)) },
            )
        }
        page<AppRoute.LobbyRoom>(controller) { route ->
            val link = (LocalContext.current.applicationContext as CampfireApp).container.link
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.lobby_room_title, snackbar) { padding ->
                LobbyRoomPage(
                    onHidden = { controller.pop() },
                    pad = padding,
                    roomId = route.id,
                    onJoin = { code ->
                        link.join(code)
                        swap.replaceTop(AppRoute.Room)
                    },
                    toast = { message -> scope.launch { snackbar.showSnackbar(message) } },
                )
            }
        }
        page<AppRoute.Nodes>(controller) {
            SettingsPage(controller, R.string.nodes_title) { padding -> NodesPage(padding) }
        }
        page<AppRoute.LinkLog>(controller) {
            SettingsPage(controller, R.string.link_log) { padding -> LinkLogPage(padding) }
        }
        page<AppRoute.Account>(controller) {
            SettingsPage(controller, R.string.account_page) { padding ->
                AccountPage(padding, onSignedOut = {
                    controller.pop()
                    if (controller.backStack.lastOrNull() is AppRoute.UserProfile) controller.pop()
                })
            }
        }
        page<AppRoute.LinkOptions>(controller) {
            SettingsPage(controller, R.string.link_options) { padding ->
                LinkOptionsPage(padding, onNavigate = { controller.pushUnique(it) })
            }
        }
        page<AppRoute.AppSettings>(controller) {
            SettingsPage(controller, R.string.app_settings) { padding ->
                AppSettingsPage(
                    pad = padding,
                    onTheme = { controller.pushUnique(AppRoute.Theme) },
                    onSupport = { controller.pushUnique(AppRoute.Support) },
                    onAbout = { controller.pushUnique(AppRoute.About) },
                )
            }
        }
        page<AppRoute.Theme>(controller) {
            SettingsPage(controller, R.string.theme_settings) { padding ->
                ThemeSettingsPage(
                    pad = padding,
                    onGlassIntensity = { controller.pushUnique(AppRoute.GlassIntensity) },
                    onNavTabs = { controller.pushUnique(AppRoute.NavTabs) },
                    onHomeBackground = { controller.pushUnique(AppRoute.HomeBackground) },
                )
            }
        }
        page<AppRoute.NavTabs>(controller) {
            SettingsPage(controller, R.string.nav_tabs_title) { padding -> NavTabsPage(padding) }
        }
        page<AppRoute.HomeBackground>(controller) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.home_bg_title, snackbar) { padding ->
                HomeBackgroundPage(
                    pad = padding,
                    toast = { message -> scope.launch { snackbar.showSnackbar(message) } },
                )
            }
        }
        page<AppRoute.GlassIntensity>(controller) {
            SettingsPage(controller, R.string.glass_intensity) { padding -> GlassIntensityPage(padding) }
        }
        page<AppRoute.About>(controller) {
            SettingsPage(controller, R.string.about) { padding ->
                AboutPage(
                    pad = padding,
                    onLicenses = { controller.pushUnique(AppRoute.Licenses) },
                    onContributors = { controller.pushUnique(AppRoute.Contributors) },
                )
            }
        }
        page<AppRoute.Licenses>(controller) {
            SettingsPage(controller, R.string.open_source_licenses) { padding -> LicensesPage(padding) }
        }
        page<AppRoute.Contributors>(controller) {
            SettingsPage(controller, R.string.contributors_title) { padding -> ContributorsPage(padding) }
        }
        page<AppRoute.Support>(controller) {
            SettingsPage(controller, R.string.support_title) { padding -> SupportPage(padding) }
        }
    }
}

/** Shows the chat of [peer], going back to it when it is already open. */
private fun NavController.openChat(peer: String) {
    val route = AppRoute.FriendChat(peer)
    if (route in backStack) while (backStack.lastOrNull() != route) pop() else pushUnique(route)
}

@Composable
private fun SettingsPage(
    controller: NavController,
    titleRes: Int,
    snackbar: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    PageFrame(
        title = stringResource(titleRes),
        onBack = { controller.pop() },
        bottomInset = 96.dp,
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) { content(readablePadding(padding, maxWidth)) }
    }
}
