package app.scanova.feature.documents.privacy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.privacy.PrivateAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** State holder for [PrivateGuard]. */
@HiltViewModel
internal class PrivateGuardViewModel @Inject constructor(
    documents: DocumentRepository,
    private val access: PrivateAccess,
) : ViewModel() {

    /** Which documents are private; null until that is known. If it cannot be read, all of them are taken to be. */
    val isPrivate: StateFlow<((documentId: String) -> Boolean)?> = documents.observePrivateIds()
        .map<Set<String>, (String) -> Boolean> { ids -> ids::contains }
        .catch { error ->
            ScanovaLog.warn(TAG, "private_ids_failed", error)
            emit { true }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val isOpen: StateFlow<Boolean> = access.isOpen

    /** The phone's owner was here a moment ago. */
    fun onOwnerConfirmed() = access.open()

    private companion object {
        const val TAG = "PrivateGuard"
    }
}
