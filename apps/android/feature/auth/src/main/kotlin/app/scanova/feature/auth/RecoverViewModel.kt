package app.scanova.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.auth.AuthRepository
import app.scanova.core.data.pairing.PairingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecoverUiState(
    /** The server's address, shown so nobody types their code into a look-alike. */
    val serverLabel: String = "",
    val isDefaultServer: Boolean = true,
    val email: String = "",
    val code: String = "",
    val newPassword: String = "",
    val emailInvalid: Boolean = false,
    val codeIncomplete: Boolean = false,
    /** The server knows no such e-mail address and code together; it does not say which is wrong. */
    val refused: Boolean = false,
    /** The server has no recovery codes (an older version). */
    val unsupported: Boolean = false,
    val passwordTooShort: Boolean = false,
    val isRecovering: Boolean = false,
    val error: AppError? = null,
    /** Signed in with the new password; the next code, still to be saved. */
    val nextCode: String? = null,
)

/** State holder for "Forgot your password?": the recovery code and a new password sign the person in. */
@HiltViewModel
class RecoverViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    pairingRepository: PairingRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(RecoverUiState())
    val state: StateFlow<RecoverUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            pairingRepository.pairedServer.collect { server ->
                mutableState.update {
                    it.copy(
                        serverLabel = server?.url?.let(::serverAuthority).orEmpty(),
                        isDefaultServer = server?.isDefault ?: true,
                    )
                }
            }
        }
    }

    /** The address already typed on the sign-in screen, unless something was typed here. */
    fun onStart(email: String) = mutableState.update { if (it.email.isEmpty()) it.copy(email = email) else it }

    fun onEmailChange(value: String) =
        mutableState.update { it.copy(email = value, emailInvalid = false, refused = false, error = null) }

    fun onCodeChange(value: String) =
        mutableState.update { it.copy(code = value, codeIncomplete = false, refused = false, error = null) }

    fun onPasswordChange(value: String) =
        mutableState.update { it.copy(newPassword = value, passwordTooShort = false, error = null) }

    fun onRecover() {
        val current = mutableState.value
        if (current.isRecovering || current.nextCode != null) return
        val emailInvalid = !SignUpViewModel.isPlausibleEmail(current.email)
        val codeIncomplete = !RecoveryCodes.isComplete(current.code)
        val passwordTooShort = current.newPassword.length < SignUpViewModel.MIN_PASSWORD_LENGTH
        if (emailInvalid || codeIncomplete || passwordTooShort) {
            mutableState.update {
                it.copy(emailInvalid = emailInvalid, codeIncomplete = codeIncomplete, passwordTooShort = passwordTooShort)
            }
            return
        }
        mutableState.update { it.copy(isRecovering = true, refused = false, unsupported = false, error = null) }
        viewModelScope.launch {
            val result = authRepository.recover(current.email, current.code, current.newPassword)
            mutableState.update {
                when (result) {
                    is AppResult.Success ->
                        it.copy(isRecovering = false, code = "", newPassword = "", nextCode = result.value)
                    is AppResult.Failure -> it.withRecoverFailure(result.error)
                }
            }
        }
    }
}

/** What a refused recovery means for the form. The shared wording talks about a wrong password. */
internal fun RecoverUiState.withRecoverFailure(error: AppError): RecoverUiState =
    when ((error as? AppError.Api)?.code) {
        ApiErrorCode.INVALID_CREDENTIALS -> copy(isRecovering = false, refused = true)
        ApiErrorCode.NOT_FOUND -> copy(isRecovering = false, unsupported = true)
        else -> copy(isRecovering = false, error = error)
    }
