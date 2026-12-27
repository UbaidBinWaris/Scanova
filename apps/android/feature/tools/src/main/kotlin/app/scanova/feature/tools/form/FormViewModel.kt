package app.scanova.feature.tools.form

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.export.PixelSize
import app.scanova.core.data.forms.FormField
import app.scanova.core.data.forms.FormFieldKind
import app.scanova.core.data.forms.FormFields
import app.scanova.core.data.forms.FormOpening
import app.scanova.core.data.forms.NoFormReason
import app.scanova.core.data.forms.PdfForm
import app.scanova.core.data.forms.PdfForms
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.DocumentBuilder
import app.scanova.feature.tools.common.ToolError
import app.scanova.feature.tools.common.ToolException
import app.scanova.feature.tools.common.WorkProgress
import app.scanova.feature.tools.common.formatDate
import app.scanova.feature.tools.common.opening
import app.scanova.feature.tools.common.toToolError
import app.scanova.feature.tools.importer.titleFromFileName
import app.scanova.feature.tools.navigation.ToolFlowDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal sealed interface FormStage {
    /** Nothing picked yet. */
    data object Start : FormStage

    /** Picking one of the library's documents. */
    data object PickDocument : FormStage

    data object Opening : FormStage

    /** The PDF is locked; [attempt] counts the wrong passwords given. */
    data class Locked(val fileName: String?, val attempt: Int) : FormStage

    data class NotAForm(val reason: NoFormReason) : FormStage

    data class Failed(val error: ToolError) : FormStage

    data object FillingIn : FormStage

    /** The finished form, or the PDF to write on, is being saved. */
    data class Saving(val progress: WorkProgress) : FormStage
}

/** A form on the screen. */
internal data class OpenForm(
    val title: String,
    /** Width divided by height of each page. */
    val aspectRatios: List<Float>,
    /** Every field, in the order a person fills them in. */
    val fields: List<FormField>,
    /** How often each page has changed; a page is drawn again when its number does. */
    val versions: List<Int>,
    /** Which of [fields] is being filled in; null for none. */
    val active: Int? = null,
    /** What is typed for the active field; the PDF gets it a moment later. */
    val typed: String = "",
    /** Something was filled in that is not saved. */
    val changed: Boolean = false,
) {
    val activeField: FormField? get() = active?.let(fields::getOrNull)
}

/** Where to go when the form is done. */
internal sealed interface FormExit {
    data class Open(val documentId: String) : FormExit

    /** To the document's page editor, for a signature or for writing on the page. */
    data class WriteOn(val documentId: String) : FormExit

    data object Close : FormExit
}

internal data class FormUiState(
    val stage: FormStage = FormStage.Start,
    val form: OpenForm? = null,
    /** Saving failed; the form is still open. */
    val error: ToolError? = null,
    val confirmingLeave: Boolean = false,
    val exit: FormExit? = null,
)

/**
 * Fills in a PDF's fields: opens a PDF from the phone or a saved document,
 * keeps what is typed in step with the PDF ([PdfForm]) and saves the result
 * as a new document. The PDF it came from is not changed.
 */
@HiltViewModel
internal class FormViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val builder: DocumentBuilder,
    private val documents: DocumentRepository,
    private val forms: PdfForms,
    private val dispatchers: AppDispatchers,
    private val clock: TimeSource,
) : ViewModel() {

    private val mutableState = MutableStateFlow(FormUiState())
    val state: StateFlow<FormUiState> = mutableState.asStateFlow()

    /** The PDF being worked on: a picked file's address, or a document's id. */
    private var file: String?
        get() = savedState[KEY_FILE]
        set(value) = savedState.set(KEY_FILE, value)
    private var documentId: String?
        get() = savedState[KEY_DOCUMENT]
        set(value) = savedState.set(KEY_DOCUMENT, value)

    private var bytes: ByteArray? = null
    private var form: PdfForm? = null

    /** The fields as they were in the PDF, to tell what the person filled in. */
    private var untouched: List<FormField> = emptyList()

    /** Changes to the PDF happen one after the other, in the order they were made. */
    private val edits = Mutex()
    private var typing: Job? = null
    private var job: Job? = null
    private var beforeSaving: FormStage = FormStage.Start

    init {
        val route = savedState.toRoute<ToolFlowDestination>()
        // Handed over by the import, or open when Android ended the app.
        if (file == null && documentId == null) file = route.files.firstOrNull()
        if (file != null || documentId != null) open()
    }

    // ── Opening ─────────────────────────────────────────────────────────

    fun onFilePicked(uri: Uri?) {
        if (uri == null) return
        start(file = uri.toString(), documentId = null)
    }

    /** No app can pick files (should not happen on a phone with Google's or the system's picker). */
    fun onPickerUnavailable() = mutableState.update { it.copy(stage = FormStage.Failed(ToolError.Unreadable(null))) }

    fun onChooseDocument() = mutableState.update { it.copy(stage = FormStage.PickDocument) }

    fun onDocumentPicked(id: String) = start(file = null, documentId = id)

    fun onStartOver() {
        job?.cancel()
        letGo()
        file = null
        documentId = null
        savedState.remove<List<String>>(KEY_ENTRIES)
        mutableState.value = FormUiState()
    }

    fun onPassword(password: String) = open(password)

    private fun start(file: String?, documentId: String?) {
        letGo()
        this.file = file
        this.documentId = documentId
        savedState.remove<List<String>>(KEY_ENTRIES)
        open()
    }

    private fun open(password: String? = null) {
        val attempt = (state.value.stage as? FormStage.Locked)?.attempt
        job?.cancel()
        mutableState.update { it.copy(stage = FormStage.Opening, form = null, error = null) }
        job = viewModelScope.launch {
            try {
                show(password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = e.toToolError()
                val stage = if (error is ToolError.PasswordProtected) {
                    FormStage.Locked(error.fileName, attempt = if (attempt == null) 0 else attempt + 1)
                } else {
                    FormStage.Failed(error)
                }
                mutableState.update { it.copy(stage = stage) }
            }
        }
    }

    private suspend fun show(password: String?) {
        val uri = file?.toUri()
        val name = uri?.let { builder.displayName(it) }
        val pdf = bytes ?: (if (uri != null) builder.readPdf(uri) else builder.readStoredPdf(checkNotNull(documentId))).also { bytes = it }
        val title = title(name)
        val stage = withContext(dispatchers.default) {
            when (val opened = opening(name) { forms.open(pdf, password) }) {
                is FormOpening.NotAForm -> FormStage.NotAForm(opened.reason)
                is FormOpening.Opened -> {
                    form = opened.form
                    prepare(opened.form, title)
                    FormStage.FillingIn
                }
            }
        }
        // The form has its own copy.
        if (stage == FormStage.FillingIn) bytes = null
        mutableState.update { it.copy(stage = stage) }
    }

    private fun prepare(opened: PdfForm, title: String) {
        untouched = opened.allFields()
        val entries = savedState.get<List<String>>(KEY_ENTRIES).orEmpty()
        if (entries.isNotEmpty()) FormEntries.fillIn(opened, untouched, entries)
        val pages = 0 until opened.pageCount
        val open = OpenForm(
            title = title,
            aspectRatios = pages.map { page -> opened.pointSize(page).let { it.width.toFloat() / it.height.coerceAtLeast(1) } },
            fields = if (entries.isEmpty()) untouched else opened.allFields(),
            versions = pages.map { 0 },
            changed = entries.isNotEmpty(),
        )
        mutableState.update { it.copy(form = open) }
    }

    private suspend fun title(fileName: String?): String {
        val id = documentId
        if (id == null) return fileName?.let(::titleFromFileName) ?: context.getString(R.string.feature_tools_form_default_title, formatDate(clock.now()))
        val document = documents.observeDocument(id).first()
        // The form it was made from stays in the library: their names tell them apart.
        return document?.let { context.getString(R.string.feature_tools_form_copy_title, it.title) }
            ?: context.getString(R.string.feature_tools_form_default_title, formatDate(clock.now()))
    }

    private fun PdfForm.allFields(): List<FormField> = FormFields.inReadingOrder((0 until pageCount).flatMap(::fields).filterNot { it.readOnly })

    // ── Filling in ──────────────────────────────────────────────────────

    /** A field was tapped: boxes are ticked at once, everything else opens below the page. */
    fun onField(field: FormField) {
        val open = state.value.form ?: return
        val index = open.fields.indexOfFirst(field::isSameAs)
        if (index < 0) return
        activate(index)
        if (field.kind == FormFieldKind.CHECK_BOX || field.kind == FormFieldKind.RADIO) onPress()
    }

    fun onPress() {
        val field = state.value.form?.activeField ?: return
        // A chosen radio button stays chosen, as on paper.
        if (field.kind == FormFieldKind.RADIO && field.checked) return
        change { it.press(field) }
    }

    /** To the next field ([by] 1) or the one before (-1). */
    fun onStep(by: Int) {
        val open = state.value.form ?: return
        val next = (open.active ?: -1) + by
        if (next in open.fields.indices) activate(next)
    }

    fun onCloseField() {
        finishTyping()
        updateForm { it.copy(active = null, typed = "") }
    }

    private fun activate(index: Int) {
        finishTyping()
        updateForm { open -> open.copy(active = index, typed = open.fields[index].value) }
    }

    fun onType(text: String) {
        val field = state.value.form?.activeField?.takeIf { it.takesText } ?: return
        val fitting = field.maxLength?.let(text::take) ?: text
        updateForm { it.copy(typed = fitting) }
        typing?.cancel()
        typing = viewModelScope.launch {
            delay(TYPING_PAUSE_MS)
            typing = null
            putText(field, fitting)
        }
    }

    /** What is still being typed goes into the PDF now. */
    private fun finishTyping() {
        typing?.cancel() ?: return
        typing = null
        val open = state.value.form ?: return
        open.activeField?.let { putText(it, open.typed) }
    }

    private fun putText(field: FormField, text: String) = change { it.setText(field, text) }

    fun onOption(option: Int) {
        val field = state.value.form?.activeField ?: return
        val chosen = field.options.indices.filter { field.options[it].selected }.toSet()
        val wanted = when {
            !field.multiSelect -> setOf(option)
            option in chosen -> chosen - option
            else -> chosen + option
        }
        if (!field.multiSelect) updateForm { it.copy(typed = field.options[option].label) }
        change { it.choose(field, wanted) }
    }

    /** Changes the PDF, then reads back what it made of it: other places can show the same field. */
    private fun change(block: (PdfForm) -> Unit) {
        val opened = form ?: return
        viewModelScope.launch {
            val fields = try {
                edits.withLock {
                    withContext(dispatchers.default) {
                        block(opened)
                        opened.allFields()
                    }
                }
            } catch (e: IllegalArgumentException) {
                // Android does not take it for this field.
                updateState { it.copy(error = ToolError.FieldRefused) }
                return@launch
            } catch (e: IllegalStateException) {
                // The form was closed meanwhile. (Also what a cancelled change ends with.)
                if (e is CancellationException) throw e
                return@launch
            }
            updateForm { open ->
                val changed = open.fields.indices.filter { open.fields[it] != fields.getOrNull(it) }.map { open.fields[it].page }.toSet()
                open.copy(
                    fields = fields,
                    versions = open.versions.mapIndexed { page, version -> if (page in changed) version + 1 else version },
                    changed = open.changed || changed.isNotEmpty(),
                )
            }
            savedState[KEY_ENTRIES] = ArrayList(FormEntries.of(untouched, fields))
        }
    }

    /** One page with what is filled in, [width] pixels wide. Null when it cannot be drawn. */
    suspend fun page(index: Int, width: Int): Bitmap? {
        val opened = form ?: return null
        return try {
            withContext(dispatchers.default) {
                val points = opened.pointSize(index)
                val drawn = width.coerceAtMost(MAX_PAGE_WIDTH)
                val height = (drawn.toFloat() * points.height / points.width.coerceAtLeast(1)).roundToInt()
                opened.render(index, PixelSize(drawn, height.coerceIn(1, MAX_PAGE_HEIGHT)))
            }
        } catch (e: IllegalStateException) {
            // The form was closed meanwhile.
            if (e is CancellationException) throw e
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    // ── Saving and leaving ──────────────────────────────────────────────

    /** Saves the form as a new document, and with [sign] goes on to put a signature on it. */
    fun onSave(sign: Boolean) {
        val opened = form ?: return
        val title = state.value.form?.title ?: return
        onCloseField()
        save { report ->
            // Behind the last change.
            val id = edits.withLock { builder.createFromForm(opened, title, report) }
            if (sign) FormExit.WriteOn(id) else FormExit.Open(id)
        }
    }

    /** The PDF has no fields: it is imported like any other, to write on its pages. */
    fun onWriteOnPages() {
        val id = documentId
        if (id != null) {
            mutableState.update { it.copy(exit = FormExit.WriteOn(id)) }
            return
        }
        val uri = file?.toUri() ?: return
        save { report ->
            val title = title(builder.displayName(uri))
            FormExit.WriteOn(builder.create(title, builder.stagePdf(uri, onPage = report)))
        }
    }

    private fun save(work: suspend (report: (done: Int, total: Int) -> Unit) -> FormExit) {
        if (state.value.stage is FormStage.Saving) return
        beforeSaving = state.value.stage
        mutableState.update { it.copy(stage = FormStage.Saving(WorkProgress()), error = null) }
        job = viewModelScope.launch {
            try {
                val exit = work { done, total -> updateState { it.copy(stage = FormStage.Saving(WorkProgress(done, total))) } }
                updateState { it.copy(exit = exit) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                updateState { it.copy(stage = beforeSaving, error = e.toToolError()) }
            }
        }
    }

    /** Back: closes the field, then the form; asks first when something filled in would be lost. */
    fun onBack() {
        val now = state.value
        when {
            now.stage is FormStage.Saving -> {
                job?.cancel()
                mutableState.update { it.copy(stage = beforeSaving) }
            }
            now.stage == FormStage.PickDocument -> mutableState.update { it.copy(stage = FormStage.Start) }
            now.stage == FormStage.FillingIn && now.form?.active != null -> onCloseField()
            now.stage == FormStage.FillingIn && now.form?.changed == true -> mutableState.update { it.copy(confirmingLeave = true) }
            else -> leave()
        }
    }

    /** Back to the list a document was picked from; out of the tool when there was none. */
    private fun leave() {
        if (documentId == null) {
            mutableState.update { it.copy(confirmingLeave = false, exit = FormExit.Close) }
        } else {
            onStartOver()
            onChooseDocument()
        }
    }

    fun onLeaveDismissed() = mutableState.update { it.copy(confirmingLeave = false) }

    fun onLeaveConfirmed() = leave()

    fun onErrorShown() = mutableState.update { it.copy(error = null) }

    fun onExitHandled() = mutableState.update { it.copy(exit = null) }

    private fun updateState(change: (FormUiState) -> FormUiState) = mutableState.update(change)

    private fun updateForm(change: (OpenForm) -> OpenForm) = mutableState.update { it.copy(form = it.form?.let(change)) }

    private fun letGo() {
        typing?.cancel()
        typing = null
        bytes = null
        form?.close()
        form = null
    }

    override fun onCleared() = letGo()

    private companion object {
        const val KEY_FILE = "form_file"
        const val KEY_DOCUMENT = "form_document"
        const val KEY_ENTRIES = "form_entries"
        const val TYPING_PAUSE_MS = 250L
        const val MAX_PAGE_WIDTH = 2000
        const val MAX_PAGE_HEIGHT = 3000
    }
}
