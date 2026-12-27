package app.scanova.core.data.forms

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.scanova.core.data.export.PdfPages
import app.scanova.core.data.export.PixelSize
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fills in a real form with Android's own PDF reader, which only runs on a
 * device or emulator with Android 12 or later: `./gradlew :core:data:connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class PdfFormDeviceTest {

    private fun asset(name: String): ByteArray =
        InstrumentationRegistry.getInstrumentation().context.assets.open("forms/$name").readBytes()

    private fun open(pdf: ByteArray, password: String? = null): PdfForm =
        (AndroidPdfForms.open(pdf, password) as FormOpening.Opened).form

    private fun PdfForm.all(): List<FormField> = (0 until pageCount).flatMap(::fields)

    private fun PdfForm.named(label: String): FormField = all().first { it.label == label }

    private fun PdfForm.written(): ByteArray = ByteArrayOutputStream().also(::write).toByteArray()

    @Test
    fun knowsEveryKindOfField() = open(asset("form.pdf")).use { form ->
        val kinds = form.all().groupingBy { it.kind }.eachCount()
        assertEquals(
            mapOf(
                FormFieldKind.TEXT to 6,
                FormFieldKind.CHECK_BOX to 1,
                FormFieldKind.RADIO to 3,
                FormFieldKind.DROP_DOWN to 1,
                FormFieldKind.LIST to 1,
            ),
            kinds,
        )
        assertEquals(8, form.named("Member number").maxLength)
        assertTrue(form.named("Address").multiLine)
        assertTrue(form.named("Office number").readOnly)
        assertEquals(listOf("Central", "North", "South"), form.named("Branch").options.map { it.label })
    }

    @Test
    fun whatIsFilledInIsStillThereInTheWrittenPdf() {
        val pdf = open(asset("form.pdf")).use { form ->
            form.setText(form.named("Full name"), "Ayesha Khan")
            form.setText(form.named("Full name"), "Ayesha Malik")
            form.setText(form.named("Address"), "12 Canal Road\nLahore")
            form.press(form.named("Send me the newsletter"))
            form.press(form.all().filter { it.kind == FormFieldKind.RADIO }[1])
            form.choose(form.named("Branch"), setOf(2))
            form.choose(form.named("Interests"), setOf(1, 3))
            form.setText(form.named("Emergency contact"), "Bilal, 0300 1234567")
            form.written()
        }
        open(pdf).use { form ->
            assertEquals("Ayesha Malik", form.named("Full name").value)
            assertEquals(listOf("12 Canal Road", "Lahore"), form.named("Address").value.lines())
            assertTrue(form.named("Send me the newsletter").checked)
            assertEquals(listOf(false, true, false), form.all().filter { it.kind == FormFieldKind.RADIO }.map { it.checked })
            assertEquals("South", form.named("Branch").value)
            assertEquals(listOf(1, 3), form.named("Interests").options.indices.filter { form.named("Interests").options[it].selected })
            assertEquals("Bilal, 0300 1234567", form.named("Emergency contact").value)
        }
    }

    @Test
    fun aFieldCanBeEmptiedAndABoxUnticked() = open(asset("form.pdf")).use { form ->
        val name = form.named("Full name")
        form.setText(name, "Ayesha")
        form.setText(name, "")
        assertEquals("", form.named("Full name").value)
        val box = form.named("Send me the newsletter")
        form.press(box)
        form.press(box)
        assertFalse(form.named("Send me the newsletter").checked)
    }

    @Test
    fun drawsWhatIsFilledIn() {
        val size = PixelSize(595, 842)
        val (empty, pdf) = open(asset("form.pdf")).use { form ->
            val before = form.render(0, size).ink()
            form.setText(form.named("Full name"), "Ayesha Khan")
            assertTrue("The page does not show the name", form.render(0, size).ink() > before)
            before to form.written()
        }
        // The library and other phones draw the finished PDF without knowing that it is a form.
        PdfPages.fromMemory(pdf).use { pages ->
            assertTrue("The written PDF does not show the name", pages.render(0, size).ink() > empty)
        }
    }

    @Test
    fun aLockedFormOpensWithItsPasswordAndIsWrittenWithout() {
        val locked = asset("form-locked.pdf")
        assertThrows(SecurityException::class.java) { AndroidPdfForms.open(locked) }
        assertThrows(SecurityException::class.java) { AndroidPdfForms.open(locked, "green tree") }
        val unlocked = open(locked, "blue tree").use { form ->
            form.setText(form.named("Full name"), "Ayesha Khan")
            form.written()
        }
        open(unlocked).use { assertEquals("Ayesha Khan", it.named("Full name").value) }
    }

    /** Locked against changes only, as many offices send them: it opens for everyone. */
    @Test
    fun aFormThatOnlyItsOwnerMayChangeIsFilledInToo() {
        val pdf = open(asset("form-owner-only.pdf")).use { form ->
            form.setText(form.named("Full name"), "Ayesha Khan")
            form.written()
        }
        open(pdf).use { assertEquals("Ayesha Khan", it.named("Full name").value) }
    }

    @Test
    fun anOrdinaryPdfIsNotAForm() {
        assertEquals(FormOpening.NotAForm(NoFormReason.NO_FIELDS), AndroidPdfForms.open(asset("flat.pdf")))
    }

    /** How many dark pixels there are. */
    private fun Bitmap.ink(): Int {
        val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
        return pixels.count { android.graphics.Color.luminance(it) < 0.3f }
    }
}
