package top.mccampfire.app.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks where stickers are found in a text and how offsets move around them. */
class StickerTextTest {
    private val names = setOf("玫瑰", "赞")

    private fun offsets(text: String) = StickerOffsets(StickerText.find(text, names::contains))

    @Test
    fun findsOnlyKnownStickers() {
        assertEquals(
            listOf(StickerRange("玫瑰", 1, 5), StickerRange("赞", 10, 13)),
            StickerText.find("a[玫瑰][别的]b[赞]", names::contains),
        )
        assertTrue(StickerText.find("[玫瑰", names::contains).isEmpty())
    }

    @Test
    fun stickersTakeOneShownCharacter() {
        val offsets = offsets("a[玫瑰][赞]b")
        assertEquals(listOf(0, 1, 2, 2, 2, 2, 3, 3, 3, 4), (0..9).map(offsets::toShown))
        assertEquals(listOf(0, 1, 5, 8, 9), (0..4).map(offsets::toText))
    }

    @Test
    fun offsetsStayValidInBothDirections() {
        for (text in listOf("", "abc", "[赞]", "[赞][赞]", "x[玫瑰]", "[玫瑰]x[赞]好[赞]")) {
            val ranges = StickerText.find(text, names::contains)
            val offsets = StickerOffsets(ranges)
            val shown = text.length - ranges.sumOf { it.end - it.start - 1 }
            val forward = (0..text.length).map(offsets::toShown)
            assertEquals(text, 0, forward.first())
            assertEquals(text, shown, forward.last())
            assertEquals(text, forward.sorted(), forward)
            for (offset in 0..shown) assertEquals(text, offset, offsets.toShown(offsets.toText(offset)))
        }
    }

    @Test
    fun deletingGoesFromStickersIntoText() {
        val left = generateSequence("你好😀[玫瑰][赞]") { text ->
            text.takeIf { it.isNotEmpty() }?.let { it.substring(0, StickerText.deleteStart(it, it.length, names::contains)) }
        }
        assertEquals(listOf("你好😀[玫瑰][赞]", "你好😀[玫瑰]", "你好😀", "你好", "你", ""), left.toList())
    }

    @Test
    fun cursorStepsOverStickers() {
        val offsets = offsets("a[玫瑰]b")
        assertEquals(5, offsets.snapCursor(2, previous = 1))
        assertEquals(1, offsets.snapCursor(4, previous = 5))
        assertEquals(1, offsets.snapCursor(1, previous = 0))
        assertEquals(5, offsets.snapCursor(5, previous = 6))
        assertEquals(1, offsets.startAround(3))
        assertEquals(5, offsets.endAround(3))
    }
}
