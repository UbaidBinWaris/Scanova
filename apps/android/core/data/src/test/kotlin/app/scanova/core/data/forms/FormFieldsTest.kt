package app.scanova.core.data.forms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormFieldsTest {

    private fun field(index: Int, left: Float, top: Float, right: Float, bottom: Float, page: Int = 0) =
        FormField(page, index, FormFieldKind.TEXT, FormArea(left, top, right, bottom), label = null)

    @Test
    fun `fields follow the page, not the order the PDF lists them in`() {
        val fields = listOf(
            field(0, 0.5f, 0.31f, 0.9f, 0.33f),
            field(1, 0.1f, 0.10f, 0.4f, 0.12f, page = 1),
            field(2, 0.1f, 0.30f, 0.4f, 0.32f),
            field(3, 0.1f, 0.10f, 0.9f, 0.12f),
        )
        assertEquals(listOf(3, 2, 0, 1), FormFields.inReadingOrder(fields).map { it.index })
    }

    @Test
    fun `rows close together stay apart`() {
        // Two rows of two, with hardly any room between them.
        val fields = listOf(
            field(0, 0.5f, 0.200f, 0.9f, 0.220f),
            field(1, 0.1f, 0.222f, 0.4f, 0.242f),
            field(2, 0.5f, 0.222f, 0.9f, 0.242f),
            field(3, 0.1f, 0.200f, 0.4f, 0.220f),
        )
        assertEquals(listOf(3, 0, 1, 2), FormFields.inReadingOrder(fields).map { it.index })
    }

    @Test
    fun `a tap means the field under it, or the nearest in reach`() {
        val small = field(1, 0.10f, 0.10f, 0.12f, 0.12f)
        val big = field(2, 0.05f, 0.05f, 0.50f, 0.50f)
        val far = field(3, 0.80f, 0.80f, 0.90f, 0.85f)
        val fields = listOf(big, small, far)
        fun at(x: Float, y: Float) = FormFields.at(fields, x, y, width = 1000f, height = 1000f, reach = 40f)?.index
        assertEquals(1, at(110f, 110f))
        assertEquals(2, at(300f, 300f))
        assertEquals(3, at(780f, 790f))
        assertNull(at(700f, 700f))
    }

    @Test
    fun `labels a person wrote are kept`() {
        assertEquals("Date of birth", FormLabels.readable(" Date of  birth "))
        assertEquals("1. Name (as shown on your ID)", FormLabels.readable("1. Name (as shown on your ID)"))
    }

    @Test
    fun `names a program gave are made readable`() {
        assertEquals("Full name", FormLabels.readable("full_name"))
        assertEquals("First name", FormLabels.readable("firstName"))
        assertEquals("Applicant address", FormLabels.readable("form1.page1.applicant_address"))
        assertEquals("Last name", FormLabels.readable("topmostSubform[0].Page1[0].LastName[0]"))
        assertEquals("NTN number", FormLabels.readable("NTN_number"))
    }

    @Test
    fun `names that say nothing are left out`() {
        val names = listOf(null, "", "Text12", "text_3", "f1_01", "topmostSubform[0].Page1[0].f1_01[0]", "Check Box 7", "undefined_2", "c2", "x")
        assertEquals(names.map { null }, names.map(FormLabels::readable))
    }
}
