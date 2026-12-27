package app.scanova.core.data.forms

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.models.FormEditRecord
import android.graphics.pdf.models.FormWidgetInfo
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import app.scanova.core.data.export.MemoryFile
import app.scanova.core.data.export.ModernPdf
import app.scanova.core.data.export.ModernPdfReader
import app.scanova.core.data.export.PixelSize
import app.scanova.core.data.export.render
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream

/**
 * A PDF with fields, open to be filled in. Android's own PDF reader keeps the
 * form: it knows the fields, draws what is in them and writes the finished
 * PDF, so nothing here has to understand PDF itself. Everything stays in
 * memory. Calls block and take turns; close it when done.
 */
interface PdfForm : Closeable {
    val pageCount: Int

    /** Size of page [page] in PDF points (1/72 inch). */
    fun pointSize(page: Int): PixelSize

    /** The fields of [page] a person can fill in, with what is in them now. */
    fun fields(page: Int): List<FormField>

    /** Puts [text] into a field that [FormField.takesText]. */
    fun setText(field: FormField, text: String)

    /** Ticks or unticks a box, or chooses a radio button. */
    fun press(field: FormField)

    /** Chooses these [options] (by position) and no others. */
    fun choose(field: FormField, options: Set<Int>)

    /** Draws [page] with what is filled in, at exactly [size] pixels. */
    fun render(page: Int, size: PixelSize): Bitmap

    /**
     * Writes the PDF with what is filled in. It can still be changed later, and opens without a password.
     *
     * @throws java.io.IOException it could not be written completely.
     */
    fun write(output: OutputStream)
}

/** Why a PDF cannot be filled in field by field. */
enum class NoFormReason {
    /** It is an ordinary PDF: nothing in it can be filled in. */
    NO_FIELDS,

    /** Its fields are of a kind (XFA) that only Adobe Reader shows. */
    ADOBE_ONLY,

    /** This phone's Android cannot fill in fields. */
    OLD_ANDROID,
}

sealed interface FormOpening {
    data class Opened(val form: PdfForm) : FormOpening

    data class NotAForm(val reason: NoFormReason) : FormOpening
}

/** Opens PDFs to fill them in. */
interface PdfForms {
    /**
     * Opens [pdf], unlocking it with [password] when it is locked.
     *
     * @throws SecurityException the PDF is locked, and [password] is missing or wrong.
     * @throws java.io.IOException the file is not a PDF or is damaged.
     */
    fun open(pdf: ByteArray, password: String? = null): FormOpening
}

internal object AndroidPdfForms : PdfForms {
    override fun open(pdf: ByteArray, password: String?): FormOpening {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !ModernPdf.isAvailable) {
            return FormOpening.NotAForm(NoFormReason.OLD_ANDROID)
        }
        val descriptor = MemoryFile.of(pdf)
        val reader = try {
            ModernPdfReader.open(descriptor, password)
        } catch (e: Exception) {
            runCatching { descriptor.close() }
            throw e
        }
        val form = AndroidPdfForm(reader, locked = password != null)
        val reason = try {
            when {
                form.hasFields() -> null
                reader.renderer.pdfFormType == PdfRendererPreV.PDF_FORM_TYPE_XFA_FULL -> NoFormReason.ADOBE_ONLY
                else -> NoFormReason.NO_FIELDS
            }
        } catch (e: Exception) {
            form.close()
            throw e
        }
        if (reason == null) return FormOpening.Opened(form)
        form.close()
        return FormOpening.NotAForm(reason)
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@RequiresExtension(extension = Build.VERSION_CODES.S, version = ModernPdf.EXTENSION)
private class AndroidPdfForm(private val reader: ModernPdfReader, private val locked: Boolean) : PdfForm {

    override val pageCount: Int get() = synchronized(reader) { reader.pageCount }

    /** Whether there is anything to fill in; a PDF may call itself a form and have only buttons. */
    fun hasFields(): Boolean =
        reader.renderer.pdfFormType != PdfRendererPreV.PDF_FORM_TYPE_NONE &&
            (0 until pageCount).any { page -> fields(page).any { !it.readOnly && it.kind != FormFieldKind.SIGNATURE } }

    override fun pointSize(page: Int): PixelSize = synchronized(reader) { reader.size(page) }

    override fun fields(page: Int): List<FormField> = onPage(page) { opened ->
        opened.formWidgetInfos.mapNotNull { it.toField(page, opened.width.toFloat(), opened.height.toFloat()) }
    }

    override fun setText(field: FormField, text: String) =
        edit(field, FormEditRecord.EDIT_TYPE_SET_TEXT) { setText(text) }

    override fun press(field: FormField) = onPage(field.page) { opened ->
        val area = opened.getFormWidgetInfoAtIndex(field.index).widgetRect
        val click = FormEditRecord.Builder(FormEditRecord.EDIT_TYPE_CLICK, field.page, field.index)
            .setClickPoint(Point(area.centerX(), area.centerY()))
            .build()
        opened.applyEdit(click)
        Unit
    }

    override fun choose(field: FormField, options: Set<Int>) =
        edit(field, FormEditRecord.EDIT_TYPE_SET_INDICES) { setSelectedIndices(options.sorted().toIntArray()) }

    override fun render(page: Int, size: PixelSize): Bitmap = synchronized(reader) { reader.render(page, size) }

    override fun write(output: OutputStream) = synchronized(reader) {
        val filledIn = contents()
        // Android's "remove the password" is only for a PDF that has one: any other it writes as
        // it was, without what was filled in. So the result is read back before it is trusted.
        val written = listOf(locked, !locked).firstNotNullOfOrNull { removePassword ->
            write(removePassword).takeIf { it.holds(filledIn) }
        } ?: throw IOException("form_not_written")
        output.write(written)
    }

    private fun write(removePassword: Boolean): ByteArray = ByteArrayOutputStream().also { bytes ->
        MemoryFile.copy(bytes) { reader.renderer.write(it, removePassword) }
    }.toByteArray()

    /** What is in every field, page by page. */
    private fun contents(): List<List<Any>> =
        (0 until pageCount).map { page -> fields(page).flatMap { listOf(it.index, it.value, it.checked, it.options) } }

    private fun ByteArray.holds(expected: List<List<Any>>): Boolean = try {
        AndroidPdfForm(ModernPdfReader.open(MemoryFile.of(this), password = null), locked = false).use { it.contents() == expected }
    } catch (e: SecurityException) {
        false
    }

    override fun close() = synchronized(reader) { reader.close() }

    private fun edit(field: FormField, type: Int, value: FormEditRecord.Builder.() -> Unit) = onPage(field.page) { opened ->
        opened.applyEdit(FormEditRecord.Builder(type, field.page, field.index).apply(value).build())
        Unit
    }

    private fun <T> onPage(page: Int, block: (PdfRendererPreV.Page) -> T): T =
        synchronized(reader) { reader.renderer.openPage(page).use(block) }

    private fun FormWidgetInfo.toField(page: Int, pageWidth: Float, pageHeight: Float): FormField? {
        val kind = when (widgetType) {
            FormWidgetInfo.WIDGET_TYPE_TEXTFIELD -> FormFieldKind.TEXT
            FormWidgetInfo.WIDGET_TYPE_CHECKBOX -> FormFieldKind.CHECK_BOX
            FormWidgetInfo.WIDGET_TYPE_RADIOBUTTON -> FormFieldKind.RADIO
            FormWidgetInfo.WIDGET_TYPE_COMBOBOX -> FormFieldKind.DROP_DOWN
            FormWidgetInfo.WIDGET_TYPE_LISTBOX -> FormFieldKind.LIST
            FormWidgetInfo.WIDGET_TYPE_SIGNATURE -> FormFieldKind.SIGNATURE
            // Buttons ("Print", "Reset") do nothing without the program they were made for.
            else -> return null
        }
        val area = FormArea(
            left = widgetRect.left / pageWidth,
            top = widgetRect.top / pageHeight,
            right = widgetRect.right / pageWidth,
            bottom = widgetRect.bottom / pageHeight,
        )
        val ticks = kind == FormFieldKind.CHECK_BOX || kind == FormFieldKind.RADIO
        return FormField(
            page = page,
            index = widgetIndex,
            kind = kind,
            area = area,
            label = FormLabels.readable(accessibilityLabel),
            value = if (ticks) "" else textValue.orEmpty(),
            checked = ticks && textValue.toBoolean(),
            options = listItems.map { FormOption(it.label, it.isSelected) },
            multiLine = isMultiLineText,
            maxLength = maxLength.takeIf { it > 0 },
            multiSelect = isMultiSelect,
            editable = isEditableText,
            readOnly = isReadOnly,
        )
    }
}
