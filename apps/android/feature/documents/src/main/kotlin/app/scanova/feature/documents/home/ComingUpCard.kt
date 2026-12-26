package app.scanova.feature.documents.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.scanova.core.data.reminders.ReminderState
import app.scanova.core.data.reminders.stateOn
import app.scanova.core.designsystem.component.ListRow
import app.scanova.core.designsystem.component.raisedCardColor
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.hairline
import app.scanova.feature.documents.common.reminderLine
import app.scanova.feature.documents.common.reminderText
import app.scanova.feature.documents.common.reminderTint
import java.time.LocalDate

/** The documents whose day is near; a tap opens the document, where the reminder can be settled or set. */
@Composable
internal fun ComingUpCard(items: List<ComingUp>, today: LocalDate, onOpenDocument: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = raisedCardColor(),
        border = hairline(),
    ) {
        Column {
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ComingUpRow(item, today, onClick = { onOpenDocument(item.document.id) })
            }
        }
    }
}

@Composable
private fun ComingUpRow(item: ComingUp, today: LocalDate, onClick: () -> Unit) {
    val resources = LocalResources.current
    val state = item.reminder.stateOn(today)
    ListRow(
        title = item.document.title,
        titleMaxLines = 2,
        supporting = if (item.offered) {
            stringResource(
                R.string.feature_documents_item_details,
                reminderText(resources, item.reminder, today),
                stringResource(R.string.feature_documents_coming_up_offer),
            )
        } else {
            reminderLine(resources, item.reminder, today)
        },
        leadingIcon = when {
            item.offered -> Icons.Rounded.Event
            state == ReminderState.LATER -> Icons.Rounded.Notifications
            else -> Icons.Rounded.NotificationsActive
        },
        leadingTint = if (item.offered) MaterialTheme.colorScheme.onSurfaceVariant else reminderTint(state),
        onClick = onClick,
    )
}
