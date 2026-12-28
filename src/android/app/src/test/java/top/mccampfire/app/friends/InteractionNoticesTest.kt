package top.mccampfire.app.friends

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.mccampfire.app.data.AppSettings

class InteractionNoticesTest {
    @Test
    fun muteKeepsChatAndRestoresCustomCategories() {
        val original = Json.decodeFromString<AppSettings>("""{"likeNotices":false}""")
        assertFalse(original.interactionsMuted)
        val muted = original.copy(interactionsMuted = true)
        assertTrue(muted.anyNotices)
        assertFalse(muted.interactionNotices)
        assertFalse(muted.allowsInteraction("like:1"))
        assertFalse(muted.allowsInteraction("activity:2"))
        assertFalse(muted.allowsInteraction("follow:3"))
        val restored = Json.decodeFromString<AppSettings>(Json.encodeToString(muted))
        assertTrue(restored.interactionsMuted)
        val resumed = restored.copy(interactionsMuted = false)
        assertFalse(resumed.allowsInteraction("like:1"))
        assertTrue(resumed.allowsInteraction("activity:2"))
        assertTrue(resumed.allowsInteraction("follow:3"))
    }

    @Test
    fun backgroundChecksOnlyRunForEnabledNotifications() {
        val followsOnly = AppSettings(friendNotices = false, commentNotices = false, likeNotices = false)
        assertTrue(followsOnly.anyNotices)
        assertFalse(followsOnly.copy(interactionsMuted = true).anyNotices)
        assertFalse(followsOnly.copy(followNotices = false).anyNotices)
    }
}
