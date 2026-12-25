package top.mccampfire.app.ui.camp

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** Time and weather above the camp. */
internal enum class Sky(val tone: SkyTone) {
    Day(SkyTone(Color(0xFF1B74FF), Color(0xFF3FA6FF), Color(0xFF86DDFF), night = 0f, stars = 0f, sun = 1f, clouds = 0.85f)),
    Dusk(SkyTone(Color(0xFF4238D6), Color(0xFFB548DC), Color(0xFFFF8B5C), night = 0.1f, stars = 0.35f, sun = 0f, clouds = 0.4f)),
    Night(SkyTone(Color(0xFF1B1560), Color(0xFF5630C2), Color(0xFFE2537F), night = 0.17f, stars = 1f, sun = 0f, clouds = 0.2f)),
    Mist(SkyTone(Color(0xFF2A3DB0), Color(0xFF5E66E4), Color(0xFF9DB9FF), night = 0.07f, stars = 0.2f, sun = 0f, clouds = 0.5f)),
    Gloom(SkyTone(Color(0xFF2A3247), Color(0xFF4A5673), Color(0xFF8390A8), night = 0.26f, stars = 0f, sun = 0f, clouds = 0.32f)),
}

/** Colours of a [Sky], the share of the night tint on the ground, and the strength of the stars, the sun and the clouds. */
@Immutable
internal data class SkyTone(val top: Color, val middle: Color, val bottom: Color, val night: Float, val stars: Float, val sun: Float, val clouds: Float)

internal fun lerp(from: SkyTone, to: SkyTone, share: Float) = SkyTone(
    top = lerp(from.top, to.top, share),
    middle = lerp(from.middle, to.middle, share),
    bottom = lerp(from.bottom, to.bottom, share),
    night = from.night + (to.night - from.night) * share,
    stars = from.stars + (to.stars - from.stars) * share,
    sun = from.sun + (to.sun - from.sun) * share,
    clouds = from.clouds + (to.clouds - from.clouds) * share,
)

internal enum class Fire { None, Lit, Out }

internal enum class Bridge { None, Whole, Broken }

/** Where the signal rings start. */
internal enum class Call { None, Camp, Islet }

/**
 * Someone in the camp.
 *
 * @param look Number of the outfit.
 * @param away True on the small island, false at the campfire.
 */
@Immutable
internal data class Person(val id: String, val look: Int, val away: Boolean = false, val waves: Boolean = false, val you: Boolean = false)

/**
 * One picture of the camp.
 *
 * @param islet Shows the small island on the left.
 * @param mist Hides the camp in clouds.
 * @param beacon Shows a shining beacon in the middle of the camp.
 * @param nodes Shows the servers around the camp, or around the small island when it is there.
 * @param rebuild Puts the island together again, block by block.
 */
@Immutable
internal data class Plot(
    val sky: Sky,
    val people: List<Person> = emptyList(),
    val fire: Fire = Fire.None,
    val islet: Boolean = false,
    val bridge: Bridge = Bridge.None,
    val mist: Boolean = false,
    val call: Call = Call.None,
    val beacon: Boolean = false,
    val nodes: Boolean = false,
    val rebuild: Boolean = false,
)

/** Colours of a person's outfit. */
internal class Look(val skin: Int, val hair: Int, val shirt: Int, val trousers: Int)

internal val Looks = listOf(
    Look(0xF2C29B, 0x5B3A1E, 0x14B8CC, 0x3F4BC4),
    Look(0xE8B088, 0xE8752C, 0x4CC25A, 0x6B4A2B),
    Look(0x8D5A3B, 0x2A1D1A, 0xFF5D5D, 0x2F3A5F),
    Look(0xFFD9BC, 0xF5C542, 0x8E5BFF, 0x444B66),
    Look(0xC98A5E, 0x3B2417, 0xFFB02E, 0x28666E),
    Look(0xFFE0CC, 0xFF6FA5, 0xF5F5FA, 0x5A63D8),
    Look(0x6D452E, 0x191516, 0x2ED3A3, 0x3B3554),
    Look(0xF0C7A0, 0x7A7F8F, 0x2F7BFF, 0x23304F),
)

/** Outfit number for the player with [id], other than the one of this device. */
internal fun lookOf(id: String): Int = 1 + Math.floorMod(id.hashCode(), Looks.size - 1)
