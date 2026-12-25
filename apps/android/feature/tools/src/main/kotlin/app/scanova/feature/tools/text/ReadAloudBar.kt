package app.scanova.feature.tools.text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R
import java.text.NumberFormat

/** The player while a document is read aloud: back, play or pause, forward, speed, close. */
@Composable
internal fun ReadAloudBar(
    state: ReadAloudState,
    onPlayPause: () -> Unit,
    onSkip: (Int) -> Unit,
    onSpeed: () -> Unit,
    onClose: () -> Unit,
) {
    val reading = state.status == ReadAloudStatus.READING || state.status == ReadAloudStatus.STARTING
    KeepScreenOn(reading)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { if (state.parts.isEmpty()) 0f else (state.index + 1f) / state.parts.size },
                modifier = Modifier
                    .fillMaxWidth()
                    // Moves with every sentence; a screen reader would talk over the voice.
                    .clearAndSetSemantics {},
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val speed = stringResource(R.string.feature_tools_read_speed, NumberFormat.getNumberInstance().format(state.speed))
                val speedDescription = stringResource(R.string.feature_tools_read_speed_description, speed)
                TextButton(
                    onClick = onSpeed,
                    modifier = Modifier
                        .widthIn(min = SpeedWidth)
                        .semantics { contentDescription = speedDescription },
                ) {
                    Text(speed, style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    IconButton(onClick = { onSkip(-1) }, enabled = state.index > 0) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.feature_tools_read_previous))
                    }
                    FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(PlayButton)) {
                        Icon(
                            imageVector = if (reading) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (reading) R.string.feature_tools_read_pause else R.string.feature_tools_read_play,
                            ),
                        )
                    }
                    IconButton(onClick = { onSkip(1) }, enabled = state.index < state.parts.lastIndex) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.feature_tools_read_next))
                    }
                }
                Row(Modifier.widthIn(min = SpeedWidth), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.feature_tools_read_stop))
                    }
                }
            }
        }
    }
}

/** Reading stops when the screen turns off, so it stays on while the voice speaks. */
@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

private val SpeedWidth = 72.dp
private val PlayButton = 56.dp
