package top.mccampfire.app.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RichTextTest {
    private fun RichText.typed(at: Int, added: String, mark: RichMark? = null) =
        edited(text.substring(0, at) + added + text.substring(at), at + added.length, mark).first

    private fun RichText.erased(from: Int, to: Int) = edited(text.removeRange(from, to), from).first

    @Test
    fun formatSurvivesWritingAndReading() {
        val style = "h0,2 u3,5 c9,3 b3,2 s4,1 r3,1"
        val text = "标题\n一二\n三四\nx=1"
        assertEquals(style, RichText.of(text, style).style)
        assertEquals("", RichText.of("普通", "z0,1 b9,2 nonsense").style)
    }

    @Test
    fun typedTextContinuesTheFormatBeforeIt() {
        val bold = RichText.of("ab cd", "b0,2")
        assertEquals("b0,3", bold.typed(2, "x").style)
        assertEquals("b0,2", bold.typed(5, "x").style)
        assertEquals("b1,3", bold.typed(0, "x").typed(3, "y").style)
        assertEquals("b0,2 b5,1", bold.typed(5, "x", RichMark(bold = true)).style)
        assertEquals("b0,2", bold.typed(2, "x", RichMark()).style)
        assertEquals("b0,3", bold.typed(2, "\n").typed(3, "x").style)
        assertEquals("b0,1", bold.erased(1, 3).style)
        assertEquals("b0,2", RichText.of("aa", "b0,1").typed(1, "a").style)
    }

    @Test
    fun enterContinuesListsAndEndsHeadings() {
        assertEquals("h0,2", RichText.of("标题", "h0,2").typed(2, "\n").typed(3, "正文").style)
        assertEquals("h1,2", RichText.of("标题", "h0,2").typed(0, "\n").style)
        val list = RichText.of("一", "u0,1").typed(1, "\n")
        assertEquals(RichBlock.List, list.lines[1].block)
        val (ended, cursor) = list.edited("一\n\n", 3)
        assertEquals("一\n", ended.text)
        assertEquals(2, cursor)
        assertEquals(RichBlock.Text, ended.lines[1].block)
    }

    @Test
    fun joinedLinesKeepOneBlock() {
        val text = RichText.of("一\n二\n三", "h0,1 q2,1")
        assertEquals("h0,2", text.erased(1, 2).style)
        assertEquals("q0,1", RichText.of("\n二", "q1,1").erased(0, 1).style)
        assertEquals("", text.edited("", 0).first.style)
    }

    @Test
    fun blocksAndMarksToggle() {
        val text = RichText.of("一\n二\n三")
        val quoted = text.toggled(0, 2, RichBlock.Quote)
        assertEquals("q0,3", quoted.style)
        assertNull(quoted.blockOf(0, 4))
        assertEquals("", quoted.toggled(0, 2, RichBlock.Quote).style)
        assertEquals("c0,5", quoted.toggled(0, 4, RichBlock.Code).style)
        assertEquals(RichMark(bold = true), text.marked(0, 1) { it.copy(bold = true) }.markOf(0, 1))
    }

    @Test
    fun textStopsAtTheLimit() {
        val (text, cursor) = RichText.of("abcd").edited("abXYZcd", 5, limit = 5)
        assertEquals("abXcd", text.text)
        assertEquals(3, cursor)
    }
}
