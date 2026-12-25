package top.mccampfire.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme

/** Red wavy lines under the [places] of a text; [layout] is its current layout. */
@Composable
internal fun Modifier.wavyUnderline(places: List<IntRange>, layout: () -> TextLayoutResult?): Modifier {
    val color = ZeroTheme.colors.danger
    val reduced = LocalReducedMotion.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(places.isEmpty()) {
        if (places.isEmpty()) shown.snapTo(0f) else if (reduced) shown.snapTo(1f) else shown.animateTo(1f, tween(240))
    }
    return if (places.isEmpty()) this else drawBehind { layout()?.let { drawWaves(it, places, color, shown.value) } }
}

private fun DrawScope.drawWaves(layout: TextLayoutResult, places: List<IntRange>, color: Color, alpha: Float) {
    val step = 2.dp.toPx()
    val path = Path()
    val length = layout.layoutInput.text.length
    places.forEach { place ->
        place.filter { it < length && layout.layoutInput.text[it] != '\n' }.groupBy(layout::getLineForOffset).forEach { (line, characters) ->
            val row = characters.map(layout::getBoundingBox).filter { it.width > 0 }.reduceOrNull { all, box ->
                Rect(minOf(all.left, box.left), all.top, maxOf(all.right, box.right), all.bottom)
            } ?: return@forEach
            val y = layout.getLineBaseline(line) + 4.5.dp.toPx()
            path.moveTo(row.left, y)
            var x = row.left
            var side = step
            while (x < row.right) {
                path.quadraticTo(x + step / 2, y + side, x + step, y)
                x += step
                side = -side
            }
        }
    }
    drawPath(path, color, alpha, Stroke(1.3.dp.toPx(), cap = StrokeCap.Round))
}
