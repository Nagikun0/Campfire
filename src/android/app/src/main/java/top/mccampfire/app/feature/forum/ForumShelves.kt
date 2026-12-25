package top.mccampfire.app.feature.forum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.IconHue
import com.zeroui.kit.components.LocalSettingIconStyle
import com.zeroui.kit.components.PreferenceIcon
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.SettingIcon
import com.zeroui.kit.components.SettingIconStyle
import com.zeroui.kit.components.Text
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.motion.RollingText
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.NotesFill

private val DraftsIcon = SettingIcon({ MiuixIcons.Symbol.Notes.vector() }, { MiuixIcons.Symbol.NotesFill.vector() }, IconHue.Blue)

/** Space between the edge of an icon and its drawing. */
private val IconInset = 2.5.dp

/**
 * Two cards side by side that open the drafts and the saved posts.
 *
 * @param onAccount Runs for taps while no account can use the community.
 */
@Composable
internal fun ForumShelves(onAccount: () -> Unit, onNavigate: (AppRoute) -> Unit) {
    val container = appContainer()
    val saved = container.forum.saved
    val ui by container.friends.state.collectAsStateWithLifecycle()
    val drafts by container.forum.drafts.collectAsStateWithLifecycle()
    val feed by saved.feed.collectAsStateWithLifecycle()
    val star = ImageVector.vectorResource(R.drawable.ic_forum_save)
    val filledStar = ImageVector.vectorResource(R.drawable.ic_forum_saved)
    val savedIcon = remember(star, filledStar) { SettingIcon({ star }, { filledStar }, IconHue.Orange) }
    val online = ui.stage == FriendsStage.Online
    val signedIn = online || ui.stage == FriendsStage.Connecting
    LaunchedEffect(online) { if (online && saved.feed.value.posts == null) saved.refresh() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ShelfCard(DraftsIcon, stringResource(R.string.forum_drafts), drafts?.size.takeIf { signedIn }, Modifier.weight(1f)) {
            if (signedIn) onNavigate(AppRoute.ForumDrafts) else onAccount()
        }
        ShelfCard(savedIcon, stringResource(R.string.forum_saved), feed.total.takeIf { signedIn }, Modifier.weight(1f)) {
            if (signedIn) onNavigate(AppRoute.ForumSaved) else onAccount()
        }
    }
}

/** Card with an icon, a [count] when it is known, and a title. */
@Composable
private fun ShelfCard(icon: SettingIcon, title: String, count: Int?, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        pressFeedbackType = PressFeedback.Sink,
        showIndication = true,
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.offset(x = if (LocalSettingIconStyle.current == SettingIconStyle.Colorful) 0.dp else -IconInset)) { PreferenceIcon(icon) }
            Spacer(Modifier.weight(1f))
            RollingText(count?.toString().orEmpty(), alignment = Alignment.CenterEnd) {
                Text(text = it, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ZeroTheme.colors.content, maxLines = 1)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ZeroTheme.colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
