package top.mccampfire.app.feature.room

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import top.mccampfire.app.R
import top.mccampfire.app.ui.camp.Bridge
import top.mccampfire.app.ui.camp.Call
import top.mccampfire.app.ui.camp.CampCard
import top.mccampfire.app.ui.camp.CampInk
import top.mccampfire.app.ui.camp.CampInkSoft
import top.mccampfire.app.ui.camp.CampState
import top.mccampfire.app.ui.camp.Fire
import top.mccampfire.app.ui.camp.Looks
import top.mccampfire.app.ui.camp.Person
import top.mccampfire.app.ui.camp.Plot
import top.mccampfire.app.ui.camp.Sky
import top.mccampfire.app.ui.camp.lookOf
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.core.link.GameEdition
import top.mccampfire.core.link.LinkError
import top.mccampfire.core.link.LinkRole
import top.mccampfire.core.link.LinkStage
import top.mccampfire.core.link.LinkState
import top.mccampfire.core.link.LinkStep
import top.mccampfire.core.link.room.PlayerKind
import top.mccampfire.core.link.room.PlayerProfile

private const val YouId = "you"
private const val HostId = "host"

internal val You = Person(YouId, look = 0, you = true)
internal val Host = Person(HostId, look = 1)

/** True when [player] uses this device. */
private fun LinkState.isYou(player: PlayerProfile): Boolean =
    player.kind == PlayerKind.Local || (role == LinkRole.Host && player.kind == PlayerKind.Host)

/** Outfit numbers of the players by machine ID; two players wear the same one only when none is free. */
internal fun LinkState.outfits(): Map<String, Int> {
    val worn = mutableSetOf(You.look, Host.look)
    return players.associate { player ->
        val wish = lookOf(player.machineId)
        player.machineId to when {
            isYou(player) -> You.look
            player.kind == PlayerKind.Host -> Host.look
            else -> (Looks.indices.map { (wish + it) % Looks.size }.firstOrNull { it !in worn } ?: wish).also { worn += it }
        }
    }
}

/** The picture of the camp for a room. */
private fun LinkState.plot(): Plot = when (stage) {
    LinkStage.Working -> when {
        role == LinkRole.Host && step == LinkStep.World -> Plot(Sky.Day, listOf(You), call = Call.Camp, beacon = true)
        role == LinkRole.Host -> Plot(Sky.Dusk, listOf(You), Fire.Lit, nodes = true)
        step == LinkStep.Enter -> Plot(Sky.Dusk, listOf(You, Host.copy(waves = true)), Fire.Lit, islet = true, bridge = Bridge.Whole)
        step == LinkStep.FindHost -> Plot(Sky.Mist, listOf(You.copy(away = true), Host), Fire.Lit, islet = true, mist = true, call = Call.Islet)
        else -> Plot(Sky.Dusk, listOf(You.copy(away = true), Host), Fire.Lit, islet = true, mist = true, nodes = true)
    }
    LinkStage.Failed -> if (role == LinkRole.Host) {
        Plot(Sky.Gloom, listOf(You), Fire.Out)
    } else {
        Plot(Sky.Gloom, listOf(You.copy(away = true)), Fire.Out, islet = true, bridge = Bridge.Broken)
    }
    else -> {
        val outfits = outfits()
        Plot(
            sky = if (waitingForWorld) Sky.Mist else Sky.Night,
            people = players.map { player ->
                when {
                    isYou(player) -> You
                    player.kind == PlayerKind.Host -> Host
                    else -> Person(player.machineId, outfits.getValue(player.machineId))
                }
            }.distinctBy { it.id },
            fire = Fire.Lit,
            call = if (waitingForWorld) Call.Camp else Call.None,
        )
    }
}

/** The camp of the current room with its state, invite code or failure. */
@Composable
internal fun RoomScene(state: LinkState, onCopy: (String) -> Unit, onShare: () -> Unit, modifier: Modifier = Modifier) {
    val camp = remember { CampState() }
    CampCard(
        plot = state.plot(),
        modifier = modifier,
        state = camp,
        settled = true,
        panel = {
            Swap(state, Modifier.fillMaxWidth(), keyOf = { it.stage to it.role }) { shown ->
                Column(Modifier.fillMaxWidth()) {
                    when {
                        shown.stage == LinkStage.Working -> WorkingPanel(shown)
                        shown.stage == LinkStage.Failed -> FailedPanel(shown)
                        shown.role == LinkRole.Host -> HostedPanel(shown, onCopy, onShare)
                        else -> JoinedPanel(shown, onCopy)
                    }
                }
            }
        },
    )
}

@Composable
private fun WorkingPanel(state: LinkState) {
    val bedrock = state.edition == GameEdition.Bedrock
    val title = when {
        state.step == LinkStep.World && state.gamePort > 0 -> stringResource(R.string.room_world_port_waiting, state.gamePort)
        state.step == LinkStep.World -> stringResource(if (bedrock) R.string.room_world_waiting_bedrock else R.string.room_world_waiting)
        else -> stringResource(stepLabel(state.step ?: LinkStep.Network, bedrock))
    }
    FadingText(title) { Headline(it) }
    ExtraLine(if (state.step == LinkStep.FindHost) findHostSummary(state) else null, live = true) { Note(it) }
}

@Composable
private fun HostedPanel(state: LinkState, onCopy: (String) -> Unit, onShare: () -> Unit) {
    val code = state.code?.code.orEmpty()
    Text(text = stringResource(R.string.room_code_label), fontSize = 13.sp, color = CampInkSoft)
    Spacer(Modifier.height(2.dp))
    Text(text = code, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = CampInk)
    Spacer(Modifier.height(12.dp))
    Row {
        TextButton(
            text = stringResource(R.string.room_copy_code),
            onClick = { onCopy(code) },
            modifier = Modifier.weight(1.5f),
            containerColor = Color.White,
            contentColor = Color(0xFF3B2A9B),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        )
        Spacer(Modifier.width(10.dp))
        TextButton(
            text = stringResource(R.string.room_share_code),
            onClick = onShare,
            modifier = Modifier.weight(1f),
            containerColor = Color.White.copy(alpha = 0.22f),
            contentColor = CampInk,
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        )
    }
    Spacer(Modifier.height(12.dp))
    val ink = animatedColor(if (state.waitingForWorld) Color(0xFFFFD98A) else CampInkSoft).value
    FadingText(
        when {
            state.waitingForWorld -> stringResource(R.string.room_world_silent)
            state.world?.version?.isEmpty() == true -> stringResource(R.string.room_host_hint_bedrock_same)
            state.world != null -> stringResource(R.string.room_host_hint_bedrock, state.world?.version.orEmpty())
            else -> stringResource(R.string.room_host_hint)
        },
    ) { Text(text = it, fontSize = 13.sp, color = ink) }
}

@Composable
private fun JoinedPanel(state: LinkState, onCopy: (String) -> Unit) {
    val host = state.players.firstOrNull { it.kind == PlayerKind.Host }
    val code = state.code?.code.orEmpty()
    FadingText(state.room?.name?.ifBlank { null } ?: host?.name ?: code) { Headline(it) }
    Text(
        text = code,
        fontSize = 14.sp,
        color = CampInkSoft,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = code.isNotEmpty(), onClickLabel = stringResource(R.string.room_copy_code)) { onCopy(code) }
            .padding(vertical = 4.dp),
    )
    ExtraLine(state.room?.notice?.takeIf { it.isNotBlank() }) { Text(text = it, fontSize = 14.sp, color = CampInk) }
}

@Composable
private fun FailedPanel(state: LinkState) {
    val (title, advice) = errorTexts(state.error ?: LinkError.Unexpected, state.errorDetail)
    Text(text = stringResource(R.string.room_failed), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFFFFB3A6))
    Spacer(Modifier.height(2.dp))
    Headline(title)
    if (advice != null) Note(advice)
}

@Composable
private fun Headline(text: String) = Text(text = text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = CampInk)

@Composable
private fun Note(text: String) = Text(text = text, fontSize = 14.sp, color = CampInkSoft)

/** A line that grows in, fades to its next text and collapses; [live] text changes without a fade. */
@Composable
private fun ExtraLine(text: String?, live: Boolean = false, content: @Composable (String) -> Unit) {
    val line = rememberLastNonNull(text).orEmpty()
    Reveal(text != null) {
        FadingText(if (live) "" else line, Modifier.padding(top = 4.dp)) { kept -> content(if (live) line else kept) }
    }
}

/** Name of a step on the way into a room. */
internal fun stepLabel(step: LinkStep, bedrock: Boolean): Int = when (step) {
    LinkStep.World -> if (bedrock) R.string.room_step_world_bedrock else R.string.room_step_world
    LinkStep.Network -> R.string.room_step_network
    LinkStep.FindHost -> R.string.room_step_find_host
    LinkStep.Enter -> R.string.room_step_enter
}

@Composable
private fun findHostSummary(state: LinkState): String {
    val seconds = stringResource(R.string.room_searching, (state.searchMillis / 1000).toInt())
    return if (state.connectedNodes >= 0) seconds + " · " + stringResource(R.string.room_nodes, state.connectedNodes) else seconds
}
