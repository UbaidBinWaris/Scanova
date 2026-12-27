package app.scanova.feature.tools.duplicates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import app.scanova.feature.tools.common.CoverLoader
import app.scanova.feature.tools.common.WorkProgress
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface DuplicatesMessage {
    data class Moved(val ids: List<String>) : DuplicatesMessage

    data class Failed(val error: AppError) : DuplicatesMessage
}

internal data class DuplicatesUiState(
    /** The documents are being compared. */
    val comparing: WorkProgress? = WorkProgress(),
    /** The library could not be read. */
    val error: AppError? = null,
    val groups: List<DuplicateGroup> = emptyList(),
    /** The documents ticked for the trash. */
    val ticked: Set<String> = emptySet(),
    val moving: Boolean = false,
    val message: DuplicatesMessage? = null,
)

/**
 * Find duplicates: compares the documents of the library with each other and moves the copies the
 * user ticks to the trash. Nothing is ever moved without that, and private documents are left out.
 */
@HiltViewModel
internal class DuplicatesViewModel @Inject constructor(
    private val documents: DocumentRepository,
    private val comparer: DuplicateComparer,
    val covers: CoverLoader,
) : ViewModel() {

    private val found = MutableStateFlow(DuplicatesUiState())

    /** What was found, as far as it is still in the library: a copy that was moved is gone, and back after "Undo". */
    val state: StateFlow<DuplicatesUiState> = combine(found, documents.observeDocuments("").catch { emit(emptyList()) }) { state, library ->
        state.inLibrary(library)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DuplicatesUiState())

    init {
        onCompare()
    }

    fun onCompare() {
        found.value = DuplicatesUiState()
        viewModelScope.launch {
            when (val contents = documents.contents()) {
                is AppResult.Failure -> found.value = DuplicatesUiState(comparing = null, error = contents.error)
                is AppResult.Success -> {
                    val total = contents.value.size
                    val groups = comparer.groups(contents.value) { done -> found.update { it.copy(comparing = WorkProgress(done, total)) } }
                    found.value = DuplicatesUiState(
                        comparing = null,
                        groups = groups,
                        ticked = groups.flatMapTo(HashSet()) { group -> group.spare.map { it.id } },
                    )
                }
            }
        }
    }

    fun onToggle(document: Document) = found.update { state ->
        state.copy(ticked = if (document.id in state.ticked) state.ticked - document.id else state.ticked + document.id)
    }

    fun onMoveToTrash() {
        val now = state.value
        if (now.moving || now.ticked.isEmpty()) return
        found.update { it.copy(moving = true) }
        viewModelScope.launch {
            val moved = ArrayList<String>()
            var error: AppError? = null
            for (id in now.ticked) {
                when (val result = documents.moveToTrash(id)) {
                    is AppResult.Success -> moved += id
                    is AppResult.Failure -> error = result.error
                }
            }
            found.update { it.copy(moving = false, message = error?.let(DuplicatesMessage::Failed) ?: DuplicatesMessage.Moved(moved)) }
        }
    }

    /** "Undo" after [onMoveToTrash]: the copies come back, still ticked. */
    fun onUndo(ids: List<String>) {
        viewModelScope.launch {
            val error = ids.mapNotNull { (documents.restore(it) as? AppResult.Failure)?.error }.firstOrNull() ?: return@launch
            found.update { it.copy(message = DuplicatesMessage.Failed(error)) }
        }
    }

    fun onMessageShown(message: DuplicatesMessage) = found.update { if (it.message == message) it.copy(message = null) else it }

    override fun onCleared() = covers.clear()

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/** Without what has left the library since; a document that is alone now is no duplicate any more. */
internal fun DuplicatesUiState.inLibrary(library: List<Document>): DuplicatesUiState {
    if (groups.isEmpty()) return this
    val now = library.associateBy { it.id }
    val left = groups.map { group -> group.copy(documents = group.documents.mapNotNull { now[it.id] }) }.filter { it.documents.size > 1 }
    val shown = left.flatMapTo(HashSet()) { group -> group.documents.map { it.id } }
    return copy(groups = left, ticked = ticked intersect shown)
}
