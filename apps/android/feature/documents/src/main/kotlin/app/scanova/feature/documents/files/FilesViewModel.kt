package app.scanova.feature.documents.files

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.backup.BackupRepository
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.documents.cleanFolderName
import app.scanova.core.data.documents.isSameFolder
import app.scanova.core.data.model.Document
import app.scanova.core.data.privacy.PrivateAccess
import app.scanova.core.data.settings.LibraryLayout
import app.scanova.core.data.settings.SettingsRepository
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import app.scanova.feature.documents.common.DocumentThumbnails
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Something the Files tab reports once, in a snackbar. */
internal sealed interface FilesMessage {
    data class RefreshFailed(val error: AppError) : FilesMessage

    /** [count] of the picked documents could not be changed. */
    data class ActionFailed(val count: Int) : FilesMessage

    /** Offers to undo it. */
    data class MovedToTrash(val ids: List<String>) : FilesMessage

    data class Restored(val count: Int) : FilesMessage

    /** [folder] is empty when the documents were taken out of theirs. */
    data class Moved(val count: Int, val folder: String) : FilesMessage

    data class Renamed(val count: Int) : FilesMessage

    data object TagsSaved : FilesMessage

    data class MovedToPrivate(val count: Int) : FilesMessage

    data class TakenOutOfPrivate(val count: Int) : FilesMessage
}

/** What is being asked about the picked documents. */
internal enum class SelectionDialog { FOLDER, TAGS, RENAME, PRIVATE }

internal data class FilesUiState(
    val isLoading: Boolean = true,
    /** The local database could not be read. */
    val loadFailed: Boolean = false,
    val query: String = "",
    /** What is listed: every document, or the matches of [query], that pass the [filter], in [sort] order. */
    val documents: List<Document> = emptyList(),
    val view: LibraryView = LibraryView.All,
    /** The folders in use, A to Z. */
    val folders: List<String> = emptyList(),
    /** At least one document has a reminder. */
    val hasReminders: Boolean = false,
    val trashCount: Int = 0,
    /** There is something in the private folder. */
    val hasPrivate: Boolean = false,
    val privateIsOpen: Boolean = false,
    /** The private folder is what is to be shown, and it is locked. */
    val isLocked: Boolean = false,
    /** Documents in the trash that are not listed, because the private folder is locked. */
    val hiddenInTrash: Int = 0,
    val filter: DocumentFilter = DocumentFilter(),
    /** What there is to filter by. */
    val tagsInUse: TagsInUse = TagsInUse(),
    val sort: DocumentSort = DocumentSort.NEWEST,
    val layout: LibraryLayout = LibraryLayout.LIST,
    /** Picked documents; the selection is open while this is not empty. */
    val selectedIds: Set<String> = emptySet(),
    /** An account is signed in, so documents have a backup state and refreshing means something. */
    val signedIn: Boolean = false,
    val isRefreshing: Boolean = false,
    /** The server has links and shared folders. */
    val hasSharing: Boolean = false,
    /** The documents the user is asked about before they are deleted for good; empty when not asking. */
    val confirmingDelete: List<String> = emptyList(),
    val dialog: SelectionDialog? = null,
    /** The picked documents are being changed. */
    val isWorking: Boolean = false,
    val message: FilesMessage? = null,
) {
    val selectionMode: Boolean get() = selectedIds.isNotEmpty()

    val allSelected: Boolean get() = documents.isNotEmpty() && documents.all { it.id in selectedIds }

    val inTrash: Boolean get() = view == LibraryView.Trash

    /** Nothing scanned yet (as opposed to a search with no results, or an empty folder). */
    val isEmptyLibrary: Boolean
        get() = !isLoading && !loadFailed && documents.isEmpty() && query.isBlank() && view == LibraryView.All && !filter.isActive

    /** The row that switches between the parts of the library; pointless while there is nothing in any of them. */
    val showViews: Boolean get() = !isLoading && !loadFailed && !(isEmptyLibrary && trashCount == 0 && !hasPrivate)

    val selectedDocuments: List<Document> get() = documents.filter { it.id in selectedIds }
}

/** State holder for the Files tab: every document, sorted, searchable, selectable. */
@HiltViewModel
internal class FilesViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
    private val backupRepository: BackupRepository,
    private val thumbnails: DocumentThumbnails,
    private val libraryRequests: LibraryRequests,
    private val privateAccess: PrivateAccess,
    sharing: SharingRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(
        savedStateHandle.get<String>(KEY_SORT)?.let { name -> DocumentSort.entries.firstOrNull { it.name == name } }
            ?: DocumentSort.NEWEST,
    )
    private val view = MutableStateFlow(LibraryView.restore(savedStateHandle[KEY_VIEW]))
    private val filter = MutableStateFlow(DocumentFilter.restore(savedStateHandle.get<ArrayList<String>>(KEY_FILTER)))
    private val shown: Flow<Shown> = combine(view, privateAccess.isOpen, Shown::of)
    private val listing = FilesListing(documentRepository)
    private val mutableState = MutableStateFlow(FilesUiState(sort = sort.value, view = view.value, filter = filter.value))
    val state: StateFlow<FilesUiState> = mutableState.asStateFlow()

    private var documentsJob: Job? = null

    init {
        observeDocuments()
        viewModelScope.launch {
            libraryRequests.view.filterNotNull().collect { part ->
                libraryRequests.onShown()
                clearSearch()
                onViewChange(part)
            }
        }
        viewModelScope.launch {
            settingsRepository.settings
                .catch { error -> ScanovaLog.warn(TAG, "settings_failed", error) }
                .collect { settings -> mutableState.update { it.copy(layout = settings.libraryLayout) } }
        }
        viewModelScope.launch {
            backupRepository.status
                .map { it.enabled }
                .distinctUntilChanged()
                .catch { emit(false) }
                .collect { signedIn -> mutableState.update { it.copy(signedIn = signedIn) } }
        }
        viewModelScope.launch {
            sharing.state
                .map { it != SharingState.UNSUPPORTED }
                .distinctUntilChanged()
                .catch { error -> ScanovaLog.warn(TAG, "sharing_failed", error) }
                .collect { has -> mutableState.update { it.copy(hasSharing = has) } }
        }
        viewModelScope.launch {
            documentRepository.observeFolders()
                .catch { error -> ScanovaLog.warn(TAG, "folders_failed", error) }
                .collect { folders -> onFoldersChanged(folders) }
        }
        viewModelScope.launch {
            combine(
                documentRepository.observeTrash(),
                documentRepository.observePrivateTrash(),
                documentRepository.observePrivateDocuments(""),
                privateAccess.isOpen,
            ) { trash, privateTrash, private, isOpen ->
                { state: FilesUiState ->
                    state.copy(
                        trashCount = trash.size + privateTrash.size,
                        hiddenInTrash = if (isOpen) 0 else privateTrash.size,
                        hasPrivate = private.isNotEmpty(),
                    )
                }
            }
                .catch { error -> ScanovaLog.warn(TAG, "views_failed", error) }
                .collect { change -> mutableState.update(change) }
        }
        viewModelScope.launch {
            documentRepository.observeDocuments("")
                .map { documents -> documents.any { it.reminder != null } }
                .distinctUntilChanged()
                .catch { error -> ScanovaLog.warn(TAG, "reminders_failed", error) }
                .collect { reminders -> mutableState.update { it.copy(hasReminders = reminders) } }
        }
        viewModelScope.launch {
            listing.tags(shown)
                .catch { error -> ScanovaLog.warn(TAG, "tags_failed", error) }
                .collect { tags -> mutableState.update { it.copy(tagsInUse = tags) } }
        }
        viewModelScope.launch {
            privateAccess.isOpen.collect { isOpen ->
                mutableState.update { it.copy(privateIsOpen = isOpen) }
                if (!isOpen) onLocked()
            }
        }
    }

    /** Nothing about a private document stays behind when its folder locks: not picked, not asked about, not searched for. */
    private fun onLocked() {
        when (view.value) {
            LibraryView.Private -> {
                onClearSelection()
                clearSearch()
            }
            LibraryView.Trash -> onClearSelection()
            else -> Unit
        }
    }

    private fun onFoldersChanged(folders: List<String>) {
        mutableState.update { it.copy(folders = folders) }
        // A folder is gone once its last document left it; do not leave the user in an empty one.
        val open = view.value
        if (open is LibraryView.Folder && folders.none { isSameFolder(it, open.name) }) onViewChange(LibraryView.All)
    }

    @OptIn(FlowPreview::class)
    private fun observeDocuments() {
        documentsJob?.cancel()
        documentsJob = viewModelScope.launch {
            val words = query
                // Wait for a pause in typing before searching.
                .debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MILLIS }
                .map { it.trim() }
                .distinctUntilChanged()
            listing.listed(shown, words, sort, filter)
                .catch { error ->
                    ScanovaLog.error(TAG, "files_load_failed", error)
                    mutableState.update { it.copy(isLoading = false, loadFailed = true) }
                }
                .collect { (part, documents) ->
                    mutableState.update {
                        it.copy(
                            isLoading = false,
                            loadFailed = false,
                            view = part.view,
                            isLocked = part.isLocked,
                            documents = documents,
                            selectedIds = pruneSelection(it.selectedIds, documents),
                        )
                    }
                }
        }
    }

    suspend fun cover(document: Document) = thumbnails.cover(document)

    fun onQueryChange(value: String) {
        query.value = value
        mutableState.update { it.copy(query = value) }
    }

    fun onViewChange(value: LibraryView) {
        if (value == view.value) return
        savedStateHandle[KEY_VIEW] = value.save()
        // The search looks through the library, not through the trash. And what was looked for
        // in the private folder is nobody's business outside it.
        if (value == LibraryView.Trash) onQueryChange("")
        if (value == LibraryView.Private || view.value == LibraryView.Private) clearSearch()
        onClearSelection()
        // The state follows together with the new view's documents, so the old ones never show under its name.
        view.value = value
    }

    private fun clearSearch() {
        onQueryChange("")
        onFilterChange(DocumentFilter())
    }

    fun onFilterChange(value: DocumentFilter) {
        savedStateHandle[KEY_FILTER] = ArrayList(value.save())
        filter.value = value
        mutableState.update { it.copy(filter = value) }
    }

    fun onSortChange(value: DocumentSort) {
        savedStateHandle[KEY_SORT] = value.name
        sort.value = value
        mutableState.update { it.copy(sort = value) }
    }

    fun onToggleLayout() {
        val next = if (mutableState.value.layout == LibraryLayout.LIST) LibraryLayout.GRID else LibraryLayout.LIST
        mutableState.update { it.copy(layout = next) }
        viewModelScope.launch {
            runCatching { settingsRepository.setLibraryLayout(next) }
                .onFailure { error -> ScanovaLog.warn(TAG, "layout_save_failed", error) }
        }
    }

    // ── Private folder ──────────────────────────────────────────────────

    /** The phone's owner was here a moment ago. */
    fun onOwnerConfirmed() = privateAccess.open()

    fun onLockPrivate() = privateAccess.close()

    /** Moves the picked documents into the private folder. Only for the phone's owner. */
    fun onMoveToPrivate() = change(
        action = { id -> documentRepository.setPrivate(id, true) },
        message = { ids -> FilesMessage.MovedToPrivate(ids.size) },
    )

    fun onTakeOutOfPrivate() = change(
        action = { id -> documentRepository.setPrivate(id, false) },
        message = { ids -> FilesMessage.TakenOutOfPrivate(ids.size) },
    )

    // ── Selection ───────────────────────────────────────────────────────

    /** Long press: opens the selection with this document, or toggles it when one is open. */
    fun onToggleSelection(documentId: String) {
        mutableState.update { it.copy(selectedIds = toggleSelection(it.selectedIds, documentId)) }
    }

    fun onToggleSelectAll() {
        mutableState.update { it.copy(selectedIds = toggleSelectAll(it.selectedIds, it.documents)) }
    }

    fun onClearSelection() {
        mutableState.update { it.copy(selectedIds = emptySet(), confirmingDelete = emptyList(), dialog = null) }
    }

    /** The picked documents in list order, and closes the selection (the share sheet takes over). */
    fun takeSelectionForSharing(): List<String> {
        val current = mutableState.value
        val ids = selectedInDisplayOrder(current.selectedIds, current.documents)
        onClearSelection()
        return ids
    }

    fun onMoveToTrash() = change(
        action = documentRepository::moveToTrash,
        message = { ids -> FilesMessage.MovedToTrash(ids) },
    )

    /** "Undo" after [onMoveToTrash]. */
    fun onUndoTrash(ids: List<String>) = change(ids, documentRepository::restore, message = { null })

    fun onRestore() = change(
        action = documentRepository::restore,
        message = { ids -> FilesMessage.Restored(ids.size) },
    )

    /** Marks the picked documents as favourites, or takes the mark away when all of them have it. */
    fun onToggleFavorite() {
        val favorite = !mutableState.value.selectedDocuments.all { it.favorite }
        change(action = { id -> documentRepository.setFavorite(id, favorite) }, message = { null })
    }

    fun onShowDialog(dialog: SelectionDialog) {
        if (mutableState.value.selectionMode) mutableState.update { it.copy(dialog = dialog) }
    }

    fun onDismissDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    fun onFolderChosen(folder: String) = change(
        action = { id -> documentRepository.setFolder(id, folder) },
        message = { ids -> FilesMessage.Moved(ids.size, cleanFolderName(folder)) },
    )

    /** Puts tags on the picked documents, or takes them off. */
    fun onTagsChanged(change: TagChange) {
        val tags = planTags(mutableState.value.selectedDocuments, change)
        change(
            action = { id -> tags[id]?.let { documentRepository.setTags(id, it) } ?: AppResult.Success(Unit) },
            message = { FilesMessage.TagsSaved },
        )
    }

    /** Gives the picked documents the titles the dialog showed. */
    fun onRename(titles: List<NewTitle>) {
        val byId = titles.associate { it.id to it.title }
        change(
            ids = titles.map { it.id },
            action = { id -> documentRepository.rename(id, byId.getValue(id)) },
            message = { ids -> FilesMessage.Renamed(ids.size) },
        )
    }

    fun onDeleteRequested() = confirmDelete(selectedIds())

    fun onEmptyTrashRequested() {
        if (mutableState.value.inTrash) confirmDelete(mutableState.value.documents.map { it.id })
    }

    private fun confirmDelete(ids: List<String>) {
        mutableState.update { it.copy(confirmingDelete = ids) }
    }

    fun onDeleteDismissed() = confirmDelete(emptyList())

    fun onDeleteConfirmed() = change(mutableState.value.confirmingDelete, documentRepository::delete, message = { null })

    private fun selectedIds(): List<String> =
        selectedInDisplayOrder(mutableState.value.selectedIds, mutableState.value.documents)

    /** Runs [action] on each of [ids] (the selection, unless given), closes the selection and says how it went. */
    private fun change(
        ids: List<String> = selectedIds(),
        action: suspend (String) -> AppResult<Unit>,
        message: (changed: List<String>) -> FilesMessage?,
    ) {
        mutableState.update {
            it.copy(confirmingDelete = emptyList(), dialog = null, isWorking = ids.isNotEmpty())
        }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val changed = ids.filter { id -> action(id) is AppResult.Success }
            val failed = ids.size - changed.size
            mutableState.update {
                it.copy(
                    isWorking = false,
                    selectedIds = emptySet(),
                    message = (if (failed > 0) FilesMessage.ActionFailed(failed) else message(changed)) ?: it.message,
                )
            }
        }
    }

    // ── Refresh and errors ──────────────────────────────────────────────

    /** Pull-to-refresh. Only offered while signed in; without an account there is nothing to fetch. */
    fun onRefresh() {
        val current = mutableState.value
        if (!current.signedIn || current.isRefreshing) return
        mutableState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val result = documentRepository.refresh()
            mutableState.update {
                it.copy(
                    isRefreshing = false,
                    message = (result as? AppResult.Failure)?.let { failure -> FilesMessage.RefreshFailed(failure.error) }
                        ?: it.message,
                )
            }
        }
    }

    /** [message] was on screen; one that replaced it meanwhile stays. */
    fun onMessageShown(message: FilesMessage) {
        mutableState.update { if (it.message == message) it.copy(message = null) else it }
    }

    fun onRetryLoad() {
        mutableState.update { it.copy(isLoading = true, loadFailed = false) }
        observeDocuments()
    }

    private companion object {
        const val TAG = "Files"
        const val KEY_SORT = "files_sort"
        const val KEY_VIEW = "files_view"
        const val KEY_FILTER = "files_filter"
        const val SEARCH_DEBOUNCE_MILLIS = 250L
    }
}
