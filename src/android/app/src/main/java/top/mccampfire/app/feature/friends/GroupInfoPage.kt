package top.mccampfire.app.feature.friends

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.CardSlice
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ListRow
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SlicePosition
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.settings.encodeAvatar
import top.mccampfire.app.friends.GroupMember
import top.mccampfire.app.friends.GroupRole
import top.mccampfire.app.friends.Person
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.StatusRow
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.PopIn
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.RollingText
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Search

private val BlockModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
private val FaceWidth = 60.dp
private val FaceSize = 46.dp

/** Row for an action that takes something away. */
@Composable
internal fun DangerRow(title: String, enabled: Boolean = true, onClick: () -> Unit) = ListRow(enabled = enabled, onClick = onClick) {
    Text(
        text = title,
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium,
        color = ZeroTheme.colors.danger.copy(alpha = if (enabled) 1f else 0.4f),
    )
}

/** The group in front: its picture, notice, members and the own settings for it. */
@Composable
fun GroupInfoPage(pad: PaddingValues, id: String, onInvite: () -> Unit, onNavigate: (AppRoute) -> Unit, toast: (String) -> Unit) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val resources = LocalResources.current
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var naming by remember(id) { mutableStateOf(false) }
    var member by remember(id) { mutableStateOf<Person?>(null) }
    var reporting by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Pair<GroupConfirm, Person?>?>(null) }
    var known by remember(id) { mutableStateOf(ui.group(id)) }
    ui.group(id)?.let { if (it != known) known = it }
    val group = known ?: return
    val members = if (group.canViewMembers) ui.members[id].orEmpty() else emptyList()
    if (group.canViewMembers) LaunchedEffect(id, ui.stage, group.role) { friends.loadMembers(id) }

    fun run(action: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = action()
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
        RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth())
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            GroupAvatar(group.id, group.avatarTag, 88.dp)
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                FadingText(group.name, Modifier.weight(1f, fill = false), Alignment.Center) {
                    Text(text = it, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = ZeroTheme.colors.content, textAlign = TextAlign.Center)
                }
                if (group.official) Badge(stringResource(R.string.groups_official), Modifier.padding(start = 8.dp))
            }
            if (group.number > 0) NumberPill(group.number) { copyText(context, group.number.toString()) }
        }

        ListCard(BlockModifier) {
            ArrowPreference(
                title = stringResource(R.string.social_notice),
                bottomAction = {
                    Text(
                        text = group.announcement.trim().ifEmpty { stringResource(R.string.notice_empty) },
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = ZeroTheme.colors.contentMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                onClick = { onNavigate(AppRoute.GroupNotice(id)) },
            )
        }

        if (group.canViewMembers) ListCard(BlockModifier) {
            ArrowPreference(
                title = stringResource(R.string.groups_members),
                endActions = { RollingText(group.size.toString()) { Text(text = it, fontSize = 15.sp, color = ZeroTheme.colors.contentMuted) } },
                onClick = { onNavigate(AppRoute.GroupMembers(id)) },
            )
            FaceRow(members, onInvite = if (group.official) null else onInvite) { member = it }
        }

        ListCard(BlockModifier) {
            if (!group.official) StatusRow(
                title = stringResource(R.string.social_alias),
                summary = group.alias.ifEmpty { stringResource(R.string.social_unset) },
                opens = true,
                onClick = { naming = true },
            )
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

        Reveal(group.role != GroupRole.Member) {
            ListCard(BlockModifier) {
                ArrowPreference(
                    title = stringResource(R.string.group_manage),
                    summary = stringResource(if (group.official) R.string.group_manage_sub_official else R.string.group_manage_sub),
                    onClick = { onNavigate(AppRoute.GroupManage(id)) },
                )
            }
        }

        ListCard(BlockModifier) {
            if (!group.official && group.role != GroupRole.Owner) {
                ArrowPreference(title = stringResource(R.string.groups_report), enabled = !busy, onClick = { reporting = true })
            }
            DangerRow(stringResource(R.string.friends_clear), enabled = !busy) { asking = GroupConfirm.Clear to null }
            if (!group.official) {
                val leave = if (group.role == GroupRole.Owner) GroupConfirm.Disband else GroupConfirm.Leave
                DangerRow(stringResource(leave.title), enabled = !busy) { asking = leave to null }
            }
        }
    }

    if (naming && !group.official) RenameDialog(group.alias, onDismiss = { naming = false }, alias = true) { name ->
        run { friends.groupAct("nickname", id, "nickname" to name) }
    }
    if (reporting) ReportDialog(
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
    GroupDialogs(group, member.takeIf { group.canViewMembers }, { member = null }, onNavigate, toast, ::run, asking) { asking = null }
}

/** The group number; a tap copies it. */
@Composable
private fun NumberPill(number: Long, onCopy: () -> Unit) {
    val colors = ZeroTheme.colors
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .clip(CircleShape)
            .background(colors.content.copy(alpha = 0.06f))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.friends_copy), onClick = onCopy)
            .padding(start = 12.dp, top = 6.dp, end = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stringResource(R.string.groups_number) + " " + number, fontSize = 13.sp, color = colors.contentMuted, maxLines = 1)
        Icon(MiuixIcons.Symbol.Copy.vector(), contentDescription = null, tint = colors.contentMuted, modifier = Modifier.padding(start = 6.dp).size(14.dp))
    }
}

/** The first members in one row, with the button to invite friends in front. */
@Composable
private fun FaceRow(members: List<GroupMember>, onInvite: (() -> Unit)?, onMember: (Person) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, bottom = 14.dp)) {
        val slots = (maxWidth / FaceWidth).toInt().coerceAtLeast(2)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            var used = 0
            if (onInvite != null) {
                used++
                Face(stringResource(R.string.group_invite), onInvite) {
                    Box(Modifier.size(FaceSize).background(ZeroTheme.colors.accent.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(MiuixIcons.Symbol.Add.vector(), contentDescription = null, tint = ZeroTheme.colors.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
            members.take(slots - used).forEach { row ->
                used++
                Face(row.person.nickname, { onMember(row.person) }) { PersonAvatar(row.person, FaceSize) }
            }
            repeat(slots - used) { Box(Modifier.width(FaceWidth)) }
        }
    }
}

@Composable
private fun Face(name: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .width(FaceWidth)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        picture()
        Text(
            text = name,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = ZeroTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp, top = 6.dp, end = 3.dp),
        )
    }
}

/** All members of a group with a search field. */
@Composable
fun GroupMembersPage(id: String, onBack: () -> Unit, onInvite: () -> Unit, onNavigate: (AppRoute) -> Unit, toast: (String) -> Unit) {
    val friends = appContainer().friends
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var member by remember(id) { mutableStateOf<Person?>(null) }
    val group = ui.group(id)?.takeIf { it.canViewMembers }
    if (group == null) {
        LaunchedEffect(id) { onBack() }
        return
    }
    LaunchedEffect(id, ui.stage, group.role) { friends.loadMembers(id) }
    val all = ui.members[id].orEmpty()
    val word = filter.trim()
    val members = if (word.isEmpty()) all else all.filter { it.person.nickname.contains(word, ignoreCase = true) }

    fun run(action: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = action()
            busy = false
        }
    }

    val list = rememberLazyListState()
    val arrivals = remember(list) { Arrivals(list, first = all.map { it.person.id }) }
    PageFrame(
        title = stringResource(R.string.groups_members),
        onBack = onBack,
        list = list,
        onScrollToTop = { list.animateScrollToItem(0) },
        actions = if (group.official) null else {
            {
                BarIconButton(onClick = onInvite) {
                    Icon(MiuixIcons.Symbol.Add.vector(), contentDescription = stringResource(R.string.groups_choose), tint = ZeroTheme.colors.content)
                }
            }
        },
        bottom = {
            InputField(
                value = filter,
                onValueChange = { filter = it },
                label = stringResource(R.string.group_findmember),
                placeholder = true,
                singleLine = true,
                leadingIcon = { Icon(MiuixIcons.Symbol.Search.vector(), null, tint = ZeroTheme.colors.contentMuted, modifier = Modifier.padding(horizontal = 2.dp).size(20.dp)) },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 10.dp),
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize().imePadding(), state = list, contentPadding = readablePadding(padding, maxWidth)) {
                item(key = "error") { RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth()) }
                item(key = "gap") { Spacer(Modifier.height(6.dp)) }
                if (members.isEmpty() && word.isNotEmpty()) item(key = "none") {
                    PlainEmpty(R.drawable.ic_person, stringResource(R.string.group_nomember), movingRow().arriving(arrivals, "none"))
                }
                itemsIndexed(members, key = { _, row -> row.person.id }) { index, row ->
                    CardSlice(
                        position = SlicePosition.of(index, members.size),
                        modifier = movingRow().arriving(arrivals, row.person.id).padding(horizontal = 12.dp).fillMaxWidth(),
                        onClick = if (row.person.id == ui.myId && ui.communityVersion == 0) null else ({ member = row.person }),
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
            }
        }
    }
    GroupDialogs(group, member, { member = null }, onNavigate, toast, ::run)
}

/** Name, picture, speaking and joining of a group, for its owner and admins. */
@Composable
fun GroupManagePage(pad: PaddingValues, id: String, onBack: () -> Unit) {
    val friends = appContainer().friends
    val context = LocalContext.current
    val ui by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val group = ui.group(id)?.takeIf { it.role != GroupRole.Member }
    if (group == null) {
        LaunchedEffect(id) { onBack() }
        return
    }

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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
        RevealBanner(error?.let { stringResource(friendError(it)) }, BlockModifier.fillMaxWidth())
        SectionTitle(stringResource(R.string.group_profile))
        ListCard(BlockModifier) {
            ArrowPreference(
                title = stringResource(R.string.group_avatar),
                endActions = { GroupAvatar(group.id, group.avatarTag, 36.dp) },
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
            StatusRow(title = stringResource(R.string.groups_namehint), summary = group.name, opens = true, enabled = !busy, onClick = { renaming = true })
        }
        if (!group.official) {
            SectionTitle(stringResource(R.string.group_speaking))
            ListCard(BlockModifier) {
                SwitchPreference(
                    title = stringResource(R.string.groups_muteall),
                    summary = stringResource(R.string.groups_muteallnote),
                    checked = group.allMuted,
                    enabled = !busy,
                    onCheckedChange = { on -> run { friends.groupAct("muteall", id, "muted" to on) } },
                )
            }
            SectionTitle(stringResource(R.string.group_joining))
            ListCard(BlockModifier) {
                if (group.role == GroupRole.Owner && ui.communityVersion > 0) SwitchPreference(
                    title = stringResource(R.string.groups_searchable),
                    checked = group.searchable,
                    enabled = !busy,
                    onCheckedChange = { on -> run { friends.groupAct("searchable", id, "on" to on) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.groups_approval),
                    summary = stringResource(R.string.groups_approvalnote),
                    checked = group.approval,
                    enabled = !busy,
                    onCheckedChange = { on -> run { friends.groupAct("approval", id, "needed" to on) } },
                )
            }
        }
    }
    if (renaming) RenameDialog(group.name, onDismiss = { renaming = false }) { name -> run { friends.groupAct("rename", id, "name" to name) } }
}
