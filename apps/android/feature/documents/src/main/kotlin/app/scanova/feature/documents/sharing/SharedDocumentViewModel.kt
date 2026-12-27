package app.scanova.feature.documents.sharing

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.sharing.FolderDocument
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import app.scanova.feature.documents.navigation.SharedDocumentDestination
import app.scanova.feature.documents.viewer.InMemoryPdf
import app.scanova.feature.documents.viewer.ViewerContent
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SharedDocumentUiState(
    /** What the folder says about the document; null until it is known. */
    val document: FolderDocument? = null,
    val content: ViewerContent = ViewerContent.Loading,
    val isSavingCopy: Boolean = false,
    val message: FolderMessage? = null,
    val closed: Boolean = false,
) {
    /** Its owner may have taken it out, or this person is no longer in the folder. */
    val isGone: Boolean get() = (content as? ViewerContent.Failed)?.error?.isNotFound == true
}

/** State holder for reading a document in a shared folder. Its pages stay in memory and go with the screen. */
@HiltViewModel(assistedFactory = SharedDocumentViewModel.Factory::class)
internal class SharedDocumentViewModel @AssistedInject constructor(
    @Assisted private val destination: SharedDocumentDestination,
    private val sharing: SharingRepository,
    private val dispatchers: AppDispatchers,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(destination: SharedDocumentDestination): SharedDocumentViewModel
    }

    private val mutableState = MutableStateFlow(SharedDocumentUiState())
    val state: StateFlow<SharedDocumentUiState> = mutableState.asStateFlow()

    private var pdf: InMemoryPdf? = null

    private val pages = object : LruCache<String, Bitmap>(PAGE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    init {
        load()
        viewModelScope.launch {
            sharing.state.collect { access ->
                if (access == SharingState.SIGNED_OUT) mutableState.update { it.copy(closed = true) }
            }
        }
    }

    fun onRetry() = load()

    private fun load() {
        mutableState.update { it.copy(content = ViewerContent.Loading) }
        viewModelScope.launch {
            val folder = sharing.folder(destination.folderId)
            val document = (folder as? AppResult.Success)?.value?.documents?.firstOrNull { it.id == destination.documentId }
            mutableState.update { it.copy(document = document) }
        }
        viewModelScope.launch {
            val content = open()
            mutableState.update { it.copy(content = content) }
        }
    }

    private suspend fun open(): ViewerContent {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ViewerContent.PreviewUnsupported
        val bytes = when (val read = sharing.pdf(destination.folderId, destination.documentId)) {
            is AppResult.Success -> read.value
            is AppResult.Failure -> return ViewerContent.Failed(read.error)
        }
        return try {
            withContext(dispatchers.default) {
                val opened = InMemoryPdf(bytes)
                pdf = opened
                ViewerContent.Pages(opened.aspectRatios(), onDevice = false, version = 0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ScanovaLog.warn(TAG, "shared_document_unreadable", e)
            ViewerContent.Failed(AppError.UnexpectedResponse)
        }
    }

    /** One page or thumbnail, [widthPx] wide at most. Null when it cannot be drawn. */
    suspend fun page(index: Int, widthPx: Int): Bitmap? {
        val width = widthPx.coerceIn(MIN_PAGE_WIDTH, MAX_PAGE_WIDTH)
        val key = "$index:$width"
        return pages.get(key) ?: draw(index, width)?.also { pages.put(key, it) }
    }

    /** One page in the most detail there is, for zooming in. */
    suspend fun pageDetail(index: Int): Bitmap? = draw(index, DETAIL_WIDTH)

    private suspend fun draw(index: Int, width: Int): Bitmap? {
        val opened = pdf ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            withContext(dispatchers.default) { opened.render(index, width) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ScanovaLog.warn(TAG, "shared_page_failed", e)
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun onSaveCopy() {
        val current = mutableState.value
        val document = current.document ?: return
        if (current.isSavingCopy) return
        mutableState.update { it.copy(isSavingCopy = true) }
        viewModelScope.launch {
            val message = when (val saved = sharing.saveCopy(destination.folderId, document)) {
                is AppResult.Success -> FolderMessage.CopySaved(saved.value)
                is AppResult.Failure -> FolderMessage.Failed(saved.error)
            }
            mutableState.update { it.copy(isSavingCopy = false, message = message) }
        }
    }

    fun onMessageShown(message: FolderMessage) = mutableState.update { if (it.message == message) it.copy(message = null) else it }

    override fun onCleared() {
        pages.evictAll()
        val opened = pdf ?: return
        pdf = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { opened.close() }
    }

    private companion object {
        const val TAG = "SharedDocument"
        const val MIN_PAGE_WIDTH = 96
        const val MAX_PAGE_WIDTH = 1600
        const val DETAIL_WIDTH = 2400
        val PAGE_CACHE_BYTES = (Runtime.getRuntime().maxMemory() / 8).toInt()
    }
}
