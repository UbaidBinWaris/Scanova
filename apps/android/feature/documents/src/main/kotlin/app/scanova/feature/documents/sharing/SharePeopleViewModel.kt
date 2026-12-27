package app.scanova.feature.documents.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.result.flatMap
import app.scanova.core.common.result.map
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.sharing.ShareLink
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import app.scanova.core.data.sync.SyncScheduler
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SharePeopleUiState(
    val access: SharingState? = null,
    /** Null until the library has been read. */
    val readiness: ShareReadiness? = null,
    /** Titles of what is being shared. */
    val titles: List<String> = emptyList(),
    /** Links that show the document already, so nobody makes a second one by accident. */
    val existing: List<ShareLink> = emptyList(),
    /** Folders this person may put documents in. */
    val folders: Loaded<List<SharedFolder>> = Loaded.Loading,
    val isWorking: Boolean = false,
    val error: AppError? = null,
    /** The name of a new folder is being asked for. */
    val isNamingFolder: Boolean = false,
    /** The link that was just made. */
    val link: ShareLink? = null,
    /** The documents are in this folder now: the screen goes there, once. */
    val sharedIn: SharedFolder? = null,
) {
    val canShare: Boolean get() = access == SharingState.READY && readiness == ShareReadiness.Ready
}

/** State holder for sharing documents with other people: through a link, or in a shared folder. */
@HiltViewModel(assistedFactory = SharePeopleViewModel.Factory::class)
internal class SharePeopleViewModel @AssistedInject constructor(
    @Assisted private val documentIds: List<String>,
    private val sharing: SharingRepository,
    private val documents: DocumentRepository,
    private val backup: SyncScheduler,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(documentIds: List<String>): SharePeopleViewModel
    }

    private val mutableState = MutableStateFlow(SharePeopleUiState())
    val state: StateFlow<SharePeopleUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            sharing.state.collect { access ->
                onProgress { it.copy(access = access) }
                if (access == SharingState.READY) backup.requestSync()
            }
        }
        viewModelScope.launch {
            documents.observeDocuments(query = "")
                .map { all -> shareReadiness(documentIds, all) to all.filter { it.id in documentIds }.map { it.title } }
                .distinctUntilChanged()
                .catch { error ->
                    ScanovaLog.warn(TAG, "documents_failed", error)
                    mutableState.update { it.copy(error = AppError.LocalStorage) }
                }
                .collect { (readiness, titles) -> onProgress { it.copy(readiness = readiness, titles = titles) } }
        }
    }

    /** Loads the folders and links as soon as there is an account and everything is backed up, not before. */
    private fun onProgress(change: (SharePeopleUiState) -> SharePeopleUiState) {
        val before = mutableState.value.canShare
        mutableState.update(change)
        if (!before && mutableState.value.canShare) loadShared()
    }

    /** The folders to choose from; and for one document, its links. Without the latter nothing is lost. */
    fun loadShared() {
        mutableState.update { it.copy(folders = Loaded.Loading) }
        viewModelScope.launch {
            val folders = sharing.folders().map { all -> all.filter { it.access.canAdd } }.toLoaded()
            mutableState.update { it.copy(folders = folders) }
        }
        val only = documentIds.singleOrNull() ?: return
        viewModelScope.launch {
            val links = (sharing.links() as? AppResult.Success)?.value ?: return@launch
            mutableState.update { state -> state.copy(existing = links.filter { link -> link.documents.any { it.id == only } }) }
        }
    }

    /** The backup of a document was refused; the cause may be gone by now. */
    fun onRetryBackup(documentId: String) {
        viewModelScope.launch { documents.retryUpload(documentId) }
    }

    fun onCreateLink(days: Int, password: String?) = work({ sharing.createLink(documentIds, days, password) }) { link ->
        mutableState.update { it.copy(link = link) }
    }

    fun onAddTo(folder: SharedFolder) = work({ sharing.addDocuments(folder.id, documentIds) }) {
        mutableState.update { it.copy(sharedIn = folder) }
    }

    fun onNameFolder() = mutableState.update { it.copy(isNamingFolder = true, error = null) }

    fun onNamingDismissed() = mutableState.update { it.copy(isNamingFolder = false, error = null) }

    fun onCreateFolder(name: String) = work({ sharing.createFolder(name).flatMap { fill(it) } }) { folder ->
        mutableState.update { it.copy(sharedIn = folder) }
    }

    /** Puts the documents in a folder that was just made. Should that fail, the folder is there to choose. */
    private suspend fun fill(folder: SharedFolder): AppResult<SharedFolder> {
        mutableState.update { it.copy(isNamingFolder = false) }
        val filled = sharing.addDocuments(folder.id, documentIds).map { folder }
        if (filled is AppResult.Failure) loadShared()
        return filled
    }

    fun onErrorSeen() = mutableState.update { it.copy(error = null) }

    private fun <T> work(request: suspend () -> AppResult<T>, onDone: (T) -> Unit) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, error = null) }
        viewModelScope.launch {
            when (val result = request()) {
                is AppResult.Success -> onDone(result.value)
                is AppResult.Failure -> mutableState.update { it.copy(error = result.error) }
            }
            mutableState.update { it.copy(isWorking = false) }
        }
    }

    private companion object {
        const val TAG = "SharePeople"
    }
}
