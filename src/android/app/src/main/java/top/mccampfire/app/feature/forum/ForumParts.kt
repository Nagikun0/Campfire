package top.mccampfire.app.feature.forum

import android.content.Context
import android.widget.Toast
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.FriendsUi
import androidx.compose.foundation.Image
import com.zeroui.kit.components.IconHue
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.ZeroMotion
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.feature.friends.GroupAvatar
import top.mccampfire.app.feature.friends.PersonAvatar
import top.mccampfire.app.feature.friends.friendError
import top.mccampfire.app.feature.friends.messageTime
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.ForumItem
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.Group
import top.mccampfire.app.friends.Person
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.UntilChanged
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.change
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.app.ui.motion.sinking

/** Margins of a block in a community list. */
internal val ForumBlock = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

/** 进入当前账号的草稿编辑器。 */
internal fun startForumDraft(context: Context, ui: FriendsUi, signIn: () -> Unit, open: () -> Unit) {
    when {
        ui.stage == FriendsStage.SignedOut -> signIn()
        ui.stage == FriendsStage.Banned -> Toast.makeText(context, R.string.friends_banned, Toast.LENGTH_SHORT).show()
        ui.myId.isEmpty() -> Toast.makeText(context, R.string.friends_error_network, Toast.LENGTH_SHORT).show()
        else -> open()
    }
}

/** Text of an error code of the community. */
internal fun forumError(error: String): Int = when (error) {
    "photo_limit" -> R.string.social_limit
    "photo_invalid", "photo_closed", "photo_failed" -> R.string.social_photo_error
    "photo_gone" -> R.string.social_photo_failed
    "board_denied" -> R.string.forum_board_denied
    "conflict" -> R.string.forum_edit_conflict
    "closed" -> R.string.forum_error_closed
    "title_empty" -> R.string.forum_error_title_empty
    "title_long" -> R.string.forum_error_title_long
    "empty" -> R.string.forum_error_empty
    "long" -> R.string.forum_error_long
    "forum_banned" -> R.string.forum_error_forum_banned
    "held_full" -> R.string.forum_error_held_full
    "post_gone" -> R.string.forum_error_post_gone
    "comment_gone" -> R.string.forum_error_comment_gone
    "refused" -> R.string.forum_error_refused
    "group_right" -> R.string.forum_error_group_right
    "group_closed" -> R.string.forum_error_group_closed
    "join_refused" -> R.string.forum_error_join_refused
    "staff_only" -> R.string.forum_error_staff_only
    "staff_right" -> R.string.forum_error_staff_right
    "pin_full" -> R.string.forum_error_pin_full
    "locked" -> R.string.forum_error_locked
    "ban_exists" -> R.string.forum_error_ban_exists
    "saved_full" -> R.string.forum_error_saved_full
    else -> friendError(error)
}

/** Nickname of an author, or a note that the account no longer exists. */
@Composable
internal fun authorName(author: Person?): String = author?.nickname ?: stringResource(R.string.groups_deleted_user)

/** Opens an author's profile and keeps the item's long press. */
internal fun Modifier.authorTap(person: Person?, open: ((Person) -> Unit)?, hold: (() -> Unit)? = null): Modifier =
    if (person == null || open == null) this
    else combinedClickable(role = Role.Button, onLongClick = hold, onClick = { open(person) })

/** Avatar and name of the author with the time of the item. */
@Composable
internal fun AuthorLine(item: ForumItem, avatar: Dp, modifier: Modifier = Modifier, onAuthor: ((Person) -> Unit)? = null, end: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PersonAvatar(item.author ?: Person("", ""), avatar, modifier = Modifier.authorTap(item.author, onAuthor))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = authorName(item.author),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = ZeroTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).authorTap(item.author, onAuthor),
                )
                if (onAuthor != null) LevelBadge(item.author)
                RoleBadge(item.author)
            }
            Text(
                text = remember(item.at, context) { messageTime(context, item.at, full = true) },
                fontSize = 12.sp,
                color = ZeroTheme.colors.contentMuted,
                maxLines = 1,
            )
        }
        end()
    }
}

/** Marks the owner of the community and its moderators. */
@Composable
internal fun RoleBadge(person: Person?) {
    val role = person?.role ?: 0
    if (role > 0) AuthorTag(
        stringResource(if (role == 2) R.string.forum_staff_role_2 else R.string.forum_staff_role_1),
        Modifier.padding(start = 6.dp), size = 10, isLevel = false,
    )
}

@Composable
internal fun LevelBadge(person: Person?) {
    val level = person?.level ?: 0
    if (level > 0) {
        LevelBlock(level, 16)
        LevelMark(level, Modifier.padding(start = 4.dp))
    }
}

private val LevelIcons = intArrayOf(
    R.drawable.level_1, R.drawable.level_2, R.drawable.level_3,
    R.drawable.level_4, R.drawable.level_5, R.drawable.level_6,
    R.drawable.level_7, R.drawable.level_8, R.drawable.level_9,
    R.drawable.level_10, R.drawable.level_11, R.drawable.level_12,
)

@Composable
internal fun LevelBlock(level: Int, size: Int = 20) {
    LevelIcons.getOrNull(level - 1)?.let {
        Image(painterResource(it), null, Modifier.padding(start = 6.dp).size(size.dp))
    }
}

@Composable
internal fun LevelMark(level: Int, modifier: Modifier = Modifier, size: Int = 10) {
    AuthorTag(
        if (level > 0) stringResource(R.string.profile_level, level) else "—",
        modifier, size, isLevel = true,
    )
}

private val LevelFont = FontFamily(Font(R.font.level_pixel))

@Composable
private fun AuthorTag(text: String, modifier: Modifier, size: Int, isLevel: Boolean) {
    val color = if (isLevel) IconHue.Orange.color else ZeroTheme.colors.accent
    val alpha = if (!isLevel) 0.15f else if (ZeroTheme.isDark) 0.19f else 0.13f
    val height = with(LocalDensity.current) { (size + 4).sp.toDp() } + 4.dp
    val body = ZeroTheme.typography.body
    Box(
        modifier.background(color.copy(alpha = alpha), RoundedCornerShape(6.dp))
            .height(height).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = color, fontSize = size.sp, lineHeight = (size + 4).sp, maxLines = 1,
            style = if (isLevel) body.copy(fontFamily = LevelFont, letterSpacing = 0.sp) else body,
            fontWeight = if (isLevel) FontWeight.Normal else FontWeight.Bold,
        )
    }
}

/** Marks an item that is in review or was removed, and a pinned post. */
@Composable
internal fun StateBadge(item: ForumItem, modifier: Modifier = Modifier) {
    if (!item.isPublic) {
        Badge(stringResource(if (item.held) R.string.forum_held else R.string.forum_removed), modifier, accent = item.held)
    } else if (item is ForumPost && item.pinned) {
        Badge(stringResource(R.string.forum_staff_pinned), modifier)
    }
}

/** An icon with a number. */
@Composable
internal fun IconCount(icon: Int, count: Int, modifier: Modifier = Modifier, active: Boolean = false) {
    val tint = if (active) ZeroTheme.colors.accent else ZeroTheme.colors.contentMuted
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(text = count.toString(), fontSize = 13.sp, color = tint, maxLines = 1)
    }
}

/** The group attached to a post, with [end] at its right side. */
internal val AttachmentShape = RoundedCornerShape(14.dp)

@Composable
internal fun GroupCard(group: Group, avatar: Dp, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(AttachmentShape)
            .background(if (isPlainStyle() && ZeroTheme.isDark) ZeroTheme.colors.card else ZeroTheme.colors.page)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupAvatar(group.id, group.avatarTag, avatar)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = group.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = ZeroTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                if (group.canViewMembers) Swap(group.size, Modifier.padding(start = 4.dp).alignByBaseline()) {
                    Text(text = "($it)", fontSize = 14.sp, color = ZeroTheme.colors.contentMuted, maxLines = 1)
                }
            }
            Text(
                text = stringResource(R.string.groups_number) + " " + group.number,
                fontSize = 12.sp,
                color = ZeroTheme.colors.contentMuted,
                maxLines = 1,
            )
        }
        end()
    }
}

/** Button that likes [item] and shows its number of likes. */
@Composable
internal fun LikeButton(item: ForumItem, onLike: () -> Unit, modifier: Modifier = Modifier) {
    val ticker = change(ZeroMotion::textTicker)
    IconToggle(item.liked, R.drawable.ic_forum_like, R.drawable.ic_forum_liked, stringResource(R.string.forum_like), onLike, modifier, enabled = item.isPublic) { tint ->
        Spacer(Modifier.width(4.dp))
        val number: @Composable (Int) -> Unit = { likes -> Text(text = likes.toString(), fontSize = 13.sp, color = tint, maxLines = 1) }
        UntilChanged(item.likes, content = number) { change -> change.AnimatedContent(transitionSpec = { ticker }) { number(it) } }
    }
}

/** Button that saves [post] or takes it out of the saved posts. */
@Composable
internal fun SaveButton(post: ForumPost, onSave: () -> Unit, modifier: Modifier = Modifier) =
    IconToggle(post.saved, R.drawable.ic_forum_save, R.drawable.ic_forum_saved, stringResource(R.string.forum_save), onSave, modifier)

/** Button with an icon that changes with [on]; [content] follows the icon and gets its color. */
@Composable
private fun IconToggle(
    on: Boolean,
    icon: Int,
    filled: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.(Color) -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val tint by animatedColor(if (on) ZeroTheme.colors.accent else ZeroTheme.colors.contentMuted)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .semantics {
                contentDescription = label
                toggleableState = if (on) ToggleableState.On else ToggleableState.Off
            }
            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(if (on) filled else icon), contentDescription = null, tint = tint, modifier = Modifier.sinking(source).popping(on).size(18.dp))
        content(tint)
    }
}
