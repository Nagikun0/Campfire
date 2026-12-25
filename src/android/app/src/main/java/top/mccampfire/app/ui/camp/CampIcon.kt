package top.mccampfire.app.ui.camp

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zeroui.kit.theme.ZeroTheme

private const val Wood = 0xC08A52
private const val DarkWood = 0x8A5A38
private const val Iron = 0x9AA3B5
private const val Gold = 0xFFC640
private const val Paper = 0xF6F1E4
private const val Ink = 0x6B6F80

/**
 * Small object built from blocks, for the start of a list row.
 *
 * @param reach Half of the longer side, in half block widths.
 * @param middle Height of the object's middle in blocks.
 */
internal enum class CampIcon(private val reach: Float, private val middle: Float, private val model: IsoPen.() -> Unit) {
    World(1.12f, 0.5f, {
        box(-0.5f, -0.5f, 0f, 1f, 1f, 1f, 0xA9714A, 0x74D14C)
        left(0.5f, -0.5f, 0.5f, 0.7f, 1f, 0x5DB63E)
        left(0.5f, -0.25f, 0f, 0.55f, 0.7f, 0x5DB63E)
        right(0.5f, -0.5f, 0.5f, 0.7f, 1f, 0x5DB63E)
        right(0.5f, 0f, 0.25f, 0.55f, 0.7f, 0x5DB63E)
        left(0.5f, 0.1f, 0.3f, 0.2f, 0.38f, 0x8F5D3B)
        right(0.5f, -0.3f, -0.1f, 0.24f, 0.42f, 0x8F5D3B)
        top(-0.25f, -0.2f, 0f, 0.05f, 1.001f, 0x8FE066)
        top(0.15f, 0.1f, 0.35f, 0.3f, 1.001f, 0x64BF40)
    }),
    Beacon(1.04f, 0.43f, {
        box(-0.5f, -0.5f, 0f, 1f, 1f, 0.22f, 0x59627E, 0x7480A0)
        box(-0.4f, -0.4f, 0.22f, 0.8f, 0.8f, 0.72f, 0x46CDEE, 0xC9F8FF)
        left(0.4f, -0.2f, 0.2f, 0.36f, 0.78f, 0xE4FCFF, Glow)
        right(0.4f, -0.2f, 0.2f, 0.36f, 0.78f, 0xB9F1FC, Glow)
        top(-0.18f, -0.18f, 0.18f, 0.18f, 0.941f, 0xFFFFFF)
    }),
    Friends(1.4f, 0.37f, {
        head(0.3f, -0.42f, 0f, 1.3f, Looks[1], Facing.Left)
        head(-0.36f, 0.34f, 0f, 1.3f, Looks[3], Facing.Right)
    }),
    Sign(0.9f, 0.67f, {
        box(-0.07f, -0.07f, 0f, 0.14f, 0.14f, 0.5f, DarkWood)
        box(-0.56f, -0.08f, 0.42f, 1.12f, 0.16f, 0.72f, Wood)
        left(0.08f, -0.4f, 0.36f, 0.86f, 0.96f, 0x5E3B22)
        left(0.08f, -0.4f, 0.12f, 0.66f, 0.76f, 0x5E3B22)
    }),
    Machine(1.12f, 0.5f, {
        box(-0.5f, -0.5f, 0f, 1f, 1f, 1f, 0x7B6BE8, 0x9A8CF5)
        left(0.5f, -0.34f, 0.34f, 0.56f, 0.8f, 0x2B2A4A)
        left(0.5f, -0.34f, 0.34f, 0.2f, 0.44f, 0x2B2A4A)
        left(0.5f, -0.26f, -0.12f, 0.62f, 0.74f, 0x9CFFB6)
        left(0.5f, -0.04f, 0.1f, 0.62f, 0.74f, 0xFFE28A)
        left(0.5f, -0.26f, -0.12f, 0.26f, 0.38f, 0x9CFFB6)
        right(0.5f, -0.3f, 0.3f, 0.3f, 0.7f, 0x5747B8)
    }),
    Map(1.21f, 0.28f, {
        box(-0.6f, -0.6f, 0f, 1.2f, 1.2f, 0.1f, 0xE6D8B8, 0xFBF3DF)
        top(-0.5f, -0.5f, 0.1f, 0f, 0.101f, 0x7ED05C)
        top(-0.1f, -0.1f, 0.5f, 0.35f, 0.101f, 0x7ED05C)
        top(-0.5f, 0.12f, -0.2f, 0.5f, 0.101f, 0x59B9F0)
        box(-0.09f, -0.09f, 0.1f, 0.18f, 0.18f, 0.3f, 0xB93434)
        box(-0.24f, -0.24f, 0.4f, 0.48f, 0.48f, 0.46f, 0xF24C4C, 0xFF7B70)
    }),
    Door(1.16f, 0.72f, {
        box(-0.44f, -0.09f, 0f, 0.88f, 0.18f, 1.45f, Wood)
        left(0.09f, -0.32f, -0.06f, 0.92f, 1.28f, 0xCDEBFA, Glow)
        left(0.09f, 0.06f, 0.32f, 0.92f, 1.28f, 0xCDEBFA, Glow)
        left(0.09f, -0.32f, -0.06f, 0.16f, 0.72f, DarkWood)
        left(0.09f, 0.06f, 0.32f, 0.16f, 0.72f, DarkWood)
        left(0.09f, 0.28f, 0.38f, 0.74f, 0.86f, 0xFFD24D)
    }),
    Exit(1.16f, 0.72f, {
        box(-0.44f, -0.09f, 0f, 0.88f, 0.18f, 1.45f, 0xD8483E)
        left(0.09f, -0.32f, 0.32f, 0.86f, 1.28f, 0xA92D2B)
        left(0.09f, -0.32f, 0.32f, 0.16f, 0.66f, 0xA92D2B)
        left(0.09f, 0.26f, 0.37f, 0.7f, 0.82f, 0xFFD24D)
    }),
    Link(1.28f, 0.31f, {
        box(-0.29f, -0.98f, 0f, 0.58f, 0.58f, 0.62f, 0x3E8BFF, 0x70ABFF)
        box(-0.13f, -0.4f, 0.2f, 0.26f, 0.8f, 0.22f, 0xE1E6F0, 0xFFFFFF)
        box(-0.29f, 0.4f, 0f, 0.58f, 0.58f, 0.62f, 0xFF9A3C, 0xFFBD75)
    }),
    Tower(1.01f, 0.52f, {
        box(-0.36f, -0.36f, 0f, 0.72f, 0.72f, 0.2f, 0x6D7690, 0x8A94AF)
        box(-0.09f, -0.09f, 0.2f, 0.18f, 0.18f, 0.72f, Iron)
        box(-0.4f, -0.06f, 0.46f, 0.8f, 0.12f, 0.12f, Iron, 0xC2CAD9)
        box(-0.26f, -0.06f, 0.7f, 0.52f, 0.12f, 0.12f, Iron, 0xC2CAD9)
        box(-0.15f, -0.15f, 0.92f, 0.3f, 0.3f, 0.3f, 0xF24C4C, 0xFF8478)
    }),
    Bench(1.12f, 0.5f, {
        box(-0.5f, -0.5f, 0f, 1f, 1f, 1f, Wood, 0xE0B073)
        left(0.5f, -0.5f, 0.5f, 0.78f, 1f, DarkWood)
        right(0.5f, -0.5f, 0.5f, 0.78f, 1f, DarkWood)
        left(0.5f, -0.28f, -0.16f, 0.14f, 0.62f, 0x5E3B22)
        left(0.5f, -0.38f, -0.06f, 0.5f, 0.66f, 0xD8DEE8)
        left(0.5f, 0.14f, 0.28f, 0.14f, 0.66f, 0xD8DEE8)
        right(0.5f, -0.2f, 0.2f, 0.2f, 0.6f, DarkWood)
        top(-0.32f, -0.32f, 0.32f, 0.32f, 1.001f, 0xB07B45)
        top(-0.26f, -0.26f, -0.03f, -0.03f, 1.002f, 0xEBC48C)
        top(0.03f, -0.26f, 0.26f, -0.03f, 1.002f, 0xEBC48C)
        top(-0.26f, 0.03f, -0.03f, 0.26f, 1.002f, 0xEBC48C)
        top(0.03f, 0.03f, 0.26f, 0.26f, 1.002f, 0xEBC48C)
    }),
    Flag(0.97f, 0.73f, {
        box(-0.47f, -0.21f, 0f, 0.4f, 0.4f, 0.14f, 0x6D7690, 0x8A94AF)
        box(-0.34f, -0.08f, 0.14f, 0.14f, 0.14f, 1.2f, DarkWood)
        box(-0.2f, -0.05f, 0.62f, 0.9f, 0.08f, 0.66f, 0x18B8A8, 0x5BDCCF)
        left(0.03f, -0.2f, 0.7f, 0.85f, 1.05f, 0xF4FFFD, 0.95f)
    }),
    Key(1.26f, 0.8f, {
        box(-0.13f, -0.1f, 0f, 0.26f, 0.2f, 0.8f, Gold)
        box(0.13f, -0.1f, 0f, 0.3f, 0.2f, 0.2f, Gold, 0xFFE58F)
        box(0.13f, -0.1f, 0.36f, 0.22f, 0.2f, 0.2f, Gold, 0xFFE58F)
        box(-0.43f, -0.1f, 0.8f, 0.26f, 0.2f, 0.8f, Gold, 0xFFE58F)
        box(-0.17f, -0.1f, 0.8f, 0.34f, 0.2f, 0.24f, Gold, 0xFFE58F)
        box(-0.17f, -0.1f, 1.36f, 0.34f, 0.2f, 0.24f, Gold, 0xFFE58F)
        box(0.17f, -0.1f, 0.8f, 0.26f, 0.2f, 0.8f, Gold, 0xFFE58F)
    }),
    Speaker(1.12f, 0.5f, {
        box(-0.5f, -0.5f, 0f, 1f, 1f, 1f, 0x9B4B5E, 0xB9647A)
        left(0.5f, -0.34f, 0.34f, 0.16f, 0.84f, 0x4E2433)
        left(0.5f, -0.2f, 0.2f, 0.3f, 0.7f, 0xE8A6B6)
        left(0.5f, -0.08f, 0.08f, 0.42f, 0.58f, 0x4E2433)
        right(0.5f, -0.34f, 0.34f, 0.16f, 0.84f, 0x4E2433)
        right(0.5f, -0.2f, 0.2f, 0.3f, 0.7f, 0xE8A6B6)
        right(0.5f, -0.08f, 0.08f, 0.42f, 0.58f, 0x4E2433)
    }),
    Lantern(0.9f, 0.42f, {
        box(-0.38f, -0.38f, 0f, 0.76f, 0.76f, 0.12f, 0x4C5468)
        box(-0.3f, -0.3f, 0.12f, 0.6f, 0.6f, 0.6f, 0xFFB52E, 0xFFE08A)
        left(0.3f, -0.15f, 0.15f, 0.24f, 0.6f, 0xFFF3C2, Glow)
        right(0.3f, -0.15f, 0.15f, 0.24f, 0.6f, 0xFFE59A, Glow)
        box(-0.38f, -0.38f, 0.72f, 0.76f, 0.76f, 0.12f, 0x4C5468, 0x69738C)
        box(-0.11f, -0.11f, 0.84f, 0.22f, 0.22f, 0.16f, 0x4C5468, 0x69738C)
    }),
    Book(0.99f, 0.23f, {
        box(-0.42f, -0.56f, 0f, 0.84f, 1.12f, 0.1f, 0x8E3B8C)
        box(-0.42f, -0.52f, 0.1f, 0.8f, 1.04f, 0.26f, Paper)
        box(-0.42f, -0.56f, 0.36f, 0.84f, 1.12f, 0.1f, 0x9E459B, 0xC063BC)
        top(-0.24f, -0.34f, 0.2f, 0.04f, 0.461f, 0xF6D66B)
    }),
    Note(0.95f, 0.56f, {
        box(-0.44f, -0.06f, 0f, 0.88f, 0.12f, 1.12f, 0xB07B45)
        left(0.06f, -0.34f, 0.34f, 0.12f, 1f, 0xFFF9EC, 0.97f)
        left(0.06f, -0.22f, 0.22f, 0.74f, 0.83f, Ink)
        left(0.06f, -0.22f, 0.22f, 0.53f, 0.62f, Ink)
        left(0.06f, -0.22f, 0.04f, 0.32f, 0.41f, Ink)
        box(-0.17f, 0.06f, 0.96f, 0.34f, 0.06f, 0.2f, 0xC9D0DC, 0xE8EDF5)
    });

    /** Draws the object into a square of [size] pixels; [faded] turns it into a pale shape. */
    fun draw(pen: IsoPen, size: Float, faded: Float) {
        pen.unit = size / 2 / reach
        pen.originX = size / 2
        pen.originY = size / 2 + middle * pen.unit * Rise
        pen.haze = faded * 0.86f
        pen.alpha = 1f - faded * 0.35f
        pen.model()
    }
}

/** Shows [icon]; while [lit] is false only its pale shape is there. */
@Composable
internal fun CampIconSlot(icon: CampIcon, modifier: Modifier = Modifier, lit: Boolean = true, size: Dp = 38.dp) {
    val pen = remember { IsoPen() }
    val veil = ZeroTheme.colors.outline.toArgb()
    val faded by animateFloatAsState(if (lit) 0f else 1f, tween(420), label = "icon")
    Canvas(modifier.padding(end = 10.dp).size(size)) {
        drawIntoCanvas {
            pen.canvas = it.nativeCanvas
            pen.veil = veil
            icon.draw(pen, this.size.width, faded)
        }
    }
}
