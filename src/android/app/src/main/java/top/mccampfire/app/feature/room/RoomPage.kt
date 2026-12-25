package top.mccampfire.app.feature.room

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ListRow
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import top.mccampfire.app.CampfireApp
import top.mccampfire.app.R
import top.mccampfire.app.feature.linksettings.allowlistSummary
import top.mccampfire.app.feature.lobby.publishSummary
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.observe
import top.mccampfire.app.link.playerHeadSlot
import top.mccampfire.app.ui.Mark
import top.mccampfire.app.ui.StatusMark
import top.mccampfire.app.ui.StatusRow
import top.mccampfire.app.ui.camp.CampIcon
import top.mccampfire.app.ui.camp.CampIconSlot
import top.mccampfire.app.ui.camp.PlayerFace
import top.mccampfire.app.ui.motion.FadingBanner
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.RevealRows
import top.mccampfire.app.ui.motion.change
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.core.link.GameEdition
import top.mccampfire.core.link.LinkError
import top.mccampfire.core.link.LinkRole
import top.mccampfire.core.link.LinkSession
import top.mccampfire.core.link.LinkStage
import top.mccampfire.core.link.LinkState
import top.mccampfire.core.link.LinkStep
import top.mccampfire.core.link.bedrock.BedrockWorld
import top.mccampfire.core.link.room.PlayerKind
import top.mccampfire.core.link.room.PlayerProfile
import top.mccampfire.core.link.room.RoomInfo
import top.mccampfire.core.link.runtime.NatKind

private val CardModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

/** Page of the current room: setup progress, the joined room or the failure. */
@Composable
fun RoomPage(
    pad: PaddingValues,
    onBack: () -> Unit,
    onOpenLog: () -> Unit,
    onRoomSettings: () -> Unit,
    onLobbyPublish: () -> Unit,
    onDiagnostics: () -> Unit,
    onGameFolders: () -> Unit,
    toast: (String) -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as CampfireApp).container
    val link = container.link
    val publisher = container.publisher
    val state by link.state.collectAsStateWithLifecycle()
    val publish by publisher.state.collectAsStateWithLifecycle()
    var confirmLeave by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PlayerProfile?>(null) }
    var confirmAllowlist by remember { mutableStateOf(false) }
    val prefs = LocalAppController.current.observe { it.link }
    val shareTitle = stringResource(R.string.room_share_code)
    val copiedText = stringResource(R.string.room_copied)
    val shareText = stringResource(R.string.room_share_text, state.code?.code.orEmpty())

    LaunchedEffect(state.stage) {
        if (state.stage == LinkStage.Idle) onBack()
    }

    var drawn by remember { mutableStateOf(state) }
    if (state.stage != LinkStage.Idle && state != drawn) drawn = state
    val transform = change(::stageChange)
    val copy: (String) -> Unit = { text ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Campfire", text))
        toast(copiedText)
    }
    val voiceTile: @Composable () -> Unit = { CampIconSlot(CampIcon.Speaker) }
    val diagnosticsTile: @Composable () -> Unit = { CampIconSlot(CampIcon.Lantern) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(pad),
    ) {
        RoomScene(
            state = drawn,
            onCopy = copy,
            onShare = {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, shareText)
                context.startActivity(Intent.createChooser(send, shareTitle))
            },
            modifier = CardModifier,
        )
        AnimatedContent(
            targetState = drawn,
            modifier = Modifier.fillMaxWidth(),
            transitionSpec = { transform },
            contentKey = { it.stage to it.role },
            label = "stage",
        ) { state ->
            Column(Modifier.fillMaxWidth()) {
                when (state.stage) {
                    LinkStage.Working -> WorkingRows(state, onCancel = link::stop)
                    LinkStage.Ready -> if (state.role == LinkRole.Host) {
                        HostedRows(
                            state = state,
                            onPlayer = { removing = it },
                            onClose = { confirmLeave = true },
                            showSkins = prefs.showSkins,
                            tools = {
                                StatusRow(
                                    title = stringResource(R.string.room_settings),
                                    summary = roomSummary(state.room),
                                    startAction = { CampIconSlot(CampIcon.Bench) },
                                    opens = true,
                                    onClick = onRoomSettings,
                                )
                                if (publisher.available) {
                                    StatusRow(
                                        title = stringResource(R.string.lobby_publish),
                                        summary = publishSummary(publish),
                                        startAction = { CampIconSlot(CampIcon.Flag) },
                                        opens = true,
                                        onClick = onLobbyPublish,
                                    )
                                }
                                SwitchPreference(
                                    title = stringResource(R.string.allowlist),
                                    summary = allowlistSummary(prefs.allowlistOnly, prefs.allowlist.size),
                                    startAction = { CampIconSlot(CampIcon.Key) },
                                    checked = prefs.allowlistOnly,
                                    onCheckedChange = { on -> if (on) confirmAllowlist = true else link.setAllowlistOnly(false) },
                                )
                                if (state.edition == GameEdition.Java) VoiceRow(onFolders = onGameFolders, startAction = voiceTile)
                                StatusRow(
                                    title = stringResource(R.string.diag_title),
                                    summary = stringResource(R.string.room_connections, state.directCount, state.relayCount) + " · " + nodesText(state.connectedNodes),
                                    startAction = diagnosticsTile,
                                    opens = true,
                                    onClick = onDiagnostics,
                                )
                            },
                        )
                    } else {
                        JoinedRows(
                            state = state,
                            onCopy = copy,
                            onLeave = { confirmLeave = true },
                            showSkins = prefs.showSkins,
                            tools = {
                                if (state.edition == GameEdition.Java) VoiceRow(onFolders = onGameFolders, startAction = voiceTile)
                                StatusRow(
                                    title = stringResource(R.string.diag_title),
                                    summary = stringResource(if (state.hostPeer?.isDirect == true) R.string.diag_host_direct else R.string.diag_host_relayed) +
                                        " · " + nodesText(state.connectedNodes),
                                    startAction = diagnosticsTile,
                                    opens = true,
                                    onClick = onDiagnostics,
                                )
                            },
                        )
                    }
                    LinkStage.Failed -> FailedRows(
                        onRetry = { state.code?.let(link::join) },
                        onBack = {
                            link.dismissFailure()
                            onBack()
                        },
                        onOpenLog = onOpenLog,
                    )
                    LinkStage.Idle -> Unit
                }
            }
        }
    }

    removing?.let { player ->
        val allowed = prefs.allowlist.any { it.id == player.machineId }
        RemoveSheet(
            player = player,
            allowed = allowed,
            onDismiss = { removing = null },
            onRemove = { duration -> link.removePlayer(player.machineId, duration) },
            onToggleAllow = { if (allowed) link.disallow(player.machineId) else link.allow(player) },
        )
    }

    if (confirmAllowlist) {
        AllowlistConfirm(
            onDismiss = { confirmAllowlist = false },
            onConfirm = {
                confirmAllowlist = false
                link.setAllowlistOnly(true)
            },
        )
    }

    if (confirmLeave) {
        val host = state.role == LinkRole.Host
        ConfirmDialog(
            title = stringResource(if (host) R.string.room_close else R.string.room_leave),
            message = stringResource(if (host) R.string.room_close_confirm else R.string.room_leave_confirm),
            confirmText = stringResource(if (host) R.string.room_close else R.string.room_leave),
            onDismiss = { confirmLeave = false },
            onConfirm = {
                confirmLeave = false
                link.stop()
            },
        )
    }
}

/** Fades the old stage out, then lets the new one rise into place. */
private fun stageChange() = ContentTransform(
    targetContentEnter = fadeIn(tween(240, delayMillis = 100)) + slideInVertically(tween(340, delayMillis = 100, easing = FastOutSlowInEasing)) { it / 24 },
    initialContentExit = fadeOut(tween(120)),
    sizeTransform = null,
)

/** The steps on the way into the room. */
@Composable
private fun WorkingRows(state: LinkState, onCancel: () -> Unit) {
    val bedrock = state.edition == GameEdition.Bedrock
    val steps = if (state.role == LinkRole.Host) listOf(LinkStep.World, LinkStep.Network) else listOf(LinkStep.Network, LinkStep.FindHost, LinkStep.Enter)
    val current = steps.indexOf(state.step)
    ListCard(CardModifier) {
        steps.forEachIndexed { index, step ->
            StatusRow(
                title = stringResource(stepLabel(step, bedrock)),
                summary = null,
                startAction = { CampIconSlot(stepIcon(step), Modifier.popping(index == current), lit = index <= current) },
                endActions = { StatusMark(if (index < current) Mark.Done else if (index == current) Mark.Busy else Mark.None) },
            )
        }
    }
    TextButton(
        text = stringResource(R.string.room_cancel),
        onClick = onCancel,
        modifier = CardModifier.fillMaxWidth(),
    )
}

private fun stepIcon(step: LinkStep): CampIcon = when (step) {
    LinkStep.World -> CampIcon.World
    LinkStep.Network -> CampIcon.Machine
    LinkStep.FindHost -> CampIcon.Map
    LinkStep.Enter -> CampIcon.Door
}

@Composable
private fun JoinedRows(
    state: LinkState,
    onCopy: (String) -> Unit,
    onLeave: () -> Unit,
    showSkins: Boolean,
    tools: @Composable ColumnScope.() -> Unit,
) {
    val bedrock = state.edition == GameEdition.Bedrock
    val address = "127.0.0.1:${state.gamePort}"
    ListCard(CardModifier) {
        if (bedrock) {
            WorldRow(state.world)
        } else {
            ArrowPreference(
                title = stringResource(R.string.room_local_address),
                summary = address,
                startAction = { CampIconSlot(CampIcon.World) },
                onClick = { onCopy(address) },
            )
        }
        val peer = rememberLastNonNull(state.hostPeer)
        Reveal(state.hostPeer != null) {
            if (peer != null) ListRow(
                title = stringResource(R.string.room_connection),
                summary = connectionText(peer.isDirect, peer.latencyMs, peer.lossPercent),
                startAction = { CampIconSlot(CampIcon.Link) },
            )
        }
    }
    FadingBanner(
        text = if (bedrock) {
            stringResource(R.string.room_enter_hint_bedrock, state.worldEntry)
        } else {
            stringResource(R.string.room_enter_hint) + "\n\n" + stringResource(R.string.room_direct_hint)
        },
        modifier = CardModifier,
    )
    FadingText(stringResource(R.string.room_players, state.players.size)) { SectionTitle(it) }
    ListCard(CardModifier) {
        RevealRows(state.players, keyOf = { it.machineId }) { player -> PlayerRow(player, playerSlot(state, player, showSkins)) }
    }
    SectionTitle(stringResource(R.string.room_tools))
    ListCard(CardModifier, content = tools)
    ListCard(CardModifier) {
        ArrowPreference(
            title = stringResource(R.string.room_leave),
            startAction = { CampIconSlot(CampIcon.Exit) },
            onClick = onLeave,
        )
    }
}

/** The face of a player: the one of the game account, or the one of the figure in the camp. */
private fun playerSlot(state: LinkState, player: PlayerProfile, showSkins: Boolean): @Composable () -> Unit {
    val head = playerHeadSlot(player, showSkins) ?: { PlayerFace(state.outfits()[player.machineId] ?: 0) }
    return { Box(Modifier.padding(end = 10.dp).width(38.dp), Alignment.Center) { head() } }
}

/** Name and version of the world of a Bedrock room. */
@Composable
private fun WorldRow(world: BedrockWorld?) {
    val version = world?.version?.ifEmpty { null }?.let { stringResource(R.string.link_bedrock_version, it) }
        ?: stringResource(R.string.link_edition_bedrock)
    StatusRow(
        title = stringResource(R.string.room_world),
        summary = listOfNotNull(world?.name?.ifBlank { null }, version).joinToString(" · "),
        startAction = { CampIconSlot(CampIcon.World) },
    )
}

@Composable
private fun PlayerRow(player: PlayerProfile, face: @Composable () -> Unit) {
    ListRow(
        title = player.name,
        summary = playerSummary(player),
        startAction = face,
        endActions = {
            when (player.kind) {
                PlayerKind.Host -> Badge(stringResource(R.string.room_host))
                PlayerKind.Local -> Badge(stringResource(R.string.room_you), accent = false)
                PlayerKind.Guest -> Unit
            }
        },
    )
}

@Composable
private fun connectionText(direct: Boolean, latency: Double?, loss: Double?): String {
    val parts = mutableListOf(stringResource(if (direct) R.string.room_path_direct else R.string.room_path_relay))
    latency?.let { parts += stringResource(R.string.room_latency, LinkSession.formatLatency(it)) }
    loss?.takeIf { it > 0 }?.let { parts += stringResource(R.string.room_loss, LinkSession.formatLatency(it)) }
    return parts.joinToString(" · ")
}

@Composable
private fun FailedRows(onRetry: () -> Unit, onBack: () -> Unit, onOpenLog: () -> Unit) {
    TextButton(
        text = stringResource(R.string.room_retry),
        onClick = onRetry,
        variant = ButtonVariant.Primary,
        modifier = CardModifier.fillMaxWidth(),
    )
    ListCard(CardModifier) {
        ArrowPreference(
            title = stringResource(R.string.link_open_log),
            startAction = { CampIconSlot(CampIcon.Book) },
            onClick = onOpenLog,
        )
        ArrowPreference(
            title = stringResource(R.string.room_back),
            startAction = { CampIconSlot(CampIcon.Door) },
            onClick = onBack,
        )
    }
}

/** Title and advice of a session failure. */
@Composable
internal fun errorTexts(error: LinkError, detail: String?): Pair<String, String?> = when (error) {
    LinkError.NetworkStartFailed -> stringResource(R.string.link_error_network_start_failed) to stringResource(R.string.link_error_network_start_failed_advice)
    LinkError.NetworkCrashed -> stringResource(R.string.link_error_network_crashed) to stringResource(R.string.link_error_network_crashed_advice)
    LinkError.NoNodes -> stringResource(R.string.link_error_no_nodes) to stringResource(R.string.link_error_no_nodes_advice)
    LinkError.RoomNotFound -> stringResource(R.string.link_error_room_not_found) to stringResource(R.string.link_error_room_not_found_advice)
    LinkError.NoDirectPath -> stringResource(R.string.link_error_no_direct_path) to stringResource(R.string.link_error_no_direct_path_advice)
    LinkError.HostNoAnswer -> stringResource(R.string.link_error_host_no_answer) to stringResource(R.string.link_error_host_no_answer_advice)
    LinkError.HostLost -> stringResource(R.string.link_error_host_lost) to stringResource(R.string.link_error_host_lost_advice)
    LinkError.ForwardFailed -> stringResource(R.string.link_error_forward_failed) to stringResource(R.string.link_error_forward_failed_advice)
    LinkError.LocalPortBusy -> stringResource(R.string.link_error_local_port_busy, detail.orEmpty()) to stringResource(R.string.link_error_local_port_busy_advice)
    LinkError.Removed -> stringResource(R.string.link_error_removed) to stringResource(R.string.link_error_removed_advice)
    LinkError.Blocked -> stringResource(R.string.link_error_blocked) to stringResource(R.string.link_error_blocked_advice)
    LinkError.RoomFull -> stringResource(R.string.link_error_room_full) to stringResource(R.string.link_error_room_full_advice)
    LinkError.NotAllowed -> stringResource(R.string.link_error_not_allowed) to stringResource(R.string.link_error_not_allowed_advice)
    LinkError.PortNotGame -> stringResource(R.string.link_error_port_not_game, detail.orEmpty()) to stringResource(R.string.link_error_port_not_game_advice)
    LinkError.WorldClosed -> stringResource(R.string.link_error_world_closed) to null
    LinkError.Unexpected ->
        stringResource(R.string.link_error_unexpected, detail ?: error.name) to null
}

@Composable
private fun HostedRows(
    state: LinkState,
    onPlayer: (PlayerProfile) -> Unit,
    onClose: () -> Unit,
    showSkins: Boolean,
    tools: @Composable ColumnScope.() -> Unit,
) {
    ListCard(CardModifier) {
        if (state.edition == GameEdition.Bedrock) {
            WorldRow(state.world)
        } else {
            StatusRow(
                title = stringResource(R.string.room_game_port),
                summary = state.gamePort.toString(),
                startAction = { CampIconSlot(CampIcon.World) },
            )
        }
        StatusRow(
            title = stringResource(R.string.room_connection),
            summary = stringResource(R.string.room_connections, state.directCount, state.relayCount),
            startAction = { CampIconSlot(CampIcon.Link) },
        )
        StatusRow(
            title = stringResource(R.string.room_nat),
            summary = natText(state.localNat),
            startAction = { CampIconSlot(CampIcon.Tower) },
        )
    }
    FadingText(stringResource(R.string.room_players, state.players.size)) { SectionTitle(it) }
    ListCard(CardModifier) {
        RevealRows(state.players, keyOf = { it.machineId }) { player ->
            val face = playerSlot(state, player, showSkins)
            if (player.kind == PlayerKind.Host) {
                PlayerRow(player, face)
            } else {
                ArrowPreference(title = player.name, summary = playerSummary(player), startAction = face, onClick = { onPlayer(player) })
            }
        }
    }
    SectionTitle(stringResource(R.string.room_tools))
    ListCard(CardModifier, content = tools)
    ListCard(CardModifier) {
        ArrowPreference(
            title = stringResource(R.string.room_close),
            startAction = { CampIconSlot(CampIcon.Exit) },
            onClick = onClose,
        )
    }
}

@Composable
private fun playerSummary(player: PlayerProfile): String? {
    val vendor = player.vendor.substringBefore(',').trim()
    val connection = player.path?.let { connectionText(it == PlayerProfile.PathDirect, player.latencyMs, player.lossPercent) }
    return listOfNotNull(vendor.ifBlank { null }, connection).joinToString(" · ").ifBlank { null }
}

@Composable
private fun natText(nat: NatKind): String = stringResource(
    when (nat) {
        NatKind.Unknown -> R.string.nat_unknown
        NatKind.Open -> R.string.nat_open
        NatKind.FullCone -> R.string.nat_full_cone
        NatKind.Restricted -> R.string.nat_restricted
        NatKind.PortRestricted -> R.string.nat_port_restricted
        NatKind.Symmetric -> R.string.nat_symmetric
    },
)

/** Ways to take a guest out of the room. */
@Composable
private fun RemoveSheet(
    player: PlayerProfile,
    allowed: Boolean,
    onDismiss: () -> Unit,
    onRemove: (Long?) -> Unit,
    onToggleAllow: () -> Unit,
) {
    val choices = listOf(
        R.string.room_remove_1m to 60_000L,
        R.string.room_remove_10m to 600_000L,
        R.string.room_remove_1h to 3_600_000L,
        R.string.room_remove_room to null,
    )
    ManagedBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.room_remove_title, player.name)) {
        ListCard(Modifier.padding(bottom = 16.dp)) {
            choices.forEach { (label, duration) ->
                ArrowPreference(title = stringResource(label), onClick = { close { onRemove(duration); onDismiss() } })
            }
        }
        ListCard(Modifier.padding(bottom = 16.dp)) {
            ArrowPreference(
                title = stringResource(if (allowed) R.string.allowlist_remove_player else R.string.allowlist_add_player),
                onClick = { close { onToggleAllow(); onDismiss() } },
            )
        }
    }
}

/** Asks before the allowlist turns on. */
@Composable
fun AllowlistConfirm(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.allowlist_confirm_title),
        message = stringResource(R.string.allowlist_confirm),
        confirmText = stringResource(R.string.allowlist_turn_on),
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/** Name, limit and notice of a room in one line. */
@Composable
private fun roomSummary(room: RoomInfo?): String {
    val parts = mutableListOf<String>()
    room?.name?.takeIf { it.isNotBlank() }?.let(parts::add)
    val max = room?.maxPlayers ?: 0
    parts += if (max > 0) stringResource(R.string.room_settings_limit, max) else stringResource(R.string.room_settings_unlimited)
    if (!room?.notice.isNullOrBlank()) parts += stringResource(R.string.room_settings_has_notice)
    return parts.joinToString(" · ")
}

@Composable
private fun nodesText(nodes: Int): String =
    if (nodes < 0) stringResource(R.string.diag_nodes_checking) else stringResource(R.string.diag_nodes_count, nodes)
