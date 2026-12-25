package top.mccampfire.app.ui.glass

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangle
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.isHyperGlass
import com.zeroui.kit.glass.isLiquidEnabled
import com.zeroui.kit.glass.shaderUsable
import com.zeroui.kit.theme.LocalBlurEnabled
import com.zeroui.kit.theme.isMaterial
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop as BlurLayer
import top.yukonga.miuix.kmp.blur.layerBackdrop as blurLayer
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberBlurLayer
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.EdgeStrokes
import top.yukonga.miuix.kmp.material.GlassColorBlendMode
import top.yukonga.miuix.kmp.material.GlassColorLayer
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.edgeStroke

private val PanelInk = Color(0xFF120E30)
private val PanelShadow = Shadow(radius = 18.dp, color = PanelInk.copy(alpha = 0.22f))
private val PanelGlass = GlassMaterial(
    blurRadius = 14.dp,
    first = GlassColorLayer(PanelInk.copy(alpha = 0.24f), GlassColorBlendMode.SrcOver),
    second = GlassColorLayer(Color.White.copy(alpha = 0.2f), GlassColorBlendMode.SoftLight),
)
private val PanelFrost = BlurColors(blendColors = listOf(BlendColorEntry(PanelInk.copy(alpha = 0.22f))), saturation = 1.35f)

/** Recording of a colourful picture for the [scenePanel] on it; empty when the theme has no glass. */
@Stable
class SceneBackdrop internal constructor(
    internal val liquid: LayerBackdrop? = null,
    internal val blurred: BlurLayer? = null,
    internal val hyper: Boolean = false,
)

/** Recording in the glass that the theme uses. */
@Composable
fun rememberSceneBackdrop(): SceneBackdrop {
    val liquid = if (isLiquidEnabled()) rememberLayerBackdrop() else null
    val hyper = isHyperGlass()
    val blurs = liquid == null && (hyper || LocalBlurEnabled.current) && shaderUsable() && !isMaterial()
    val blurred = if (blurs) rememberBlurLayer() else null
    return remember(liquid, blurred, hyper) { SceneBackdrop(liquid, blurred, hyper) }
}

/** Records this picture into [backdrop]. */
fun Modifier.sceneSource(backdrop: SceneBackdrop): Modifier = when {
    backdrop.liquid != null -> layerBackdrop(backdrop.liquid)
    backdrop.blurred != null -> blurLayer(backdrop.blurred)
    else -> this
}

/** Surface for light text on the picture in [backdrop]: the glass that the theme uses or a dark fill. */
@Composable
fun Modifier.scenePanel(backdrop: SceneBackdrop, radius: Dp): Modifier {
    val shape = remember(radius) { RoundedRectangle(radius) }
    if (backdrop.liquid != null) {
        val intensity = LocalLiquidIntensity.current
        return drawBackdrop(
            backdrop = backdrop.liquid,
            shape = { shape },
            effects = {
                vibrancy()
                blur(3.dp.toPx() * intensity)
                lens(16.dp.toPx() * intensity, 20.dp.toPx() * intensity, chromaticAberration = true)
            },
            highlight = { Highlight.Default },
            shadow = { PanelShadow },
            onDrawSurface = { drawRect(PanelInk.copy(alpha = 0.28f)) },
        )
    }
    if (backdrop.blurred == null) return clip(shape).background(PanelInk.copy(alpha = 0.44f))
    if (backdrop.hyper) {
        val glass = remember(radius) { GlassShape(radius) }
        return glassPanel(
            backdrop = backdrop.blurred,
            shape = glass,
            material = PanelGlass,
            stroke = GlassEdgeStrokes.forTheme(true),
            shadow = null,
            shading = false,
        )
    }
    return textureBlur(backdrop.blurred, shape, blurRadius = 25f, colors = PanelFrost).edgeStroke(shape, EdgeStrokes.MiddleDark).clip(shape)
}
