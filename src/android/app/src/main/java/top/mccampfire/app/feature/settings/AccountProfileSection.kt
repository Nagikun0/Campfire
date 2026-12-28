package top.mccampfire.app.feature.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.*
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.delayedFadeIn
import com.zeroui.kit.motion.rememberLastNonNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.mccampfire.app.R
import top.mccampfire.app.data.AccountProfile
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.data.LoginDevice
import top.mccampfire.app.feature.forum.forumError
import top.mccampfire.app.feature.friends.LoadFailed
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.friends.FollowList
import top.mccampfire.app.friends.FollowStats
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.ui.StatusRow
import top.mccampfire.app.ui.motion.RevealRows

private enum class Edit(val action: String, val title: Int) {
    Nickname("rename", R.string.account_edit_name),
    Handle("handle", R.string.account_edit_id),
    Password("password", R.string.account_change_password),
    Email("email", R.string.account_bind_email),
    RemoveEmail("email_remove", R.string.account_remove_email),
    NewPassword("device_reset_finish", R.string.account_device_reset_open),
    Delete("delete", R.string.account_delete),
}

private fun formatDate(seconds: Long, time: Boolean = false): String =
    SimpleDateFormat(if (time) "yyyy-MM-dd HH:mm" else "yyyy-MM-dd", Locale.ROOT).format(Date(seconds * 1000L))

@Composable
internal fun ProfileSection(account: AccountProfile, onSignedOut: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Edit?>(null) }
    var sessions by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    fun toast(id: Int) = Toast.makeText(context, id, Toast.LENGTH_SHORT).show()
    fun perform(action: String, fields: JSONObject = JSONObject(), done: Int = R.string.account_updated) {
        working = true
        scope.launch {
            val result = AccountService.request(context.applicationContext, action, fields)
            working = false
            result.error?.let { toast(accountError(it)) }
            if (!result.hasSession) onSignedOut()
            else if (result.error == null && done != 0) toast(done)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            working = true
            val encoded = withContext(Dispatchers.IO) { runCatching { encodeAvatar(context, uri) }.getOrNull() }
            working = false
            if (encoded == null) toast(R.string.account_avatar)
            else perform("avatar", JSONObject().put("avatar", encoded))
        }
    }

    SectionTitle(stringResource(R.string.account_page))
    ListCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        ArrowPreference(
            title = stringResource(R.string.account_avatar_title),
            startAction = { Avatar(account.avatar) },
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = !working,
        )
        Reveal(account.avatar.isNotEmpty()) {
            ArrowPreference(
                title = stringResource(R.string.account_default_avatar),
                onClick = { perform("avatar", JSONObject().put("avatar", "")) },
                enabled = !working,
            )
        }
        StatusRow(
            opens = true,
            title = stringResource(R.string.account_nickname_label),
            summary = account.nickname,
            onClick = { editing = Edit.Nickname },
            enabled = !working,
        )
        StatusRow(
            opens = true,
            title = stringResource(R.string.account_handle_label),
            summary = account.handle,
            onClick = { editing = Edit.Handle },
            enabled = !working,
        )
        val email = rememberLastNonNull(account.email.takeIf { it.isNotEmpty() })
        Reveal(account.email.isNotEmpty()) { StatusRow(title = stringResource(R.string.account_email_label), summary = email) }
        if (account.createdAt > 0) {
            ListRow(title = stringResource(R.string.account_created), summary = formatDate(account.createdAt))
        }
    }
    val lastReset = rememberLastNonNull(account.reset)
    Reveal(account.reset != null) {
        val reset = lastReset ?: return@Reveal
        val open = reset.ready && reset.current
        SectionTitle(stringResource(R.string.account_reset))
        ListCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            ListRow(summary = stringResource(
                if (open) R.string.account_device_reset_ready
                else if (reset.current) R.string.account_device_reset_pending
                else R.string.account_device_reset_other,
                formatDate(if (open) reset.closesAt else reset.readyAt, time = true),
            ))
            Reveal(open) {
                ArrowPreference(title = stringResource(R.string.account_device_reset_open), enabled = !working,
                    onClick = { editing = Edit.NewPassword })
            }
            ArrowPreference(title = stringResource(R.string.account_device_reset_cancel), enabled = !working,
                onClick = { perform("device_reset_cancel", done = R.string.account_device_reset_cancelled) })
        }
    }
    val deletionAt = rememberLastNonNull(account.deletionAt.takeIf { it > 0 }) ?: 0
    Reveal(account.deletionAt > 0) {
        SectionTitle(stringResource(R.string.account_delete))
        ListCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            ListRow(summary = stringResource(R.string.account_delete_pending, formatDate(deletionAt, time = true)))
            ArrowPreference(title = stringResource(R.string.account_delete_cancel), enabled = !working,
                onClick = { perform("delete_cancel", done = R.string.account_delete_cancelled) })
        }
    }
    key(account.id) { FollowPrivacySection(account.id, enabled = !working) }
    SectionTitle(stringResource(R.string.account_manage))
    ListCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        ArrowPreference(title = stringResource(R.string.account_change_password), enabled = !working,
            onClick = { editing = Edit.Password })
        ArrowPreference(title = stringResource(R.string.account_sessions), enabled = !working,
            onClick = { sessions = true })
        StatusRow(
            opens = true,
            title = stringResource(if (account.email.isEmpty()) R.string.account_bind_email else R.string.account_change_email),
            summary = if (account.email.isEmpty()) stringResource(R.string.account_no_email) else null,
            enabled = !working,
            onClick = { editing = Edit.Email },
        )
        Reveal(account.email.isNotEmpty()) {
            ArrowPreference(title = stringResource(R.string.account_remove_email), enabled = !working, onClick = { editing = Edit.RemoveEmail })
        }
        Reveal(account.reset == null) {
            ArrowPreference(title = stringResource(R.string.account_device_reset), enabled = !working, onClick = { confirmReset = true })
        }
        ArrowPreference(title = stringResource(R.string.account_logout), enabled = !working, onClick = { perform("logout") })
        Reveal(account.deletionAt == 0L) {
            ArrowPreference(title = stringResource(R.string.account_delete), enabled = !working, onClick = { editing = Edit.Delete })
        }
    }
    editing?.let { mode -> EditDialog(mode, account) { editing = null } }
    if (sessions) SessionsSheet(onDismiss = { sessions = false }, onSignOutAll = {
        sessions = false
        confirmAll = true
    })
    if (confirmReset) ConfirmDialog(
        title = stringResource(R.string.account_device_reset),
        message = stringResource(R.string.account_device_reset_note),
        confirmText = stringResource(R.string.account_device_reset_start),
        onDismiss = { confirmReset = false },
        onConfirm = { confirmReset = false; perform("device_reset", done = 0) },
    )
    if (confirmAll) ConfirmDialog(
        title = stringResource(R.string.account_logout_all),
        message = stringResource(R.string.account_confirm_all),
        onDismiss = { confirmAll = false },
        onConfirm = { confirmAll = false; perform("logout_all") },
    )
}

@Composable
private fun FollowPrivacySection(user: String, enabled: Boolean) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    if (ui.myId != user || ui.communityVersion == 0) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val online = ui.stage == FriendsStage.Online
    var stats by remember { mutableStateOf<FollowStats?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(online, retry) {
        error = null
        stats = null
        if (online) {
            error = friends.profile(user) { stats = it.social }
            if (error == null && stats == null) error = "unavailable"
        }
    }
    val current = stats
    SectionTitle(stringResource(R.string.follow_privacy))
    ListCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        when {
            !online || error != null -> LoadFailed(error ?: "network") { friends.retry(); retry++ }
            current == null -> ListRow(summary = stringResource(R.string.loading))
            else -> FollowList.entries.forEach { kind ->
                val followers = kind == FollowList.Followers
                SwitchPreference(
                    title = stringResource(if (followers) R.string.show_followers else R.string.show_following),
                    checked = if (followers) current.showFollowers else current.showFollowing,
                    enabled = enabled && !saving,
                    onCheckedChange = { allow ->
                        saving = true
                        scope.launch {
                            try {
                                friends.showList(kind, allow) { stats = it }?.let {
                                    Toast.makeText(context, forumError(it), Toast.LENGTH_SHORT).show()
                                }
                            } finally {
                                saving = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun EditDialog(mode: Edit, account: AccountProfile, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = when (mode) {
        Edit.Nickname -> account.nickname
        Edit.Handle -> account.handle
        else -> ""
    }
    var value by remember { mutableStateOf(initial) }
    var current by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf("") }
    val countdown = rememberCountdown()
    val newPassword = mode == Edit.Password || mode == Edit.NewPassword
    val needsCurrent = mode != Edit.Nickname && mode != Edit.NewPassword
    val passwordOnly = mode == Edit.RemoveEmail || mode == Edit.Delete
    val ready = !saving && (passwordOnly || value.isNotBlank() && value.trim() != initial) &&
        (!needsCurrent || current.isNotEmpty()) && (!newPassword || confirm.isNotEmpty()) && (mode != Edit.Email || code.length == 6)
    val title = if (mode == Edit.Email && account.email.isNotEmpty()) R.string.account_change_email else mode.title

    ManagedDialog(onDismiss = onDismiss, title = stringResource(title), dismissible = !saving) {
        if (mode != Edit.Nickname) ProtectAccountWindow()
        val closer = this
        fun sendCode() {
            error = if (validEmail(value)) 0 else R.string.account_email
            if (error != 0) return
            saving = true
            scope.launch {
                val fields = JSONObject().put("email", value.trim()).put("password", current)
                val result = AccountService.request(context.applicationContext, "email_code", fields)
                saving = false
                if (result.error != null) error = accountError(result.error)
                else {
                    countdown.intValue = result.resendAfter
                    Toast.makeText(context, R.string.account_code_sent, Toast.LENGTH_LONG).show()
                }
            }
        }
        fun save() {
            if (!ready) return
            error = when {
                newPassword && passwordProblem(value, confirm) != 0 -> passwordProblem(value, confirm)
                mode == Edit.Password && current == value -> R.string.account_different
                mode == Edit.Email && !validEmail(value) -> R.string.account_email
                else -> 0
            }
            if (error != 0) return
            val fields = when (mode) {
                Edit.Nickname -> JSONObject().put("nickname", value.trim())
                Edit.Handle -> JSONObject().put("handle", value).put("password", current)
                Edit.Password -> JSONObject().put("nextPassword", value).put("password", current)
                Edit.Email -> JSONObject().put("email", value.trim()).put("code", code)
                Edit.RemoveEmail, Edit.Delete -> JSONObject().put("password", current)
                Edit.NewPassword -> JSONObject().put("password", value)
            }
            saving = true
            scope.launch {
                val result = AccountService.request(context.applicationContext, mode.action, fields)
                saving = false
                if (result.error == null) {
                    val done = when (mode) {
                        Edit.Email -> R.string.account_email_bound
                        Edit.RemoveEmail -> R.string.account_email_removed
                        Edit.Delete -> R.string.account_delete_requested
                        else -> R.string.account_updated
                    }
                    Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
                    closer.close(onDismiss)
                } else error = accountError(result.error)
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (mode == Edit.Nickname) {
                Field(R.string.account_nickname_label, value, !saving) { value = it.take(20); error = 0 }
            } else {
                AccountNote(when (mode) {
                    Edit.Handle -> R.string.account_edit_id_note
                    Edit.Email -> R.string.account_email_note
                    Edit.RemoveEmail -> R.string.account_remove_email_note
                    Edit.Delete -> R.string.account_delete_note
                    else -> R.string.account_password_note
                })
                Spacer(Modifier.height(12.dp))
                if (mode == Edit.Handle) {
                    Field(R.string.account_id_hint, value, !saving, KeyboardType.Ascii) {
                        value = it.filterNot(Char::isWhitespace).lowercase().take(20)
                        error = 0
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (needsCurrent) PasswordField(R.string.account_current_password, current, !saving, mode == Edit.Password || mode == Edit.Email,
                    { current = it; error = 0 }, ::save)
                if (mode == Edit.Email) {
                    Spacer(Modifier.height(12.dp))
                    Field(R.string.account_email_label, value, !saving, KeyboardType.Email) { value = it.take(254); error = 0 }
                    Spacer(Modifier.height(12.dp))
                    CodeRow(code, { code = it; error = 0 }, countdown.intValue, value.isNotBlank() && current.isNotEmpty(), !saving,
                        ImeAction.Done, ::sendCode)
                }
                if (newPassword) {
                    if (needsCurrent) Spacer(Modifier.height(12.dp))
                    PasswordField(R.string.account_new_password, value, !saving, true, { value = it; error = 0 }, ::save)
                    Spacer(Modifier.height(12.dp))
                    PasswordField(R.string.account_confirm, confirm, !saving, false, { confirm = it; error = 0 }, ::save)
                }
            }
            AccountError(if (error != 0) stringResource(error) else null, Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(20.dp))
            DialogButtons(
                confirmText = stringResource(if (passwordOnly) mode.title else R.string.account_save),
                confirmEnabled = ready,
                onConfirm = ::save,
                onCancel = { if (!saving) closer.close(onDismiss) },
            )
        }
    }
}

@Composable
private fun SessionsSheet(onDismiss: () -> Unit, onSignOutAll: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf(emptyList<LoginDevice>()) }
    var pending by remember { mutableStateOf<LoginDevice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    fun load(device: LoginDevice? = null) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            val result = if (device == null) AccountService.request(context.applicationContext, "sessions")
            else AccountService.request(context.applicationContext, "revoke", JSONObject().put("sessionId", device.id))
            busy = false
            if (result.error != null) error = accountError(result.error)
            else devices = result.devices
        }
    }
    LaunchedEffect(Unit) { load() }
    ManagedBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.account_sessions), dismissible = !busy) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Reveal(busy && devices.isEmpty()) { AccountNote(R.string.account_busy, Modifier.delayedFadeIn()) }
            AccountError(if (error != 0) stringResource(error) else null)
            Reveal(error != 0) { TextButton(stringResource(R.string.account_retry), { load() }, Modifier.fillMaxWidth()) }
            Reveal(devices.isNotEmpty()) {
                ListCard(Modifier.fillMaxWidth()) {
                    RevealRows(devices, keyOf = { it.id }) { device ->
                        val name = when (device.platform) {
                            "windows" -> "Windows"
                            "android" -> "Android"
                            else -> stringResource(R.string.account_device_unknown)
                        }
                        ListRow(
                            title = listOf(device.model, device.os.ifBlank { name }).filter { it.isNotBlank() }.joinToString(" · "),
                            summary = listOf(formatDate(device.createdAt, time = true), device.place,
                                device.app.takeIf { it.isNotBlank() }?.let { "v$it" }).filterNot { it.isNullOrBlank() }.joinToString(" · "),
                            endActions = if (device.current) { { Badge(stringResource(R.string.account_this_device)) } } else null,
                            onClick = if (device.current) null else ({ pending = device }),
                            enabled = !busy,
                        )
                    }
                }
            }
            LinkButton(R.string.account_logout_all, Modifier.fillMaxWidth().padding(vertical = 12.dp), !busy) {
                close(onSignOutAll)
            }
        }
        pending?.let { device ->
            ConfirmDialog(
                title = stringResource(R.string.account_revoke),
                message = formatDate(device.createdAt, time = true),
                confirmText = stringResource(R.string.account_revoke),
                onDismiss = { pending = null },
                onConfirm = { pending = null; load(device) },
            )
        }
    }
}
