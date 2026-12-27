package app.scanova.feature.settings.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.export.ArchiveExporter
import app.scanova.core.data.export.ArchiveSummary
import app.scanova.core.data.privacy.PrivateAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface SaveProgress {
    data object Idle : SaveProgress

    /** [total] is 0 until the documents are counted. */
    data class Saving(val done: Int, val total: Int) : SaveProgress

    data class Finished(val summary: ArchiveSummary) : SaveProgress

    data class Failed(val error: AppError) : SaveProgress
}

internal data class SaveEverythingUiState(
    /** Null until the library has been read. Without the private documents. */
    val documentCount: Int? = null,
    val privateCount: Int = 0,
    val progress: SaveProgress = SaveProgress.Idle,
) {
    val hasDocuments: Boolean get() = (documentCount ?: 0) > 0

    /** Nothing at all to save; false while that is not known yet. */
    val isEmpty: Boolean get() = documentCount == 0 && privateCount == 0
}

/** State holder for "Save everything": the whole library as one ZIP, wherever the user wants it. */
@HiltViewModel
internal class SaveEverythingViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val exporter: ArchiveExporter,
    private val dispatchers: AppDispatchers,
    private val privateAccess: PrivateAccess,
    private val savedState: SavedStateHandle,
    documents: DocumentRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(SaveEverythingUiState())
    val state: StateFlow<SaveEverythingUiState> = mutableState.asStateFlow()

    private var work: Job? = null

    init {
        viewModelScope.launch {
            combine(documents.observeDocuments(query = ""), documents.observePrivateDocuments(query = "")) { open, private ->
                open.size to private.size
            }
                .catch { ScanovaLog.warn(TAG, "count_failed", it) }
                .collect { (open, private) -> mutableState.update { it.copy(documentCount = open, privateCount = private) } }
        }
    }

    fun suggestedFileName(): String = ArchiveExporter.fileName(LocalDate.now())

    /** The private folder is unlocked, so there is no need to ask for the owner again. */
    val privateIsOpen: Boolean get() = privateAccess.isOpen.value

    /** What the archive is to hold. Kept for when the app is closed while the user chooses a place. */
    fun onContentsChosen(withPrivate: Boolean) {
        savedState[WITH_PRIVATE] = withPrivate
    }

    /** Writes the archive to [target], a file the user made with the system's "save" screen; null when they backed out. */
    fun onTargetChosen(target: Uri?) {
        if (target == null || work?.isActive == true) return
        val withPrivate = savedState[WITH_PRIVATE] ?: false
        show(SaveProgress.Saving(done = 0, total = 0))
        work = viewModelScope.launch {
            var complete = false
            try {
                val output = withContext(dispatchers.io) { open(target) }
                val result = if (output == null) {
                    AppResult.Failure(SAVE_FAILED)
                } else {
                    exporter.writeTo(output, withPrivate, ::showCount)
                }
                when (result) {
                    is AppResult.Success -> {
                        complete = true
                        show(SaveProgress.Finished(result.value))
                    }
                    is AppResult.Failure -> show(SaveProgress.Failed(result.error))
                }
            } finally {
                // Stopped, failed, or the screen was closed: half an archive is of no use to anyone.
                if (!complete) withContext(NonCancellable + dispatchers.io) { discard(target) }
            }
        }
    }

    /** This phone has no app to choose a place with. */
    fun onNoPicker() = show(SaveProgress.Failed(SAVE_FAILED))

    fun onStop() {
        work?.cancel()
        show(SaveProgress.Idle)
    }

    fun onResultSeen() = show(SaveProgress.Idle)

    /** Comes from another thread: a last count must not bring back the dialog of a save that was stopped. */
    private fun showCount(done: Int, total: Int) = mutableState.update {
        if (it.progress is SaveProgress.Saving) it.copy(progress = SaveProgress.Saving(done, total)) else it
    }

    private fun show(progress: SaveProgress) = mutableState.update { it.copy(progress = progress) }

    private fun open(target: Uri): OutputStream? {
        // "wt" empties a file that is being replaced: what is left of a longer one would break the
        // archive. Storage apps that do not know the mode make new files only.
        for (mode in listOf("wt", "w")) {
            try {
                context.contentResolver.openOutputStream(target, mode)?.let { return it }
            } catch (e: IOException) {
                ScanovaLog.warn(TAG, "open_failed mode=$mode", e)
            } catch (e: RuntimeException) {
                // Storage apps refuse in their own ways: a security, argument or state exception.
                ScanovaLog.warn(TAG, "open_refused mode=$mode", e)
            }
        }
        return null
    }

    private fun discard(target: Uri) {
        try {
            DocumentsContract.deleteDocument(context.contentResolver, target)
        } catch (e: IOException) {
            ScanovaLog.warn(TAG, "discard_failed", e)
        } catch (e: RuntimeException) {
            // Not every storage app lets files be deleted.
            ScanovaLog.warn(TAG, "discard_refused", e)
        }
    }

    private companion object {
        const val TAG = "SaveEverything"
        const val WITH_PRIVATE = "with_private"
        val SAVE_FAILED = AppError.Unexpected("save_failed")
    }
}
