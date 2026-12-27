package app.scanova.feature.documents.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.result.flatMap
import app.scanova.core.common.result.map
import app.scanova.core.data.sharing.ShareLink
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SharedContent(val folders: List<SharedFolder>, val links: List<ShareLink>)

/** Said once, at the bottom of the screen. */
internal sealed interface SharedMessage {
    data object LinkEnded : SharedMessage

    data class Failed(val error: AppError) : SharedMessage
}

internal data class SharedUiState(
    /** Null until it is known whether anyone is signed in. */
    val access: SharingState? = null,
    val content: Loaded<SharedContent> = Loaded.Loading,
    val isRefreshing: Boolean = false,
    /** Something is being made, changed or ended. */
    val isWorking: Boolean = false,
    /** Why the folder could not be made; shown where its name is typed. */
    val createError: AppError? = null,
    /** The folder that was just made: the screen opens it, once. */
    val created: SharedFolder? = null,
    val message: SharedMessage? = null,
)

/** State holder for "Shared": the folders someone is in, and the links they have sent. */
@HiltViewModel
internal class SharedViewModel @Inject constructor(private val sharing: SharingRepository) : ViewModel() {

    private val mutableState = MutableStateFlow(SharedUiState())
    val state: StateFlow<SharedUiState> = mutableState.asStateFlow()

    private var loading: Job? = null

    init {
        viewModelScope.launch {
            sharing.state.collect { access ->
                // Another account, or none: nothing of the last one stays on screen.
                loading?.cancel()
                loading = null
                mutableState.value = SharedUiState(access = access)
                if (access == SharingState.READY) load()
            }
        }
    }

    /** The screen is in front again; other people may have changed something meanwhile. */
    fun onShown() {
        if (mutableState.value.access == SharingState.READY) load()
    }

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
        loading = viewModelScope.launch {
            val result = fetch()
            mutableState.update { it.afterLoad(result) }
        }
    }

    private suspend fun fetch(): AppResult<SharedContent> = coroutineScope {
        val links = async { sharing.links() }
        sharing.folders().flatMap { folders -> links.await().map { SharedContent(folders, it) } }
    }

    private fun SharedUiState.afterLoad(result: AppResult<SharedContent>): SharedUiState {
        val loaded = result.toLoaded()
        return if (loaded is Loaded.Failed && content is Loaded.Ready) {
            // What was there stays; it may be out of date, so that is said.
            copy(isRefreshing = false, message = SharedMessage.Failed(loaded.error))
        } else {
            copy(isRefreshing = false, content = loaded)
        }
    }

    fun onCreateFolder(name: String) = work {
        when (val made = sharing.createFolder(name)) {
            is AppResult.Success -> mutableState.update { it.copy(created = made.value) }
            is AppResult.Failure -> mutableState.update { it.copy(createError = made.error) }
        }
    }

    fun onCreatedOpened() = mutableState.update { it.copy(created = null) }

    fun onCreateDismissed() = mutableState.update { it.copy(createError = null) }

    fun onEndLink(id: String) = work {
        when (val ended = sharing.endLink(id)) {
            is AppResult.Success -> mutableState.update { it.withoutLink(id).copy(message = SharedMessage.LinkEnded) }
            is AppResult.Failure -> mutableState.update { it.copy(message = SharedMessage.Failed(ended.error)) }
        }
    }

    fun onMessageShown(message: SharedMessage) = mutableState.update { if (it.message == message) it.copy(message = null) else it }

    private fun SharedUiState.withoutLink(id: String): SharedUiState {
        val shown = content.valueOrNull ?: return this
        return copy(content = Loaded.Ready(shown.copy(links = shown.links.filterNot { it.id == id })))
    }

    /** One thing at a time: a second tap while the first is on its way does nothing. */
    private fun work(action: suspend () -> Unit) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, createError = null) }
        viewModelScope.launch {
            action()
            mutableState.update { it.copy(isWorking = false) }
        }
    }
}
