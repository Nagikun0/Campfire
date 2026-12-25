package top.mccampfire.app.ui.camp

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private enum class Ground { Grass, Dirt, Stone }

/** A block of an island. [late] is its place in the building order, from 0 to 1. */
private class Cube(val x: Int, val y: Int, val z: Int, val ground: Ground, val late: Float, val light: Float, val openLeft: Boolean, val openRight: Boolean)

private const val IsletX = -7f

private const val Grass = 0x74D14C
private const val GrassSide = 0x5DB63E
private const val Dirt = 0xA9714A
private const val Stone = 0x8C93A8
private const val Plank = 0xD59A57
private const val Bark = 0x8A5A38
private const val Leaves = 0x3FB65A
private const val Pine = 0x2FA58A
private const val TentCloth = 0xFF6A5C
private const val Ember = 0xFF9A2E
private const val Signal = 0xFFFFFF
private const val BeaconLight = 0xBDF8FF

/** Half widths of the beacon's beams and their strength. */
private val Beam = listOf(0.62f to 0.28f, 0.3f to 0.6f)

private val CampCubes = island(layers = listOf(2 to 3.6f, 2 to 2.9f, 1 to 1.5f), seed = 7)
private val IsletCubes = island(layers = listOf(1 to 2.1f, 1 to 1.1f, 0 to 0f), seed = 3)

/** Blocks of a floating island: for each layer the reach along an axis and the largest distance in steps. */
private fun island(layers: List<Pair<Int, Float>>, seed: Int): List<Cube> {
    val random = Random(seed)
    val places = layers.flatMapIndexed { layer, (reach, steps) ->
        (-reach..reach).flatMap { x -> (-reach..reach).map { y -> Triple(x, y, -1 - layer) } }.filter { (x, y) -> abs(x) + abs(y) <= steps }
    }.toSet()
    return places.map { (x, y, z) ->
        Cube(
            x = x,
            y = y,
            z = z,
            ground = when (z) {
                -1 -> Ground.Grass
                -2 -> Ground.Dirt
                else -> Ground.Stone
            },
            late = ((abs(x) + abs(y)) / 4f * 0.7f + random.nextFloat() * 0.3f).coerceIn(0f, 1f),
            light = 0.95f + random.nextFloat() * 0.1f,
            openLeft = Triple(x, y + 1, z) !in places,
            openRight = Triple(x + 1, y, z) !in places,
        )
    }.sortedWith(compareBy({ it.z }, { it.x + it.y }))
}

private class Flower(val x: Float, val y: Float, val color: Int)

private val Flowers = listOf(
    Flower(-1.9f, 0.6f, 0xFFD84D),
    Flower(1.9f, -0.2f, 0xFF7FB0),
    Flower(0.4f, 1.1f, 0xFFFFFF),
    Flower(-0.7f, -1.9f, 0xFF7FB0),
    Flower(1.1f, 1.2f, 0xFFD84D),
    Flower(1.6f, -1.5f, 0xFFFFFF),
)

/** Screen offsets of the servers, in halves of a block. */
private val NodeSpots = listOf(-7.4f to -2.2f, -5.2f to 3.4f, 6.4f to 2.6f, 7.4f to -1.4f, 4.6f to -4.4f)
private val NodeHues = intArrayOf(0x3EDCCB, 0xFF7FA6, 0xFFC93C, 0xA98BFF, 0x4DB5FF)

/** A cloud: its height on the picture, speed, size and first place. */
private class Cloud(val height: Float, val speed: Float, val size: Float, val start: Float)

private val Clouds = listOf(Cloud(0.13f, 0.016f, 1f, 0.12f), Cloud(0.3f, 0.011f, 0.7f, 0.66f), Cloud(0.2f, 0.02f, 0.55f, 0.9f), Cloud(0.62f, 0.013f, 0.8f, 0.38f))

/** Clouds below the islands; their height counts from the lower edge of the scene. */
private val Sea = listOf(
    Cloud(0.02f, 0.012f, 1.5f, 0.1f),
    Cloud(0.12f, 0.019f, 1.1f, 0.62f),
    Cloud(0.26f, 0.01f, 1.9f, 0.4f),
    Cloud(0.38f, 0.016f, 1.3f, 0.9f),
    Cloud(0.52f, 0.011f, 2f, 0.16f),
    Cloud(0.68f, 0.018f, 1.5f, 0.7f),
    Cloud(0.86f, 0.012f, 2.1f, 0.45f),
)

private const val FrameSize = 96
private const val FrameCount = 40

/** Draws a [CampState]. */
internal class CampPainter(private val sheet: Bitmap) {
    private val pen = IsoPen()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sprite = Paint().apply { isFilterBitmap = false }
    private val outline = Path()
    private val source = Rect()
    private val target = RectF()
    private val stars = Random(11).let { random -> List(34) { Triple(random.nextFloat(), random.nextFloat() * 0.72f, random.nextFloat()) } }

    /** Draws the scene of the size [width] and [height] with the sky going on down to [bottom]. */
    fun draw(canvas: android.graphics.Canvas, width: Float, height: Float, bottom: Float, density: Float, state: CampState) {
        val time = state.clock
        val sky = state.sky
        pen.canvas = canvas
        pen.alpha = 1f
        pen.unit = min(width / 18.6f, height / 11.7f) * state.zoom.value
        pen.originX = width / 2 + state.shiftX.value * pen.unit
        pen.originY = height / 2 + state.shiftY.value * pen.unit
        pen.night = sky.night
        pen.haze = 0f

        heavens(canvas, width, height, density, time, sky)
        if (bottom > height) sea(canvas, width, height, bottom, density, time, sky)

        val islet = state.islet.value
        if (islet > 0f) {
            island(IsletCubes, IsletX, 0f, islet)
            tree(IsletX - 0.95f, -0.95f, 0.62f, grown(islet), Pine)
        }
        bridge(state)

        val camp = state.camp.value
        val mist = state.mist.value
        pen.veil = 0xB9C6FF
        pen.haze = mist * 0.62f
        island(CampCubes, 0f, 0f, camp)
        meadow(camp)
        pen.haze = 0f

        if (state.call.value > 0f) rings(state, time, density)

        val flame = state.flame.value
        if (flame > 0f && camp > 0f) glow(canvas, time, flame * (1f - mist * 0.6f) * camp, sky.stars)
        props(canvas, state, time, density, camp, mist, flame)
        if (state.nodes.value > 0f) nodes(state, time, density)
        if (mist > 0f) veil(canvas, width, height, time, mist)
    }

    private fun heavens(canvas: android.graphics.Canvas, width: Float, height: Float, density: Float, time: Float, sky: SkyTone) {
        if (sky.stars > 0f) {
            for ((x, y, phase) in stars) {
                val twinkle = 0.55f + 0.45f * sin(time * (1.1f + phase) + phase * 20f)
                square(canvas, x * width, y * height, density * (1.2f + 1.6f * phase), 0xFFFFFF, sky.stars * twinkle * 0.9f)
            }
        }
        val sun = sky.sun
        val far = height * 0.16f
        if (sun > 0f) {
            val y = far + (1f - sun) * height * 0.5f
            val beat = 1f + 0.05f * sin(time * 1.4f)
            square(canvas, width * 0.86f, y, density * 58f * beat, 0xFFF3B0, 0.2f * sun)
            square(canvas, width * 0.86f, y, density * 44f, 0xFFF3B0, 0.35f * sun)
            square(canvas, width * 0.86f, y, density * 30f, 0xFFE45C, sun)
        }
        if (sky.stars > 0f) {
            val y = far + (1f - sky.stars) * height * 0.24f
            square(canvas, width * 0.13f, y, density * 40f, 0xFFFFFF, 0.13f * sky.stars)
            square(canvas, width * 0.13f, y, density * 25f, 0xF4F1FF, sky.stars)
            square(canvas, width * 0.13f - density * 4f, y - density * 4f, density * 6f, 0xCFC9F2, sky.stars)
            square(canvas, width * 0.13f + density * 5f, y + density * 4f, density * 5f, 0xCFC9F2, sky.stars)
        }
        for (cloud in Clouds) {
            val cell = density * 15f * cloud.size
            val span = width + cell * 9f
            val x = ((cloud.start + time * cloud.speed) % 1f) * span - cell * 6f
            cloud(canvas, x, height * cloud.height, cell, sky.clouds)
        }
    }

    private fun sea(canvas: android.graphics.Canvas, width: Float, height: Float, bottom: Float, density: Float, time: Float, sky: SkyTone) {
        for (cloud in Sea) {
            val y = height * (1f + cloud.height)
            val cell = density * 15f * cloud.size
            if (y - cell > bottom) continue
            val span = width + cell * 9f
            val x = ((cloud.start + time * cloud.speed) % 1f) * span - cell * 6f
            cloud(canvas, x, y, cell, 0.12f + sky.clouds * 0.3f)
        }
    }

    private fun cloud(canvas: android.graphics.Canvas, x: Float, y: Float, cell: Float, strength: Float) {
        fill.color = argb(0xFFFFFF, strength)
        outline.rewind()
        outline.addRect(x, y, x + cell * 5f, y + cell, Path.Direction.CW)
        outline.addRect(x + cell, y - cell * 0.7f, x + cell * 3.6f, y + 1f, Path.Direction.CW)
        outline.addRect(x + cell * 1.7f, y + cell - 1f, x + cell * 4.2f, y + cell * 1.45f, Path.Direction.CW)
        canvas.drawPath(outline, fill)
    }

    private fun square(canvas: android.graphics.Canvas, x: Float, y: Float, size: Float, color: Int, strength: Float) {
        fill.color = argb(color, strength)
        canvas.drawRect(x - size / 2, y - size / 2, x + size / 2, y + size / 2, fill)
    }

    private fun island(cubes: List<Cube>, atX: Float, atY: Float, built: Float) {
        if (built <= 0f) return
        for (cube in cubes) {
            val share = ((built * 1.6f - cube.late * 0.6f) / 1f).coerceIn(0f, 1f)
            if (share <= 0f) continue
            val rest = 1f - share
            val x = atX + cube.x - 0.5f
            val y = atY + cube.y - 0.5f
            val z = cube.z + rest * rest * rest * 4.5f
            pen.alpha = min(1f, share * 2.4f)
            val moving = built < 1f
            val base = when (cube.ground) {
                Ground.Grass, Ground.Dirt -> Dirt
                Ground.Stone -> Stone
            }
            val color = mix(base, cube.light)
            if (cube.openLeft || moving) {
                pen.left(y + 1f, x, x + 1f, z, z + 1f, color)
                if (cube.ground == Ground.Grass) {
                    pen.left(y + 1f, x, x + 1f, z + 0.72f, z + 1f, GrassSide)
                    pen.left(y + 1f, x + 0.25f, x + 0.5f, z + 0.58f, z + 0.72f, GrassSide)
                } else {
                    pen.left(y + 1f, x + 0.2f, x + 0.45f, z + 0.35f, z + 0.55f, mix(color, 0.88f))
                }
            }
            if (cube.openRight || moving) {
                pen.right(x + 1f, y, y + 1f, z, z + 1f, color)
                if (cube.ground == Ground.Grass) {
                    pen.right(x + 1f, y, y + 1f, z + 0.72f, z + 1f, GrassSide)
                    pen.right(x + 1f, y + 0.5f, y + 0.75f, z + 0.58f, z + 0.72f, GrassSide)
                } else {
                    pen.right(x + 1f, y + 0.55f, y + 0.8f, z + 0.3f, z + 0.5f, mix(color, 0.88f))
                }
            }
            if (cube.ground == Ground.Grass) pen.top(x, y, x + 1f, y + 1f, z + 1f, mix(Grass, cube.light))
        }
        pen.alpha = 1f
    }

    private fun meadow(built: Float) {
        val share = grown(built)
        if (share <= 0f) return
        for (flower in Flowers) {
            val size = 0.16f * share
            pen.box(flower.x, flower.y, 0f, 0.05f, 0.05f, 0.14f * share, GrassSide)
            pen.box(flower.x - size / 2, flower.y - size / 2, 0.14f * share, size, size, size * 0.7f, flower.color)
        }
    }

    /** Growth of what stands on an island, after its blocks are in place. */
    private fun grown(built: Float): Float = spring(((built - 0.72f) / 0.28f).coerceIn(0f, 1f))

    private fun tree(x: Float, y: Float, scale: Float, grown: Float, leaves: Int) {
        if (grown <= 0f) return
        val s = scale * grown
        val trunk = 0.34f * s
        pen.box(x - trunk / 2, y - trunk / 2, 0f, trunk, trunk, 1.05f * s, Bark)
        val wide = 1.6f * s
        val narrow = 1f * s
        pen.box(x - wide / 2, y - wide / 2, 0.85f * s, wide, wide, 0.8f * s, leaves, mix(leaves, 1.12f))
        pen.box(x - narrow / 2, y - narrow / 2, 1.65f * s, narrow, narrow, 0.6f * s, leaves, mix(leaves, 1.18f))
    }

    private fun tent(x: Float, y: Float, grown: Float) {
        if (grown <= 0f) return
        val length = 1.25f
        val depth = 1.15f
        val height = 1.05f * grown
        val ridge = y + depth / 2
        val slope = mix(TentCloth, 0.95f)
        pen.face(slope, x, y + depth, 0f, x + length, y + depth, 0f, x + length, ridge, height, x, ridge, height)
        pen.face(0xFFE3D6, x + 0.42f, y + depth, 0f, x + 0.82f, y + depth, 0f, x + 0.82f, ridge, height, x + 0.42f, ridge, height)
        pen.face(mix(TentCloth, 0.74f), x + length, y, 0f, x + length, y + depth, 0f, x + length, ridge, height)
        pen.face(0x4A2330, x + length, y + depth * 0.28f, 0f, x + length, y + depth * 0.72f, 0f, x + length, ridge, height * 0.68f)
    }

    private fun bridge(state: CampState) {
        val built = state.bridge.value
        if (built <= 0f) return
        val gap = state.gap.value
        for (index in 0..2) {
            val share = (built * 1.8f - index * 0.4f).coerceIn(0f, 1f)
            if (share <= 0f) continue
            val rest = 1f - share
            val falls = if (index == 1) gap else 0f
            pen.alpha = min(1f, share * 2f) * (1f - falls * falls)
            if (pen.alpha <= 0f) continue
            val x = IsletX + 1.5f + index
            val z = -0.24f + rest * rest * 2.5f - falls * falls * 3f
            pen.box(x, -0.4f, z, 1f, 0.8f, 0.24f, Plank)
            pen.top(x + 0.46f, -0.4f, x + 0.54f, 0.4f, z + 0.241f, mix(Plank, 0.78f))
        }
        pen.alpha = 1f
    }

    /** Things that stand on the camp's island, from the back to the front. */
    private fun props(canvas: android.graphics.Canvas, state: CampState, time: Float, density: Float, camp: Float, mist: Float, flame: Float) {
        val grown = grown(camp)
        val veiled = mist * 0.62f
        val things = ArrayList<Pair<Float, () -> Unit>>()
        fun thing(depth: Float, hazy: Boolean = true, draw: () -> Unit) {
            things += depth to {
                pen.haze = if (hazy) veiled else 0f
                draw()
                pen.haze = 0f
                pen.alpha = 1f
            }
        }
        if (grown > 0f) {
            thing(-3.9f) { tree(-1.95f, -1.95f, 1f, grown, Leaves) }
            thing(0.6f) { tree(2.15f, -1.55f, 0.5f, grown, Pine) }
            thing(-0.3f) { tent(-2.35f, 0.95f, grown) }
        }
        if (state.beacon.value > 0f && camp > 0f) thing(0.02f) { beacon(canvas, time, density, state.beacon.value) }
        if (state.ash.value > 0f && camp > 0f) thing(0f) { ashes(time, density, state.ash.value) }
        if (flame > 0f && camp > 0f) thing(0.05f, hazy = false) { fire(canvas, time, density, flame, camp * (1f - mist * 0.55f)) }
        for (actor in state.people) {
            if (actor.present.value <= 0f) continue
            val spot = place(actor)
            val near = 1f - ((spot.x - IsletX) / -IsletX).coerceIn(0f, 1f)
            things += (spot.x + spot.y) to {
                pen.haze = veiled * (1f - near)
                person(actor, spot, time, density)
                pen.haze = 0f
                pen.alpha = 1f
            }
        }
        things.sortBy { it.first }
        things.forEach { it.second() }
    }

    private class Spot(val x: Float, val y: Float, val z: Float, val facing: Facing)

    private fun place(actor: Actor): Spot {
        val seat = Seats[actor.seat]
        val walk = actor.walk.value
        if (walk <= 0f) return Spot(IsletX + 0.15f, 0.1f, 0f, Facing.Right)
        if (walk >= 1f) return Spot(seat.x, seat.y, 0f, seat.facing)
        val hops = 6f
        val step = floor(walk * hops)
        val inside = walk * hops - step
        val travelled = (step + ease(inside)) / hops
        val from = IsletX + 0.15f
        val turned = ((travelled - 0.7f) / 0.3f).coerceIn(0f, 1f)
        return Spot(
            x = from + (seat.x - from) * travelled,
            y = 0.1f + (seat.y - 0.1f) * turned,
            z = sin(inside * PI.toFloat()) * 0.55f,
            facing = Facing.Right,
        )
    }

    private fun person(actor: Actor, spot: Spot, time: Float, density: Float) {
        val present = actor.present.value
        val person = actor.person
        val look = Looks[person.look % Looks.size]
        val phase = actor.seat * 1.7f
        val fallen = if (actor.leaving) 1f else (present / 0.6f).coerceIn(0f, 1f)
        val hop = if (actor.leaving) 0f else sin(((present - 0.6f) / 0.4f).coerceIn(0f, 1f) * PI.toFloat()) * 0.22f
        val z = spot.z + (1f - fallen * fallen) * 5f + hop
        val size = if (actor.leaving) present else 1f
        val nod = 0.02f * sin(time * 2.4f + phase)
        pen.shadow(spot.x, spot.y, 0.3f * size, 0.22f * fallen)
        pen.alpha = min(1f, present * 4f)
        val lift = if (person.waves) 0.36f + 0.1f * sin(time * 9f + phase) else 0f
        val blink = (time + phase) % 3.7f < 0.12f
        body(spot.x, spot.y, z, 1.06f * size, look, spot.facing, lift, nod, blink)
        if (person.you && present >= 1f) {
            val x = pen.sx(spot.x, spot.y)
            val y = pen.sy(spot.x, spot.y, z + 1.95f + 0.07f * sin(time * 3.2f))
            for (row in 0..3) {
                val half = density * (4.5f - row * 1.25f)
                fill.color = argb(0xFFFFFF, 0.95f)
                pen.canvas.drawRect(x - half, y + row * density * 1.5f, x + half, y + (row + 1) * density * 1.5f + 0.5f, fill)
            }
        }
    }

    /** A blocky figure whose feet are at a point. [lift] raises the near arm. */
    private fun body(x: Float, y: Float, z: Float, s: Float, look: Look, facing: Facing, lift: Float, nod: Float, blink: Boolean) {
        val along = facing == Facing.Right || facing == Facing.BackLeft

        /** A box given by its reach across the figure, its half depth and its height. */
        fun part(a0: Float, a1: Float, deep: Float, z0: Float, z1: Float, color: Int, lid: Int = color) = if (along) {
            pen.box(x - deep * s, y + a0 * s, z + z0 * s, deep * 2 * s, (a1 - a0) * s, (z1 - z0) * s, color, lid)
        } else {
            pen.box(x + a0 * s, y - deep * s, z + z0 * s, (a1 - a0) * s, deep * 2 * s, (z1 - z0) * s, color, lid)
        }
        part(-0.42f, -0.27f, 0.11f, 0.42f, 0.92f, look.skin, look.shirt)
        part(-0.25f, -0.01f, 0.12f, 0f, 0.42f, look.trousers)
        part(0.01f, 0.25f, 0.12f, 0f, 0.42f, look.trousers)
        part(-0.27f, 0.27f, 0.14f, 0.42f, 0.94f, look.shirt)
        pen.head(x, y, z + (0.94f + nod) * s, s, look, facing, blink)
        part(0.27f, 0.42f, 0.11f, 0.42f + lift * 1.35f, 0.92f + lift * 1.35f, look.skin, look.shirt)
    }

    private fun fire(canvas: android.graphics.Canvas, time: Float, density: Float, flame: Float, strength: Float) {
        val size = spring(flame) * 1.32f
        val scale = pen.unit * 2f * size / 90f
        val frame = (time * 10f).toInt().mod(FrameCount)
        source.set(frame * FrameSize + 3, 9, frame * FrameSize + 93, 94)
        val x = pen.sx(0f, 0f)
        val y = pen.sy(0f, 0f, 0f)
        target.set(x - 45f * scale, y - 62.5f * scale, x + 45f * scale, y + 22.5f * scale)
        sprite.alpha = (strength.coerceIn(0f, 1f) * 255).toInt()
        canvas.drawBitmap(sheet, source, target, sprite)
        for (index in 0..7) {
            val life = (time * 0.55f + index * 0.137f) % 1f
            val sway = sin(time * 2.1f + index * 2.3f) * 0.35f + (index - 3.5f) * 0.09f
            pen.speck(
                px = x + sway * pen.unit * (0.5f + life),
                py = y - pen.unit * (1.3f + life * 3.6f),
                size = density * (2.8f * (1f - life) + 0.6f),
                color = if (index % 2 == 0) 0xFFC23C else Ember,
                strength = (1f - life) * flame * strength,
            )
        }
    }

    private fun glow(canvas: android.graphics.Canvas, time: Float, strength: Float, dark: Float) {
        val x = pen.sx(0f, 0f)
        val y = pen.sy(0f, 0f, 0.35f)
        val radius = pen.unit * (4.6f + 0.22f * sin(time * 7f) + 0.14f * sin(time * 11.3f))
        val power = strength.coerceIn(0f, 1f) * (0.36f + dark * 0.26f)
        fill.shader = android.graphics.RadialGradient(
            x, y, max(1f, radius),
            intArrayOf(argb(0xFFB347, power), argb(0xFF7A2E, power * 0.42f), argb(0xFF7A2E, 0f)),
            floatArrayOf(0f, 0.45f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        fill.color = -1
        canvas.drawCircle(x, y, radius, fill)
        fill.shader = null
    }

    /** A block that shines into the sky. */
    private fun beacon(canvas: android.graphics.Canvas, time: Float, density: Float, share: Float) {
        val landed = (share / 0.45f).coerceIn(0f, 1f)
        val lit = ((share - 0.45f) / 0.55f).coerceIn(0f, 1f)
        val drop = (1f - landed * landed) * 4f
        val x = pen.sx(0f, 0f)
        val floor = pen.sy(0f, 0f, 0.62f)
        if (lit > 0f) {
            val beat = 0.88f + 0.12f * sin(time * 3f)
            val height = pen.unit * 8f * ease(lit)
            for ((wide, strength) in Beam) {
                val half = pen.unit * wide * (0.9f + 0.1f * beat)
                fill.shader = android.graphics.LinearGradient(
                    0f, floor, 0f, floor - height,
                    argb(BeaconLight, strength * lit * beat), argb(BeaconLight, 0f),
                    android.graphics.Shader.TileMode.CLAMP,
                )
                fill.color = -1
                canvas.drawRect(x - half, floor - height, x + half, floor, fill)
                fill.shader = null
            }
        }
        pen.alpha = min(1f, landed * 3f)
        pen.box(-0.5f, -0.5f, drop, 1f, 1f, 0.2f, 0x6E7794)
        pen.box(-0.34f, -0.34f, drop + 0.2f, 0.68f, 0.68f, 0.56f, blend(0x5C86C9, 0x43D9F5, lit), blend(0x7FA3DA, 0xD9FCFF, lit))
        pen.left(0.34f, -0.18f, 0.18f, drop + 0.32f, drop + 0.64f, blend(0x6B89B8, 0xE4FCFF, lit), Glow)
        pen.right(0.34f, -0.18f, 0.18f, drop + 0.32f, drop + 0.64f, blend(0x5A74A0, 0xB9F1FC, lit), Glow)
        pen.alpha = 1f
        for (index in 0..6) {
            val life = (time * 0.5f + index * 0.17f) % 1f
            pen.speck(
                px = x + sin(index * 2.4f) * pen.unit * 0.8f,
                py = floor - pen.unit * 5f * life,
                size = density * (2.6f * (1f - life) + 0.8f),
                color = 0xE8FEFF,
                strength = lit * (1f - life) * min(1f, life * 6f),
            )
        }
    }

    /** Burnt logs with smoke. */
    private fun ashes(time: Float, density: Float, share: Float) {
        pen.alpha = share
        val log = 0x5B4A48
        pen.box(-0.55f, -0.5f, 0f, 1.1f, 0.26f, 0.24f, log)
        pen.box(-0.55f, 0.24f, 0f, 1.1f, 0.26f, 0.24f, log)
        pen.box(-0.5f, -0.55f, 0.24f, 0.26f, 1.1f, 0.24f, mix(log, 1.12f))
        pen.box(0.24f, -0.55f, 0.24f, 0.26f, 1.1f, 0.24f, mix(log, 1.12f))
        val x = pen.sx(0f, 0f)
        val y = pen.sy(0f, 0f, 0.5f)
        for (index in 0..5) {
            val life = (time * 0.24f + index / 6f) % 1f
            pen.speck(
                px = x + sin(time * 0.9f + index * 1.9f) * pen.unit * 0.5f * life + pen.unit * life * 0.8f,
                py = y - pen.unit * 3.8f * life,
                size = density * (4f + 9f * life),
                color = 0xD5DBE8,
                strength = (1f - life) * min(1f, life * 6f) * 0.5f,
            )
        }
    }

    private fun rings(state: CampState, time: Float, density: Float) {
        val x = if (state.callsFromIslet) IsletX + 0.15f else 0f
        val reach = if (state.callsFromIslet) 5.6f else 5f
        for (index in 0..2) {
            val life = (time * 0.42f + index / 3f) % 1f
            val rest = 1f - life
            pen.ring(x, 0f, 0.02f, 0.5f + life * reach, density * (1.2f + 2f * rest), Signal, state.call.value * rest * min(1f, life * 8f) * 0.85f)
        }
    }

    private fun nodes(state: CampState, time: Float, density: Float) {
        val shown = state.nodes.value
        val fromIslet = state.islet.value > 0.5f
        val startX = if (fromIslet) IsletX + 0.15f else 0f
        val fromX = pen.sx(startX, 0f)
        val fromY = pen.sy(startX, 0f, if (fromIslet) 1.75f else 1.45f)
        val centerX = pen.originX - state.shiftX.value * pen.unit
        val centerY = pen.originY - state.shiftY.value * pen.unit
        NodeSpots.forEachIndexed { index, (across, down) ->
            val share = (shown * 1.8f - index * 0.2f).coerceIn(0f, 1f)
            if (share <= 0f) return@forEachIndexed
            val bob = sin(time * 1.6f + index * 1.3f) * 0.16f
            val toX = centerX + across * pen.unit
            val toY = centerY + (down * 0.92f + bob) * pen.unit
            val bendX = (fromX + toX) / 2
            val bendY = min(fromY, toY) - pen.unit * 1.2f
            fun along(part: Float): Pair<Float, Float> {
                val rest = 1f - part
                return (rest * rest * fromX + 2 * rest * part * bendX + part * part * toX) to (rest * rest * fromY + 2 * rest * part * bendY + part * part * toY)
            }
            for (dot in 1..15) {
                val part = dot / 16f
                if (part > share) break
                val (x, y) = along(part)
                pen.speck(x, y, density * 2.2f, Signal, 0.5f)
            }
            if (share >= 1f) {
                for (pulse in 0..1) {
                    val run = (time * 0.62f + index * 0.21f + pulse * 0.5f) % 1f
                    val (x, y) = along(if (pulse == 0) run else 1f - run)
                    pen.speck(x, y, density * 4.6f, NodeHues[index], min(1f, min(run, 1f - run) * 8f))
                }
            }
            val pop = spring(((share - 0.5f) / 0.5f).coerceIn(0f, 1f))
            if (pop > 0f) server(toX, toY, 0.92f * pop, NodeHues[index], time, index)
        }
    }

    /** A small floating machine with blinking lights around a point on the screen. */
    private fun server(px: Float, py: Float, size: Float, hue: Int, time: Float, index: Int) {
        val u = (px - pen.originX) / pen.unit
        val v = (py - pen.originY) / pen.unit
        val x = (u + 2 * v) / 2 - size / 2
        val y = (2 * v - u) / 2 - size / 2
        val z = -size / 2
        val night = pen.night
        pen.night = night * 0.4f
        pen.box(x, y, z, size, size, size, hue, mix(hue, 1.15f))
        val lit = sin(time * 5f + index * 2f) > 0f
        pen.left(y + size, x + size * 0.18f, x + size * 0.82f, z + size * 0.56f, z + size * 0.74f, 0x2B2A4A)
        pen.left(y + size, x + size * 0.18f, x + size * 0.82f, z + size * 0.24f, z + size * 0.42f, 0x2B2A4A)
        pen.left(y + size, x + size * 0.24f, x + size * 0.36f, z + size * 0.6f, z + size * 0.7f, if (lit) 0xB6FFCB else 0x4A5C6A)
        pen.left(y + size, x + size * 0.24f, x + size * 0.36f, z + size * 0.28f, z + size * 0.38f, if (lit) 0x4A5C6A else 0xFFE28A)
        pen.night = night
    }

    /** Clouds in front of the camp. */
    private fun veil(canvas: android.graphics.Canvas, width: Float, height: Float, time: Float, mist: Float) {
        val x = pen.sx(0f, 0f)
        val y = pen.sy(0f, 0f, 0f)
        val cell = pen.unit * 1.05f
        cloud(canvas, x - cell * 4.8f + sin(time * 0.5f) * cell * 0.9f, y - cell * 1.6f, cell, mist * 0.5f)
        cloud(canvas, x - cell * 1.6f - sin(time * 0.42f + 1f) * cell, y + cell * 0.4f, cell * 1.1f, mist * 0.62f)
        cloud(canvas, x - cell * 3.4f + sin(time * 0.36f + 2.2f) * cell, y + cell * 2.3f, cell * 0.9f, mist * 0.5f)
    }

    private fun spring(share: Float): Float {
        if (share <= 0f) return 0f
        if (share >= 1f) return 1f
        val rest = share - 1f
        return 1f + 2.6f * rest * rest * rest + 1.6f * rest * rest
    }

    private fun ease(share: Float): Float = share * share * (3f - 2f * share)
}
