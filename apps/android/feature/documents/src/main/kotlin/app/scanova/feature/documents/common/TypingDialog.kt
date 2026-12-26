package app.scanova.feature.documents.common

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import app.scanova.core.designsystem.theme.Spacing

/**
 * A dialog with something to type. Unlike a plain [AlertDialog] it shrinks to the space above the
 * keyboard, so its buttons stay in reach; [text] has to scroll for that.
 */
@Composable
internal fun TypingDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        modifier = Modifier
            .imePadding()
            .padding(vertical = Spacing.lg),
        // Only then does the dialog learn how high the keyboard is.
        properties = DialogProperties(decorFitsSystemWindows = false),
    )
}
