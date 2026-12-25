package top.mccampfire.app.feature.forum

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.TabRow
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.feature.friends.ChoiceDialog
import top.mccampfire.app.feature.friends.PersonAvatar
import top.mccampfire.app.feature.friends.ReportReasons
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.messageTime
import top.mccampfire.app.friends.ForumBan
import top.mccampfire.app.friends.ForumCase
import top.mccampfire.app.friends.ForumCases
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.glass.GlassSegments
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow

private fun viewName(view: String): Int = when (view) {
    ForumCases.Held -> R.string.forum_staff_view_held
    ForumCases.Reports -> R.string.forum_staff_view_reports
    ForumCases.Removed -> R.string.forum_staff_view_removed
    else -> R.string.forum_staff_view_bans
}

private fun emptyText(view: String): Int = when (view) {
    ForumCases.Held -> R.string.forum_staff_empty_held
    ForumCases.Reports -> R.string.forum_staff_empty_reports
    ForumCases.Removed -> R.string.forum_staff_empty_removed
    else -> R.string.forum_staff_empty_bans
}

private fun banLength(days: Int): Int = when (days) {
    1 -> R.string.forum_staff_ban_1
    3 -> R.string.forum_staff_ban_3
    7 -> R.string.forum_staff_ban_7
    30 -> R.string.forum_staff_ban_30
    else -> R.string.forum_staff_ban_0
}

/** Asks why a post or comment is removed. */
@Composable
internal fun RemoveDialog(isPost: Boolean, onDismiss: () -> Unit, onRemove: (String, String) -> Unit) = ChoiceDialog(
    title = stringResource(if (isPost) R.string.forum_staff_remove_post else R.string.forum_staff_remove_comment),
    message = stringResource(R.string.forum_staff_remove_message),
    options = ReportReasons.map { (code, label) -> code to stringResource(label) },
    confirmText = stringResource(R.string.forum_staff_remove),
    note = stringResource(R.string.groups_report_note),
    onDismiss = onDismiss,
    onConfirm = onRemove,
)

/** Asks for how long [user] cannot post; [onBan] gets the days and the details. */
@Composable
internal fun BanDialog(user: Person, onDismiss: () -> Unit, onBan: (Int, String) -> Unit) = ChoiceDialog(
    title = stringResource(R.string.forum_staff_ban),
    message = stringResource(R.string.forum_staff_ban_message, user.nickname),
    options = ForumBan.Days.map { it.toString() to stringResource(banLength(it)) },
    confirmText = stringResource(R.string.forum_staff_ban_button),
    note = stringResource(R.string.groups_report_note),
    onDismiss = onDismiss,
) { days, note -> onBan(days.toInt(), note) }

private sealed interface Asking {
    data class Remove(val item: ForumCase) : Asking
    data class Ban(val user: Person) : Asking
    data class Lift(val ban: ForumBan, val user: Person) : Asking
}

/** The lists of the moderators: content in review, reports, removed content and banned users. */
@Composable
fun ForumStaffPage(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val container = appContainer()
    val forum = container.forum
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val ui by container.friends.state.collectAsStateWithLifecycle()
    val cases by forum.cases.collectAsStateWithLifecycle()
    val online = ui.stage == FriendsStage.Online
    val plain = isPlainStyle()
    val glass = isGlassStyle()
    val listState = rememberLazyListState()
    val arrivals = remember { Arrivals(listState) }
    var asking by remember { mutableStateOf<Asking?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    val atEnd by remember { derivedStateOf { listState.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - LoadAhead } } }

    LaunchedEffect(ui.stage, ui.role) { if (ui.stage == FriendsStage.SignedOut || ui.stage == FriendsStage.Banned || online && ui.role == 0) onBack() }
    LaunchedEffect(online) { if (online) forum.showCases(cases.view) }
    LaunchedEffect(atEnd, cases.next, cases.loading, cases.error, online) { if (atEnd && online && cases.error == null) forum.loadMoreCases() }

    fun run(key: String, done: String? = null, action: suspend () -> String?) {
        if (busy != null) return
        busy = key
        scope.launch {
            val problem = action()
            busy = null
            val message = problem?.let { resources.getString(forumError(it)) } ?: done
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
    }

    PageFrame(
        title = stringResource(R.string.forum_board_staff),
        list = listState,
        plain = plain,
        onBack = onBack,
        bottomInset = 24.dp,
        onScrollToTop = { listState.animateScrollToItem(0) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = readablePadding(padding, maxWidth)) {
                item(key = "views") {
                    val labels = ForumCases.Views.map { view ->
                        val count = cases.count(view)
                        stringResource(viewName(view)) + if (count > 0) " $count" else ""
                    }
                    val selected = ForumCases.Views.indexOf(cases.view)
                    val pick: (Int) -> Unit = { forum.showCases(ForumCases.Views[it]) }
                    if (glass) {
                        GlassSegments(labels, selected, pick, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    } else {
                        TabRow(tabs = labels, selectedTabIndex = selected, onTabSelected = pick, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(vertical = 6.dp))
                    }
                }
                items(cases.items, key = { it.key }) { item ->
                    CaseCard(
                        item = item,
                        plain = plain,
                        enabled = online && busy == null,
                        modifier = movingRow().arriving(arrivals, item.key),
                        onApprove = { run(item.key) { forum.approve(item) } },
                        onRemove = { asking = Asking.Remove(item) },
                        onBan = { asking = Asking.Ban(it) },
                        onOpen = { onOpen(item.post) },
                    )
                }
                items(cases.bans, key = { it.key }) { ban ->
                    BanCard(ban, plain, online && busy == null, movingRow().arriving(arrivals, ban.key)) { asking = Asking.Lift(ban, it) }
                }
                val error = cases.error
                val empty = cases.items.isEmpty() && cases.bans.isEmpty()
                when {
                    error != null -> item(key = "error") {
                        Problem(error, alone = empty, movingRow().arriving(arrivals, "error")) { if (empty) forum.showCases(cases.view) else forum.loadMoreCases() }
                    }
                    empty && !cases.loaded || cases.next != 0 -> item(key = "loading") { Busy() }
                    empty -> item(key = "empty-" + cases.view) {
                        val place = movingRow().arriving(arrivals, "empty-" + cases.view)
                        if (plain) {
                            PlainEmpty(R.drawable.ic_forum_staff, stringResource(emptyText(cases.view)), place)
                        } else {
                            AccentBanner(stringResource(emptyText(cases.view)), place.then(ForumBlock).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

    when (val now = asking) {
        is Asking.Remove -> RemoveDialog(now.item.kind == "post", onDismiss = { asking = null }) { reason, note ->
            run(now.item.key) { forum.remove(now.item, reason, note) }
        }
        is Asking.Ban -> {
            val done = stringResource(R.string.forum_staff_ban_done, now.user.nickname)
            BanDialog(now.user, onDismiss = { asking = null }) { days, note -> run(now.user.id, done) { forum.ban(now.user.id, days, note) } }
        }
        is Asking.Lift -> ConfirmDialog(
            title = stringResource(R.string.forum_staff_unban),
            message = stringResource(R.string.forum_staff_unban_message, now.user.nickname),
            confirmText = stringResource(R.string.forum_staff_unban),
            onDismiss = { asking = null },
            onConfirm = {
                asking = null
                run(now.ban.key) { forum.lift(now.ban) }
            },
        )
        null -> Unit
    }
}

/** A user with [detail] below the name, and [content] under both. */
@Composable
private fun StaffCard(person: Person?, detail: String, plain: Boolean, modifier: Modifier, badge: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Block(plain, modifier, PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp), PaddingValues(start = PlainMargin, top = 14.dp, end = PlainMargin, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(person ?: Person("", ""), 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(authorName(person), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, fontSize = 12.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            badge()
        }
        content()
    }
}

@Composable
private fun CaseCard(
    item: ForumCase,
    plain: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onApprove: () -> Unit,
    onRemove: () -> Unit,
    onBan: (Person) -> Unit,
    onOpen: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val context = LocalContext.current
    val time = remember(item.at, context) { messageTime(context, item.at, full = true) }
    StaffCard(
        person = item.author,
        detail = stringResource(if (item.kind == "post") R.string.forum_staff_kind_post else R.string.forum_staff_kind_comment) + " · " + time,
        plain = plain,
        modifier = modifier,
        badge = { if (item.held || item.removed) Badge(stringResource(if (item.held) R.string.forum_held else R.string.forum_removed), accent = item.held) },
    ) {
        if (item.title.isNotEmpty()) {
            Text(item.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        }
        Text(item.body, fontSize = 14.sp, lineHeight = 21.sp, color = colors.contentMuted, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (item.title.isEmpty()) 10.dp else 4.dp))
        if (item.reports > 0) {
            val names = item.reasons.mapNotNull { code -> ReportReasons.firstOrNull { it.first == code }?.let { stringResource(it.second) } }
            Text(
                text = stringResource(R.string.forum_staff_reports, item.reports.toString(), names.joinToString(stringResource(R.string.forum_staff_separator))),
                fontSize = 13.sp,
                color = colors.danger,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (item.notes.isNotEmpty()) Detail(item.notes)
        }
        if (item.hint.isNotEmpty()) Detail(stringResource(R.string.forum_staff_hint, item.hint))
        if (item.gone) Detail(stringResource(R.string.forum_staff_gone))
        FlowRow(Modifier.padding(top = 2.dp)) {
            val approve = when {
                item.gone -> R.string.forum_staff_ignore
                item.held -> R.string.forum_staff_approve
                item.removed -> R.string.forum_staff_restore
                else -> R.string.forum_staff_keep
            }
            StaffAction(stringResource(approve), colors.accent, enabled, onApprove)
            if (!item.gone && !item.removed) StaffAction(stringResource(R.string.forum_staff_remove), colors.danger, enabled, onRemove)
            item.author?.takeIf { it.role == 0 }?.let { StaffAction(stringResource(R.string.forum_staff_ban), colors.danger, enabled) { onBan(it) } }
            if (item.post != 0L) StaffAction(stringResource(R.string.forum_staff_open), colors.accent, true, onOpen)
        }
    }
}

@Composable
private fun BanCard(ban: ForumBan, plain: Boolean, enabled: Boolean, modifier: Modifier, onLift: (Person) -> Unit) {
    val context = LocalContext.current
    val end = ban.until?.let { stringResource(R.string.forum_staff_until, remember(it, context) { messageTime(context, it, full = true) }) }
    StaffCard(ban.user, end ?: stringResource(R.string.forum_staff_ban_0), plain, modifier, badge = {}) {
        if (ban.reason.isNotEmpty()) Detail(ban.reason)
        if (ban.canLift && ban.user != null) {
            StaffAction(stringResource(R.string.forum_staff_unban), ZeroTheme.colors.accent, enabled) { onLift(ban.user) }
        } else {
            Spacer(Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Detail(text: String) =
    Text(text, fontSize = 13.sp, color = ZeroTheme.colors.contentMuted, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))

/** Text button below an entry. */
@Composable
private fun StaffAction(text: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .offset(x = (-8).dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = color, maxLines = 1)
    }
}
