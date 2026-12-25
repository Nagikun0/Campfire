package top.mccampfire.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.mccampfire.app.R
import top.mccampfire.app.feature.settings.accountError
import top.mccampfire.app.feature.settings.passwordProblem
import top.mccampfire.app.feature.settings.validEmail

class AccountFormTest {
    @Test
    fun emailFormat() {
        listOf("a@b.co", " steve@mail.example.com ").forEach { assertTrue(it, validEmail(it)) }
        listOf("", "a@b", "a@@b.co", "a b@c.co", "a@b..co", "a@b.").forEach { assertFalse(it, validEmail(it)) }
    }

    @Test
    fun passwordRules() {
        assertEquals(0, passwordProblem("Passw0rd", "Passw0rd"))
        assertEquals(R.string.account_mismatch, passwordProblem("Passw0rd", "Passw0rd1"))
        listOf("short1", "onlyletters", "12345678", "a1".repeat(33)).forEach {
            assertEquals(it, R.string.account_password, passwordProblem(it, it))
        }
    }

    @Test
    fun serverErrorsHaveTheirOwnText() {
        val keys = listOf("email", "code", "wait", "mail", "mail_quota", "email_taken", "captcha", "reset_none", "reset_wait",
            "handle_blocked", "nickname_blocked")
        assertEquals(keys.size, keys.map(::accountError).toSet().size)
        assertTrue(keys.none { accountError(it) == R.string.account_unavailable })
    }

    @Test
    fun resetStaysOpenForSevenDays() = assertEquals(1_604_800L, DeviceReset(1_000_000, ready = true, current = true).closesAt)
}
