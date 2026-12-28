package top.mccampfire.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.LocalSettingIconStyle
import com.zeroui.kit.components.PreferenceIcon
import com.zeroui.kit.components.SettingIcon
import com.zeroui.kit.components.SettingIconStyle
import com.zeroui.kit.components.SettingIcons
import com.zeroui.kit.theme.isMaterial
import kotlin.math.roundToInt
import top.mccampfire.app.R
import top.mccampfire.app.feature.settings.LocalAppController

/** Width of a flat item texture. */
private const val FlatSize = 16

/** The Minecraft item of each settings icon. */
private val Items: Map<SettingIcon, Int> by lazy {
    mapOf(
        SettingIcons.theme to R.drawable.item_painting,
        SettingIcons.translate to R.drawable.item_globe,
        SettingIcons.tune to R.drawable.item_comparator,
        SettingIcons.appLog to R.drawable.item_written_book,
        SettingIcons.autoUpdate to R.drawable.item_clock,
        SettingIcons.listDensity to R.drawable.item_ladder,
        SettingIcons.reset to R.drawable.item_grindstone,
        SettingIcons.resetAppearance to R.drawable.item_water_bucket,
        SettingIcons.hideLauncher to R.drawable.item_invisibility,
        SettingIcons.about to R.drawable.item_knowledge_book,
        SettingIcons.checkUpdate to R.drawable.item_compass,
        SettingIcons.github to R.drawable.item_command_block,
        SettingIcons.licenses to R.drawable.item_bookshelf,
        SettingIcons.contributors to R.drawable.item_player_head,
        SettingIcons.share to R.drawable.item_firework,
        SettingIcons.importData to R.drawable.item_hopper,
        SettingIcons.homeBackground to R.drawable.item_map,
        SettingIcons.material to R.drawable.item_glass,
        SettingIcons.layers to R.drawable.item_glass_pane,
        SettingIcons.apps to R.drawable.item_shulker_box,
        SettingIcons.monet to R.drawable.item_magenta_dye,
        SettingIcons.keyColor to R.drawable.item_red_dye,
        SettingIcons.paletteStyle to R.drawable.item_yellow_dye,
        SettingIcons.colorSpec to R.drawable.item_blue_dye,
        SettingIcons.pureBlack to R.drawable.item_coal,
        SettingIcons.uiStyle to R.drawable.item_crafting_table,
        SettingIcons.iconStyle to R.drawable.item_item_frame,
        SettingIcons.smoothCorners to R.drawable.item_snowball,
        SettingIcons.topBar to R.drawable.item_oak_slab,
        SettingIcons.elasticScroll to R.drawable.item_slime_block,
        SettingIcons.dialogPosition to R.drawable.item_hanging_sign,
        SettingIcons.homeTitle to R.drawable.item_name_tag,
        SettingIcons.navTabs to R.drawable.item_bundle,
        SettingIcons.navLabels to R.drawable.item_oak_sign,
        SettingIcons.wideNav to R.drawable.item_rail,
        SettingIcons.reduceMotion to R.drawable.item_feather,
        SettingIcons.pageTransition to R.drawable.item_ender_pearl,
        SettingIcons.predictiveBack to R.drawable.item_recovery_compass,
        SettingIcons.haptics to R.drawable.item_sculk_sensor,
        SettingIcons.refreshRate to R.drawable.item_sugar,
        SettingIcons.uiScale to R.drawable.item_red_mushroom,
    )
}

/** Icon of a row: a settings [icon] with the Minecraft [item] that can take its place. */
internal class ItemRowIcon(val icon: SettingIcon, @param:DrawableRes val item: Int)

/** Shows [icon] or its Minecraft item, as chosen in the theme settings. */
@Composable
internal fun ItemIcon(icon: SettingIcon) = IconOrItem(icon, Items[icon], 0.dp)

/**
 * Shows the icon or the item of [row], as chosen in the theme settings.
 *
 * @param inset Space between the edge of the settings icon and its drawing.
 */
@Composable
internal fun ItemIcon(row: ItemRowIcon, inset: Dp = 0.dp) = IconOrItem(row.icon, row.item, inset)

@Composable
private fun IconOrItem(icon: SettingIcon, item: Int?, inset: Dp) {
    if (item == null || !LocalAppController.current.showsItemIcons) {
        val colorful = LocalSettingIconStyle.current == SettingIconStyle.Colorful
        Box(Modifier.offset(x = if (colorful) 0.dp else -inset)) { PreferenceIcon(icon) }
        return
    }
    PixelImage(ImageBitmap.imageResource(item), 24.dp, Modifier.padding(end = if (isMaterial()) 0.dp else 6.dp))
}

/** Draws a game texture in a square of [size]. */
@Composable
internal fun PixelImage(image: ImageBitmap, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val flat = image.width == FlatSize
        // A flat texture pixel covers a whole number of screen pixels.
        val side = if (flat) (this.size.width / FlatSize).roundToInt().coerceAtLeast(1) * FlatSize else this.size.width.roundToInt()
        val start = ((this.size.width - side) / 2).roundToInt()
        drawImage(
            image = image,
            dstOffset = IntOffset(start, start),
            dstSize = IntSize(side, side),
            filterQuality = if (flat) FilterQuality.None else FilterQuality.Medium,
        )
    }
}
