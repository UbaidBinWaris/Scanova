package app.scanova.core.data.privacy

import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the private folder is open right now. It opens when the phone's owner has proved to
 * be there, and closes by itself: at once when the screen goes off, and when the app comes back
 * after more than [GRACE] in another one. Shorter trips, such as choosing where to save a file,
 * do not ask again.
 *
 * What it keeps out is somebody else holding the unlocked phone. Everything on the phone is
 * encrypted anyway, private or not; this does not add a second key, because a key that hangs on
 * the screen lock is destroyed together with it, and the documents would be too.
 */
class PrivateAccess(
    /** Time since the phone was started, which nobody can set back. */
    private val uptime: () -> Duration,
) {
    private val mutableIsOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = mutableIsOpen.asStateFlow()

    private var hiddenAt: Duration? = null

    /** Only for a caller who has just had the owner confirmed by the phone. */
    fun open() {
        hiddenAt = null
        mutableIsOpen.value = true
    }

    fun close() {
        hiddenAt = null
        mutableIsOpen.value = false
    }

    /** The app is no longer on screen. [screenOff]: because the phone was put away. */
    fun onAppHidden(screenOff: Boolean) {
        if (screenOff) close() else if (hiddenAt == null) hiddenAt = uptime()
    }

    /** The app is on screen again. Has to be called before it draws anything. */
    fun onAppShown() {
        val since = hiddenAt ?: return
        hiddenAt = null
        if (uptime() - since > GRACE) close()
    }

    internal companion object {
        val GRACE: Duration = Duration.ofMinutes(1)
    }
}
