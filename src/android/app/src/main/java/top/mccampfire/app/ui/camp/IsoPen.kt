package top.mccampfire.app.ui.camp

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt

/** Height of a cube edge on screen in halves of its width. */
internal const val Rise = 1.2247f

/** Shade of a face that glows. */
internal const val Glow = 1f

private const val LeftShade = 0.84f
private const val RightShade = 0.68f

/**
 * Draws boxes in an isometric view. One unit is the edge of a block: x runs to the lower right, y to the lower left
 * and z upwards.
 */
internal class IsoPen {
    lateinit var canvas: Canvas

    /** Half of the width of a block in pixels. */
    var unit = 1f

    /** Screen position of the world's origin. */
    var originX = 0f
    var originY = 0f

    var alpha = 1f

    /** Share of [veil] mixed into every colour. */
    var haze = 0f
    var veil = 0

    /** Share of the night tint mixed into every colour. */
    var night = 0f

    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 0.8f
    }

    fun sx(x: Float, y: Float) = originX + (x - y) * unit

    fun sy(x: Float, y: Float, z: Float) = originY + (x + y) * unit * 0.5f - z * unit * Rise

    /** Fills a shape given as x, y, z triples. */
    fun face(color: Int, vararg points: Float) {
        path.rewind()
        for (index in points.indices step 3) {
            val px = sx(points[index], points[index + 1])
            val py = sy(points[index], points[index + 1], points[index + 2])
            if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        paint.color = tone(color)
        canvas.drawPath(path, paint)
    }

    /** Face that looks up. */
    fun top(x0: Float, y0: Float, x1: Float, y1: Float, z: Float, color: Int) = face(color, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z)

    /** Face that looks to the lower left. */
    fun left(y: Float, x0: Float, x1: Float, z0: Float, z1: Float, color: Int, shade: Float = LeftShade) =
        face(mix(color, shade), x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1)

    /** Face that looks to the lower right. */
    fun right(x: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int, shade: Float = RightShade) =
        face(mix(color, shade), x, y0, z0, x, y1, z0, x, y1, z1, x, y0, z1)

    fun box(x: Float, y: Float, z: Float, width: Float, depth: Float, height: Float, color: Int, lid: Int = color) {
        left(y + depth, x, x + width, z, z + height, color)
        right(x + width, y, y + depth, z, z + height, color)
        top(x, y, x + width, y + depth, z + height, lid)
    }

    /** A flat square on the screen around a point. */
    fun speck(px: Float, py: Float, size: Float, color: Int, strength: Float) {
        paint.color = tone(color, strength)
        paint.style = Paint.Style.FILL
        canvas.drawRect(px - size / 2, py - size / 2, px + size / 2, py + size / 2, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
    }

    /** A circle that lies on the ground. */
    fun ring(x: Float, y: Float, z: Float, radius: Float, stroke: Float, color: Int, strength: Float) {
        val px = sx(x, y)
        val py = sy(x, y, z)
        paint.color = tone(color, strength)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        canvas.drawOval(px - radius * unit * 1.414f, py - radius * unit * 0.707f, px + radius * unit * 1.414f, py + radius * unit * 0.707f, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = 0.8f
    }

    /** A filled shadow on the ground. */
    fun shadow(x: Float, y: Float, radius: Float, strength: Float) {
        val px = sx(x, y)
        val py = sy(x, y, 0f)
        paint.color = argb(0x000000, alpha * strength)
        paint.style = Paint.Style.FILL
        canvas.drawOval(px - radius * unit * 1.414f, py - radius * unit * 0.707f, px + radius * unit * 1.414f, py + radius * unit * 0.707f, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
    }

    private fun tone(color: Int, strength: Float = 1f): Int {
        var value = color
        if (night > 0f) value = blend(value, NightTint, night)
        if (haze > 0f) value = blend(value, veil, haze)
        return argb(value, alpha * strength)
    }

    companion object {
        private val NightTint = Color(0xFF2A1C78).toArgb()
    }
}

/** [color] with its brightness multiplied by [factor]. */
internal fun mix(color: Int, factor: Float): Int = argb(
    (((color shr 16 and 0xFF) * factor).roundToInt().coerceIn(0, 255) shl 16) or
        (((color shr 8 and 0xFF) * factor).roundToInt().coerceIn(0, 255) shl 8) or
        ((color and 0xFF) * factor).roundToInt().coerceIn(0, 255),
    1f,
)

internal fun blend(from: Int, to: Int, share: Float): Int {
    val t = share.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val a = from shr shift and 0xFF
        val b = to shr shift and 0xFF
        return (a + (b - a) * t).roundToInt() shl shift
    }
    return (0xFF shl 24) or channel(16) or channel(8) or channel(0)
}

internal fun argb(color: Int, alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or (color and 0xFFFFFF)
