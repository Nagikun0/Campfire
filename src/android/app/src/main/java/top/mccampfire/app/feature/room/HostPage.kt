package top.mccampfire.app.feature.room

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.TabRow
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.link.LocalNetwork
import top.mccampfire.app.ui.StatusRow
import top.mccampfire.app.ui.camp.Call
import top.mccampfire.app.ui.camp.CampCard
import top.mccampfire.app.ui.camp.CampIcon
import top.mccampfire.app.ui.camp.CampIconSlot
import top.mccampfire.app.ui.camp.CampState
import top.mccampfire.app.ui.camp.Fire
import top.mccampfire.app.ui.camp.Person
import top.mccampfire.app.ui.camp.Plot
import top.mccampfire.app.ui.camp.Sky
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.motion.FadingBanner
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.core.link.GameEdition

/**
 * Page that starts a room for the chosen edition. [onHost] gets the typed port of a Java Edition world, or null to
 * wait for the one announced on this device; [onHostBedrock] waits for a Bedrock Edition world.
 */
@Composable
fun HostPage(pad: PaddingValues, onHost: (Int?) -> Unit, onHostBedrock: () -> Unit) {
    var edition by rememberSaveable { mutableStateOf(GameEdition.Java) }
    var manual by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onHost(null) }
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(pad)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TabRow(
            tabs = listOf(stringResource(R.string.link_edition_java), stringResource(R.string.link_edition_bedrock)),
            selectedTabIndex = edition.ordinal,
            onTabSelected = { edition = GameEdition.entries[it] },
        )
        HostStory(edition)
        TextButton(
            text = stringResource(R.string.host_start),
            onClick = {
                when {
                    edition == GameEdition.Bedrock -> onHostBedrock()
                    LocalNetwork.isGranted(context) -> onHost(null)
                    else -> permission.launch(LocalNetwork.Permission)
                }
            },
            variant = ButtonVariant.Primary,
            modifier = Modifier.fillMaxWidth(),
        )
        Reveal(edition == GameEdition.Java) {
            ListCard {
                ArrowPreference(
                    title = stringResource(R.string.host_manual),
                    summary = stringResource(R.string.host_manual_sub),
                    startAction = { CampIconSlot(CampIcon.Sign) },
                    onClick = { manual = true },
                )
            }
        }
        Text(
            text = stringResource(R.string.host_edition_note),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            fontSize = 13.sp,
            color = ZeroTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
        )
    }

    if (manual) {
        PortDialog(onDismiss = { manual = false }, onConfirm = onHost)
    }
}

/** A scene of the demonstration with the row that explains it. */
private class HostStep(
    val title: Int,
    val summary: Int,
    val icon: CampIcon,
    val plot: Plot,
    val seconds: Float,
)

private fun hostSteps(edition: GameEdition): List<HostStep> {
    val bedrock = edition == GameEdition.Bedrock
    val visitors = listOf(Person("alex", 1), Person("sun", 3), Person("mint", 6), Person("rose", 5))
    return listOf(
        HostStep(
            title = if (bedrock) R.string.host_step_world_bedrock else R.string.host_step_world,
            summary = if (bedrock) R.string.host_step_world_bedrock_sub else R.string.host_step_world_sub,
            icon = CampIcon.World,
            plot = Plot(Sky.Day, listOf(You), rebuild = true),
            seconds = 3.6f,
        ),
        HostStep(
            title = if (bedrock) R.string.host_step_open_bedrock else R.string.host_step_open,
            summary = if (bedrock) R.string.host_step_open_bedrock_sub else R.string.host_step_open_sub,
            icon = CampIcon.Beacon,
            plot = Plot(Sky.Day, listOf(You), call = Call.Camp, beacon = true),
            seconds = 4.6f,
        ),
        HostStep(
            title = R.string.host_step_friends,
            summary = R.string.host_step_friends_sub,
            icon = CampIcon.Friends,
            plot = Plot(Sky.Night, listOf(You) + visitors, Fire.Lit),
            seconds = 6.4f,
        ),
    )
}

/** Shows how to share a world, scene by scene; a tap on a row goes to its scene. */
@Composable
private fun HostStory(edition: GameEdition) {
    val steps = remember(edition) { hostSteps(edition) }
    var current by remember(edition) { mutableIntStateOf(0) }
    val camp = remember { CampState() }
    val progress = remember { Animatable(0f) }
    val still = LocalReducedMotion.current
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(edition, turn, still) {
        if (still) return@LaunchedEffect
        while (true) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween((steps[current].seconds * 1000).toInt(), easing = LinearEasing))
            current = (current + 1) % steps.size
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CampCard(
            plot = steps[current].plot,
            state = camp,
            overlay = {
                StoryBars(steps.size, current, { if (still) 1f else progress.value }, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp))
            },
        )
        ListCard {
            steps.forEachIndexed { index, step ->
                val active = index == current
                val tint by animateColorAsState(ZeroTheme.colors.accent.copy(alpha = if (active) 0.08f else 0f), tween(320), label = "step")
                StatusRow(
                    title = stringResource(step.title),
                    summary = stringResource(step.summary),
                    modifier = Modifier.drawBehind { drawRect(tint) },
                    startAction = { CampIconSlot(step.icon, Modifier.popping(active)) },
                    onClick = {
                        current = index
                        turn++
                    },
                )
            }
        }
    }
}

/** Marks for the scenes of a story; the one of the current scene fills up. */
@Composable
private fun StoryBars(count: Int, current: Int, progress: () -> Float, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { index ->
            val width by animateDpAsState(if (index == current) 30.dp else 6.dp, tween(320), label = "bar")
            Box(
                Modifier
                    .size(width, 6.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.42f))
                    .drawBehind { if (index == current) drawRect(Color.White, size = Size(size.width * progress(), size.height)) },
            )
        }
    }
}

@Composable
private fun PortDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val port = text.toIntOrNull()?.takeIf { it in 1..65535 }
    ManagedDialog(onDismiss = onDismiss, title = stringResource(R.string.host_manual)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            InputField(
                value = text,
                onValueChange = { value -> if (value.length <= 5 && value.all(Char::isDigit)) text = value },
                label = stringResource(R.string.host_port_hint),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            FadingBanner(
                text = stringResource(if (text.isNotEmpty() && port == null) R.string.host_port_invalid else R.string.host_manual_sub),
                compact = true,
                danger = text.isNotEmpty() && port == null,
            )
            Spacer(Modifier.height(16.dp))
            DialogButtons(
                confirmText = stringResource(R.string.host_start),
                confirmEnabled = port != null,
                onConfirm = { close { port?.let(onConfirm); onDismiss() } },
                onCancel = { close(onDismiss) },
            )
        }
    }
}
