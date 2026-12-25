package top.mccampfire.app.ui.camp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Face of the figure with outfit [look] in the camp. */
@Composable
internal fun PlayerFace(look: Int, modifier: Modifier = Modifier) {
    val outfit = Looks[look % Looks.size]
    Canvas(modifier.size(32.dp).clip(RoundedCornerShape(6.dp))) {
        val cell = size.width / 8
        fun block(x: Int, y: Int, width: Int, height: Int, color: Int) =
            drawRect(Color(argb(color, 1f)), Offset(x * cell, y * cell), Size(width * cell + 0.5f, height * cell + 0.5f))
        block(0, 0, 8, 8, outfit.skin)
        block(0, 0, 8, 2, outfit.hair)
        block(0, 2, 1, 2, outfit.hair)
        block(7, 2, 1, 2, outfit.hair)
        block(1, 4, 1, 1, 0xFFFFFF)
        block(2, 4, 1, 1, 0x2B2140)
        block(5, 4, 1, 1, 0x2B2140)
        block(6, 4, 1, 1, 0xFFFFFF)
        block(3, 6, 2, 1, mix(outfit.skin, 0.78f))
    }
}
