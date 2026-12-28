package top.mccampfire.app.feature.forum

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.HorizontalDivider
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.friends.BoardGrid
import top.mccampfire.app.friends.McFolder
import top.mccampfire.app.friends.ForumBoard
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.ui.glass.PageSheet
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.poppingIn
import top.mccampfire.app.ui.motion.sinking
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.AppData
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Device
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.FolderFill
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Settings

@Composable
internal fun boardOf(key: String): ForumBoard? {
    val boards by appContainer().forum.boards.collectAsStateWithLifecycle()
    return boards.find { it.key == key }
}

@Composable
internal fun boardName(key: String, compact: Boolean = false): String {
    if (key == ForumFeed.All) return stringResource(R.string.forum_board_all)
    if (key == ForumFeed.Hot) return stringResource(R.string.forum_hot)
    if (key == ForumFeed.Mine) return stringResource(R.string.forum_board_mine)
    val board = boardOf(key)
    if (board != null && board.zh.isNotEmpty()) return board.title(LocalConfiguration.current.locales[0], compact)
    return stringResource(when (board?.key) {
        "link" -> if (compact) R.string.forum_board_link_short else R.string.forum_board_link
        "maps" -> if (compact) R.string.forum_board_maps_short else R.string.forum_board_maps
        "help" -> R.string.forum_board_help
        "chat" -> R.string.forum_board_chat
        else -> R.string.forum_board_other
    })
}

@Composable
internal fun BoardIcon(key: String, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    val icon = boardOf(key)?.icon
    val vector = when {
        key == ForumFeed.All -> MiuixIcons.Symbol.GridView.vector()
        icon == "spark" -> MiuixIcons.Symbol.Ai.vector()
        icon == "tools" -> MiuixIcons.Symbol.Settings.vector()
        icon == "server" -> MiuixIcons.Symbol.Computer.vector()
        icon == "chip" -> MiuixIcons.Symbol.Device.vector()
        icon == "box" -> MiuixIcons.Symbol.AppData.vector()
        else -> null
    }
    if (vector != null) Icon(vector, null, modifier.size(size), tint = tint)
    else Icon(painterResource(when (icon) {
        "game" -> R.drawable.ic_tab_link
        "help" -> R.drawable.ic_board_help
        "map" -> R.drawable.ic_board_maps
        "palette" -> R.drawable.ic_rich_color
        "bell" -> R.drawable.ic_interactions
        "code" -> R.drawable.ic_rich_code
        "star" -> R.drawable.ic_forum_saved
        else -> R.drawable.ic_tab_forum
    }), null, modifier.size(size), tint = tint)
}

@Composable
internal fun BoardPicker(choices: List<ForumBoard>, current: String, includeAll: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var show by remember { mutableStateOf(true) }
    var picked by remember { mutableStateOf<String?>(null) }
    val keys = choices.map { it.key }.let { if (includeAll) listOf(ForumFeed.All) + it else it }
    val limit = LocalConfiguration.current.screenHeightDp.dp * 0.65f
    PageSheet(
        show = show,
        title = stringResource(R.string.forum_boards),
        allowDismiss = true,
        onDismissRequest = { show = false },
        onDismissFinished = {
            onDismiss()
            picked?.takeIf { it in keys }?.let(onPick)
        },
        start = { SheetIcon(false) { show = false } },
    ) {
        val grid = remember(choices, includeAll) { BoardGrid(choices, includeAll) }
        val rows = grid.outer.chunked(4)
        var expanded by rememberSaveable { mutableStateOf(current in grid.mc) }
        var toggled by remember { mutableStateOf(false) }
        val choose: (String) -> Unit = {
            if (it == McFolder) {
                toggled = true
                expanded = !expanded
            } else {
                picked = it
                show = false
            }
        }
        val selection = picked ?: current
        LazyColumn(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().heightIn(max = limit),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rows.isNotEmpty()) item {
                Column {
                    BoardLine(rows.first(), selection, choose, expanded, selection in grid.mc)
                    Reveal(expanded && grid.mc.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                        grid.mc.chunked(4).forEachIndexed { index, row ->
                            BoardLine(row, selection, choose, wave = if (toggled) index else null)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                    }
                }
            }
            items(rows.drop(1), key = { it.first() }) { row -> BoardLine(row, selection, choose) }
        }
    }
}

@Composable
private fun BoardLine(
    keys: List<String>,
    current: String,
    onPick: (String) -> Unit,
    expanded: Boolean = false,
    containsSelection: Boolean = false,
    wave: Int? = null,
) {
    Row(Modifier.fillMaxWidth()) {
        keys.forEachIndexed { index, key ->
            val folder = key == McFolder
            val chosen = key == current || folder && containsSelection && !expanded
            val source = remember(key) { MutableInteractionSource() }
            val colors = ZeroTheme.colors
            val action = if (folder) stringResource(if (expanded) R.string.forum_mc_collapse else R.string.forum_mc_expand) else null
            val label by animatedColor(if (chosen || folder && expanded) colors.accent else colors.content)
            val entrance = if (wave == null) Modifier else Modifier.poppingIn(45L * wave + 24L * index)
            Column(
                modifier = Modifier.weight(1f).then(entrance).sinking(source)
                    .clickable(source, null, role = if (folder) Role.Button else Role.RadioButton, onClickLabel = action) { onPick(key) }
                    .semantics { if (!folder) selected = chosen }
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (folder) {
                    Swap(expanded) { open ->
                        val icon = if (open) MiuixIcons.Symbol.Folder.vector() else MiuixIcons.Symbol.FolderFill.vector()
                        Icon(icon, null, Modifier.size(28.dp), tint = label)
                    }
                } else {
                    BoardIcon(key, 28.dp, if (chosen) colors.accent else boardColor(key))
                }
                Text(if (folder) stringResource(R.string.forum_mc) else boardName(key, compact = true), fontSize = 13.sp, color = label)
            }
        }
        if (keys.size < 4) Spacer(Modifier.weight((4 - keys.size).toFloat()))
    }
}
