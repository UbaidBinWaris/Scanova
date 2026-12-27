package app.scanova.feature.tools.receipts

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.export.ReceiptSpreadsheet
import app.scanova.core.data.model.Document
import app.scanova.core.designsystem.component.ButtonRow
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.BottomActions
import app.scanova.feature.tools.common.DocumentListState
import app.scanova.feature.tools.common.DocumentPicker
import app.scanova.feature.tools.common.DocumentThumbnail
import app.scanova.feature.tools.common.ShareIntents
import app.scanova.feature.tools.common.ThumbnailHeight
import app.scanova.feature.tools.common.ThumbnailWidth
import app.scanova.feature.tools.common.WorkingPanel
import app.scanova.feature.tools.common.message
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ReceiptsRoute(
    onClose: () -> Unit,
    onScan: () -> Unit,
    viewModel: ReceiptsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState by viewModel.listState.collectAsStateWithLifecycle()
    val query by viewModel.list.query.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    // The share sheet reports back when it closes; the temporary file is deleted then.
    val shareLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { viewModel.onShareFinished() }
    val chooserTitle = stringResource(R.string.feature_tools_share_chooser_title)
    LaunchedEffect(state.shareFile) {
        val file = state.shareFile ?: return@LaunchedEffect
        val intent = ShareIntents.forFiles(context, listOf(file), ReceiptSpreadsheet.MIME_TYPE, chooserTitle)
        viewModel.onShareLaunched()
        try {
            if (intent != null) shareLauncher.launch(intent) else viewModel.onShareFailed()
        } catch (e: ActivityNotFoundException) {
            viewModel.onShareFailed()
        }
    }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ReceiptSpreadsheet.MIME_TYPE), viewModel::onSaveTo)
    val savedText = stringResource(R.string.feature_tools_receipts_saved)
    LaunchedEffect(state.saved) {
        if (state.saved) {
            snackbarHostState.showSnackbar(savedText)
            viewModel.onSavedShown()
        }
    }

    val open = state.receipts.getOrNull(state.openIndex)
    BackHandler(enabled = open != null || state.step == ReceiptsStep.REVIEW || state.reading != null) { viewModel.onBack() }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ScanovaTopBar(
                title = when {
                    open != null -> stringResource(R.string.feature_tools_receipts_position, state.openIndex + 1, state.receipts.size)
                    state.step == ReceiptsStep.REVIEW -> stringResource(R.string.feature_tools_receipts_review_title)
                    else -> stringResource(R.string.feature_tools_receipts_title)
                },
                onBack = { if (!viewModel.onBack()) onClose() },
                actions = {
                    if (open != null) {
                        IconButton(onClick = { viewModel.onLeaveOut(open) }) {
                            Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = stringResource(R.string.feature_tools_receipts_leave_out))
                        }
                    }
                },
            )
        },
        bottomBar = {
            when {
                state.reading != null -> Unit
                open != null -> BottomActions {
                    QuietButton(
                        text = stringResource(R.string.feature_tools_receipts_previous),
                        onClick = { viewModel.onGoTo(-1) },
                        enabled = state.openIndex > 0,
                    )
                    val last = state.openIndex == state.receipts.lastIndex
                    PrimaryButton(
                        text = stringResource(if (last) R.string.feature_tools_action_done else R.string.feature_tools_receipts_next),
                        onClick = { viewModel.onGoTo(1) },
                        modifier = Modifier.weight(1f),
                    )
                }
                state.step == ReceiptsStep.PICK -> BottomActions(above = { PickHint(state.selection.size) }) {
                    PrimaryButton(
                        text = stringResource(R.string.feature_tools_receipts_read),
                        onClick = viewModel::onRead,
                        enabled = state.selection.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    )
                }
                state.receipts.isNotEmpty() -> BottomActions {
                    ButtonRow {
                        SecondaryButton(
                            text = stringResource(R.string.feature_tools_receipts_save),
                            onClick = {
                                try {
                                    saveLauncher.launch(viewModel.fileName())
                                } catch (e: ActivityNotFoundException) {
                                    viewModel.onSaveFailed()
                                }
                            },
                            enabled = !state.writing,
                            icon = Icons.Rounded.Download,
                        )
                        PrimaryButton(
                            text = stringResource(R.string.feature_tools_receipts_share),
                            onClick = viewModel::onShare,
                            enabled = !state.writing,
                            icon = Icons.Rounded.Share,
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val reading = state.reading
            when {
                reading != null -> WorkingPanel(
                    title = stringResource(R.string.feature_tools_receipts_reading),
                    detail = stringResource(R.string.feature_tools_progress_pages, reading.done, reading.total).takeIf { reading.total > 0 },
                    progress = reading,
                    onCancel = viewModel::onStop,
                )
                open != null -> ReceiptEditor(open, onChange = viewModel::onChange, loadPage = viewModel::loadPage)
                state.step == ReceiptsStep.PICK -> DocumentPicker(
                    state = listState,
                    query = query,
                    onQueryChange = viewModel.list::onQueryChange,
                    onDocumentClick = viewModel::onToggle,
                    loadCover = viewModel.covers::cover,
                    onScan = onScan,
                    onRetry = viewModel.list::onRetry,
                    selection = state.selection.map { it.id },
                    contentPadding = PaddingValues(Spacing.lg),
                    header = {
                        val receipts = (listState as? DocumentListState.Ready)?.documents.orEmpty().filter(ReceiptsViewModel::isReceipt)
                        if (query.isBlank() && receipts.isNotEmpty()) {
                            item(key = "receipts", contentType = "receipts") {
                                ReceiptsInLibrary(receipts, state.selection, onPickAll = { viewModel.onPickAll(receipts) })
                            }
                        }
                    },
                )
                else -> ReceiptList(state, loadPicture = viewModel::thumbnail, onOpen = viewModel::onOpen)
            }
            if (state.writing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun PickHint(picked: Int) {
    Text(
        text = if (picked == 0) {
            stringResource(R.string.feature_tools_receipts_pick_hint)
        } else {
            pluralStringResource(R.plurals.feature_tools_merge_selected, picked, picked)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** "12 receipts in your library", and all of them at once. */
@Composable
private fun ReceiptsInLibrary(receipts: List<Document>, selection: List<PickedDocument>, onPickAll: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = pluralStringResource(R.plurals.feature_tools_receipts_in_library, receipts.size, receipts.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        QuietButton(
            text = stringResource(R.string.feature_tools_receipts_pick_all),
            onClick = onPickAll,
            enabled = receipts.any { receipt -> selection.none { it.id == receipt.id } },
        )
    }
}

@Composable
private fun ReceiptList(state: ReceiptsUiState, loadPicture: suspend (ReceiptEntry) -> Bitmap?, onOpen: (ReceiptEntry) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val width = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth()
        state.error?.let { error ->
            item(key = "error") {
                val text = when (error) {
                    SpreadsheetError.NO_APP -> R.string.feature_tools_share_error_no_app
                    SpreadsheetError.NOT_SAVED -> R.string.feature_tools_receipts_save_failed
                }
                MessageBanner(text = stringResource(text), modifier = width)
            }
        }
        items(state.unread, key = { "unread_${it.title}_${it.hashCode()}" }) { unread ->
            MessageBanner(text = stringResource(R.string.feature_tools_receipts_unread, unread.title, unread.error.message()), modifier = width)
        }
        if (state.receipts.isEmpty()) {
            item(key = "none") {
                Text(
                    text = stringResource(R.string.feature_tools_receipts_none_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = width.padding(top = Spacing.md),
                )
            }
            return@LazyColumn
        }
        item(key = "sums") { Sums(state.receipts, width.padding(bottom = Spacing.md)) }
        items(state.receipts, key = { it.id }) { receipt ->
            ReceiptRow(receipt, loadPicture, onClick = { onOpen(receipt) }, modifier = width)
        }
    }
}

/** What the receipts add up to, for each currency, and what is left to do. */
@Composable
private fun Sums(receipts: List<ReceiptEntry>, modifier: Modifier) {
    val sums = remember(receipts) { ReceiptSpreadsheet.sums(ReceiptEntries.lines(receipts) { title, _ -> title }) }
    val incomplete = receipts.count { !it.isComplete }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            text = pluralStringResource(R.plurals.feature_tools_receipts_count, receipts.size, receipts.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        sums.forEach { (currency, sum) ->
            Text(text = money(sum, currency), style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            text = if (incomplete > 0) {
                pluralStringResource(R.plurals.feature_tools_receipts_incomplete, incomplete, incomplete)
            } else {
                stringResource(R.string.feature_tools_receipts_check_hint)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReceiptRow(receipt: ReceiptEntry, loadPicture: suspend (ReceiptEntry) -> Bitmap?, onClick: () -> Unit, modifier: Modifier) {
    ScanovaCard(modifier = modifier, contentPadding = PaddingValues()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            DocumentThumbnail(
                documentId = receipt.id,
                loadCover = { loadPicture(receipt) },
                modifier = Modifier.size(width = ThumbnailWidth, height = ThumbnailHeight),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                OrMissing(
                    text = receipt.shop,
                    missing = R.string.feature_tools_receipts_no_shop,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
                OrMissing(
                    text = receipt.date?.let(::formatDay).orEmpty(),
                    missing = R.string.feature_tools_receipts_no_date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                OrMissing(
                    text = receipt.total?.let { money(it, receipt.currency) }.orEmpty(),
                    missing = R.string.feature_tools_receipts_no_total,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (receipt.total != null && receipt.currency.isBlank()) {
                    OrMissing("", R.string.feature_tools_receipts_no_currency, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun OrMissing(
    text: String,
    missing: Int,
    style: TextStyle,
    color: Color,
    maxLines: Int = 1,
) {
    Text(
        text = text.ifBlank { stringResource(missing) },
        style = style,
        color = if (text.isBlank()) MaterialTheme.colorScheme.error else color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

internal fun formatDay(day: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)

/** An amount as the phone's language writes it, with its currency: "PKR 1,850.00", "€12.50". */
internal fun money(amount: BigDecimal, currency: String): String {
    val known = currencyOf(currency)
    val format = if (known != null) NumberFormat.getCurrencyInstance().apply { this.currency = known } else NumberFormat.getNumberInstance()
    // "3,680" as it was read, but "10.00" for ten with cents.
    format.minimumFractionDigits = if (amount.scale() > 0) maxOf(2, amount.scale()) else 0
    format.maximumFractionDigits = maxOf(2, amount.scale())
    val text = if (known == null && currency.isNotBlank()) "$currency${format.format(amount)}" else format.format(amount)
    // "PKR3,680" is hard to read.
    return text.replace(BETWEEN_LETTERS_AND_DIGITS, "\u00A0")
}

private val BETWEEN_LETTERS_AND_DIGITS = Regex("(?<=\\p{L})(?=\\d)|(?<=\\d)(?=\\p{L})")
