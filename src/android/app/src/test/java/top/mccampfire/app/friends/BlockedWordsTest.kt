package top.mccampfire.app.friends

import org.junit.Assert.assertEquals
import org.junit.Test

/** Checks where refused words are found in a text. */
class BlockedWordsTest {
    private fun parts(text: String, vararg words: String) = BlockedWords.find(text, words.toList()).map(text::substring)

    @Test
    fun findsEveryPlace() {
        assertEquals(listOf("约炮", "约炮"), parts("来约炮，约炮", "约炮"))
        assertEquals(emptyList<String>(), parts("一起下矿", "约炮"))
        assertEquals(listOf("约炮友"), parts("约炮友", "约炮", "炮友"))
    }

    @Test
    fun blanksAndStickersMayDiffer() {
        assertEquals(listOf("约  \n炮"), parts("约  \n炮", "约 炮"))
        assertEquals(listOf("约[微笑][赞]炮"), parts("约[微笑][赞]炮", "约炮"))
        assertEquals(listOf("约 [微笑] 炮"), parts("约 [微笑] 炮", "约  炮"))
    }

    @Test
    fun latinWordsStandAlone() {
        assertEquals(listOf("die"), parts("diet die", "die"))
        assertEquals(listOf("f.u*c(k"), parts("a f.u*c(k", "f.u*c(k"))
        assertEquals(listOf("😀炮"), parts("😀炮", "😀炮"))
    }

    @Test
    fun placesAreSplitBetweenTitleAndBody() {
        val places = BlockedWords.find("来约\n炮啊", listOf("约\n炮"))
        assertEquals(listOf(1..1), BlockedWords.within(places, 0, 2))
        assertEquals(listOf(0..0), BlockedWords.within(places, 3, 2))
    }
}
