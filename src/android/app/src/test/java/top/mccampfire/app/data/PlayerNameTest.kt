package top.mccampfire.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerNameTest {
    @Test
    fun `the account nickname takes the place of the typed name`() {
        assertEquals("steve_01", LinkPrefs(playerName = "Alex").chosenName("steve_01"))
        assertEquals("steve_01", LinkPrefs().chosenName("steve_01"))
    }

    @Test
    fun `the typed name is used while signed out`() {
        assertEquals("Alex", LinkPrefs(playerName = " Alex ").chosenName(null))
        assertNull(LinkPrefs(playerName = "  ").chosenName(null))
    }
}
