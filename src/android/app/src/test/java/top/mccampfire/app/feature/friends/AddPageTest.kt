package top.mccampfire.app.feature.friends

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddPageTest {
    @Test
    fun onlyPlainNumbersAreGroupNumbers() {
        assertTrue(isGroupNumber("10000"))
        assertTrue(isGroupNumber("7"))
        for (text in listOf("", "0123", "steve_01", "10a", "１２３", "12345678901234567")) assertFalse(text, isGroupNumber(text))
    }
}
