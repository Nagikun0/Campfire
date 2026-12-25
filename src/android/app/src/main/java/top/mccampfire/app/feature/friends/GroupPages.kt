package top.mccampfire.app.feature.friends

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.CardSlice
import com.zeroui.kit.components.Checkbox
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SlicePosition
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextField
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.mccampfire.app.R
import top.mccampfire.app.feature.settings.encodeAvatar
import top.mccampfire.app.friends.CreateResult
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Group
import top.mccampfire.app.friends.GroupMember
import top.mccampfire.app.friends.GroupRole
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.FadingButton
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.PopIn
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.RollingText
import top.mccampfire.app.ui.motion.arriving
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
                    TextField(
                        value = name,
                        onValueChange = { name = it.take(NameLimit) },
                        label = stringResource(R.string.groups_namehint),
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

private enum class GroupConfirm(val title: Int, val message: Int, val button: Int) {
    Clear(R.string.friends_clear, R.string.groups_confirm_clear, R.string.friends_clear_button),
    Leave(R.string.groups_leave, R.string.groups_confirm_leave, R.string.groups_leave_button),
    Disband(R.string.groups_disband, R.string.groups_confirm_disband, R.string.groups_disband_button),
    Transfer(R.string.groups_transfer, R.string.groups_confirm_transfer, R.string.groups_transfer_button),
    Kick(R.string.groups_kick, R.string.groups_confirm_kick, R.string.groups_kick_button),
}

/** Name, avatar, notifications and members of a group. */
@Composable
fun GroupInfoPage(pad: PaddingValues, id: String, onInvite: () -> Unit, onChat: (String) -> Unit, toast: (String) -> Unit) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val resources = LocalResources.current
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var member by remember { mutableStateOf<GroupMember?>(null) }
    var muting by remember { mutableStateOf<Person?>(null) }
    var reporting by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Pair<GroupConfirm, Person?>?>(null) }
    var known by remember(id) { mutableStateOf(ui.group(id)) }
    ui.group(id)?.let { if (it != known) known = it }
    val group = known ?: return
    val members = ui.members[id].orEmpty()
    LaunchedEffect(id, ui.stage) { friends.loadMembers(id) }

    fun run(action: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = action()
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) run {
            val encoded = withContext(Dispatchers.IO) { runCatching { encodeAvatar(context, uri) }.getOrNull() }
            if (encoded == null) "avatar" else friends.groupAct("avatar", id, "avatar" to encoded)
        }
    }
    val admin = group.role != GroupRole.Member

    val list = rememberLazyListState()
    val arrivals = remember(list) { Arrivals(list, first = members.map { it.person.id }) }
    LazyColumn(modifier = Modifier.fillMaxSize(), state = list, contentPadding = pad) {
        item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
        item {
            Card(modifier = BlockModifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GroupAvatar(group.id, group.avatarTag, 56.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FadingText(group.name, Modifier.weight(1f, fill = false)) { Text(text = it, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content) }
                            if (group.official) Badge(stringResource(R.string.groups_official), Modifier.padding(start = 8.dp))
                        }
                        RollingText(stringResource(R.string.groups_size, group.size.toString())) { Text(text = it, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted) }
                    }
                }
            }
        }
        item {
            ListCard(BlockModifier) {
                if (group.number > 0) {
                    ArrowPreference(
                        title = stringResource(R.string.groups_number),
                        summary = group.number.toString(),
                        onClick = { copyText(context, group.number.toString()) },
                    )
                }
                Reveal(admin) {
                    ArrowPreference(title = stringResource(R.string.groups_rename), enabled = !busy, onClick = { renaming = true })
                    ArrowPreference(
                        title = stringResource(R.string.groups_avatar),
                        enabled = !busy,
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    )
                    Reveal(group.avatarTag.isNotEmpty()) {
                        ArrowPreference(
                            title = stringResource(R.string.groups_avatardefault),
                            enabled = !busy,
                            onClick = { run { friends.groupAct("avatar", id, "avatar" to "") } },
                        )
                    }
                }
                Reveal(admin && !group.official) {
                    SwitchPreference(
                        title = stringResource(R.string.groups_muteall),
                        summary = stringResource(R.string.groups_muteallnote),
                        checked = group.allMuted,
                        enabled = !busy,
                        onCheckedChange = { on -> run { friends.groupAct("muteall", id, "muted" to on) } },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.groups_approval),
                        summary = stringResource(R.string.groups_approvalnote),
                        checked = group.approval,
                        enabled = !busy,
                        onCheckedChange = { on -> run { friends.groupAct("approval", id, "needed" to on) } },
                    )
                }
                SwitchPreference(
                    title = stringResource(R.string.friends_pin),
                    checked = group.pinned,
                    enabled = !busy,
                    onCheckedChange = { on -> run { friends.pinChat(id, on) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.groups_silent),
                    summary = stringResource(R.string.groups_silentnote),
                    checked = group.silent,
                    enabled = !busy,
                    onCheckedChange = { on -> run { friends.groupAct("silent", id, "silent" to on) } },
                )
            }
        }
        item { SectionTitle(stringResource(R.string.groups_members)) }
        if (!group.official) {
            item {
                ListCard(BlockModifier) { ArrowPreference(title = stringResource(R.string.groups_choose), onClick = onInvite) }
            }
            item { Spacer(Modifier.height(6.dp)) }
        }
        itemsIndexed(members, key = { _, row -> row.person.id }) { index, row ->
            CardSlice(
                position = SlicePosition.of(index, members.size),
                modifier = movingRow().arriving(arrivals, row.person.id).then(SliceModifier),
                onClick = if (row.person.id == ui.myId) null else ({ member = row }),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PersonLine(row.person, null, Modifier.weight(1f))
                    PopIn(row.muted) { Badge(stringResource(R.string.groups_mutedmark), Modifier.padding(start = 8.dp), accent = false) }
                    val rank = rememberLastNonNull(row.role.takeIf { it != GroupRole.Member })
                    PopIn(row.role != GroupRole.Member) {
                        FadingText(stringResource(if (rank == GroupRole.Owner) R.string.groups_owner else R.string.groups_admin), Modifier.padding(start = 8.dp)) { Badge(it) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
        item {
            ListCard(BlockModifier) {
                ArrowPreference(
                    title = stringResource(R.string.friends_clear),
                    enabled = !busy,
                    onClick = { asking = GroupConfirm.Clear to null },
                )
                if (!group.official) {
                    Reveal(group.role != GroupRole.Owner) {
                        ArrowPreference(title = stringResource(R.string.groups_report), enabled = !busy, onClick = { reporting = true })
                    }
                    val leave = if (group.role == GroupRole.Owner) GroupConfirm.Disband else GroupConfirm.Leave
                    ArrowPreference(title = stringResource(leave.title), enabled = !busy, onClick = { asking = leave to null })
                }
            }
        }
    }

    if (renaming) {
        RenameDialog(group.name, onDismiss = { renaming = false }) { name -> run { friends.groupAct("rename", id, "name" to name) } }
    }
    if (reporting) {
        ReportDialog(
            title = stringResource(R.string.groups_report),
            message = stringResource(R.string.groups_report_message, group.name),
            onDismiss = { reporting = false },
        ) { reason, note ->
            run {
                val problem = friends.reportGroup(id, reason, note)
                if (problem == null) toast(resources.getString(R.string.groups_reported))
                problem
            }
        }
    }
    member?.let { row ->
        MemberSheet(
            group = group,
            member = row,
            isFriend = ui.friends.any { it.id == row.person.id },
            onDismiss = { member = null },
            onChat = { onChat(row.person.id) },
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
            onConfirm = { asking = it to row.person },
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
    asking?.let { (action, person) ->
        ConfirmDialog(
            title = stringResource(action.title),
            message = stringResource(action.message, person?.nickname ?: group.name),
            confirmText = stringResource(action.button),
            onDismiss = { asking = null },
            onConfirm = {
                asking = null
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
private fun RenameDialog(name: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var value by remember { mutableStateOf(name) }
    ManagedDialog(onDismiss = onDismiss, title = stringResource(R.string.groups_rename)) {
        Column {
            TextField(
                value = value,
                onValueChange = { value = it.take(NameLimit) },
                label = stringResource(R.string.groups_namehint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            DialogButtons(
                confirmText = stringResource(R.string.account_save),
                confirmEnabled = value.isNotBlank() && value.trim() != name,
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
                TextField(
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
    group: Group,
    member: GroupMember,
    isFriend: Boolean,
    onDismiss: () -> Unit,
    onChat: () -> Unit,
    onAdd: () -> Unit,
    onRole: (Boolean) -> Unit,
    onMute: () -> Unit,
    onUnmute: () -> Unit,
    onConfirm: (GroupConfirm) -> Unit,
) {
    ManagedBottomSheet(onDismiss = onDismiss, title = member.person.nickname) {
        val closer = this

        @Composable
        fun Action(label: Int, action: () -> Unit) = ArrowPreference(
            title = stringResource(label),
            onClick = {
                closer.close {
                    onDismiss()
                    action()
                }
            },
        )
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            if (isFriend) Action(R.string.friends_chat, onChat) else Action(R.string.friends_add, onAdd)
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
    }
}
