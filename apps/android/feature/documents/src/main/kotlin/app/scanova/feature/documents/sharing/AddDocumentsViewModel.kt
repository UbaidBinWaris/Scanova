package app.scanova.feature.documents.sharing

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.feature.documents.common.DocumentThumbnails
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The own documents that can be put in a shared folder. */
internal data class Addable(
    val documents: List<Document>,
    /** How many are left out because they are not on the server yet. */
    val waiting: Int,
)

/** What of [found] can be added to a folder that holds [inFolder] already. */
internal fun addable(found: List<Document>, inFolder: Set<String>): Addable {
    val (ready, waiting) = found.filterNot { it.id in inFolder }.partition { it.isBackedUp }
    return Addable(ready, waiting.size)
}

internal data class AddDocumentsUiState(
    val query: String = "",
    val content: Loaded<Addable> = Loaded.Loading,
    /** Stays as it is while the search changes what is listed. */
    val chosen: Set<String> = emptySet(),
    val isWorking: Boolean = false,
    val error: AppError? = null,
    /** They are in the folder: the screen closes. */
    val added: Boolean = false,
)

/** State holder for choosing own documents to put in a shared folder. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = AddDocumentsViewModel.Factory::class)
internal class AddDocumentsViewModel @AssistedInject constructor(
    @Assisted private val folderId: String,
    private val sharing: SharingRepository,
    private val documents: DocumentRepository,
    private val thumbnails: DocumentThumbnails,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(folderId: String): AddDocumentsViewModel
    }

    private val mutableState = MutableStateFlow(AddDocumentsUiState())
    val state: StateFlow<AddDocumentsUiState> = mutableState.asStateFlow()

    private val query = MutableStateFlow("")
    private val inFolder = MutableStateFlow<Loaded<Set<String>>>(Loaded.Loading)

    init {
        loadFolder()
        viewModelScope.launch {
            combine(inFolder, query.flatMapLatest(::search)) { folder, found ->
                when (folder) {
                    Loaded.Loading -> Loaded.Loading
                    is Loaded.Failed -> folder
                    is Loaded.Ready -> when (found) {
                        is AppResult.Success -> Loaded.Ready(addable(found.value, folder.value))
                        is AppResult.Failure -> Loaded.Failed(found.error)
                    }
                }
            }.collect { content -> mutableState.update { it.copy(content = content) } }
        }
    }

    private fun search(words: String) = documents.observeDocuments(words)
        .map<List<Document>, AppResult<List<Document>>> { AppResult.Success(it) }
        .catch { error ->
            ScanovaLog.warn(TAG, "documents_failed", error)
            emit(AppResult.Failure(AppError.LocalStorage))
        }

    private fun loadFolder() {
        inFolder.value = Loaded.Loading
        viewModelScope.launch {
            inFolder.value = when (val folder = sharing.folder(folderId)) {
                is AppResult.Success -> Loaded.Ready(folder.value.documents.mapTo(mutableSetOf()) { it.id })
                is AppResult.Failure -> Loaded.Failed(folder.error)
            }
        }
    }

    fun onRetry() = loadFolder()

    fun onQueryChange(words: String) {
        mutableState.update { it.copy(query = words) }
        query.value = words
    }

    fun onToggle(id: String) = mutableState.update {
        it.copy(chosen = if (id in it.chosen) it.chosen - id else it.chosen + id, error = null)
    }

    fun onAdd() {
        val current = mutableState.value
        if (current.isWorking || current.chosen.isEmpty()) return
        mutableState.update { it.copy(isWorking = true, error = null) }
        viewModelScope.launch {
            val result = sharing.addDocuments(folderId, current.chosen.toList())
            mutableState.update {
                it.copy(
                    isWorking = false,
                    added = result is AppResult.Success,
                    error = (result as? AppResult.Failure)?.error,
                )
            }
        }
    }

    suspend fun cover(document: Document): Bitmap? = thumbnails.cover(document)

    private companion object {
        const val TAG = "AddDocuments"
    }
}
