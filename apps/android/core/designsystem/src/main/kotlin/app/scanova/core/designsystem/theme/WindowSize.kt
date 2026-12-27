package app.scanova.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/**
 * The size of the app's window: the whole screen, or its part of a split one.
 * The keyboard does not change it, so it never turns a layout around while typing.
 */
@Composable
fun windowSize(): DpSize {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { DpSize(size.width.toDp(), size.height.toDp()) }
}

/** The phone's text size is so large that labels need a line, or the whole width, for themselves. */
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale > LARGE_TEXT

/** Room for the navigation at the side: a phone turned on its side, an open foldable, a tablet. */
val DpSize.fitsSideBar: Boolean get() = width >= 600.dp

/** Room for a list and what was picked from it next to each other: a tablet turned on its side, a large foldable. */
val DpSize.fitsTwoPanes: Boolean get() = width >= 840.dp && !isLow

/** Too low for things to be stacked above each other: a phone on its side. */
val DpSize.isLow: Boolean get() = height < 480.dp

/** Lists and cards do not grow wider than this; on a wide screen they stay in the middle. */
val ContentMaxWidth = 720.dp

private const val LARGE_TEXT = 1.3f
