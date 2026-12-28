package top.mccampfire.app.feature.friends

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.ReadableContentWidth
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.FloatingPanel
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.feature.forum.fieldStyle
import top.mccampfire.app.friends.Group
import top.mccampfire.app.friends.GroupRole
import top.mccampfire.app.friends.MessageReply
import top.mccampfire.app.ui.glass.*
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.animatedColor

@Composable
private fun noticeRead(account: String, group: Group): MutableState<Long> {
    val prefs = LocalContext.current.getSharedPreferences("group_notices", Context.MODE_PRIVATE)
    val key = "$account/${group.id}/${group.joined}"
    val read = remember(key) { mutableStateOf(prefs.getLong(key, 0)) }
    DisposableEffect(key) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { store, name ->
            if (name == key) read.value = store.getLong(key, 0)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(key, read.value) {
        if (read.value > prefs.getLong(key, 0)) prefs.edit().putLong(key, read.value).apply()
    }
    return read
}

/** The notice of a group; the owner and the admins can write it here. */
@Composable
internal fun GroupNoticePage(id: String, back: () -> Unit) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val group = ui.group(id)
    if (group == null) {
        LaunchedEffect(id) { back() }
        return
    }
    var read by noticeRead(ui.myId, group)
    LaunchedEffect(group.announcementVersion) { read = group.announcementVersion }
    val staff = group.role != GroupRole.Member
    var editing by rememberSaveable(id, staff) { mutableStateOf(false) }
    var value by rememberSaveable(id) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val changed = value.trim() != group.announcement.trim()
    val plain = isPlainStyle()

    fun write() {
        value = group.announcement
        error = null
        editing = true
    }

    fun leave() {
        when {
            !editing -> back()
            saving -> Unit
            changed -> discarding = true
            else -> editing = false
        }
    }

    fun publish() {
        if (saving || !changed) return
        keyboard?.hide()
        saving = true
        scope.launch {
            error = friends.groupAct("announcement", id, "text" to value.trim())
            saving = false
            if (error == null) editing = false
        }
    }

    BackHandler(enabled = editing) { leave() }
    PageFrame(
        title = stringResource(if (editing) R.string.notice_edit else R.string.social_notice),
        onBack = ::leave,
        closes = editing,
        plain = plain,
        actions = when {
            !staff -> null
            editing -> ({ BarAction(stringResource(if (value.isBlank() && group.announcement.isNotBlank()) R.string.account_save else R.string.forum_publish), onClick = ::publish, ready = changed && !saving, busy = saving) })
            group.announcement.isBlank() -> null
            else -> ({ BarIconButton(onClick = ::write) { Icon(painterResource(R.drawable.ic_compose), stringResource(R.string.notice_edit), Modifier.size(24.dp), tint = ZeroTheme.colors.content) } })
        },
    ) { pad ->
        Swap(editing, Modifier.fillMaxSize()) { writing ->
            if (writing) NoticeEditor(value, { value = it }, !saving, error, plain, pad)
            else NoticeText(group, if (staff) ::write else null, plain, pad)
        }
    }
    if (discarding) ConfirmDialog(
        title = stringResource(R.string.forum_discard),
        message = stringResource(R.string.forum_discard_note),
        confirmText = stringResource(R.string.forum_discard),
        onDismiss = { discarding = false },
        onConfirm = {
            discarding = false
            editing = false
        },
    )
}

private const val NoticeLimit = 500

/** The notice as every member reads it; [onWrite] starts one where there is none. */
@Composable
private fun NoticeText(group: Group, onWrite: (() -> Unit)?, plain: Boolean, pad: PaddingValues) {
    val colors = ZeroTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad), horizontalAlignment = Alignment.CenterHorizontally) {
        if (group.announcement.isBlank()) {
            PlainEmpty(
                icon = R.drawable.ic_interactions,
                text = stringResource(if (onWrite == null) R.string.notice_empty else R.string.notice_empty_staff),
                action = onWrite?.let { stringResource(R.string.notice_write) },
                onAction = { onWrite?.invoke() },
            )
            return@Column
        }
        val body: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GroupAvatar(group.id, group.avatarTag, 40.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(group.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.notice_readers), fontSize = 13.sp, color = colors.contentMuted, maxLines = 1)
                }
            }
            SelectionContainer(Modifier.padding(top = 18.dp)) {
                Text(group.announcement, fontSize = 17.sp, lineHeight = 28.sp, color = colors.content)
            }
        }
        val width = Modifier.widthIn(max = ReadableContentWidth).fillMaxWidth()
        if (plain) Column(width.padding(horizontal = PlainMargin, vertical = 14.dp)) { body() }
        else Card(width.padding(horizontal = 12.dp, vertical = 6.dp), contentPadding = PaddingValues(18.dp)) { body() }
    }
}

/** A sheet without a frame for the text of the notice, with its length below. */
@Composable
private fun NoticeEditor(value: String, onChange: (String) -> Unit, enabled: Boolean, error: String?, plain: Boolean, pad: PaddingValues) {
    val colors = ZeroTheme.colors
    val field = remember { FocusRequester() }
    var text by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val length = text.text.codePointCount(0, text.text.length)
    LaunchedEffect(Unit) {
        delay(260)
        field.requestFocus()
    }
    Column(
        Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val width = Modifier.widthIn(max = ReadableContentWidth).fillMaxWidth()
        RevealBanner(error?.let { stringResource(friendError(it)) }, width.padding(horizontal = 12.dp, vertical = 6.dp))
        val sheet: @Composable (Modifier) -> Unit = { modifier ->
            BasicTextField(
                value = text,
                onValueChange = {
                    if (it.text.codePointCount(0, it.text.length) <= NoticeLimit) {
                        text = it
                        onChange(it.text)
                    }
                },
                enabled = enabled,
                textStyle = fieldStyle(17.sp, 28.sp, colors.content),
                cursorBrush = SolidColor(colors.accent),
                modifier = modifier.focusRequester(field),
                decorationBox = { inner ->
                    if (text.text.isEmpty()) Text(stringResource(R.string.notice_hint), style = fieldStyle(17.sp, 28.sp, colors.contentMuted), color = colors.contentMuted.copy(alpha = 0.6f))
                    inner()
                },
            )
        }
        if (plain) sheet(width.weight(1f).padding(horizontal = PlainMargin, vertical = 14.dp))
        else Card(width.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp), contentPadding = PaddingValues(18.dp)) { sheet(Modifier.fillMaxSize()) }
        Text(
            text = "$length / $NoticeLimit",
            fontSize = 13.sp,
            color = animatedColor(if (length >= NoticeLimit) colors.danger else colors.contentMuted).value,
            modifier = Modifier.align(Alignment.End).padding(horizontal = PlainMargin, vertical = 10.dp),
        )
    }
}

@Composable
private fun CloseSocial(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Icon(painterResource(R.drawable.ic_cross), stringResource(R.string.close), Modifier.size(18.dp), tint = ZeroTheme.colors.contentMuted)
    }
}

@Composable
internal fun NoticeStrip(account: String, group: Group, panel: PanelBackdrop, open: () -> Unit) {
    var read by noticeRead(account, group)
    if (group.announcement.isBlank() || read >= group.announcementVersion) return
    val row: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.social_notice), color = ZeroTheme.colors.accent, fontSize = 13.sp)
            Text(group.announcement.lineSequence().first(), Modifier.weight(1f).padding(start = 8.dp),
                color = ZeroTheme.colors.content, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            CloseSocial { read = group.announcementVersion }
        }
    }
    val margin = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    if (isGlassStyle()) FloatingPanel(panel, margin.fillMaxWidth(), cornerRadius = 18.dp) {
        Box(Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) { row() }
    } else Card(modifier = margin.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { row() }
}

@Composable
internal fun Quoted(reply: MessageReply, mine: Boolean, name: String, jump: () -> Unit) {
    val colors = ZeroTheme.colors
    val title = if (mine) colors.onAccent.copy(alpha = 0.94f) else colors.content
    val ink = if (mine) colors.onAccent.copy(alpha = 0.78f) else colors.contentMuted
    Row(Modifier.padding(bottom = 6.dp).height(IntrinsicSize.Min).clickable(enabled = reply.visible(), onClick = jump)) {
        Spacer(Modifier.width(2.dp).fillMaxHeight().background(ink))
        Column(Modifier.padding(start = 8.dp)) {
            if (reply.visible()) Text(name, fontSize = 12.sp, color = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (reply.visible()) reply.text else stringResource(R.string.social_missing),
                fontSize = 13.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ReplyStrip(reply: MessageReply, cancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(reply.name, fontSize = 13.sp, color = ZeroTheme.colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(reply.text, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CloseSocial(cancel)
    }
}
