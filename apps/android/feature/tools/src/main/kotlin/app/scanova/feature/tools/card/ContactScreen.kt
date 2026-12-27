package app.scanova.feature.tools.card

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.BannerTone
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.BottomActions
import app.scanova.feature.tools.common.PagePicture
import app.scanova.feature.tools.common.PictureAndFields
import app.scanova.feature.tools.common.message

/**
 * A business card and the contact read from it.
 *
 * @param onDone the contact was saved, or the person left.
 */
@Composable
internal fun ContactRoute(onDone: () -> Unit, viewModel: ContactViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Contacts apps that say so come back once the contact is saved.
    val contacts = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onDone()
    }
    val ready = state.content as? ContactContent.Ready

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_tools_contact_title), onBack = onDone) },
        bottomBar = {
            if (ready != null) {
                BottomActions {
                    PrimaryButton(
                        text = stringResource(R.string.feature_tools_contact_add),
                        onClick = {
                            try {
                                contacts.launch(ContactIntents.add(ready.entries))
                            } catch (e: ActivityNotFoundException) {
                                viewModel.onNoApp()
                            }
                        },
                        enabled = ContactDraft.isUsable(ready.entries),
                        icon = Icons.Rounded.PersonAdd,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val content = state.content) {
                ContactContent.Reading -> LoadingState(message = stringResource(R.string.feature_tools_contact_reading))
                is ContactContent.Failed -> ErrorState(message = content.error.message(), onRetry = viewModel::onRetry)
                is ContactContent.Ready -> PictureAndFields(
                    picture = { modifier ->
                        PagePicture(
                            key = "card",
                            description = stringResource(R.string.feature_tools_contact_picture),
                            load = viewModel::loadPage,
                            modifier = modifier,
                        )
                    },
                    fields = {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            if (state.noApp) {
                                MessageBanner(stringResource(R.string.feature_tools_contact_no_app))
                            } else if (content.nothingRead) {
                                MessageBanner(stringResource(R.string.feature_tools_contact_nothing_read), tone = BannerTone.Info)
                            }
                            content.entries.forEachIndexed { index, entry ->
                                ScanovaTextField(
                                    value = entry.value,
                                    onValueChange = { viewModel.onChange(index, it) },
                                    label = stringResource(entry.field.label),
                                    singleLine = entry.field != ContactField.ADDRESS,
                                    keyboardOptions = entry.field.keyboard.copy(
                                        imeAction = if (index == content.entries.lastIndex) ImeAction.Done else ImeAction.Next,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    },
                    // A card is wide and low; the details are what needs the room.
                    fieldsShare = 0.68f,
                )
            }
        }
    }
}

private val ContactField.label: Int
    @StringRes get() = when (this) {
        ContactField.NAME -> R.string.feature_tools_contact_name
        ContactField.JOB_TITLE -> R.string.feature_tools_contact_job
        ContactField.COMPANY -> R.string.feature_tools_contact_company
        ContactField.MOBILE -> R.string.feature_tools_contact_mobile
        ContactField.WORK_PHONE -> R.string.feature_tools_contact_work_phone
        ContactField.FAX -> R.string.feature_tools_contact_fax
        ContactField.EMAIL -> R.string.feature_tools_contact_email
        ContactField.WEBSITE -> R.string.feature_tools_contact_website
        ContactField.ADDRESS -> R.string.feature_tools_contact_address
    }

private val ContactField.keyboard: KeyboardOptions
    get() = when (this) {
        ContactField.MOBILE, ContactField.WORK_PHONE, ContactField.FAX -> KeyboardOptions(keyboardType = KeyboardType.Phone)
        ContactField.EMAIL -> KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false)
        ContactField.WEBSITE -> KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)
        ContactField.NAME, ContactField.JOB_TITLE, ContactField.COMPANY, ContactField.ADDRESS ->
            KeyboardOptions(capitalization = KeyboardCapitalization.Words)
    }
