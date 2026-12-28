package top.mccampfire.app.feature.friends

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.CardSlice
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconHue
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ListRow
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SettingIcon
import com.zeroui.kit.components.SlicePosition
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.NoticeIcon
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.feature.welcome.requestBackgroundRun
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.MessageService
import top.mccampfire.app.friends.anyNotices
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.navigation.FriendSection
import top.mccampfire.app.ui.ItemIcon
import top.mccampfire.app.ui.ItemRowIcon
import top.mccampfire.app.ui.StatusRow
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.Pop
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.RollingText
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Privacy
import top.yukonga.miuix.kmp.icon.symbol.QuickNotes

private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

private val PrivacyIcon = ItemRowIcon(SettingIcon({ MiuixIcons.Symbol.Privacy.vector() }, { MiuixIcons.Symbol.Privacy.vector() }, IconHue.Blue), R.drawable.item_invisibility)
private val ChatIcon = ItemRowIcon(SettingIcon({ MiuixIcons.Symbol.QuickNotes.vector() }, { MiuixIcons.Symbol.QuickNotes.vector() }, IconHue.Green), R.drawable.item_writable_book)
private val BlockedIcon = ItemRowIcon(SettingIcon({ MiuixIcons.Symbol.Blocklist.vector() }, { MiuixIcons.Symbol.Blocklist.vector() }, IconHue.Red), R.drawable.item_iron_door)

/** What friends may see, with its label. */
private val ShareChoices = listOf(
    "all" to R.string.friends_share_all,
    "online" to R.string.friends_share_online,
    "none" to R.string.friends_share_none,
)

/** Title of a group of the friend settings. */
internal val FriendSection.title: Int
    get() = when (this) {
        FriendSection.Privacy -> R.string.options_privacy
        FriendSection.Notices -> R.string.friends_noticeheader
        FriendSection.Chat -> R.string.friends_inputheader
        FriendSection.Blocked -> R.string.friends_blocklist
    }

/** The groups of the friend settings. */
@Composable
fun FriendOptionsPage(pad: PaddingValues, onNavigate: (AppRoute) -> Unit) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    RefreshFriends(friends)
    val open = { section: FriendSection -> onNavigate(AppRoute.FriendOption(section)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
        ListCard(BlockModifier) {
            StatusRow(
                title = stringResource(FriendSection.Privacy.title),
                summary = ShareChoices.firstOrNull { it.first == ui.share }?.let { stringResource(it.second) },
                startAction = { ItemIcon(PrivacyIcon) },
                opens = true,
                onClick = { open(FriendSection.Privacy) },
            )
            ArrowPreference(
                title = stringResource(FriendSection.Notices.title),
                summary = stringResource(R.string.options_notices_sub),
                startAction = { ItemIcon(NoticeIcon) },
                onClick = { open(FriendSection.Notices) },
            )
            ArrowPreference(
                title = stringResource(FriendSection.Chat.title),
                summary = stringResource(R.string.options_chat_sub),
                startAction = { ItemIcon(ChatIcon) },
                onClick = { open(FriendSection.Chat) },
            )
        }
        ListCard(BlockModifier) {
            ArrowPreference(
                title = stringResource(FriendSection.Blocked.title),
                startAction = { ItemIcon(BlockedIcon) },
                endActions = {
                    RollingText(ui.blocked.size.toString()) { Text(text = it, fontSize = 15.sp, color = ZeroTheme.colors.contentMuted) }
                },
                onClick = { open(FriendSection.Blocked) },
            )
        }
    }
}

/** One group of the friend settings. */
@Composable
fun FriendOptionPage(pad: PaddingValues, section: FriendSection) = when (section) {
    FriendSection.Privacy -> PrivacyOptions(pad)
    FriendSection.Notices -> NoticeOptions(pad)
    FriendSection.Chat -> ChatOptions(pad)
    FriendSection.Blocked -> BlockedPeople(pad)
}

/** Small text below a card. */
@Composable
private fun CardNote(text: String) = Text(
    text = text,
    fontSize = 13.sp,
    lineHeight = 19.sp,
    color = ZeroTheme.colors.contentMuted,
    modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
)

@Composable
private fun OptionColumn(pad: PaddingValues, error: String?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
        RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth())
        content()
    }
}

@Composable
private fun PrivacyOptions(pad: PaddingValues) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var changing by remember { mutableStateOf(false) }
    OptionColumn(pad, error) {
        SectionTitle(stringResource(R.string.friends_share))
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
        CardNote(stringResource(R.string.friends_sharenote))
        ui.allowDirect?.let { allow ->
            SectionTitle(stringResource(R.string.options_direct))
            ListCard(BlockModifier) {
                SwitchPreference(
                    title = stringResource(R.string.profile_allow_direct),
                    checked = allow,
                    enabled = !changing && ui.stage == FriendsStage.Online,
                    onCheckedChange = { enabled ->
                        changing = true
                        scope.launch {
                            try {
                                error = friends.setAllowDirect(enabled)
                            } finally {
                                changing = false
                            }
                        }
                    },
                )
            }
            CardNote(stringResource(R.string.profile_direct_hint))
        }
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

@Composable
private fun NoticeOptions(pad: PaddingValues) {
    val context = LocalContext.current
    val controller = LocalAppController.current
    val notices = controller.observe { it.friendNotices }
    val muted = controller.observe { it.interactionsMuted }
    val anyNotices = controller.observe { it.anyNotices }
    val comments = controller.observe { it.commentNotices }
    val likes = controller.observe { it.likeNotices }
    val follows = controller.observe { it.followNotices }
    val realtime = controller.observe { it.friendRealtime }
    var exempt by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        exempt = context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
        onPauseOrDispose { }
    }
    OptionColumn(pad, null) {
        ListCard(BlockModifier) {
            SwitchPreference(title = stringResource(R.string.friends_noticeoption), checked = notices, onCheckedChange = controller::setFriendNotices)
        }
        SectionTitle(stringResource(R.string.interactions))
        ListCard(BlockModifier) {
            SwitchPreference(
                title = stringResource(R.string.interaction_mute),
                summary = stringResource(R.string.interaction_mute_hint),
                checked = muted,
                onCheckedChange = controller::setInteractionsMuted,
            )
            Reveal(!muted) {
                SwitchPreference(
                    title = stringResource(R.string.interaction_comments),
                    summary = stringResource(R.string.interaction_comment_hint),
                    checked = comments,
                    onCheckedChange = controller::setCommentNotices,
                )
                SwitchPreference(title = stringResource(R.string.interaction_likes), checked = likes, onCheckedChange = controller::setLikeNotices)
                SwitchPreference(title = stringResource(R.string.interaction_follows), checked = follows, onCheckedChange = controller::setFollowNotices)
            }
        }
        SectionTitle(stringResource(R.string.options_background))
        ListCard(BlockModifier) {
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
            Reveal((realtime || anyNotices) && !exempt) {
                ArrowPreference(
                    title = stringResource(R.string.friends_battery),
                    summary = stringResource(R.string.friends_battery_sub),
                    onClick = { requestBackgroundRun(context) },
                )
            }
        }
        Reveal(anyNotices && !realtime) { CardNote(stringResource(R.string.friends_checknote)) }
    }
}

@Composable
private fun ChatOptions(pad: PaddingValues) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val controller = LocalAppController.current
    val signedIn by friends.observe { it.myId.isNotEmpty() }
    val sendButton = controller.observe { it.chatSendButton }
    val scope = rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }
    OptionColumn(pad, null) {
        ListCard(BlockModifier) {
            SwitchPreference(
                title = stringResource(R.string.friends_sendbutton),
                summary = stringResource(R.string.friends_sendbutton_sub),
                checked = sendButton,
                onCheckedChange = controller::setChatSendButton,
            )
        }
        if (signedIn) {
            SectionTitle(stringResource(R.string.friends_history))
            ListCard(BlockModifier) { DangerRow(stringResource(R.string.friends_cleardevice)) { clearing = true } }
        }
    }
    if (clearing) ConfirmDialog(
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

@Composable
private fun BlockedPeople(pad: PaddingValues) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val arrivals = remember(list) { Arrivals(list, first = ui.blocked.map { it.id }) }
    LazyColumn(modifier = Modifier.fillMaxSize(), state = list, contentPadding = pad) {
        item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
        if (ui.blocked.isEmpty()) item(key = "none") {
            PlainEmpty(R.drawable.ic_person, stringResource(R.string.friends_noblocked), movingRow().arriving(arrivals, "none"))
        }
        itemsIndexed(ui.blocked, key = { _, person -> person.id }) { index, person ->
            CardSlice(
                position = SlicePosition.of(index, ui.blocked.size),
                modifier = movingRow().arriving(arrivals, person.id).padding(horizontal = 12.dp).fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PersonLine(person, null, Modifier.weight(1f))
                    TextButton(text = stringResource(R.string.friends_unblock), onClick = { scope.launch { error = friends.act("unblock", person.id) } })
                }
            }
        }
    }
}
