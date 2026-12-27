package app.scanova.feature.documents.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContactPage
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.reminders.ReminderState
import app.scanova.core.data.reminders.stateOn
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.raisedCardColor
import app.scanova.core.designsystem.theme.IconSizes
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.ml.insight.DocumentType
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.documentType
import app.scanova.feature.documents.common.hairline
import app.scanova.feature.documents.common.rememberToday
import app.scanova.feature.documents.common.reminderLine
import app.scanova.feature.documents.common.reminderTint

/** What can be done from [DocumentExtras]. */
internal class ExtrasActions(
    val onEditReminder: () -> Unit,
    val onReminderDone: () -> Unit,
    val onAcceptSuggestion: () -> Unit,
    val onDismissSuggestion: () -> Unit,
    val onTurnOnNotifications: () -> Unit,
    val onEditNote: () -> Unit,
    val onAddContact: () -> Unit,
)

/**
 * The document's reminder, or the date the phone found on it, its note, and for a business
 * card the way to the contacts. Nothing at all
 * for a document without any: the page below needs the room.
 */
@Composable
internal fun DocumentExtras(document: Document, notificationsOff: Boolean, enabled: Boolean, actions: ExtrasActions) {
    val today = rememberToday()
    val reminder = document.reminder
    // A date that has passed since it was read is no use as a reminder.
    val suggestion = document.suggestedReminder?.takeIf { it.date >= today }
    val isCard = documentType(document) == DocumentType.BUSINESS_CARD
    if (reminder == null && suggestion == null && document.note.isEmpty() && !isCard) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = raisedCardColor(),
        border = hairline(),
    ) {
        Column {
            if (isCard) {
                CardRow(enabled, actions.onAddContact)
                if (reminder != null || suggestion != null || document.note.isNotEmpty()) RowDivider()
            }
            if (reminder != null) {
                ReminderRow(reminder, reminder.stateOn(today), reminderLine(LocalResources.current, reminder, today), enabled, actions)
                if (notificationsOff) NotificationsOffRow(actions.onTurnOnNotifications)
            } else if (suggestion != null) {
                SuggestionRow(reminderLine(LocalResources.current, suggestion, today), enabled, actions)
            }
            if (document.note.isNotEmpty()) {
                if (reminder != null || suggestion != null) RowDivider()
                ExtrasRow(
                    icon = Icons.AutoMirrored.Rounded.StickyNote2,
                    text = document.note,
                    // A note can be long; opening it shows the rest.
                    maxLines = 2,
                    onClick = actions.onEditNote,
                    onClickLabel = stringResource(R.string.feature_documents_note_edit),
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
private fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

@Composable
private fun CardRow(enabled: Boolean, onAddContact: () -> Unit) {
    ExtrasRow(icon = Icons.Rounded.ContactPage, text = stringResource(R.string.feature_documents_card), enabled = enabled) {
        QuietButton(text = stringResource(R.string.feature_documents_card_add), onClick = onAddContact, enabled = enabled)
    }
}

@Composable
private fun ReminderRow(reminder: Reminder, state: ReminderState, line: String, enabled: Boolean, actions: ExtrasActions) {
    ExtrasRow(
        icon = if (state == ReminderState.LATER) Icons.Rounded.Notifications else Icons.Rounded.NotificationsActive,
        tint = reminderTint(state),
        text = line,
        onClick = actions.onEditReminder,
        onClickLabel = stringResource(R.string.feature_documents_reminder_change),
        enabled = enabled,
    ) {
        QuietButton(
            text = stringResource(R.string.feature_documents_reminder_done),
            onClick = actions.onReminderDone,
            enabled = enabled,
        )
    }
}

/** What the phone found on the document. Nothing is set until the user says so. */
@Composable
private fun SuggestionRow(line: String, enabled: Boolean, actions: ExtrasActions) {
    ExtrasRow(
        icon = Icons.Rounded.Event,
        text = line,
        supporting = stringResource(R.string.feature_documents_reminder_suggested),
        enabled = enabled,
    ) {
        QuietButton(
            text = stringResource(R.string.feature_documents_reminder_accept),
            onClick = actions.onAcceptSuggestion,
            enabled = enabled,
        )
        IconButton(onClick = actions.onDismissSuggestion, enabled = enabled) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.feature_documents_reminder_dismiss))
        }
    }
}

@Composable
private fun NotificationsOffRow(onTurnOn: () -> Unit) {
    ExtrasRow(
        icon = Icons.Rounded.NotificationsOff,
        tint = reminderTint(ReminderState.SOON),
        text = stringResource(R.string.feature_documents_notifications_off),
    ) {
        QuietButton(text = stringResource(R.string.feature_documents_notifications_turn_on), onClick = onTurnOn)
    }
}

/** An icon, a text, and what can be done; the text itself is a button when [onClick] is given. */
@Composable
private fun ExtrasRow(
    icon: ImageVector,
    text: String,
    maxLines: Int = Int.MAX_VALUE,
    supporting: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = Spacing.xs)) {
        Row(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (onClick == null) {
                        Modifier
                    } else {
                        Modifier.clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                    },
                )
                .heightIn(min = MinTouchTarget)
                .padding(start = Spacing.md, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconSizes.inRowTile))
            Column {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (supporting != null) {
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        trailing()
    }
}
