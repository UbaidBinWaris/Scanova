package app.scanova.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.data.auth.AccountDeletion
import app.scanova.core.data.auth.AuthRepository
import app.scanova.core.data.auth.DeletionProgress
import app.scanova.core.data.auth.DeletionResult
import app.scanova.core.data.model.AuthState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/** Why the account is still there, or may be. */
sealed interface DeletionProblem {
    /** [title] could not be brought to this phone. The server was not asked. */
    data class DocumentMissing(val title: String, val error: AppError) : DeletionProblem

    /** It stopped before the server was asked. */
    data class NotAsked(val error: AppError) : DeletionProblem

    /** The server said no. */
    data class Refused(val error: AppError) : DeletionProblem

    /** The server was asked and no answer came: what it did is not known. */
    data object NoAnswer : DeletionProblem
}

sealed interface DeleteAccountStep {
    data class Form(val problem: DeletionProblem? = null) : DeleteAccountStep

    /** [stopping]: the user no longer wants it, and it is about to end. */
    data class Working(val progress: DeletionProgress, val stopping: Boolean = false) : DeleteAccountStep {
        val canStop: Boolean get() = !stopping && progress != DeletionProgress.Deleting
    }

    data class Deleted(val documentsKept: Boolean) : DeleteAccountStep
}

data class DeleteAccountUiState(
    val step: DeleteAccountStep = DeleteAccountStep.Form(),
    val keepDocuments: Boolean = true,
    val password: String = "",
    val passwordMissing: Boolean = false,
    val passwordWrong: Boolean = false,
    val understood: Boolean = false,
    /** Asked to delete without having ticked that it is for good. */
    val understoodMissing: Boolean = false,
)

/** State holder for deleting one's own account. */
@HiltViewModel
class DeleteAccountViewModel @Inject constructor(
    private val deletion: AccountDeletion,
    authRepository: AuthRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(DeleteAccountUiState())
    val state: StateFlow<DeleteAccountUiState> = mutableState.asStateFlow()

    private var work: Job? = null

    init {
        viewModelScope.launch {
            // The answer was lost, and then the session turned out to be gone: it had worked.
            authRepository.authState.collect { auth ->
                if (auth == AuthState.SignedOut) {
                    mutableState.update {
                        val unanswered = (it.step as? DeleteAccountStep.Form)?.problem == DeletionProblem.NoAnswer
                        if (unanswered) it.deleted() else it
                    }
                }
            }
        }
    }

    fun onKeepDocumentsChange(keep: Boolean) = change { it.copy(keepDocuments = keep) }

    fun onPasswordChange(value: String) =
        change { it.copy(password = value, passwordMissing = false, passwordWrong = false) }

    fun onUnderstoodChange(understood: Boolean) =
        change { it.copy(understood = understood, understoodMissing = false) }

    fun onDelete() {
        val current = mutableState.value
        if (current.step !is DeleteAccountStep.Form || work?.isActive == true) return
        if (current.password.isEmpty() || !current.understood) {
            mutableState.update {
                it.copy(passwordMissing = it.password.isEmpty(), understoodMissing = !it.understood)
            }
            return
        }
        val first = if (current.keepDocuments) DeletionProgress.Fetching(left = 0) else DeletionProgress.Deleting
        mutableState.update { it.copy(step = DeleteAccountStep.Working(first), passwordWrong = false) }
        work = viewModelScope.launch {
            try {
                val result = deletion.delete(current.password, current.keepDocuments, ::onProgress)
                mutableState.update { it.after(result) }
            } catch (e: CancellationException) {
                mutableState.update { it.copy(step = DeleteAccountStep.Form()) }
                throw e
            }
        }
    }

    /** Stops while the account is still there; does nothing once the server is being asked. */
    fun onStop() {
        val stopped = mutableState.updateAndGet {
            val step = it.step
            if (step is DeleteAccountStep.Working && step.canStop) it.copy(step = step.copy(stopping = true)) else it
        }
        if ((stopped.step as? DeleteAccountStep.Working)?.stopping == true) work?.cancel()
    }

    /**
     * Comes from another thread. Whether "stop" or "the server is asked now" was first is decided
     * by this one state: once it says stopping, this throws, and the server is not asked.
     */
    private fun onProgress(progress: DeletionProgress) {
        val now = mutableState.updateAndGet {
            val step = it.step
            if (step is DeleteAccountStep.Working && !step.stopping) it.copy(step = step.copy(progress = progress)) else it
        }
        if ((now.step as? DeleteAccountStep.Working)?.stopping != false) throw CancellationException("stopped")
    }

    /** What is filled in stays as it is while it is being used. */
    private fun change(edit: (DeleteAccountUiState) -> DeleteAccountUiState) =
        mutableState.update { if (it.step is DeleteAccountStep.Form) edit(it) else it }
}

private fun DeleteAccountUiState.deleted(): DeleteAccountUiState =
    copy(step = DeleteAccountStep.Deleted(documentsKept = keepDocuments), password = "")

private fun DeleteAccountUiState.after(result: DeletionResult): DeleteAccountUiState = when (result) {
    DeletionResult.Deleted -> deleted()
    is DeletionResult.Failed -> {
        val asked = (step as? DeleteAccountStep.Working)?.progress == DeletionProgress.Deleting
        val error = result.error
        val document = result.document
        when {
            error is AppError.Api && error.code == ApiErrorCode.INVALID_CREDENTIALS ->
                // Emptied: the field gets the focus, and what is typed next must not go in front of it.
                copy(step = DeleteAccountStep.Form(), password = "", passwordWrong = true)
            document != null -> copy(step = DeleteAccountStep.Form(DeletionProblem.DocumentMissing(document, error)))
            !asked -> copy(step = DeleteAccountStep.Form(DeletionProblem.NotAsked(error)))
            error.leavesOpen() -> copy(step = DeleteAccountStep.Form(DeletionProblem.NoAnswer))
            else -> copy(step = DeleteAccountStep.Form(DeletionProblem.Refused(error)))
        }
    }
}

/** Whether the server may have deleted the account all the same. */
private fun AppError.leavesOpen(): Boolean = when (this) {
    is AppError.Api -> httpStatus >= 500
    AppError.SignedOut, AppError.NotPaired -> false
    else -> true
}
