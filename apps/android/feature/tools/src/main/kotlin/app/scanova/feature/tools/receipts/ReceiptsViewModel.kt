package app.scanova.feature.tools.receipts

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.coroutines.ApplicationScope
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.export.ExportNames
import app.scanova.core.data.export.ReceiptSpreadsheet
import app.scanova.core.data.export.SpreadsheetWords
import app.scanova.core.data.model.Document
import app.scanova.core.data.storage.ExportFiles
import app.scanova.core.ml.insight.DocumentType
import app.scanova.core.ml.insight.ReceiptReader
import app.scanova.core.ml.text.PageReader
import app.scanova.core.ml.text.TextRows
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.CoverLoader
import app.scanova.feature.tools.common.DocumentBuilder
import app.scanova.feature.tools.common.DocumentList
import app.scanova.feature.tools.common.DocumentListState
import app.scanova.feature.tools.common.ToolError
import app.scanova.feature.tools.common.WorkProgress
import app.scanova.feature.tools.common.formatDate
import app.scanova.feature.tools.common.toToolError
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ReceiptsStep { PICK, REVIEW }

/** A picked document that could not be read, and why. */
internal data class UnreadDocument(val title: String, val error: ToolError)

/** What went wrong with the finished spreadsheet. */
internal enum class SpreadsheetError { NO_APP, NOT_SAVED }

internal data class ReceiptsUiState(
    val step: ReceiptsStep = ReceiptsStep.PICK,
    val selection: List<PickedDocument> = emptyList(),
    val receipts: List<ReceiptEntry> = emptyList(),
    val unread: List<UnreadDocument> = emptyList(),
    /** The receipt being looked at and corrected ([ReceiptEntry.id]). */
    val open: String? = null,
    /** Pages are being read. */
    val reading: WorkProgress? = null,
    /** The spreadsheet is being written. */
    val writing: Boolean = false,
    /** A finished spreadsheet for the share sheet. */
    val shareFile: File? = null,
    val saved: Boolean = false,
    val error: SpreadsheetError? = null,
) {
    val openIndex: Int get() = receipts.indexOfFirst { it.id == open }
}

/**
 * Receipts to a spreadsheet: pick scanned receipts, let the phone read shop,
 * date and total, correct what it got wrong, and share or save an Excel file.
 * Everything happens on the phone; the documents are not changed.
 */
@HiltViewModel
internal class ReceiptsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext private val context: Context,
    documents: DocumentRepository,
    private val builder: DocumentBuilder,
    private val reader: PageReader,
    private val exports: ExportFiles,
    private val dispatchers: AppDispatchers,
    private val clock: TimeSource,
    @ApplicationScope private val applicationScope: CoroutineScope,
    val covers: CoverLoader,
) : ViewModel() {

    val list = DocumentList(documents, viewModelScope)

    /** The library with the receipts first, as long as nothing is searched for. */
    val listState: StateFlow<DocumentListState> = list.state
        .map { state ->
            if (state is DocumentListState.Ready && state.query.isBlank()) state.copy(documents = state.documents.sortedByDescending(::isReceipt)) else state
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DocumentListState.Loading)

    private val mutableState = MutableStateFlow(restored())
    val state: StateFlow<ReceiptsUiState> = mutableState.asStateFlow()

    private var job: Job? = null

    /** The temporary spreadsheet of a share, until it is deleted. */
    private var pendingFile: File? = null

    // ── Picking ─────────────────────────────────────────────────────────

    fun onToggle(document: Document) = change { current ->
        val picked = current.selection.any { it.id == document.id }
        current.copy(
            selection = if (picked) current.selection.filterNot { it.id == document.id } else current.selection + document.picked(),
        )
    }

    /** Picks every document recognised as a receipt, next to what is picked already. */
    fun onPickAll(documents: List<Document>) = change { current ->
        val picked = current.selection.map { it.id }.toSet()
        current.copy(selection = current.selection + documents.filter { isReceipt(it) && it.id !in picked }.map { it.picked() })
    }

    fun onRead() {
        val current = state.value
        if (current.reading != null || current.selection.isEmpty()) return
        // What was read and corrected before stays, when only another document was added.
        val wanted = current.selection.map { it.id }.toSet()
        val kept = current.receipts.filter { it.documentId in wanted }
        val unread = current.selection.filter { document -> kept.none { it.documentId == document.id } }
        if (unread.isEmpty()) {
            change { it.copy(step = ReceiptsStep.REVIEW, receipts = kept, unread = emptyList()) }
            return
        }
        val total = unread.sumOf { it.pageCount }
        change { it.copy(reading = WorkProgress(0, total), error = null, saved = false) }
        job = viewModelScope.launch {
            val found = ArrayList<ReceiptEntry>()
            val failed = ArrayList<UnreadDocument>()
            val home = homeCurrency()
            var done = 0
            for (document in unread) {
                val before = done
                try {
                    val pages = builder.readPages(document.id) { jpeg ->
                        TextRows.of(reader.words(jpeg)).also {
                            done++
                            mutableState.update { it.copy(reading = WorkProgress(done.coerceAtMost(total), total)) }
                        }
                    }
                    found += ReceiptEntries.of(document, ReceiptReader.receipts(pages, home))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failed += UnreadDocument(document.title, e.toToolError())
                }
                done = before + document.pageCount
            }
            change { it.copy(step = ReceiptsStep.REVIEW, receipts = ReceiptEntries.arranged(kept + found, home), unread = failed, reading = null) }
        }
    }

    fun onStop() {
        job?.cancel()
        job = null
        change { it.copy(reading = null) }
    }

    // ── Checking ────────────────────────────────────────────────────────

    fun onOpen(entry: ReceiptEntry) = change { it.copy(open = entry.id) }

    /** To the receipt [by] places further, or back to the list after the last one. */
    fun onGoTo(by: Int) = change { it.copy(open = it.receipts.getOrNull(it.openIndex + by)?.id) }

    fun onChange(entry: ReceiptEntry) = change { current ->
        current.copy(receipts = current.receipts.map { if (it.id == entry.id) entry else it }, saved = false)
    }

    /** Leaves a receipt out of the spreadsheet; its document stays in the library. */
    fun onLeaveOut(entry: ReceiptEntry) = change { current ->
        val index = current.receipts.indexOfFirst { it.id == entry.id }
        val left = current.receipts.filterNot { it.id == entry.id }
        current.copy(
            receipts = left,
            open = left.getOrNull(index)?.id,
            step = if (left.isEmpty()) ReceiptsStep.PICK else current.step,
            selection = current.selection.filter { document -> document.id != entry.documentId || left.any { it.documentId == document.id } },
        )
    }

    suspend fun loadPage(entry: ReceiptEntry): Bitmap? = builder.loadPage(entry.documentId, entry.page)

    /** The page a receipt is on, small. */
    suspend fun thumbnail(entry: ReceiptEntry): Bitmap? = covers.page(entry.documentId, entry.page)

    /** One step back. Returns false when that leaves the tool. */
    fun onBack(): Boolean {
        val current = state.value
        when {
            current.reading != null -> onStop()
            current.open != null -> change { it.copy(open = null) }
            current.step == ReceiptsStep.REVIEW -> change { it.copy(step = ReceiptsStep.PICK, error = null, saved = false) }
            else -> return false
        }
        return true
    }

    // ── The spreadsheet ─────────────────────────────────────────────────

    /** The name suggested for the file, with today's date. */
    fun fileName(): String = ExportNames.spreadsheet(context.getString(R.string.feature_tools_receipts_file_name, formatDate(clock.now())))

    fun onShare() {
        if (state.value.writing || state.value.receipts.isEmpty()) return
        change { it.copy(writing = true, error = null, saved = false) }
        viewModelScope.launch {
            val file = withContext(dispatchers.io) {
                var directory: File? = null
                try {
                    directory = exports.newDirectory()
                    File(directory, fileName()).also { target -> target.outputStream().use(::write) }
                } catch (e: IOException) {
                    ScanovaLog.warn(TAG, "spreadsheet_failed", e)
                    directory?.let(exports::deleteDirectory)
                    null
                } catch (e: IllegalStateException) {
                    ScanovaLog.warn(TAG, "spreadsheet_no_directory", e)
                    null
                }
            }
            pendingFile = file
            change { it.copy(writing = false, shareFile = file, error = if (file == null) SpreadsheetError.NOT_SAVED else null) }
        }
    }

    /** The share sheet is open; do not open it twice. */
    fun onShareLaunched() = change { it.copy(shareFile = null) }

    /** The share sheet returned: the temporary copy goes. */
    fun onShareFinished() = discardPending()

    fun onShareFailed() {
        discardPending()
        change { it.copy(error = SpreadsheetError.NO_APP) }
    }

    /** Writes the spreadsheet to [target], a file made with the system's "save" screen. */
    fun onSaveTo(target: Uri?) {
        if (target == null || state.value.writing) return
        change { it.copy(writing = true, error = null, saved = false) }
        viewModelScope.launch {
            val ok = withContext(dispatchers.io) {
                try {
                    context.contentResolver.openOutputStream(target)?.use(::write) != null
                } catch (e: IOException) {
                    ScanovaLog.warn(TAG, "spreadsheet_save_failed", e)
                    false
                } catch (e: SecurityException) {
                    ScanovaLog.warn(TAG, "spreadsheet_save_denied", e)
                    false
                }
            }
            change { it.copy(writing = false, saved = ok, error = if (ok) null else SpreadsheetError.NOT_SAVED) }
        }
    }

    fun onSaveFailed() = change { it.copy(error = SpreadsheetError.NOT_SAVED) }

    fun onSavedShown() = change { it.copy(saved = false) }

    private fun write(output: OutputStream) {
        val lines = ReceiptEntries.lines(state.value.receipts) { title, page -> context.getString(R.string.feature_tools_receipts_document_page, title, page) }
        val words = SpreadsheetWords(
            sheet = context.getString(R.string.feature_tools_receipts_sheet),
            date = context.getString(R.string.feature_tools_receipts_date),
            shop = context.getString(R.string.feature_tools_receipts_shop),
            total = context.getString(R.string.feature_tools_receipts_total),
            currency = context.getString(R.string.feature_tools_receipts_currency),
            document = context.getString(R.string.feature_tools_receipts_document),
            sum = context.getString(R.string.feature_tools_receipts_sum),
        )
        ReceiptSpreadsheet.write(lines, words, output)
    }

    private fun discardPending() {
        val directory = pendingFile?.parentFile ?: return
        pendingFile = null
        applicationScope.launch(dispatchers.io) { exports.deleteDirectory(directory) }
    }

    // ── State that survives ─────────────────────────────────────────────

    private inline fun change(block: (ReceiptsUiState) -> ReceiptsUiState) {
        mutableState.update(block)
        val now = state.value
        savedState[KEY_PICKED] = ReceiptEntries.savePicked(now.selection)
        savedState[KEY_RECEIPTS] = ReceiptEntries.save(now.receipts)
        savedState[KEY_REVIEWING] = now.step == ReceiptsStep.REVIEW
    }

    private fun restored(): ReceiptsUiState {
        val receipts = ReceiptEntries.restore(savedState.get<ArrayList<String>>(KEY_RECEIPTS).orEmpty())
        return ReceiptsUiState(
            step = if (receipts.isNotEmpty() && savedState[KEY_REVIEWING] ?: false) ReceiptsStep.REVIEW else ReceiptsStep.PICK,
            selection = ReceiptEntries.restorePicked(savedState.get<ArrayList<String>>(KEY_PICKED).orEmpty()),
            receipts = receipts,
        )
    }

    override fun onCleared() {
        job?.cancel()
        covers.clear()
        discardPending()
    }

    private fun Document.picked() = PickedDocument(id, title, pageCount)

    companion object {
        private const val TAG = "Receipts"
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val KEY_PICKED = "receipts_picked"
        private const val KEY_RECEIPTS = "receipts_read"
        private const val KEY_REVIEWING = "receipts_reviewing"

        fun isReceipt(document: Document): Boolean = DocumentType.fromTags(document.tags) == DocumentType.RECEIPT
    }
}
