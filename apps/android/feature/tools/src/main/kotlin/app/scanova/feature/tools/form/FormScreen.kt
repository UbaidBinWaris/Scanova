package app.scanova.feature.tools.form

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.forms.NoFormReason
import app.scanova.core.designsystem.component.EmptyState
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.DocumentBuilder
import app.scanova.feature.tools.common.PasswordPanel
import app.scanova.feature.tools.common.WorkingPanel
import app.scanova.feature.tools.common.message
import app.scanova.feature.tools.pick.PickDocumentRoute

/**
 * Fill in a PDF form: pick it, tap its fields and type, save the result as a
 * new document. A PDF without fields can be written on instead.
 *
 * @param onWriteOn opens a document's page editor, for a signature or to write on the page.
 */
@Composable
internal fun FormRoute(
    onClose: () -> Unit,
    onScan: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onWriteOn: (String) -> Unit,
    viewModel: FormViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.exit) {
        when (val exit = state.exit ?: return@LaunchedEffect) {
            FormExit.Close -> onClose()
            is FormExit.Open -> onOpenDocument(exit.documentId)
            is FormExit.WriteOn -> onWriteOn(exit.documentId)
        }
        viewModel.onExitHandled()
    }

    if (state.stage == FormStage.PickDocument) {
        BackHandler(onBack = viewModel::onBack)
        PickDocumentRoute(
            title = R.string.feature_tools_form,
            hint = R.string.feature_tools_form_pick_hint,
            onBack = viewModel::onBack,
            onScan = onScan,
            onPicked = viewModel::onDocumentPicked,
        )
        return
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), viewModel::onFilePicked)
    val chooseFile = {
        try {
            filePicker.launch(arrayOf(DocumentBuilder.PDF_MIME))
        } catch (e: ActivityNotFoundException) {
            viewModel.onPickerUnavailable()
        }
    }

    val snackbar = remember { SnackbarHostState() }
    val error = state.error?.message()
    LaunchedEffect(error) {
        if (error == null) return@LaunchedEffect
        snackbar.showSnackbar(error)
        viewModel.onErrorShown()
    }

    val form = state.form
    val fillingIn = state.stage == FormStage.FillingIn && form != null
    BackHandler(enabled = state.stage != FormStage.Start, onBack = viewModel::onBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ScanovaTopBar(
                title = if (fillingIn) form.title else stringResource(R.string.feature_tools_form),
                onBack = viewModel::onBack,
            )
        },
        bottomBar = {
            if (fillingIn) {
                FieldBar(
                    form = form,
                    onType = viewModel::onType,
                    onPress = viewModel::onPress,
                    onOption = viewModel::onOption,
                    onStep = viewModel::onStep,
                    onCloseField = viewModel::onCloseField,
                    onSave = viewModel::onSave,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val stage = state.stage) {
                FormStage.Start -> EmptyState(
                    icon = Icons.Rounded.EditNote,
                    title = stringResource(R.string.feature_tools_form_start_title),
                    body = stringResource(R.string.feature_tools_form_start_body),
                    actionLabel = stringResource(R.string.feature_tools_form_choose_file),
                    onAction = chooseFile,
                    otherLabel = stringResource(R.string.feature_tools_form_choose_document),
                    onOther = viewModel::onChooseDocument,
                )
                FormStage.Opening -> LoadingState(message = stringResource(R.string.feature_tools_form_opening))
                is FormStage.Locked -> PasswordPanel(
                    fileName = stage.fileName,
                    attempt = stage.attempt,
                    onUnlock = viewModel::onPassword,
                    cancelLabel = stringResource(R.string.feature_tools_form_choose_other),
                    onCancel = viewModel::onStartOver,
                )
                is FormStage.NotAForm -> NotAForm(
                    reason = stage.reason,
                    onWriteOnPages = viewModel::onWriteOnPages,
                    onChooseOther = viewModel::onStartOver,
                )
                is FormStage.Failed -> ErrorState(
                    message = stage.error.message(),
                    retryLabel = stringResource(R.string.feature_tools_form_choose_other),
                    onRetry = viewModel::onStartOver,
                )
                is FormStage.Saving -> WorkingPanel(
                    title = stringResource(R.string.feature_tools_form_saving),
                    detail = stage.progress.takeIf { it.total > 1 }?.let {
                        stringResource(R.string.feature_tools_progress_pages, it.done.coerceAtLeast(1), it.total)
                    },
                    progress = stage.progress,
                    onCancel = viewModel::onBack,
                )
                FormStage.FillingIn -> if (form != null) {
                    FormPages(form = form, loadPage = viewModel::page, onField = viewModel::onField, onCloseField = viewModel::onCloseField)
                }
                // Has a screen of its own, above.
                FormStage.PickDocument -> Unit
            }
        }
    }

    if (state.confirmingLeave) {
        AlertDialog(
            onDismissRequest = viewModel::onLeaveDismissed,
            title = { Text(stringResource(R.string.feature_tools_form_leave_title)) },
            text = { Text(stringResource(R.string.feature_tools_form_leave_body)) },
            confirmButton = {
                QuietButton(
                    text = stringResource(R.string.feature_tools_form_leave_confirm),
                    onClick = viewModel::onLeaveConfirmed,
                    destructive = true,
                )
            },
            dismissButton = {
                QuietButton(text = stringResource(R.string.feature_tools_form_leave_dismiss), onClick = viewModel::onLeaveDismissed)
            },
        )
    }
}

/** Why there is nothing to fill in, and what can be done instead. */
@Composable
private fun NotAForm(reason: NoFormReason, onWriteOnPages: () -> Unit, onChooseOther: () -> Unit) {
    val chooseOther = stringResource(R.string.feature_tools_form_choose_other)
    if (reason == NoFormReason.ADOBE_ONLY) {
        // Its pages only say "Please wait": writing on them helps nobody.
        EmptyState(
            icon = Icons.Rounded.EditNote,
            title = stringResource(R.string.feature_tools_form_adobe_title),
            body = stringResource(R.string.feature_tools_form_adobe_body),
            actionLabel = chooseOther,
            onAction = onChooseOther,
        )
        return
    }
    val old = reason == NoFormReason.OLD_ANDROID
    EmptyState(
        icon = Icons.Rounded.EditNote,
        title = stringResource(if (old) R.string.feature_tools_form_old_title else R.string.feature_tools_form_none_title),
        body = stringResource(if (old) R.string.feature_tools_form_old_body else R.string.feature_tools_form_none_body),
        actionLabel = stringResource(R.string.feature_tools_form_write_on),
        onAction = onWriteOnPages,
        otherLabel = chooseOther,
        onOther = onChooseOther,
    )
}
