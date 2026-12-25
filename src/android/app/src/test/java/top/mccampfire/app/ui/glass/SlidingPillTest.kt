package top.mccampfire.app.ui.glass

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlidingPillTest {
    @Test
    fun aFingerAtTheBorderDoesNotSwitchBackAndForth() {
        var tab = 0
        var switches = 0
        listOf(0.45f, 0.52f, 0.48f, 0.53f, 0.47f, 0.62f, 0.55f, 0.48f, 0.5f, 0.7f).forEach { place ->
            val next = tabUnder(place, tab)
            if (next != tab) switches++
            tab = next
        }

        assertEquals(1, tab)
        assertEquals(1, switches)
    }

    @Test
    fun everyTabIsReachedByASlowDrag() {
        var tab = 0
        val seen = mutableListOf(0)
        for (step in 0..400) {
            val next = tabUnder(step / 100f, tab)
            if (next != tab) seen += next
            tab = next
        }

        assertEquals(listOf(0, 1, 2, 3, 4), seen)
    }

    @Test
    fun theHighlightMovesWithEachFingerEvent() {
        val pill = SlidingPill(CoroutineScope(Dispatchers.Unconfined + NoFrames), { 0f }, { false })
        pill.grab(0f)
        for (step in 1..100) {
            pill.carry(step / 50f)
            assertEquals(step / 50f, pill.place, 0.001f)
        }
    }

    @Test
    fun theTrailCatchesUp() {
        var trail = 0f
        repeat(120) { trail = trailing(trail, 1f, 1 / 120f) }

        assertTrue(trail > 0.99f)
        assertEquals(1f, trailing(0.9995f, 1f, 1 / 120f))
    }

    /** Clock whose frames never come. */
    private object NoFrames : androidx.compose.runtime.MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = kotlinx.coroutines.awaitCancellation()
    }
}
