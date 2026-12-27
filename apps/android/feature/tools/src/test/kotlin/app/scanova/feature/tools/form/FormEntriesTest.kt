package app.scanova.feature.tools.form

import android.graphics.Bitmap
import app.scanova.core.data.export.PixelSize
import app.scanova.core.data.forms.FormArea
import app.scanova.core.data.forms.FormField
import app.scanova.core.data.forms.FormFieldKind
import app.scanova.core.data.forms.FormOption
import app.scanova.core.data.forms.PdfForm
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class FormEntriesTest {

    private val area = FormArea(0f, 0f, 0.1f, 0.1f)
    private val name = FormField(0, 0, FormFieldKind.TEXT, area, "Name")
    private val agree = FormField(0, 1, FormFieldKind.CHECK_BOX, area, "I agree")
    private val small = FormField(0, 2, FormFieldKind.RADIO, area, "Small", checked = true)
    private val large = FormField(0, 3, FormFieldKind.RADIO, area, "Large")
    private val country = FormField(
        1, 0, FormFieldKind.DROP_DOWN, area, "Country",
        value = "Austria",
        options = listOf(FormOption("Austria", true), FormOption("Spain", false)),
    )
    private val form = listOf(name, agree, small, large, country)

    @Test
    fun `nothing is kept of a form nobody touched`() {
        assertEquals(emptyList<String>(), FormEntries.of(form, form))
    }

    @Test
    fun `what was filled in comes back`() {
        val filledIn = listOf(
            name.copy(value = "Ada: 1, Main Street\nVienna"),
            agree.copy(checked = true),
            small.copy(checked = false),
            large.copy(checked = true),
            country.copy(value = "Spain", options = listOf(FormOption("Austria", false), FormOption("Spain", true))),
        )
        val pdf = RecordingForm()
        FormEntries.fillIn(pdf, form, FormEntries.of(form, filledIn))
        assertEquals(
            listOf("Name = Ada: 1, Main Street\nVienna", "press I agree", "press Large", "Country = [1]"),
            pdf.changes,
        )
    }

    @Test
    fun `a field that was emptied stays empty`() {
        val before = listOf(name.copy(value = "Someone else"))
        val pdf = RecordingForm()
        FormEntries.fillIn(pdf, before, FormEntries.of(before, listOf(name)))
        assertEquals(listOf("Name = "), pdf.changes)
    }

    @Test
    fun `lines that do not fit the form are left out`() {
        val pdf = RecordingForm()
        FormEntries.fillIn(pdf, form, listOf("", "0:0", "7:0:t:x", "0:0:c:true", "0:1:t:x", "1:0:o:9", "a:b:t:x"))
        assertEquals(emptyList<String>(), pdf.changes)
    }

    /** Writes down what is done to it. */
    private class RecordingForm : PdfForm {
        val changes = mutableListOf<String>()

        override val pageCount = 2
        override fun pointSize(page: Int) = PixelSize(595, 842)
        override fun fields(page: Int): List<FormField> = emptyList()
        override fun setText(field: FormField, text: String) {
            changes += "${field.label} = $text"
        }
        override fun press(field: FormField) {
            changes += "press ${field.label}"
        }
        override fun choose(field: FormField, options: Set<Int>) {
            changes += "${field.label} = ${options.sorted()}"
        }
        override fun render(page: Int, size: PixelSize): Bitmap = error("not drawn here")
        override fun write(output: OutputStream) = Unit
        override fun close() = Unit
    }
}
