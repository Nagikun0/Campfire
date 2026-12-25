package top.mccampfire.app.ui.camp

private const val Half = 0.26f
private const val Tall = 0.52f
private const val Eye = 0x2B2140

/** Head of a figure; [z] is its lower edge and [s] its scale. */
internal fun IsoPen.head(x: Float, y: Float, z: Float, s: Float, look: Look, facing: Facing, blink: Boolean = false) {
    val x0 = x - Half * s
    val x1 = x + Half * s
    val y0 = y - Half * s
    val y1 = y + Half * s
    fun up(part: Float) = z + Tall * part * s
    val open = if (blink) 0.42f else 0.56f
    box(x0, y0, z, 2 * Half * s, 2 * Half * s, Tall * s, look.skin, look.hair)
    when (facing) {
        Facing.Right -> {
            right(x1, y0, y1, up(0.74f), up(1f), look.hair)
            left(y1, x0, x1, up(0.7f), up(1f), look.hair)
            left(y1, x0, x, up(0.34f), up(0.7f), look.hair)
            right(x1, y0 + 0.1f * s, y0 + 0.2f * s, up(0.36f), up(open), Eye)
            right(x1, y1 - 0.2f * s, y1 - 0.1f * s, up(0.36f), up(open), Eye)
        }
        Facing.Left -> {
            left(y1, x0, x1, up(0.74f), up(1f), look.hair)
            right(x1, y0, y1, up(0.7f), up(1f), look.hair)
            right(x1, y0, y, up(0.34f), up(0.7f), look.hair)
            left(y1, x0 + 0.1f * s, x0 + 0.2f * s, up(0.36f), up(open), Eye)
            left(y1, x1 - 0.2f * s, x1 - 0.1f * s, up(0.36f), up(open), Eye)
        }
        Facing.BackLeft -> {
            right(x1, y0, y1, up(0.22f), up(1f), look.hair)
            left(y1, x0, x1, up(0.7f), up(1f), look.hair)
            left(y1, x, x1, up(0.34f), up(0.7f), look.hair)
        }
        Facing.BackRight -> {
            left(y1, x0, x1, up(0.22f), up(1f), look.hair)
            right(x1, y0, y1, up(0.7f), up(1f), look.hair)
            right(x1, y, y1, up(0.34f), up(0.7f), look.hair)
        }
    }
}
