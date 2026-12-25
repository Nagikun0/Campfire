package top.mccampfire.app.ui.glass

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.zeroui.kit.glass.LocalPageBackground
import com.zeroui.kit.glass.drawPageBackground
import com.zeroui.kit.glass.isLiquidEnabled
import com.zeroui.kit.theme.ZeroTheme

/** True when pages use the Liquid Glass layout. */
@Composable
fun isGlassStyle(): Boolean = isLiquidEnabled()

/** True when lists have rows with separators; pages with a background image keep their cards. */
@Composable
fun isPlainStyle(): Boolean = isLiquidEnabled() && LocalPageBackground.current == null

/**
 * Colors of the Liquid Glass layout.
 *
 * @property plain Background of a page with plain rows.
 * @property separator Line between plain rows.
 * @property control Tint of buttons and the tab bar.
 * @property rim Edge of buttons and the tab bar.
 * @property pill Fill of the selected tab.
 */
@Immutable
class GlassColors(
    val plain: Color,
    val separator: Color,
    val control: Color,
    val rim: Color,
    val pill: Color,
    val dark: Boolean,
)

@Composable
fun glassColors(): GlassColors {
    val colors = ZeroTheme.colors
    val dark = ZeroTheme.isDark
    return remember(colors, dark) {
        if (dark) {
            GlassColors(
                plain = colors.page,
                separator = colors.content.copy(alpha = 0.15f),
                control = lerp(colors.card, Color.White, 0.1f).copy(alpha = 0.72f),
                rim = Color.White.copy(alpha = 0.16f),
                pill = Color.Black.copy(alpha = 0.34f),
                dark = true,
            )
        } else {
            GlassColors(
                plain = colors.card,
                separator = colors.content.copy(alpha = 0.13f),
                control = colors.card.copy(alpha = 0.78f),
                rim = Color.Black.copy(alpha = 0.13f),
                pill = Color.Black.copy(alpha = 0.09f),
                dark = false,
            )
        }
    }
}

/** Recording of a page with the background [base], sampled by the glass above it. */
@Composable
fun rememberPageBackdrop(base: Color): LayerBackdrop {
    val page = LocalPageBackground.current
    val draw: ContentDrawScope.() -> Unit = remember(base, page) {
        {
            drawRect(base)
            page?.let { drawPageBackground(it, base) }
            drawContent()
        }
    }
    return rememberLayerBackdrop(onDraw = draw)
}

internal val GlassRim = 0.6.dp
private val SoftShadow = Shadow(radius = 14.dp, color = Color.Black.copy(alpha = 0.07f))

/** Glass surface with a thin edge over [backdrop]. */
internal fun Modifier.glassSurface(
    backdrop: Backdrop,
    shape: Shape,
    colors: GlassColors,
    intensity: Float,
    blurRadius: Dp = 14.dp,
    depth: Dp = 12.dp,
): Modifier = border(GlassRim, colors.rim, shape).drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = {
        vibrancy()
        blur(blurRadius.toPx() * intensity)
        lens(depth.toPx() * intensity, depth.toPx() * 1.6f * intensity)
    },
    highlight = { Highlight.Default.copy(alpha = if (colors.dark) 0.5f else 1f) },
    shadow = if (colors.dark) null else ({ SoftShadow }),
    onDrawSurface = { drawRect(colors.control) },
)
