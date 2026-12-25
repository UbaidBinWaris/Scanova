package app.scanova.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.auth.AuthRepository
import app.scanova.core.data.model.AuthState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecoveryCodeUiState(
    /** When the code in use was made; null while there is none. */
    val createdAt: Instant? = null,
    val password: String = "",
    val passwordMissing: Boolean = false,
    val passwordWrong: Boolean = false,
    val isCreating: Boolean = false,
    val error: AppError? = null,
    /** The new code, still to be saved. */
    val code: String? = null,
)

/** State holder for making a recovery code from the account settings. */
@HiltViewModel
class RecoveryCodeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(RecoveryCodeUiState())
    val state: StateFlow<RecoveryCodeUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            // Once: the screen speaks about the code there was when it opened.
            val user = (authRepository.authState.first() as? AuthState.SignedIn)?.user
            mutableState.update { it.copy(createdAt = user?.recoveryCodeCreatedAt) }
        }
    }

    fun onPasswordChange(value: String) =
        mutableState.update { it.copy(password = value, passwordMissing = false, passwordWrong = false, error = null) }

    fun onCreate() {
        val current = mutableState.value
        if (current.isCreating || current.code != null) return
        if (current.password.isEmpty()) {
            mutableState.update { it.copy(passwordMissing = true) }
            return
        }
        mutableState.update { it.copy(isCreating = true, error = null) }
        viewModelScope.launch {
            val result = authRepository.createRecoveryCode(current.password)
            mutableState.update {
                when (result) {
                    is AppResult.Success -> it.copy(isCreating = false, password = "", code = result.value)
                    is AppResult.Failure -> {
                        val wrong = (result.error as? AppError.Api)?.code == ApiErrorCode.INVALID_CREDENTIALS
                        it.copy(isCreating = false, passwordWrong = wrong, error = result.error.takeUnless { wrong })
                    }
                }
            }
        }
    }
}
