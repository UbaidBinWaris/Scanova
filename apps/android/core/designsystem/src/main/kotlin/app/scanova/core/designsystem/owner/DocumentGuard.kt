package app.scanova.core.designsystem.owner

import androidx.compose.runtime.Composable

/**
 * Stands in front of a screen that shows documents: one that is private is only shown to the
 * phone's owner. The app hands it to every feature with such a screen, because they do not know
 * each other.
 *
 * `onLeave` is called by those who do not want to unlock. `inDialog`: the screen is a dialog, so
 * what stands in front of it has to be one too.
 */
typealias DocumentGuard = @Composable (
    documentIds: List<String>,
    inDialog: Boolean,
    onLeave: () -> Unit,
    content: @Composable () -> Unit,
) -> Unit
