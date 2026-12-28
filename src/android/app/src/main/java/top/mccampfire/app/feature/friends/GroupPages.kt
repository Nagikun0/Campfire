package top.mccampfire.app.feature.friends

import top.mccampfire.app.feature.forum.UserSheet
import top.mccampfire.app.navigation.AppRoute
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.CardSlice
import com.zeroui.kit.components.Checkbox
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SlicePosition
import com.zeroui.kit.components.Text
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.friends.CreateResult
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Group
import top.mccampfire.app.friends.GroupMember
import top.mccampfire.app.friends.GroupRole
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.motion.FadingButton
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.movingRow

private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
private val SliceModifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth()
private const val NameLimit = 20

/** How long a member can be muted, in minutes. */
private val MuteChoices = listOf(
    10 to R.string.groups_mute_10,
    60 to R.string.groups_mute_60,
    1440 to R.string.groups_mute_1440,
    10080 to R.string.groups_mute_10080,
)

private const val ReportNoteLimit = 200

internal val ReportReasons = listOf(
    "ad" to R.string.groups_report_ad,
    "abuse" to R.string.groups_report_abuse,
    "adult" to R.string.groups_report_adult,
    "fraud" to R.string.groups_report_fraud,
    "other" to R.string.groups_report_other,
)

/** Creates a group, or invites friends to [group]; [onDone] gets the id of the group. */
@Composable
fun GroupInvitePage(pad: PaddingValues, group: String?, onDone: (String) -> Unit) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val members = if (group == null) emptyList() else ui.members[group].orEmpty()
    val choices = remember(ui.friends, members) {
        val inside = members.mapTo(HashSet()) { it.person.id }
        ui.friends.filter { it.id !in inside }.sortedBy { it.nickname }
    }
    if (group != null) LaunchedEffect(group, ui.stage) { friends.loadMembers(group) }

    fun submit() {
        busy = true
        error = null
        scope.launch {
            val result = if (group == null) {
                friends.createGroup(name.trim(), picked)
            } else {
                CreateResult(error = friends.inviteToGroup(group, picked), group = group)
            }
            busy = false
            error = result.error
            if (result.error == null) result.group?.let(onDone)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = pad) {
            item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
            if (group == null) {
                item {
                    InputField(
                        value = name,
                        onValueChange = { name = it.take(NameLimit) },
                        label = stringResource(R.string.groups_namehint),
                        placeholder = true,
                        singleLine = true,
                        modifier = BlockModifier.fillMaxWidth(),
                    )
                }
                item { SectionTitle(stringResource(R.string.groups_choose)) }
            }
            item(key = "none") { RevealBanner(if (choices.isEmpty()) stringResource(R.string.groups_nonetoinvite) else null, BlockModifier.fillMaxWidth(), danger = false) }
            itemsIndexed(choices, key = { _, person -> person.id }) { index, person ->
                val chosen = person.id in picked
                CardSlice(
                    position = SlicePosition.of(index, choices.size),
                    modifier = movingRow().then(SliceModifier).semantics { selected = chosen },
                    onClick = { picked = if (chosen) picked - person.id else picked + person.id },
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        PersonLine(person, null, Modifier.weight(1f))
                        Checkbox(state = if (chosen) ToggleableState.On else ToggleableState.Off, onClick = null)
                    }
                }
            }
        }
        FadingButton(
            text = stringResource(if (group == null) R.string.groups_create else R.string.groups_invitebutton),
            onClick = ::submit,
            enabled = !busy && ui.stage == FriendsStage.Online && if (group == null) name.isNotBlank() else picked.isNotEmpty(),
            variant = ButtonVariant.Primary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .fillMaxWidth(),
        )
    }
}

internal enum class GroupConfirm(val title: Int, val message: Int, val button: Int) {
    Clear(R.string.friends_clear, R.string.groups_confirm_clear, R.string.friends_clear_button),
    Leave(R.string.groups_leave, R.string.groups_confirm_leave, R.string.groups_leave_button),
    Disband(R.string.groups_disband, R.string.groups_confirm_disband, R.string.groups_disband_button),
    Transfer(R.string.groups_transfer, R.string.groups_confirm_transfer, R.string.groups_transfer_button),
    Kick(R.string.groups_kick, R.string.groups_confirm_kick, R.string.groups_kick_button),
}

@Composable
internal fun GroupDialogs(
    group: Group,
    selected: Person?,
    dismiss: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    toast: (String) -> Unit,
    run: (suspend () -> String?) -> Unit,
    confirmation: Pair<GroupConfirm, Person?>? = null,
    clearConfirmation: () -> Unit = {},
) {
    val id = group.id
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    var muting by remember(id) { mutableStateOf<Person?>(null) }
    var pending by remember(id) { mutableStateOf<Pair<GroupConfirm, Person?>?>(null) }
    selected?.let { person ->
        val known = ui.members[id]?.firstOrNull { it.person.id == person.id }
        val row = known ?: GroupMember(person)
        MemberSheet(
            profiles = ui.communityVersion > 0,
            manage = known != null && person.id != ui.myId && !group.former &&
                (group.role == GroupRole.Owner || group.role > row.role && !group.official),
            onNavigate = onNavigate,
            group = group,
            member = row,
            isFriend = ui.friends.any { it.id == row.person.id },
            onDismiss = dismiss,
            onAdd = {
                run {
                    val result = friends.add(row.person.id, "")
                    val done = when (result.relation) {
                        "friend" -> R.string.friends_found_friend
                        "sent" -> R.string.friends_found_sent
                        else -> null
                    }
                    if (result.error == null && done != null) toast(resources.getString(done))
                    result.error
                }
            },
            onRole = { on -> run { friends.groupAct("role", id, "user" to row.person.id, "admin" to on) } },
            onMute = { muting = row.person },
            onUnmute = { run { friends.groupAct("mute", id, "user" to row.person.id, "minutes" to 0) } },
            onConfirm = { pending = it to row.person },
        )
    }
    muting?.let { person ->
        ManagedBottomSheet(onDismiss = { muting = null }, title = stringResource(R.string.groups_mute)) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                Text(
                    text = stringResource(R.string.groups_confirm_mute, person.nickname),
                    fontSize = 14.sp,
                    color = ZeroTheme.colors.contentMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                MuteChoices.forEach { (minutes, label) ->
                    ArrowPreference(
                        title = stringResource(label),
                        onClick = {
                            close {
                                muting = null
                                run { friends.groupAct("mute", id, "user" to person.id, "minutes" to minutes) }
                            }
                        },
                    )
                }
            }
        }
    }
    (pending ?: confirmation)?.let { (action, person) ->
        ConfirmDialog(
            title = stringResource(action.title),
            message = stringResource(action.message, person?.nickname ?: group.name),
            confirmText = stringResource(action.button),
            onDismiss = { pending = null; clearConfirmation() },
            onConfirm = {
                pending = null
                clearConfirmation()
                run {
                    when (action) {
                        GroupConfirm.Clear -> friends.clearChat(id)
                        GroupConfirm.Leave -> friends.groupAct("leave", id)
                        GroupConfirm.Disband -> friends.groupAct("disband", id)
                        GroupConfirm.Transfer -> friends.groupAct("owner", id, "user" to person?.id.orEmpty())
                        GroupConfirm.Kick -> friends.groupAct("kick", id, "user" to person?.id.orEmpty())
                    }
                }
            },
        )
    }
}

@Composable
internal fun RenameDialog(name: String, onDismiss: () -> Unit, alias: Boolean = false, onRename: (String) -> Unit) {
    var value by remember { mutableStateOf(name) }
    ManagedDialog(onDismiss = onDismiss, title = stringResource(if (alias) R.string.social_alias else R.string.groups_rename)) {
        Column {
            InputField(
                value = value,
                onValueChange = { value = it.take(NameLimit) },
                label = stringResource(if (alias) R.string.social_nickname_hint else R.string.groups_namehint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            DialogButtons(
                confirmText = stringResource(R.string.account_save),
                confirmEnabled = (alias || value.isNotBlank()) && value.trim() != name,
                onConfirm = {
                    close {
                        onDismiss()
                        onRename(value.trim())
                    }
                },
                onCancel = { close(onDismiss) },
            )
        }
    }
}

/** Asks why something is reported; [onReport] gets the reason and the details. */
@Composable
internal fun ReportDialog(title: String, message: String, onDismiss: () -> Unit, onReport: (String, String) -> Unit) = ChoiceDialog(
    title = title,
    message = message,
    options = ReportReasons.map { (code, label) -> code to stringResource(label) },
    confirmText = stringResource(R.string.groups_report_button),
    note = stringResource(R.string.groups_report_note),
    onDismiss = onDismiss,
    onConfirm = onReport,
)

/**
 * Asks for one of [options], given as code and label; [onConfirm] gets the code and the details.
 *
 * @param note Label of the field for details, or null without one.
 * @param chosen The option chosen at first.
 */
@Composable
internal fun ChoiceDialog(
    title: String,
    message: String,
    options: List<Pair<String, String>>,
    confirmText: String,
    onDismiss: () -> Unit,
    note: String? = null,
    chosen: String? = null,
    onConfirm: (String, String) -> Unit,
) {
    var picked by remember { mutableStateOf(chosen) }
    var details by remember { mutableStateOf("") }
    ManagedDialog(onDismiss = onDismiss, title = title) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                text = message,
                fontSize = 14.sp,
                color = ZeroTheme.colors.contentMuted,
            )
            Spacer(Modifier.height(8.dp))
            options.forEach { (code, label) ->
                val selected = code == picked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton) { picked = code }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = label, fontSize = 16.sp, color = ZeroTheme.colors.content, modifier = Modifier.weight(1f))
                    Checkbox(state = if (selected) ToggleableState.On else ToggleableState.Off, onClick = null)
                }
            }
            if (note != null) {
                Spacer(Modifier.height(8.dp))
                InputField(
                    value = details,
                    onValueChange = { details = it.take(ReportNoteLimit) },
                    label = note,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(20.dp))
            DialogButtons(
                confirmText = confirmText,
                confirmEnabled = picked != null,
                onConfirm = {
                    val code = picked ?: return@DialogButtons
                    close {
                        onDismiss()
                        onConfirm(code, details.trim())
                    }
                },
                onCancel = { close(onDismiss) },
            )
        }
    }
}

/** What the user can do with one member. */
@Composable
private fun MemberSheet(
    profiles: Boolean,
    manage: Boolean,
    onNavigate: (AppRoute) -> Unit,
    group: Group,
    member: GroupMember,
    isFriend: Boolean,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onRole: (Boolean) -> Unit,
    onMute: () -> Unit,
    onUnmute: () -> Unit,
    onConfirm: (GroupConfirm) -> Unit,
) {
    val user = member.person.id
    val chat = { onNavigate(AppRoute.FriendChat(user)) }
    val controls: @Composable ((() -> Unit) -> Unit) -> Unit = { close ->
        @Composable
        fun Action(label: Int, action: () -> Unit) =
            ArrowPreference(title = stringResource(label), onClick = { close(action) })

        if (group.role == GroupRole.Owner) {
            if (member.role == GroupRole.Admin) {
                Action(R.string.groups_demote) { onRole(false) }
            } else {
                Action(R.string.groups_promote) { onRole(true) }
            }
            Action(R.string.groups_transfer) { onConfirm(GroupConfirm.Transfer) }
        }
        if (group.role > member.role && !group.official) {
            if (member.muted) Action(R.string.groups_unmute, onUnmute) else Action(R.string.groups_mute, onMute)
            Action(R.string.groups_kick) { onConfirm(GroupConfirm.Kick) }
        }
    }
    if (profiles) {
        UserSheet(
            initial = member.person, onDismiss = onDismiss, onChat = { chat() },
            onPost = { onNavigate(AppRoute.ForumPost(it)) }, onBlocked = {},
            onHome = { onNavigate(AppRoute.UserProfile(it, 0)) },
            management = if (manage) controls else null,
        )
    } else ManagedBottomSheet(onDismiss = onDismiss, title = member.person.nickname) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            ArrowPreference(
                title = stringResource(if (isFriend) R.string.friends_chat else R.string.friends_add),
                onClick = { close { onDismiss(); if (isFriend) chat() else onAdd() } },
            )
            if (manage) controls { action -> close { onDismiss(); action() } }
        }
    }
}
