package app.scanova.feature.documents.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.pairing.PairingRepository
import app.scanova.core.data.sharing.Invitation
import app.scanova.core.data.sharing.InvitationPreview
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import app.scanova.feature.documents.navigation.JoinDestination
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface JoinStep {
    data object Loading : JoinStep

    /** The address had lost its last part, or was none. */
    data object Incomplete : JoinStep

    /** An account comes first. */
    data object SignedOut : JoinStep

    /** The server does not have shared folders. */
    data object Unsupported : JoinStep

    /** Used, withdrawn, too old, or another server's. */
    data object Dead : JoinStep

    data class Failed(val error: AppError) : JoinStep

    data class Invited(val preview: InvitationPreview) : JoinStep
}

internal data class JoinUiState(
    val step: JoinStep = JoinStep.Loading,
    val isJoining: Boolean = false,
    val joinError: AppError? = null,
    /** In it now: the screen opens the folder, once. */
    val joined: SharedFolder? = null,
)

/** State holder for an invitation to a shared folder: sign in first, then see what it is, then join. */
@HiltViewModel(assistedFactory = JoinViewModel.Factory::class)
internal class JoinViewModel @AssistedInject constructor(
    @Assisted destination: JoinDestination,
    private val sharing: SharingRepository,
    private val pairing: PairingRepository,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(destination: JoinDestination): JoinViewModel
    }

    private val invitation: Invitation? = destination.invitation

    private val mutableState = MutableStateFlow(JoinUiState())
    val state: StateFlow<JoinUiState> = mutableState.asStateFlow()

    private var looking: Job? = null

    init {
        if (invitation == null) {
            show(JoinStep.Incomplete)
        } else {
            viewModelScope.launch { sharing.state.collectLatest { onAccess(it) } }
        }
    }

    private suspend fun onAccess(access: SharingState) {
        looking?.cancel()
        when (access) {
            SharingState.READY -> onRetry()
            SharingState.SIGNED_OUT -> show(JoinStep.SignedOut)
            SharingState.UNSUPPORTED -> askServer()
        }
    }

    /**
     * What is known about the server may be from before it learned to share. If it
     * has, [SharingRepository.state] changes and the invitation is opened after all.
     */
    private suspend fun askServer() {
        show(JoinStep.Loading)
        when (val info = pairing.refreshServerInfo()) {
            is AppResult.Success -> if (!info.value.sharing) show(JoinStep.Unsupported)
            is AppResult.Failure -> show(JoinStep.Failed(info.error))
        }
    }

    /** Starts from the beginning: with the server if it has yet to say what it can do, else with the invitation. */
    fun onRetry() {
        val invitation = invitation ?: return
        looking?.cancel()
        looking = viewModelScope.launch {
            if (sharing.state.first() == SharingState.UNSUPPORTED) askServer() else look(invitation)
        }
    }

    /** Looks at the invitation, which does not use it up. */
    private suspend fun look(invitation: Invitation) {
        show(JoinStep.Loading)
        when (val looked = sharing.look(invitation)) {
            is AppResult.Success -> show(JoinStep.Invited(looked.value))
            is AppResult.Failure -> show(if (looked.error.isNotFound) JoinStep.Dead else JoinStep.Failed(looked.error))
        }
    }

    fun onJoin() {
        val invitation = invitation ?: return
        if (mutableState.value.isJoining) return
        mutableState.update { it.copy(isJoining = true, joinError = null) }
        viewModelScope.launch {
            when (val joined = sharing.accept(invitation)) {
                is AppResult.Success -> mutableState.update { it.copy(isJoining = false, joined = joined.value) }
                is AppResult.Failure -> mutableState.update {
                    if (joined.error.isNotFound) {
                        it.copy(isJoining = false, step = JoinStep.Dead)
                    } else {
                        it.copy(isJoining = false, joinError = joined.error)
                    }
                }
            }
        }
    }

    fun onJoinedOpened() = mutableState.update { it.copy(joined = null) }

    private fun show(step: JoinStep) = mutableState.update { it.copy(step = step) }
}
