package top.mccampfire.app.feature.forum

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ReadableContentWidth
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.feature.friends.PersonAvatar
import top.mccampfire.app.feature.friends.messageTime
import top.mccampfire.app.feature.lobby.ageText
import top.mccampfire.app.friends.ForumBoards
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.CampfireLogo
import top.mccampfire.app.ui.glass.BarBackButton
import top.mccampfire.app.ui.glass.BarIconButton
import top.mccampfire.app.ui.glass.GlassScroll
import top.mccampfire.app.ui.glass.GlassSegments
import top.mccampfire.app.ui.glass.GlassTopBar
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.PlainRow

private const val DayMillis = 24 * 60 * 60_000L

/** The boards in the capsule under the title. */
internal val SegmentBoards = listOf(ForumFeed.All) + ForumBoards

/** Short name of a board. */
internal fun boardShortName(board: String): Int = when (board) {
    "link" -> R.string.forum_board_link_short
    "maps" -> R.string.forum_board_maps_short
    else -> boardName(board)
}

internal fun boardIcon(board: String): Int = when (board) {
    "link" -> R.drawable.ic_tab_link
    "help" -> R.drawable.ic_board_help
    "maps" -> R.drawable.ic_board_maps
    else -> R.drawable.ic_tab_forum
}

@Composable
internal fun boardColor(board: String): Color {
    val dark = ZeroTheme.isDark
    return when (board) {
        "link" -> if (dark) Color(0xFF30D158) else Color(0xFF2FB457)
        "help" -> if (dark) Color(0xFFFF9F0A) else Color(0xFFF59000)
        "maps" -> if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)
        else -> if (dark) Color(0xFFBF5AF2) else Color(0xFFAF52DE)
    }
}

/** Icon and name of a board. */
@Composable
internal fun BoardLabel(board: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(boardIcon(board)), contentDescription = null, tint = boardColor(board), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(text = stringResource(boardName(board)), fontSize = 13.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1)
    }
}

/** Time since [at] during the first day, later the date. */
@Composable
internal fun postAge(at: Long): String {
    if (System.currentTimeMillis() - at < DayMillis) return ageText(at)
    val context = LocalContext.current
    return remember(at, context) { messageTime(context, at, full = false) }
}

/**
 * Top bar of the community in the Liquid Glass layout.
 *
 * @param loading Keeps the fire of the logo burning.
 * @param onMine Opens the posts of the user, or null without an account.
 * @param onNew Starts a new post, or null when that is not possible.
 * @param onStaff Opens the moderation, or null for users who are not moderators.
 */
@Composable
internal fun ForumGlassBar(
    board: String,
    loading: Boolean,
    scroll: GlassScroll,
    backdrop: Backdrop,
    plain: Boolean,
    onTop: () -> Unit,
    onBoard: (String) -> Unit,
    onMine: (() -> Unit)?,
    onBack: () -> Unit,
    onNew: (() -> Unit)?,
    onStaff: (() -> Unit)? = null,
) {
    val mine = board == ForumFeed.Mine
    val reduced = LocalReducedMotion.current
    GlassTopBar(
        title = stringResource(if (mine) R.string.forum_board_mine else R.string.tab_forum),
        scroll = scroll,
        backdrop = backdrop,
        plain = plain,
        leads = !mine,
        mark = {
            CampfireLogo(RectangleShape, Modifier.padding(end = 9.dp).offset(y = 3.dp).size(30.dp), background = false, fill = 1f, playing = loading)
        },
        onTap = onTop,
        leading = if (mine) ({ BarBackButton(onBack) }) else null,
        actions = if (onMine == null && onNew == null) {
            null
        } else {
            {
                AnimatedVisibility(
                    visible = onStaff != null && !mine,
                    enter = if (reduced) EnterTransition.None else expandHorizontally(spring(stiffness = 500f)) + fadeIn(),
                    exit = if (reduced) ExitTransition.None else shrinkHorizontally(spring(stiffness = 500f)) + fadeOut(),
                ) {
                    BarIconButton({ onStaff?.invoke() }) {
                        Icon(painterResource(R.drawable.ic_forum_staff), contentDescription = stringResource(R.string.forum_board_staff), tint = ZeroTheme.colors.content, modifier = Modifier.size(23.dp))
                    }
                }
                AnimatedVisibility(
                    visible = onMine != null && !mine,
                    enter = if (reduced) EnterTransition.None else expandHorizontally(spring(stiffness = 500f)) + fadeIn(),
                    exit = if (reduced) ExitTransition.None else shrinkHorizontally(spring(stiffness = 500f)) + fadeOut(),
                ) {
                    BarIconButton({ onMine?.invoke() }) {
                        Icon(painterResource(R.drawable.ic_person), contentDescription = stringResource(R.string.forum_board_mine), tint = ZeroTheme.colors.content, modifier = Modifier.size(22.dp))
                    }
                }
                if (onNew != null) {
                    BarIconButton(onNew) {
                        Icon(painterResource(R.drawable.ic_compose), contentDescription = stringResource(R.string.forum_new), tint = ZeroTheme.colors.content, modifier = Modifier.size(24.dp))
                    }
                }
            }
        },
        bottom = {
            AnimatedVisibility(
                visible = onMine != null && !mine,
                enter = expandVertically(if (reduced) snap() else spring(stiffness = 500f)) + fadeIn(),
                exit = shrinkVertically(if (reduced) snap() else spring(stiffness = 500f)) + fadeOut(),
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    GlassSegments(
                        labels = SegmentBoards.map { stringResource(boardShortName(it)) },
                        selected = SegmentBoards.indexOf(board).coerceAtLeast(0),
                        onSelect = { onBoard(SegmentBoards[it]) },
                        modifier = Modifier.widthIn(max = ReadableContentWidth).padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                    )
                }
            }
        },
    )
}

/** One post of the list without a card. */
@Composable
internal fun PostRow(post: ForumPost, showBoard: Boolean, separated: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = ZeroTheme.colors
    PlainRow(modifier = modifier, separated = separated, onClick = onClick) {
        Row(Modifier.padding(start = PlainMargin, top = 14.dp, end = PlainMargin)) {
            Text(
                text = post.title,
                fontSize = 17.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                color = colors.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StateBadge(post, Modifier.padding(start = 10.dp, top = 2.dp))
        }
        Spacer(Modifier.height(9.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = PlainMargin, end = PlainMargin, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PersonAvatar(post.author ?: Person("", ""), 20.dp)
            Row(Modifier.weight(1f).padding(start = 7.dp, end = 12.dp)) {
                Text(
                    text = authorName(post.author),
                    fontSize = 13.sp,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                if ((post.author?.role ?: 0) > 0) Box(Modifier.align(Alignment.CenterVertically)) { RoleBadge(post.author) }
                Text(text = " · " + postAge(post.at), fontSize = 13.sp, color = colors.contentMuted, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            post.group?.let {
                Icon(painterResource(R.drawable.ic_tab_friends), contentDescription = it.name, tint = colors.contentMuted, modifier = Modifier.padding(end = 12.dp).size(16.dp))
            }
            if (showBoard) BoardLabel(post.board, Modifier.padding(end = 12.dp))
            Icon(painterResource(R.drawable.ic_forum_comment), contentDescription = stringResource(R.string.forum_comments, post.comments.toString()), tint = colors.contentMuted, modifier = Modifier.size(16.dp))
            Text(text = post.comments.toString(), fontSize = 13.sp, color = colors.contentMuted, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        }
    }
}
