package top.mccampfire.app.ui.camp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import kotlin.math.min
import kotlin.math.sin

private const val Turf = 0x74D14C
private const val TurfSide = 0x5DB63E
private const val Soil = 0xA9714A
private const val Log = 0x7A5138
private const val Coal = 0x4A4144
private const val Pebble = 0x9AA1B2
private const val Smoke = 0x9AA3B5
private const val Puffs = 6

/** How long the smoke rises after the picture appears or a retry, in seconds. */
private const val SmokeSeconds = 9f

/**
 * Page state for content that could not be loaded: a campfire that has gone out, a title, a text and a
 * button that tries again.
 */
@Composable
internal fun CampOut(title: String, text: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    var tries by remember { mutableIntStateOf(0) }
    Column(
        modifier = modifier.fillMaxWidth().padding(start = 36.dp, end = 36.dp, top = 56.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ColdFire(tries, Modifier.size(width = 176.dp, height = 148.dp))
        Spacer(Modifier.height(18.dp))
        Text(text = title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = ZeroTheme.colors.content, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text = text, fontSize = 15.sp, lineHeight = 22.sp, color = ZeroTheme.colors.contentMuted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        TextButton(
            text = stringResource(R.string.lobby_retry),
            onClick = {
                tries++
                onRetry()
            },
            variant = ButtonVariant.Primary,
            minWidth = 136.dp,
        )
    }
}

/** Burnt logs on a block of grass; smoke rises for a while each time [round] changes. */
@Composable
private fun ColdFire(round: Int, modifier: Modifier) {
    val still = LocalReducedMotion.current
    val pen = remember { IsoPen() }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(round, still) {
        time = 0f
        if (still) return@LaunchedEffect
        val from = withFrameNanos { it }
        while (time < SmokeSeconds) time = withFrameNanos { (it - from) / 1e9f }
        time = SmokeSeconds
    }
    Canvas(modifier) {
        drawIntoCanvas {
            pen.canvas = it.nativeCanvas
            pen.unit = size.width / 4.4f
            pen.originX = size.width / 2
            pen.originY = size.height * 0.6f
            pen.ground()
            pen.logs()
            if (time > 0f) pen.smoke(time, density)
        }
    }
}

private fun IsoPen.ground() {
    box(-1f, -1f, -0.62f, 2f, 2f, 0.62f, Soil, Turf)
    left(1f, -1f, 1f, -0.2f, 0f, TurfSide)
    right(1f, -1f, 1f, -0.2f, 0f, TurfSide)
    for (step in 0..3) {
        val at = -1f + step * 0.5f
        val drop = if (step % 2 == 0) -0.34f else -0.27f
        left(1f, at, at + 0.25f, drop, -0.2f, TurfSide)
        right(1f, at + 0.25f, at + 0.5f, drop, -0.2f, TurfSide)
    }
    top(-0.62f, -0.62f, 0.62f, 0.62f, 0.002f, 0x64BF40)
    box(-0.86f, 0.5f, 0f, 0.24f, 0.24f, 0.16f, Pebble, 0xB9C0CE)
    box(0.56f, -0.84f, 0f, 0.26f, 0.22f, 0.13f, Pebble, 0xB9C0CE)
}

private fun IsoPen.logs() {
    top(-0.44f, -0.44f, 0.44f, 0.44f, 0.004f, 0x3A3336)
    box(-0.56f, -0.46f, 0f, 1.12f, 0.24f, 0.22f, Log)
    box(-0.56f, 0.22f, 0f, 1.12f, 0.24f, 0.22f, Log)
    right(0.56f, -0.4f, -0.28f, 0.06f, 0.16f, 0xC79A6B)
    right(0.56f, 0.28f, 0.4f, 0.06f, 0.16f, 0xC79A6B)
    box(-0.46f, -0.56f, 0.22f, 0.24f, 1.12f, 0.22f, Coal, 0x5D5256)
    box(0.22f, -0.56f, 0.22f, 0.24f, 1.12f, 0.22f, Coal, 0x5D5256)
    left(0.56f, -0.4f, -0.28f, 0.28f, 0.38f, 0x7A6C6C)
    left(0.56f, 0.28f, 0.4f, 0.28f, 0.38f, 0x7A6C6C)
}

/** Square puffs that grow and fade as they rise. */
private fun IsoPen.smoke(time: Float, density: Float) {
    val fading = min(1f, time * 1.5f) * min(1f, (SmokeSeconds - time) / 2f)
    val x = sx(0f, 0f)
    val y = sy(0f, 0f, 0.55f)
    for (index in 0 until Puffs) {
        val life = (time * 0.22f + index / Puffs.toFloat()) % 1f
        speck(
            px = x + sin(time * 0.8f + index * 1.9f) * unit * 0.24f * life + unit * life * 0.36f,
            py = y - unit * 1.5f * life,
            size = density * (4f + 10f * life),
            color = Smoke,
            strength = (1f - life) * min(1f, life * 6f) * 0.55f * fading,
        )
    }
}
