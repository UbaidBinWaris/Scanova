package app.scanova.feature.auth

import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryLogicTest {

    private val recovering = RecoverUiState(email = "ayesha@example.com", isRecovering = true)

    @Test
    fun `a code may be typed with spaces, dashes and small letters`() {
        assertTrue(RecoveryCodes.isComplete("7KQ2-M9XD-0R4T-HB6V-ZC3P"))
        assertTrue(RecoveryCodes.isComplete(" 7kq2 m9xd 0r4t hb6v zc3p "))
        assertTrue(RecoveryCodes.isComplete("7KQ2\u2013M9XD\u20140R4T_HB6V.ZC3P"))
    }

    @Test
    fun `a code that is too short, too long or has other characters is caught on the phone`() {
        assertFalse(RecoveryCodes.isComplete(""))
        assertFalse(RecoveryCodes.isComplete("7KQ2-M9XD-0R4T-HB6V-ZC3"))
        assertFalse(RecoveryCodes.isComplete("7KQ2-M9XD-0R4T-HB6V-ZC3PP"))
        assertFalse(RecoveryCodes.isComplete("7KQ2-M9XD-0R4T-HB6V-ZC3!"))
    }

    @Test
    fun `a code is shown in five groups of four`() {
        assertEquals(listOf("7KQ2", "M9XD", "0R4T", "HB6V", "ZC3P"), RecoveryCodes.groups("7KQ2-M9XD-0R4T-HB6V-ZC3P"))
    }

    @Test
    fun `a refused code speaks about the code, not about a password`() {
        val state = recovering.withRecoverFailure(AppError.Api(ApiErrorCode.INVALID_CREDENTIALS, httpStatus = 401))
        assertTrue(state.refused)
        assertFalse(state.isRecovering)
        assertNull(state.error)
    }

    @Test
    fun `an older server without recovery codes is explained`() {
        val state = recovering.withRecoverFailure(AppError.Api(ApiErrorCode.NOT_FOUND, httpStatus = 404))
        assertTrue(state.unsupported)
        assertFalse(state.isRecovering)
        assertNull(state.error)
    }

    @Test
    fun `other failures keep what was typed and show a banner`() {
        val state = recovering.withRecoverFailure(AppError.NoConnection)
        assertEquals(AppError.NoConnection, state.error)
        assertEquals("ayesha@example.com", state.email)
        assertFalse(state.refused)
        assertFalse(state.isRecovering)
    }
}
