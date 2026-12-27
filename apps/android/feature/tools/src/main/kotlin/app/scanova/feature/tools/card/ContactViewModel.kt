package app.scanova.feature.tools.card

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.scanova.core.ml.insight.BusinessCardReader
import app.scanova.core.ml.text.PageReader
import app.scanova.feature.tools.common.DocumentBuilder
import app.scanova.feature.tools.common.ToolError
import app.scanova.feature.tools.common.toToolError
import app.scanova.feature.tools.navigation.ContactDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface ContactContent {
    data object Reading : ContactContent

    data class Failed(val error: ToolError) : ContactContent

    /** [nothingRead]: the card's picture says nothing the phone could read; the fields are empty. */
    data class Ready(val entries: List<ContactEntry>, val nothingRead: Boolean) : ContactContent
}

internal data class ContactUiState(
    val content: ContactContent = ContactContent.Reading,
    /** There is no contacts app to hand the contact to. */
    val noApp: Boolean = false,
)

/** Reads a scanned business card and lets the person correct it before it goes to the contacts app. */
@HiltViewModel
internal class ContactViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val builder: DocumentBuilder,
    private val reader: PageReader,
) : ViewModel() {

    private val documentId = savedState.toRoute<ContactDestination>().documentId

    private val mutableState = MutableStateFlow(ContactUiState())
    val state: StateFlow<ContactUiState> = mutableState.asStateFlow()

    init {
        val saved = ContactDraft.restore(savedState.get<ArrayList<String>>(KEY_ENTRIES).orEmpty())
        if (saved.isNotEmpty()) {
            mutableState.update { it.copy(content = ContactContent.Ready(saved, nothingRead = false)) }
        } else {
            read()
        }
    }

    fun onRetry() = read()

    private fun read() {
        mutableState.update { it.copy(content = ContactContent.Reading) }
        viewModelScope.launch {
            val content = try {
                // The front, and the back of a card scanned on both sides.
                val pages = builder.readPages(documentId, most = SIDES) { reader.lines(it) }
                val card = BusinessCardReader.read(ContactDraft.lines(pages))
                ContactContent.Ready(ContactDraft.of(card), nothingRead = card.isEmpty)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ContactContent.Failed(e.toToolError())
            }
            mutableState.update { it.copy(content = content) }
        }
    }

    fun onChange(index: Int, value: String) {
        val ready = state.value.content as? ContactContent.Ready ?: return
        val entries = ready.entries.mapIndexed { at, entry -> if (at == index) entry.copy(value = value.take(MAX_LENGTH)) else entry }
        savedState[KEY_ENTRIES] = ContactDraft.save(entries)
        mutableState.update { it.copy(content = ready.copy(entries = entries)) }
    }

    fun onNoApp() = mutableState.update { it.copy(noApp = true) }

    suspend fun loadPage(): Bitmap? = builder.loadPage(documentId, 0)

    private companion object {
        const val KEY_ENTRIES = "contact_entries"
        const val SIDES = 2
        const val MAX_LENGTH = 300
    }
}
