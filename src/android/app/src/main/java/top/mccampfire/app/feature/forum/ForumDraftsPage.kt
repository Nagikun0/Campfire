package top.mccampfire.app.feature.forum

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.readablePadding
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.friends.ForumDraft
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Group
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.PlainRow
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.movingRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete

private val DeleteSize = 40.dp
private val DeleteGlyph = 20.dp

/** The unfinished posts on this device, the one changed last first. */
@Composable
fun ForumDraftsPage(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val container = appContainer()
    val forum = container.forum
    val ui by container.friends.state.collectAsStateWithLifecycle()
    val drafts by forum.drafts.collectAsStateWithLifecycle()
    val plain = isPlainStyle()
    val listState = rememberLazyListState()
    val arrivals = remember { Arrivals(listState, forum.drafts.value.orEmpty().map { it.id } + "note") }
    var deleting by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ui.stage) { if (ui.stage == FriendsStage.SignedOut || ui.stage == FriendsStage.Banned) onBack() }

    PageFrame(
        title = stringResource(R.string.forum_drafts),
        list = listState,
        plain = plain,
        onBack = onBack,
        bottomInset = 24.dp,
        onScrollToTop = { listState.animateScrollToItem(0) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = readablePadding(padding, maxWidth)) {
                val all = drafts ?: return@LazyColumn
                items(all, key = { it.id }) { draft ->
                    DraftRow(
                        draft = draft,
                        group = ui.attachable.firstOrNull { it.id == draft.group },
                        plain = plain,
                        separated = draft !== all.last(),
                        modifier = movingRow().arriving(arrivals, draft.id),
                        onClick = {
                            forum.openDraft(draft.id)
                            onOpen(draft.id)
                        },
                        onDelete = { deleting = draft.id },
                    )
                }
                if (all.isEmpty()) {
                    item(key = "empty") {
                        val place = movingRow().arriving(arrivals, "empty")
                        if (plain) {
                            PlainEmpty(R.drawable.ic_compose, stringResource(R.string.forum_drafts_empty), place)
                        } else {
                            AccentBanner(stringResource(R.string.forum_drafts_empty), place.then(ForumBlock).fillMaxWidth())
                        }
                    }
                } else {
                    item(key = "note") {
                        Text(
                            text = stringResource(R.string.forum_drafts_note),
                            fontSize = 13.sp,
                            color = ZeroTheme.colors.contentMuted,
                            modifier = movingRow().arriving(arrivals, "note").padding(horizontal = if (plain) PlainMargin else 28.dp, vertical = 14.dp),
                        )
                    }
                }
            }
        }
    }

    deleting?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.forum_draft_delete),
            message = stringResource(R.string.forum_confirm_draft),
            confirmText = stringResource(R.string.forum_delete),
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                forum.deleteDraft(id)
            },
        )
    }
}

/** One draft: its title, the beginning of its text, and its board, time and [group]. */
@Composable
private fun DraftRow(draft: ForumDraft, group: Group?, plain: Boolean, separated: Boolean, modifier: Modifier, onClick: () -> Unit, onDelete: () -> Unit) {
    val colors = ZeroTheme.colors
    val body: @Composable ColumnScope.() -> Unit = {
        Text(
            text = draft.title.trim().ifEmpty { stringResource(R.string.forum_draft_untitled) },
            fontSize = if (plain) 17.sp else 16.sp,
            lineHeight = 24.sp,
            fontWeight = if (plain) FontWeight.Medium else FontWeight.SemiBold,
            color = if (draft.title.isBlank()) colors.contentMuted else colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val start = remember(draft.body) { draft.body.text.trim().replace(Regex("\\s+"), " ") }
        if (start.isNotEmpty()) {
            Text(
                text = start,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = colors.contentMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            BoardLabel(draft.board)
            Text(text = " · " + postAge(draft.at), fontSize = 13.sp, color = colors.contentMuted, maxLines = 1)
            if (group != null) {
                Icon(painterResource(R.drawable.ic_tab_friends), contentDescription = group.name, tint = colors.contentMuted, modifier = Modifier.padding(start = 10.dp).size(16.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .offset(x = (DeleteSize - DeleteGlyph) / 2)
                    .size(DeleteSize)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MiuixIcons.Symbol.Delete.vector(), contentDescription = stringResource(R.string.forum_draft_delete), tint = colors.contentMuted, modifier = Modifier.size(DeleteGlyph))
            }
        }
    }
    if (plain) {
        PlainRow(modifier = modifier, separated = separated, onClick = onClick) {
            Column(Modifier.padding(start = PlainMargin, top = 14.dp, end = PlainMargin, bottom = 4.dp), content = body)
        }
    } else {
        Card(
            modifier = modifier.then(ForumBlock).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 4.dp),
            pressFeedbackType = PressFeedback.Sink,
            showIndication = true,
            onClick = onClick,
            content = body,
        )
    }
}
