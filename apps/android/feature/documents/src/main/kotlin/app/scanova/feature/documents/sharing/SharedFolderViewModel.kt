package app.scanova.feature.documents.sharing

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.sharing.FolderAccess
import app.scanova.core.data.sharing.FolderContents
import app.scanova.core.data.sharing.FolderDocument
import app.scanova.core.data.sharing.FolderMember
import app.scanova.core.data.sharing.NewInvitation
import app.scanova.core.data.sharing.OpenInvitation
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Said once, at the bottom of a shared folder's screen. */
internal sealed interface FolderMessage {
    data class Failed(val error: AppError) : FolderMessage

    /** A copy is in the own library, called [documentId] there. */
    data class CopySaved(val documentId: String) : FolderMessage

    data object TakenOut : FolderMessage

    data class MemberRemoved(val name: String) : FolderMessage

    data object InvitationWithdrawn : FolderMessage
}

/** What is open on top of a shared folder. */
internal sealed interface SharedFolderDialog {
    data object Rename : SharedFolderDialog

    /** Delete it (its owner) or leave it (everyone else). */
    data object End : SharedFolderDialog

    data object Invite : SharedFolderDialog

    /** The invitation that was just made: its address is shown now and never again. */
    data class Invited(val invitation: NewInvitation) : SharedFolderDialog

    data class RemoveMember(val member: FolderMember) : SharedFolderDialog
}

internal data class SharedFolderUiState(
    val content: Loaded<FolderContents> = Loaded.Loading,
    val isRefreshing: Boolean = false,
    val isWorking: Boolean = false,
    /** The document a copy is being saved of. */
    val copying: String? = null,
    val dialog: SharedFolderDialog? = null,
    /** Why what the dialog asked for did not work; shown in it. */
    val dialogError: AppError? = null,
    val message: FolderMessage? = null,
    /** The folder was deleted or left: the screen closes. */
    val closed: Boolean = false,
) {
    /** Nobody lets this person in (any more). */
    val isGone: Boolean get() = (content as? Loaded.Failed)?.error?.isNotFound == true
}

/** State holder for one shared folder: its documents, its people, and what this person may do. */
@HiltViewModel(assistedFactory = SharedFolderViewModel.Factory::class)
internal class SharedFolderViewModel @AssistedInject constructor(
    @Assisted private val folderId: String,
    private val sharing: SharingRepository,
    private val previews: SharedPreviews,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(folderId: String): SharedFolderViewModel
    }

    private val mutableState = MutableStateFlow(SharedFolderUiState())
    val state: StateFlow<SharedFolderUiState> = mutableState.asStateFlow()

    private var loading: Job? = null

    init {
        viewModelScope.launch {
            // Signed out while the folder was open: it is not theirs to look at any more.
            sharing.state.collect { access ->
                if (access == SharingState.SIGNED_OUT) mutableState.update { it.copy(closed = true) } else load()
            }
        }
    }

    /** The screen is in front again: back from adding documents, or after a while. */
    fun onShown() = load()

    fun onRefresh() {
        mutableState.update { it.copy(isRefreshing = true) }
        load()
    }

    fun onRetry() {
        mutableState.update { it.copy(content = Loaded.Loading) }
        load()
    }

    private fun load() {
        if (loading?.isActive == true) return
        loading = viewModelScope.launch { reload() }
    }

    private suspend fun reload() {
        val loaded = sharing.folder(folderId).toLoaded()
        mutableState.update {
            if (loaded is Loaded.Failed && !loaded.error.isNotFound && it.content is Loaded.Ready) {
                it.copy(isRefreshing = false, message = FolderMessage.Failed(loaded.error))
            } else {
                it.copy(isRefreshing = false, content = loaded)
            }
        }
    }

    suspend fun cover(document: FolderDocument): Bitmap? = previews.cover(folderId, document)

    // ── Dialogs ─────────────────────────────────────────────────────────

    fun onShowDialog(dialog: SharedFolderDialog) = mutableState.update { it.copy(dialog = dialog, dialogError = null) }

    fun onDismissDialog() = mutableState.update { it.copy(dialog = null, dialogError = null) }

    fun onRename(name: String) = inDialog({ sharing.renameFolder(folderId, name) }) {
        mutableState.update { it.copy(dialog = null) }
        reload()
    }

    fun onEnd() {
        val access = mutableState.value.content.valueOrNull?.folder?.access ?: return
        inDialog({ if (access == FolderAccess.OWNER) sharing.deleteFolder(folderId) else sharing.leaveFolder(folderId) }) {
            mutableState.update { it.copy(dialog = null, closed = true) }
        }
    }

    fun onInvite(access: FolderAccess) = inDialog({ sharing.invite(folderId, access) }) { invitation ->
        mutableState.update { it.copy(dialog = SharedFolderDialog.Invited(invitation)) }
        reload()
    }

    fun onRemoveMember(member: FolderMember) = inDialog({ sharing.removeMember(folderId, member.id) }) {
        mutableState.update { it.copy(dialog = null, message = FolderMessage.MemberRemoved(member.name)) }
        reload()
    }

    // ── On the screen itself ────────────────────────────────────────────

    fun onWithdraw(invitation: OpenInvitation) = onScreen({ sharing.withdrawInvitation(folderId, invitation.id) }) {
        mutableState.update { it.copy(message = FolderMessage.InvitationWithdrawn) }
        reload()
    }

    fun onTakeOut(document: FolderDocument) = onScreen({ sharing.removeDocument(folderId, document.id) }) {
        mutableState.update { it.copy(message = FolderMessage.TakenOut) }
        reload()
    }

    fun onSaveCopy(document: FolderDocument) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(copying = document.id) }
        onScreen({ sharing.saveCopy(folderId, document) }) { id ->
            mutableState.update { it.copy(message = FolderMessage.CopySaved(id)) }
        }
    }

    fun onMessageShown(message: FolderMessage) = mutableState.update { if (it.message == message) it.copy(message = null) else it }

    private fun <T> inDialog(request: suspend () -> AppResult<T>, onDone: suspend (T) -> Unit) =
        work(request, onFailed = { error -> mutableState.update { it.copy(dialogError = error) } }, onDone)

    private fun <T> onScreen(request: suspend () -> AppResult<T>, onDone: suspend (T) -> Unit) =
        work(request, onFailed = { error -> mutableState.update { it.copy(message = FolderMessage.Failed(error)) } }, onDone)

    /** One thing at a time: a second tap while the first is on its way does nothing. */
    private fun <T> work(request: suspend () -> AppResult<T>, onFailed: (AppError) -> Unit, onDone: suspend (T) -> Unit) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, dialogError = null) }
        viewModelScope.launch {
            when (val result = request()) {
                is AppResult.Success -> onDone(result.value)
                is AppResult.Failure -> onFailed(result.error)
            }
            mutableState.update { it.copy(isWorking = false, copying = null) }
        }
    }

    override fun onCleared() = previews.clear()
}
