package top.mccampfire.app.feature.linksettings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.DropdownPreference
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SettingIcons
import com.zeroui.kit.components.SwitchPreference
import top.mccampfire.app.CampfireApp
import top.mccampfire.app.R
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.data.LinkPrefs
import top.mccampfire.app.data.effectivePlayerName
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.ItemIcon
import top.mccampfire.app.ui.ItemRowIcon
import top.mccampfire.app.ui.StatusRow
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.motion.FadingBanner
import top.mccampfire.app.ui.motion.RevealRows

private val CardModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

/** Icons of the multiplayer settings rows. */
internal object LinkIcons {
    val playerName = ItemRowIcon(SettingIcons.contributors, R.drawable.item_player_head)
    val gameName = ItemRowIcon(SettingIcons.navLabels, R.drawable.item_name_tag)
    val relay = ItemRowIcon(SettingIcons.share, R.drawable.item_repeater)
    val hideAddress = ItemRowIcon(SettingIcons.hideLauncher, R.drawable.item_invisibility)
    val timeout = ItemRowIcon(SettingIcons.refreshRate, R.drawable.item_clock)
    val clipboard = ItemRowIcon(SettingIcons.importData, R.drawable.item_paper)
    val shareVersion = ItemRowIcon(SettingIcons.about, R.drawable.item_knowledge_book)
    val skins = ItemRowIcon(SettingIcons.homeBackground, R.drawable.item_armor_stand)
    val resetId = ItemRowIcon(SettingIcons.reset, R.drawable.item_grindstone)
    val nodes = ItemRowIcon(SettingIcons.layers, R.drawable.item_beacon)
    val log = ItemRowIcon(SettingIcons.appLog, R.drawable.item_written_book)
    val room = ItemRowIcon(SettingIcons.tune, R.drawable.item_campfire)
    val allowlist = ItemRowIcon(SettingIcons.navTabs, R.drawable.item_iron_door)
    val diagnostics = ItemRowIcon(SettingIcons.refreshRate, R.drawable.item_spyglass)
    val games = ItemRowIcon(SettingIcons.apps, R.drawable.item_chest)
}

/** Multiplayer options: the names, the network, the privacy and the way to the app settings. */
@Composable
fun LinkOptionsPage(pad: PaddingValues, onNavigate: (AppRoute) -> Unit) {
    val controller = LocalAppController.current
    val identity = (LocalContext.current.applicationContext as CampfireApp).container.identity
    val prefs = controller.settings.link
    val nickname by AccountService.nickname.collectAsState()
    var editing by rememberSaveable { mutableStateOf<NameField?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var identitySerial by remember { mutableStateOf(0) }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = pad) {
        item { SectionTitle(stringResource(R.string.link_section_player)) }
        item {
            val fallback = remember(identitySerial) { identity.fallbackName() }
            val rows = if (nickname == null) NameField.entries else listOf(NameField.Game)
            ListCard(CardModifier) {
                RevealRows(rows, keyOf = { it }) { field ->
                    when (field) {
                        NameField.Player -> StatusRow(
                            title = stringResource(R.string.link_player_name),
                            opens = true,
                            summary = prefs.playerName.ifBlank { fallback },
                            startAction = { ItemIcon(LinkIcons.playerName) },
                            onClick = { editing = NameField.Player },
                        )
                        NameField.Game -> StatusRow(
                            title = stringResource(R.string.link_game_name),
                            opens = true,
                            summary = prefs.gameName.ifBlank { stringResource(R.string.link_game_name_empty) },
                            startAction = { ItemIcon(LinkIcons.gameName) },
                            onClick = { editing = NameField.Game },
                        )
                    }
                }
            }
        }

        item { SectionTitle(stringResource(R.string.link_section_network)) }
        item {
            ListCard(CardModifier) {
                SwitchPreference(
                    title = stringResource(R.string.link_allow_relay),
                    summary = stringResource(R.string.link_allow_relay_sub),
                    startAction = { ItemIcon(LinkIcons.relay) },
                    checked = prefs.allowRelay,
                    onCheckedChange = { value -> controller.setLink { it.copy(allowRelay = value) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.link_hide_address),
                    summary = stringResource(R.string.link_hide_address_sub),
                    startAction = { ItemIcon(LinkIcons.hideAddress) },
                    checked = prefs.hideAddress,
                    onCheckedChange = { value -> controller.setLink { it.copy(hideAddress = value) } },
                )
                val choices = LinkPrefs.SearchTimeoutChoices
                DropdownPreference(
                    title = stringResource(R.string.link_search_timeout),
                    summary = stringResource(R.string.link_search_timeout_sub),
                    startAction = { ItemIcon(LinkIcons.timeout) },
                    items = choices.map { stringResource(R.string.link_seconds, it) },
                    selectedIndex = choices.indexOf(prefs.searchTimeoutSeconds).coerceAtLeast(0),
                    onSelectedIndexChange = { index ->
                        controller.setLink { it.copy(searchTimeoutSeconds = choices[index]) }
                    },
                )
                ArrowPreference(
                    title = stringResource(R.string.nodes_title),
                    summary = stringResource(R.string.nodes_sub),
                    startAction = { ItemIcon(LinkIcons.nodes) },
                    onClick = { onNavigate(AppRoute.Nodes) },
                )
                SwitchPreference(
                    title = stringResource(R.string.link_detect_clipboard),
                    summary = stringResource(R.string.link_detect_clipboard_sub),
                    startAction = { ItemIcon(LinkIcons.clipboard) },
                    checked = prefs.detectClipboard,
                    onCheckedChange = { value -> controller.setLink { it.copy(detectClipboard = value) } },
                )
            }
        }

        item { SectionTitle(stringResource(R.string.link_section_privacy)) }
        item {
            ListCard(CardModifier) {
                SwitchPreference(
                    title = stringResource(R.string.link_share_version),
                    summary = stringResource(R.string.link_share_version_sub),
                    startAction = { ItemIcon(LinkIcons.shareVersion) },
                    checked = prefs.shareVersion,
                    onCheckedChange = { value -> controller.setLink { it.copy(shareVersion = value) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.link_show_skins),
                    summary = stringResource(R.string.link_show_skins_sub),
                    startAction = { ItemIcon(LinkIcons.skins) },
                    checked = prefs.showSkins,
                    onCheckedChange = { value -> controller.setLink { it.copy(showSkins = value) } },
                )
                ArrowPreference(
                    title = stringResource(R.string.link_reset_id),
                    summary = stringResource(R.string.link_reset_id_sub),
                    startAction = { ItemIcon(LinkIcons.resetId) },
                    onClick = { confirmReset = true },
                )
            }
        }

        item { SectionTitle(stringResource(R.string.others)) }
        item {
            ListCard(CardModifier) {
                ArrowPreference(
                    title = stringResource(R.string.app_settings),
                    startAction = { ItemIcon(SettingIcons.tune) },
                    onClick = { onNavigate(AppRoute.AppSettings) },
                )
            }
        }
    }

    when (editing) {
        NameField.Player -> NameDialog(
            title = stringResource(R.string.link_player_name),
            hint = stringResource(R.string.link_player_name_hint),
            note = stringResource(R.string.link_player_name_note, prefs.effectivePlayerName(identity)),
            initial = prefs.playerName,
            maxLength = LinkPrefs.MaxPlayerName,
            isValid = { true },
            onDismiss = { editing = null },
            onSave = { value -> controller.setLink { it.copy(playerName = value) } },
        )
        NameField.Game -> NameDialog(
            title = stringResource(R.string.link_game_name),
            hint = stringResource(R.string.link_game_name_hint),
            note = stringResource(R.string.link_game_name_note),
            initial = prefs.gameName,
            maxLength = LinkPrefs.MaxGameName,
            isValid = { it.isEmpty() || LinkPrefs.isValidGameName(it) },
            onDismiss = { editing = null },
            onSave = { value -> controller.setLink { it.copy(gameName = value) } },
        )
        null -> Unit
    }

    if (confirmReset) {
        ConfirmDialog(
            title = stringResource(R.string.link_reset_id),
            message = stringResource(R.string.link_reset_id_confirm),
            confirmText = stringResource(R.string.link_reset_id_action),
            onDismiss = { confirmReset = false },
            onConfirm = {
                confirmReset = false
                identity.resetMachineId()
                identitySerial++
            },
        )
    }
}

private enum class NameField { Player, Game }

@Composable
private fun NameDialog(
    title: String,
    hint: String,
    note: String,
    initial: String,
    maxLength: Int,
    isValid: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val trimmed = text.trim()
    val valid = isValid(trimmed)
    ManagedDialog(onDismiss = onDismiss, title = title) {
        Column(modifier = Modifier.fillMaxWidth()) {
            InputField(
                value = text,
                onValueChange = { if (it.length <= maxLength) text = it },
                label = hint,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            FadingBanner(text = note, compact = true, danger = !valid)
            Spacer(Modifier.height(16.dp))
            DialogButtons(
                confirmText = stringResource(R.string.link_save),
                confirmEnabled = valid,
                onConfirm = { close { onSave(trimmed); onDismiss() } },
                onCancel = { close(onDismiss) },
            )
        }
    }
}
