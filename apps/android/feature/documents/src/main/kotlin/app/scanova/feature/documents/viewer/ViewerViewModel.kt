package app.scanova.feature.documents.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.backup.BackupRepository
import app.scanova.core.data.documents.DocumentEditor
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.DocumentPage
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.privacy.PrivateAccess
import app.scanova.core.data.reminders.Reminders
import app.scanova.core.ml.text.PageReader
import app.scanova.core.ml.text.PlacedWord
import app.scanova.feature.documents.navigation.ViewerDestination
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface ViewerContent {
    data object Loading : ViewerContent

    /**
     * Pages are available; [aspectRatios] holds width ÷ height of each.
     * [onDevice]: the page images are on this phone (scanned or imported here), so the pages can be edited.
     * [version] changes whenever the pages change (an edit, a newer version from another device).
     */
    data class Pages(val aspectRatios: List<Float>, val onDevice: Boolean, val version: Int) : ViewerContent

    /** A document from another device on an Android version that cannot preview it in memory. */
    data object PreviewUnsupported : ViewerContent

    data class Failed(val error: AppError) : ViewerContent
}

internal enum class ViewerDialog { RENAME, TAGS, FOLDER, NOTE, REMINDER, PRIVATE, TRASH }

internal data class ViewerUiState(
    val document: Document? = null,
    val content: ViewerContent = ViewerContent.Loading,
    val dialog: ViewerDialog? = null,
    /** The folders in use, A to Z. */
    val folders: List<String> = emptyList(),
    /** Notifications are switched off for the app: a reminder could not reach the user. */
    val notificationsOff: Boolean = false,
    /** The reminder that was just settled, until the way back was offered. */
    val doneReminder: Reminder? = null,
    /** The document was just moved into the private folder (true) or out of it, until that was said. */
    val madePrivate: Boolean? = null,
    /** An edit (rename, tags, folder, trash, backup retry) is in progress. */
    val isWorking: Boolean = false,
    val actionError: AppError? = null,
    /** The document is gone (trashed or deleted, here or elsewhere): the screen closes. */
    val closed: Boolean = false,
    /** An account is signed in, so the document has a backup state worth showing. */
    val signedIn: Boolean = false,
    /** "Find in this document"; null while it is closed. */
    val find: FindState? = null,
) {
    /** The page editor works on page images stored on this phone. */
    val canEdit: Boolean get() = (content as? ViewerContent.Pages)?.onDevice == true
}

internal data class FindState(
    val query: String = "",
    val places: List<FoundPlace> = emptyList(),
    /** The place that is shown. Kept as itself: its number changes as earlier pages are read. */
    val current: FoundPlace? = null,
    /** Pages looked at so far, or null while nothing is being searched. */
    val pagesRead: Int? = null,
    /** False once every page was read and none has any text. */
    val anyText: Boolean = true,
    /** Counts the moves to a place, so that going to the same one again shows it again. */
    val moves: Int = 0,
) {
    val isBlank: Boolean get() = query.isBlank()

    /** Zero-based number of the shown place. */
    val position: Int get() = places.indexOf(current)

    fun movedTo(place: FoundPlace?): FindState = if (place == null) this else copy(current = place, moves = moves + 1)

    /** The next place ([by] = 1) or the one before (-1), round and round. */
    fun stepped(by: Int): FindState =
        if (places.isEmpty()) this else movedTo(places[(position + by).mod(places.size)])

    /** The search as [progress] has it; the first place found is shown at once. */
    fun updated(progress: FindProgress): FindState {
        val state = copy(
            places = progress.places,
            pagesRead = progress.pagesRead.takeIf { !progress.done },
            anyText = progress.anyText || !progress.done,
        )
        return if (current == null) state.movedTo(progress.places.firstOrNull()) else state
    }
}

/** What decides the pages on screen; when it changes, they are loaded again. */
private data class ContentKey(val pages: List<DocumentPage>, val sizeBytes: Long?, val pageCount: Int, val attempt: Int)

/** State holder for one open document, on a screen of its own or beside a list. */
@HiltViewModel(assistedFactory = ViewerViewModel.Factory::class)
internal class ViewerViewModel @AssistedInject constructor(
    @Assisted destination: ViewerDestination,
    private val documentRepository: DocumentRepository,
    private val documentEditor: DocumentEditor,
    private val pageReader: PageReader,
    private val reminders: Reminders,
    private val privateAccess: PrivateAccess,
    backupRepository: BackupRepository,
    private val dispatchers: AppDispatchers,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(destination: ViewerDestination): ViewerViewModel
    }

    private val documentId: String = destination.documentId

    private var localPages: List<DocumentPage> = emptyList()
    private var pdf: InMemoryPdf? = null
    private var version = 0
    private val attempt = MutableStateFlow(0)

    private var finder: PageFinder? = null
    private var findJob: Job? = null

    /** The words the document was opened with, until they have been looked for. */
    private var openedWith: String = destination.find
    private val openedAt: Int = destination.page

    /** Rendered pages and thumbnails, keyed by version, page and width. */
    private val pageCache = object : LruCache<String, Bitmap>(PAGE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val mutableState = MutableStateFlow(ViewerUiState())
    val state: StateFlow<ViewerUiState> = mutableState.asStateFlow()

    init {
        val document = documentRepository.observeDocument(documentId)
        viewModelScope.launch {
            document
                .catch { mutableState.update { it.copy(content = ViewerContent.Failed(AppError.LocalStorage)) } }
                .collect { current ->
                    mutableState.update { it.copy(document = current ?: it.document, closed = current == null) }
                }
        }
        viewModelScope.launch {
            backupRepository.status
                .map { it.enabled }
                .distinctUntilChanged()
                .catch { emit(false) }
                .collect { signedIn -> mutableState.update { it.copy(signedIn = signedIn) } }
        }
        viewModelScope.launch {
            documentRepository.observeFolders()
                .catch { emit(emptyList()) }
                .collect { folders -> mutableState.update { it.copy(folders = folders) } }
        }
        viewModelScope.launch {
            // A rename changes neither the pages nor the file, so it never reloads what is on screen.
            combine(
                documentRepository.observePages(documentId),
                document.filterNotNull().map { it.sizeBytes to it.pageCount },
                attempt,
            ) { pages, (size, count), tries -> ContentKey(pages, size, count, tries) }
                .distinctUntilChanged()
                .catch { error ->
                    ScanovaLog.warn(TAG, "viewer_observe_failed", error)
                    mutableState.update { it.copy(content = ViewerContent.Failed(AppError.LocalStorage)) }
                }
                .collectLatest { key -> loadContent(key) }
        }
    }

    private suspend fun loadContent(key: ContentKey) {
        version += 1
        findJob?.cancel()
        finder = null
        pageCache.evictAll()
        closePdf()
        // Pages already on screen stay there while their new version loads.
        if (mutableState.value.content !is ViewerContent.Pages) {
            mutableState.update { it.copy(content = ViewerContent.Loading) }
        }
        val content = try {
            when {
                // Scanned or imported here: the encrypted page images are shown directly.
                key.pages.isNotEmpty() -> {
                    localPages = key.pages
                    ViewerContent.Pages(
                        aspectRatios = key.pages.map { if (it.height > 0) it.width.toFloat() / it.height else DEFAULT_RATIO },
                        onDevice = true,
                        version = version,
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                    localPages = emptyList()
                    openPdf()
                }
                else -> ViewerContent.PreviewUnsupported
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ScanovaLog.warn(TAG, "viewer_load_failed", e)
            ViewerContent.Failed(AppError.LocalStorage)
        }
        mutableState.update { it.copy(content = content) }
        if (content is ViewerContent.Pages) {
            // The pages have changed under a search that is open: look again.
            val open = mutableState.value.find
            val query = open?.query ?: openedWith
            // Opened at a page (moved here from beside its list): the search goes on from there.
            if (query.isNotBlank()) search(query, from = if (open == null) openedAt else 0)
        }
    }

    private suspend fun openPdf(): ViewerContent {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ViewerContent.PreviewUnsupported
        return when (val bytes = documentRepository.readPdf(documentId) { it.readBytes() }) {
            is AppResult.Failure -> ViewerContent.Failed(bytes.error)
            is AppResult.Success -> withContext(dispatchers.default) {
                val opened = InMemoryPdf(bytes.value)
                pdf = opened
                ViewerContent.Pages(opened.aspectRatios(), onDevice = false, version = version)
            }
        }
    }

    fun onRetryLoad() {
        mutableState.update { it.copy(content = ViewerContent.Loading) }
        attempt.update { it + 1 }
    }

    /** Decodes or renders one page, at most [maxWidth] pixels wide. Null when it cannot be shown. */
    suspend fun pageBitmap(index: Int, maxWidth: Int): Bitmap? {
        val width = maxWidth.coerceIn(MIN_PAGE_WIDTH, MAX_PAGE_WIDTH)
        val key = "$version:$index:$width"
        pageCache.get(key)?.let { return it }
        val bitmap = render(index, pdfWidth = width) { imageWidth, _ -> imageWidth / 2 >= width } ?: return null
        pageCache.put(key, bitmap)
        return bitmap
    }

    /**
     * One page as a bitmap: its image from this phone, halved until it is no longer
     * [tooLarge], or else the PDF's page drawn [pdfWidth] pixels wide.
     */
    private suspend fun render(index: Int, pdfWidth: Int, tooLarge: (width: Int, height: Int) -> Boolean): Bitmap? =
        try {
            val page = localPages.getOrNull(index)
            val opened = pdf
            when {
                page != null -> (documentRepository.loadPageImage(page.id) as? AppResult.Success)?.let { jpeg ->
                    withContext(dispatchers.default) { decode(jpeg.value, tooLarge) }
                }
                opened != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    withContext(dispatchers.default) { opened.render(index, pdfWidth) }
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ScanovaLog.warn(TAG, "page_render_failed", e)
            null
        } catch (e: OutOfMemoryError) {
            null
        }

    /**
     * One page in as much detail as the phone can comfortably hold, for zooming in.
     * Not cached: one such page is as large as the whole cache of normal ones.
     * Null when there is no more detail to be had.
     */
    suspend fun pageDetail(index: Int): Bitmap? =
        render(index, pdfWidth = PDF_DETAIL_WIDTH) { width, height -> width.toLong() * height > MAX_DETAIL_PIXELS }

    private fun decode(jpeg: ByteArray, tooLarge: (width: Int, height: Int) -> Boolean): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (tooLarge(bounds.outWidth / sample, bounds.outHeight / sample)) sample *= 2
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // ── Find ────────────────────────────────────────────────────────────

    fun onOpenFind() {
        if (mutableState.value.find != null) return
        openedWith = ""
        findJob?.cancel()
        mutableState.update { it.copy(find = FindState()) }
    }

    fun onCloseFind() {
        openedWith = ""
        findJob?.cancel()
        mutableState.update { it.copy(find = null) }
    }

    /** Searches as the user types, starting at the page on screen. */
    fun onFindQueryChange(query: String, page: Int) {
        openedWith = ""
        search(query, from = page, pause = TYPING_PAUSE_MS)
    }

    fun onFindStep(by: Int) {
        mutableState.update { it.copy(find = it.find?.stepped(by)) }
    }

    private fun search(query: String, from: Int, pause: Long = 0) {
        findJob?.cancel()
        // Opened from a search: only shown once something is found. The title or a tag may have matched instead.
        val quiet = openedWith.isNotEmpty()
        if (!quiet) {
            mutableState.update {
                it.copy(find = FindState(query, pagesRead = if (query.isBlank()) null else 0, moves = it.find?.moves ?: 0))
            }
        }
        val pages = mutableState.value.content as? ViewerContent.Pages ?: return
        findJob = viewModelScope.launch {
            delay(pause)
            val current = finder ?: PageFinder(pages.aspectRatios.size, storedTexts(), ::wordsOn).also { finder = it }
            current.find(query, from).collect { progress ->
                mutableState.update { state ->
                    val find = state.find ?: FindState(query).takeIf { progress.places.isNotEmpty() }
                    state.copy(find = find?.updated(progress))
                }
            }
            openedWith = ""
        }
    }

    /** The text already recognised on each page, to skip pages that cannot match. Only a shortcut: may be empty. */
    private suspend fun storedTexts(): List<String> =
        if (localPages.isEmpty()) {
            emptyList()
        } else {
            (documentEditor.pages(documentId) as? AppResult.Success)?.value.orEmpty().map { it.ocrText }
        }

    /** The words on a page; none when it cannot be shown either. */
    private suspend fun wordsOn(page: Int): List<PlacedWord> {
        val bitmap = render(page, pdfWidth = PDF_READING_WIDTH) { width, height -> width.toLong() * height > MAX_READING_PIXELS }
            ?: return emptyList()
        return try {
            pageReader.words(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    // ── Dialogs and edits ───────────────────────────────────────────────

    fun onShowDialog(dialog: ViewerDialog) {
        mutableState.update { it.copy(dialog = dialog, actionError = null) }
    }

    fun onDismissDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    fun onRename(title: String) = edit { documentRepository.rename(documentId, title) }

    fun onSetTags(text: String) = edit {
        documentRepository.setTags(documentId, text.split(',', '\n', ';'))
    }

    fun onRetryUpload() = edit { documentRepository.retryUpload(documentId) }

    fun onFolderChosen(folder: String) = edit { documentRepository.setFolder(documentId, folder) }

    fun onToggleFavorite() {
        val document = mutableState.value.document ?: return
        edit { documentRepository.setFavorite(documentId, !document.favorite) }
    }

    fun onMoveToTrash() = edit { documentRepository.moveToTrash(documentId) }

    /** The private folder is unlocked, so there is no need to ask for the owner again. */
    val privateIsOpen: Boolean get() = privateAccess.isOpen.value

    /** Only for the phone's owner. The folder opens along with it: the document is on screen, and stays there. */
    fun onMoveToPrivate() {
        privateAccess.open()
        setPrivate(true)
    }

    fun onTakeOutOfPrivate() = setPrivate(false)

    private fun setPrivate(isPrivate: Boolean) = edit {
        documentRepository.setPrivate(documentId, isPrivate).also { result ->
            if (result is AppResult.Success) mutableState.update { it.copy(madePrivate = isPrivate) }
        }
    }

    fun onMadePrivateShown() {
        mutableState.update { it.copy(madePrivate = null) }
    }

    fun onSetNote(note: String) = edit { documentRepository.setNote(documentId, note) }

    // ── Reminder ────────────────────────────────────────────────────────

    fun onSetReminder(reminder: Reminder) = edit { documentRepository.setReminder(documentId, reminder) }

    /** Paid, renewed, answered: the reminder has done its work. Offers the way back. */
    fun onReminderDone() {
        val reminder = mutableState.value.document?.reminder ?: return
        edit {
            documentRepository.setReminder(documentId, null).also { result ->
                if (result is AppResult.Success) mutableState.update { it.copy(doneReminder = reminder) }
            }
        }
    }

    fun onDoneShown() {
        mutableState.update { it.copy(doneReminder = null) }
    }

    fun onDismissSuggestion() = edit { documentRepository.dismissSuggestedReminder(documentId) }

    /** The screen came back: notifications may have been switched on or off in the phone's settings meanwhile. */
    fun onResumed() {
        val off = !reminders.canNotify()
        val turnedOn = mutableState.value.notificationsOff && !off
        mutableState.update { it.copy(notificationsOff = off) }
        // What could not be said until now.
        if (turnedOn) viewModelScope.launch { reminders.refresh() }
    }

    private fun edit(action: suspend () -> AppResult<Unit>) {
        mutableState.update { it.copy(dialog = null, isWorking = true, actionError = null) }
        viewModelScope.launch {
            val result = action()
            mutableState.update { it.copy(isWorking = false, actionError = (result as? AppResult.Failure)?.error) }
        }
    }

    private fun closePdf() {
        val opened = pdf ?: return
        pdf = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { opened.close() }
    }

    override fun onCleared() {
        pageCache.evictAll()
        closePdf()
    }

    private companion object {
        const val TAG = "Viewer"
        const val DEFAULT_RATIO = 0.7f
        const val MIN_PAGE_WIDTH = 96
        const val MAX_PAGE_WIDTH = 1600

        /** About 48 MB as a bitmap; a 300 dpi A4 page has 8.7 million pixels. */
        const val MAX_DETAIL_PIXELS = 12_000_000L
        const val PDF_DETAIL_WIDTH = 2400

        /** Sizes at which small print can still be read: an A4 page at about 200 dpi, and up to 300 dpi. */
        const val PDF_READING_WIDTH = 1700
        const val MAX_READING_PIXELS = 9_000_000L
        const val TYPING_PAUSE_MS = 300L
        val PAGE_CACHE_BYTES = max(24, (Runtime.getRuntime().maxMemory() / 8 / 1024 / 1024).toInt()) * 1024 * 1024
    }
}
