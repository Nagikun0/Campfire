package top.mccampfire.app.ui.camp

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Somebody on stage, with the place that they keep. */
internal class Actor(person: Person, val seat: Int) {
    var person by mutableStateOf(person)
    var leaving by mutableStateOf(false)

    /** 0 is out of sight and 1 on the ground. */
    val present = Animatable(0f)

    /** 0 is the small island and 1 the seat at the campfire. */
    val walk = Animatable(if (person.away) 0f else 1f)
}

/** What the camp shows now, on its way to the latest [Plot]. */
@Stable
internal class CampState {
    /** Seconds that the camp has been moving. */
    var clock by mutableFloatStateOf(0f)

    val camp = Animatable(0f)
    val islet = Animatable(0f)
    val bridge = Animatable(0f)
    val gap = Animatable(0f)
    val flame = Animatable(0f)
    val ash = Animatable(0f)
    val beacon = Animatable(0f)
    val mist = Animatable(0f)
    val nodes = Animatable(0f)
    val call = Animatable(0f)
    val shiftX = Animatable(0f)
    val shiftY = Animatable(0f)
    val zoom = Animatable(1f)
    val people = mutableStateListOf<Actor>()

    /** True when the signal rings start at the small island. */
    var callsFromIslet by mutableStateOf(false)
        private set

    private val turn = Animatable(1f)
    private var skyFrom by mutableStateOf(Sky.Day.tone)
    private var skyTo by mutableStateOf(Sky.Day.tone)
    private var plot: Plot? = null

    val sky: SkyTone get() = lerp(skyFrom, skyTo, turn.value)

    /**
     * Goes on to [next].
     *
     * @param still Shows it at once.
     * @param settled Leaves out the entrance of the islands when this is the first plot.
     */
    suspend fun play(next: Plot, still: Boolean, settled: Boolean) = coroutineScope {
        val first = plot == null
        val at = still || (first && settled)
        val rebuilds = next.rebuild && plot != next && !still
        plot = next

        if (skyTo != next.sky.tone) {
            skyFrom = sky
            skyTo = next.sky.tone
            turn.snapTo(if (at || first) 1f else 0f)
        }
        go(turn, 1f, tween(1400, easing = FastOutSlowInEasing), still)

        val pair = next.islet
        go(shiftX, if (pair) 3f else 0f, Pan, at)
        go(shiftY, if (pair) 1.3f else 0.35f, Pan, at)
        go(zoom, if (pair) 0.9f else 1f, Pan, at)

        launch {
            if (rebuilds) {
                if (camp.value > 0f) camp.animateTo(0f, tween(380, easing = LinearEasing))
                delay(if (first) 300 else 60)
            }
            if (at) camp.snapTo(1f) else camp.animateTo(1f, tween(1150, easing = LinearEasing))
        }
        go(islet, if (pair) 1f else 0f, tween(if (pair) 800 else 500, easing = LinearEasing), at)
        go(bridge, if (next.bridge != Bridge.None) 1f else 0f, tween(900, easing = LinearEasing), still)
        go(gap, if (next.bridge == Bridge.Broken) 1f else 0f, tween(700, if (next.bridge == Bridge.Broken) 500 else 0, LinearEasing), still)
        go(flame, if (next.fire == Fire.Lit) 1f else 0f, tween(if (next.fire == Fire.Lit) 620 else 320, if (next.fire == Fire.Lit) 250 else 0, LinearEasing), at)
        go(ash, if (next.fire == Fire.Out) 1f else 0f, tween(500), still)
        go(beacon, if (next.beacon) 1f else 0f, tween(if (next.beacon) 900 else 260, if (next.beacon) 150 else 0, LinearEasing), at)
        go(mist, if (next.mist) 1f else 0f, tween(1100), at)
        go(nodes, if (next.nodes) 1f else 0f, tween(if (next.nodes) 1100 else 350, easing = LinearEasing), still)

        launch {
            val islet = next.call == Call.Islet
            if (call.value > 0f && (next.call == Call.None || callsFromIslet != islet)) go(call, 0f, tween(300), still).join()
            if (next.call == Call.None) return@launch
            callsFromIslet = islet
            if (!still && next.beacon) delay(620)
            go(call, 1f, tween(500), still)
        }

        cast(next.people, at, first && !settled, rebuilds)
    }

    private fun CoroutineScope.cast(next: List<Person>, at: Boolean, opening: Boolean, rebuilds: Boolean) {
        people.removeAll { actor -> actor.leaving && next.any { it.id == actor.person.id } }
        people.filter { actor -> next.none { it.id == actor.person.id } }.forEach { actor ->
            launch {
                actor.leaving = true
                if (!at) actor.present.animateTo(0f, tween(260))
                people.remove(actor)
            }
        }
        var arriving = 0
        next.take(Seats.size).forEach { person ->
            val known = people.firstOrNull { it.person.id == person.id && !it.leaving }
            val actor = known ?: Actor(person, freeSeat()).also { people += it }
            actor.person = person
            launch {
                if (at) actor.walk.snapTo(if (person.away) 0f else 1f)
                val wait = when {
                    known != null && !rebuilds -> 0L
                    opening || rebuilds -> 1250L
                    else -> 350L + 420L * arriving
                }
                if (known == null) arriving++
                launch {
                    if (rebuilds && known != null) actor.present.animateTo(0f, tween(260))
                    if (!at) {
                        delay(wait)
                        actor.present.animateTo(1f, tween(760, easing = LinearEasing))
                    } else {
                        actor.present.snapTo(1f)
                    }
                }
                val target = if (person.away) 0f else 1f
                if (!at && actor.walk.value != target) {
                    delay(850)
                    actor.walk.animateTo(target, tween(2100, easing = LinearEasing))
                }
            }
        }
    }

    private fun freeSeat(): Int = Seats.indices.firstOrNull { seat -> people.none { it.seat == seat && !it.leaving } } ?: 0

    private fun CoroutineScope.go(value: Animatable<Float, AnimationVector1D>, target: Float, spec: AnimationSpec<Float>, at: Boolean) = launch {
        if (at) value.snapTo(target) else if (value.value != target) value.animateTo(target, spec)
    }

    private companion object {
        val Pan = tween<Float>(1100, easing = FastOutSlowInEasing)
    }
}

/** A place at the campfire and the way that somebody looks there. */
internal class Seat(val x: Float, val y: Float, val facing: Facing)

internal enum class Facing { Right, Left, BackLeft, BackRight }

internal val Seats = listOf(
    Seat(-1.35f, 0.05f, Facing.Right),
    Seat(0.05f, -1.45f, Facing.Left),
    Seat(1.45f, -0.75f, Facing.Left),
    Seat(-1.2f, -1.25f, Facing.Right),
    Seat(-0.55f, 1.55f, Facing.BackRight),
    Seat(1.7f, 0.65f, Facing.BackLeft),
    Seat(1.0f, -2.0f, Facing.Left),
    Seat(0.75f, 1.9f, Facing.BackRight),
)
