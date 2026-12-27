package app.scanova.core.data.privacy

import java.time.Duration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateAccessTest {
    private var uptime = Duration.ofHours(5)
    private val access = PrivateAccess { uptime }

    private fun away(time: Duration, screenOff: Boolean = false) {
        access.onAppHidden(screenOff)
        uptime += time
        access.onAppShown()
    }

    @Test
    fun `it is closed until somebody opens it, and can be closed by hand`() {
        assertFalse(access.isOpen.value)
        access.open()
        assertTrue(access.isOpen.value)
        access.close()
        assertFalse(access.isOpen.value)
    }

    @Test
    fun `a short trip to another app does not close it, a long one does`() {
        access.open()
        away(PrivateAccess.GRACE)
        assertTrue(access.isOpen.value)
        away(PrivateAccess.GRACE + Duration.ofMillis(1))
        assertFalse(access.isOpen.value)
    }

    @Test
    fun `short trips do not add up`() {
        access.open()
        repeat(5) {
            away(Duration.ofSeconds(40))
            uptime += Duration.ofSeconds(40)
        }
        assertTrue(access.isOpen.value)
    }

    @Test
    fun `turning the screen off closes it at once`() {
        access.open()
        access.onAppHidden(screenOff = true)
        assertFalse(access.isOpen.value)
    }

    @Test
    fun `a screen that goes off later in another app is caught by the time away`() {
        access.open()
        access.onAppHidden(screenOff = false)
        uptime += Duration.ofMinutes(3)
        // Hidden again without having been shown, as when the phone is locked meanwhile.
        access.onAppHidden(screenOff = false)
        access.onAppShown()
        assertFalse(access.isOpen.value)
    }

    @Test
    fun `an unlock that took the user out of the app counts from the unlock`() {
        access.onAppHidden(screenOff = false)
        uptime += Duration.ofMinutes(10)
        access.open()
        access.onAppShown()
        assertTrue(access.isOpen.value)
    }

    @Test
    fun `coming back never opens it`() {
        away(Duration.ofSeconds(1))
        assertFalse(access.isOpen.value)
    }
}
