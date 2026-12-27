package app.scanova.feature.tools.importer

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.documents.PageDraft
import app.scanova.core.data.export.PdfPages
import app.scanova.core.data.forms.FormOpening
import app.scanova.core.data.forms.PdfForms
import app.scanova.core.data.model.AppTool
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.CreatedDocument
import app.scanova.feature.tools.common.DocumentBuilder
import app.scanova.feature.tools.common.ToolError
import app.scanova.feature.tools.common.ToolException
import app.scanova.feature.tools.common.WorkProgress
import app.scanova.feature.tools.common.formatDate
import app.scanova.feature.tools.common.toToolError
import app.scanova.feature.tools.navigation.ToolFlowDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface ImportStage {
    /** The system picker is (about to be) open. */
    data object Picking : ImportStage

    /** Importing file [fileNumber] of [fileCount]; [progress] counts its pages. */
    data class Working(val fileName: String?, val fileNumber: Int, val fileCount: Int, val progress: WorkProgress) : ImportStage

    /** A PDF asks for its password; [attempt] counts the wrong ones given. The import waits. */
    data class Locked(val fileName: String?, val attempt: Int) : ImportStage

    /** The one PDF picked is a form: fill it in now, or import it as it is? The import waits. */
    data class OfferForm(val uri: String, val fileName: String?) : ImportStage

    data class Failed(val error: ToolError) : ImportStage

    /**
     * Shown before leaving: the documents made from PDFs, the files that were
     * skipped, and [pictures] still to be scanned (content URIs as strings).
     */
    data class Done(val documents: List<CreatedDocument>, val skipped: List<ToolError>, val pictures: List<String>) : ImportStage
}

/** Where to go when the import is over. */
internal sealed interface ImportExit {
    data class Open(val documentId: String) : ImportExit

    /** Pictures were picked: they go to the scanner, which trims, straightens and enhances each like a photo it took. */
    data class ScanPictures(val uris: List<String>) : ImportExit

    /** The picked PDF (a content URI) is a form to fill in instead of a document to import. */
    data class FillForm(val uri: String) : ImportExit

    data object Close : ImportExit
}

internal data class ImportUiState(
    val stage: ImportStage = ImportStage.Picking,
    /** The picker should be opened now (once). */
    val launchPicker: Boolean = false,
    val exit: ImportExit? = null,
)

/**
 * Imports files from the system file picker, or shared by another app. Each PDF becomes a document of
 * its own, titled after its file; pictures are handed to the scanner's photo
 * import (they become pages of one scan, found and trimmed like camera
 * photos). A PDF locked with a password is imported without it, once the
 * password is given. A file that cannot be read is skipped and reported;
 * nothing half-imported is kept.
 */
@HiltViewModel
internal class ImportViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val builder: DocumentBuilder,
    private val forms: PdfForms,
    private val dispatchers: AppDispatchers,
    private val clock: TimeSource,
) : ViewModel() {

    /** Files shared from another app; empty: the user picks them here. */
    private val handedOver: List<String> = savedStateHandle.toRoute<ToolFlowDestination>().files

    /** "Unlock PDF": the person wants the PDF without its password, not to fill it in. */
    private val unlocking = savedStateHandle.toRoute<ToolFlowDestination>().tool == AppTool.UNLOCK_PDF

    private val mutableState = MutableStateFlow(
        ImportUiState(launchPicker = handedOver.isEmpty() && savedStateHandle.get<Boolean>(KEY_PICKER_SHOWN) != true),
    )
    val state: StateFlow<ImportUiState> = mutableState.asStateFlow()

    private var job: Job? = null

    /** What the running import waits for: a password (null: leave the file out), or "import the form as it is". */
    private var password: CompletableDeferred<String?>? = null
    private var importAsItIs: CompletableDeferred<Unit>? = null

    init {
        // Once: after a process restart the same files would be imported a second time.
        if (handedOver.isNotEmpty() && savedStateHandle.get<Boolean>(KEY_HANDOVER_STARTED) != true) {
            savedStateHandle[KEY_HANDOVER_STARTED] = true
            onPicked(handedOver.map(String::toUri))
        }
    }

    /** The picker is open; after a process restart its result still arrives, so it is not opened again. */
    fun onPickerLaunched() {
        savedStateHandle[KEY_PICKER_SHOWN] = true
        mutableState.update { it.copy(launchPicker = false) }
    }

    /** No app can pick files (should not happen on a phone with Google's or the system's picker). */
    fun onPickerUnavailable() {
        mutableState.update { it.copy(launchPicker = false, stage = ImportStage.Failed(ToolError.Unreadable(null))) }
    }

    fun onPicked(uris: List<Uri>) {
        if (uris.isEmpty()) {
            // Backed out of the picker: nothing to do here.
            if (state.value.stage == ImportStage.Picking) mutableState.update { it.copy(exit = ImportExit.Close) }
            return
        }
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val stage = try {
                importFiles(uris)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ImportStage.Failed(e.toToolError())
            }
            mutableState.update { it.copy(stage = stage, exit = exitAfter(stage)) }
        }
    }

    fun onPassword(typed: String) {
        password?.complete(typed)
    }

    /** No password for this PDF: it is left out, and said so at the end. */
    fun onSkipLocked() {
        password?.complete(null)
    }

    fun onFillForm() {
        val offer = state.value.stage as? ImportStage.OfferForm ?: return
        job?.cancel()
        mutableState.update { it.copy(exit = ImportExit.FillForm(offer.uri)) }
    }

    fun onImportForm() {
        importAsItIs?.complete(Unit)
    }

    /** Pick again after a failure. */
    fun onRetry() {
        savedStateHandle[KEY_PICKER_SHOWN] = false
        mutableState.update { it.copy(stage = ImportStage.Picking, launchPicker = true) }
    }

    /** "Scan N pictures" on the result: on to the scanner with the pictures. */
    fun onScanPictures() {
        val pictures = (state.value.stage as? ImportStage.Done)?.pictures.orEmpty()
        mutableState.update { it.copy(exit = if (pictures.isEmpty()) ImportExit.Close else ImportExit.ScanPictures(pictures)) }
    }

    /** Stops a running import (what it staged is discarded) and leaves. */
    fun onStop() {
        job?.cancel()
        mutableState.update { it.copy(exit = ImportExit.Close) }
    }

    fun onExitHandled() = mutableState.update { it.copy(exit = null) }

    // ── Importing ───────────────────────────────────────────────────────

    private suspend fun importFiles(uris: List<Uri>): ImportStage {
        val created = mutableListOf<CreatedDocument>()
        val skipped = mutableListOf<ToolError>()
        val pictures = mutableListOf<String>()
        val pdfs = mutableListOf<Pair<Uri, String?>>()
        for (uri in uris) {
            val name = builder.displayName(uri)
            when (ImportedFileKind.of(builder.mimeType(uri, name))) {
                ImportedFileKind.PDF -> pdfs += uri to name
                ImportedFileKind.PICTURE -> pictures += uri.toString()
                ImportedFileKind.OTHER -> skipped += ToolError.Unreadable(name)
            }
        }
        pdfs.singleOrNull()?.takeIf { uris.size == 1 && !unlocking }?.let { (uri, name) ->
            report(name, 1, 1, WorkProgress())
            if (isForm(uri)) offerForm(uri, name)
        }
        pdfs.forEachIndexed { index, (uri, name) ->
            val report = { done: Int, total: Int -> report(name, index + 1, pdfs.size, WorkProgress(done, total)) }
            try {
                val pages = stage(uri, name, report)
                val title = name?.let(::titleFromFileName) ?: importedTitle()
                created += CreatedDocument(builder.create(title, pages), title, pages.size)
            } catch (e: ToolException) {
                skipped += e.error
            }
        }
        return when {
            created.isNotEmpty() || pictures.isNotEmpty() -> ImportStage.Done(created, skipped, pictures)
            else -> ImportStage.Failed(skipped.firstOrNull() ?: ToolError.Unreadable(null))
        }
    }

    /** The PDF's pages; asks for its password as often as it takes, until one opens it or the person gives up. */
    private suspend fun stage(uri: Uri, name: String?, report: (done: Int, total: Int) -> Unit): List<PageDraft> {
        var typed: String? = null
        var attempt = 0
        while (true) {
            report(0, 0)
            try {
                return builder.stagePdf(uri, typed, report)
            } catch (e: ToolException) {
                if (e.error !is ToolError.PasswordProtected || !PdfPages.canUnlock) throw e
                typed = askPassword(name, attempt++) ?: throw e
            }
        }
    }

    private suspend fun askPassword(fileName: String?, attempt: Int): String? {
        val answer = CompletableDeferred<String?>().also { password = it }
        mutableState.update { it.copy(stage = ImportStage.Locked(fileName, attempt)) }
        return answer.await()
    }

    /** Returns when the form is to be imported as it is; filling it in ends the import instead. */
    private suspend fun offerForm(uri: Uri, fileName: String?) {
        val answer = CompletableDeferred<Unit>().also { importAsItIs = it }
        mutableState.update { it.copy(stage = ImportStage.OfferForm(uri.toString(), fileName)) }
        answer.await()
    }

    private suspend fun isForm(uri: Uri): Boolean = try {
        val pdf = builder.readPdf(uri)
        withContext(dispatchers.default) {
            val opened = forms.open(pdf) as? FormOpening.Opened
            opened?.form?.close()
            opened != null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Locked or damaged: the import itself deals with that, and says so.
        false
    }

    private fun report(fileName: String?, fileNumber: Int, fileCount: Int, progress: WorkProgress) {
        mutableState.update { it.copy(stage = ImportStage.Working(fileName, fileNumber, fileCount, progress)) }
    }

    private fun importedTitle(): String = context.getString(R.string.feature_tools_import_title, formatDate(clock.now()))

    override fun onCleared() {
        job?.cancel()
    }

    private companion object {
        const val KEY_PICKER_SHOWN = "picker_shown"
        const val KEY_HANDOVER_STARTED = "handover_started"
    }
}

/** What a picked file is to the importer, from its MIME type. */
internal enum class ImportedFileKind {
    PDF,
    PICTURE,
    OTHER,
    ;

    companion object {
        fun of(mimeType: String?): ImportedFileKind = when {
            mimeType == null -> OTHER
            mimeType.equals(DocumentBuilder.PDF_MIME, ignoreCase = true) -> PDF
            mimeType.startsWith("image/", ignoreCase = true) -> PICTURE
            else -> OTHER
        }
    }
}

/**
 * Where an import goes on its own: straight to the scanner when only pictures
 * were picked, straight to the document when exactly one PDF was imported;
 * otherwise the result is shown first (several documents, skipped files, or
 * documents and pictures together).
 */
internal fun exitAfter(stage: ImportStage): ImportExit? {
    if (stage !is ImportStage.Done || stage.skipped.isNotEmpty()) return null
    return when {
        stage.documents.isEmpty() && stage.pictures.isNotEmpty() -> ImportExit.ScanPictures(stage.pictures)
        stage.pictures.isEmpty() && stage.documents.size == 1 -> ImportExit.Open(stage.documents.single().id)
        else -> null
    }
}

/** A document title from a file name: without its extension and surrounding blanks; null when nothing is left. */
internal fun titleFromFileName(name: String): String? =
    name.substringBeforeLast('.', name).replace('_', ' ').trim().takeIf { it.isNotEmpty() }
