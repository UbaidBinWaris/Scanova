package app.scanova.core.ml.insight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cards as the recogniser returns them, line by line; all people and companies are invented. A larger number is larger print. */
class BusinessCardReaderTest {

    private fun card(vararg lines: Pair<String, Int>) = BusinessCardReader.read(lines.map { CardLine(it.first, it.second.toFloat()) })

    @Test
    fun `a card with everything on it`() {
        assertEquals(
            BusinessCard(
                name = "Sara Malik",
                jobTitle = "Senior Marketing Manager",
                company = "Northwind Traders (Pvt) Ltd",
                phones = listOf(
                    CardPhone("+92 21 3456 7890", PhoneKind.WORK),
                    CardPhone("+92 300 1234567", PhoneKind.MOBILE),
                    CardPhone("+92 21 3456 7891", PhoneKind.FAX),
                ),
                emails = listOf("sara.malik@northwind.com.pk"),
                websites = listOf("www.northwind.com.pk"),
                address = "Office 12, 3rd Floor, Dolmen Tower, Block 4, Clifton, Karachi, Pakistan",
            ),
            card(
                "NORTHWIND TRADERS (PVT) LTD" to 20, "SARA MALIK" to 30, "Senior Marketing Manager" to 16,
                "Tel: +92 21 3456 7890" to 12, "Mob: +92 300 1234567" to 12, "Fax: +92 21 3456 7891" to 12,
                "sara.malik@northwind.com.pk" to 12, "www.northwind.com.pk" to 12,
                "Office 12, 3rd Floor, Dolmen Tower," to 12, "Block 4, Clifton" to 12, "Karachi, Pakistan" to 12,
            ),
        )
    }

    @Test
    fun `the e-mail address tells the name and the company from other large print`() {
        val found = card(
            "Brightwater" to 40, "Creative Thinking" to 22, "James Ortega" to 22, "Partner" to 14,
            "j.ortega@brightwater.io" to 12, "T 020 7946 0123  M 07700 900456" to 12,
        )
        assertEquals("James Ortega", found.name)
        assertEquals("Partner", found.jobTitle)
        assertEquals("Brightwater", found.company)
        assertEquals(listOf(CardPhone("020 7946 0123", PhoneKind.WORK), CardPhone("07700 900456", PhoneKind.MOBILE)), found.phones)
    }

    @Test
    fun `titles and degrees go around a name`() {
        val found = card(
            "Dr. Ayesha Khan, MBBS, FCPS" to 24, "Consultant Cardiologist" to 16, "Shifa Heart Clinic" to 20,
            "Appointments 051-1234567 ext. 42" to 12, "Plot 7, Street 3, Sector H-8, Islamabad 44000" to 10,
        )
        assertEquals("Dr. Ayesha Khan", found.name)
        assertEquals("Consultant Cardiologist", found.jobTitle)
        assertEquals("Shifa Heart Clinic", found.company)
        assertEquals(listOf(CardPhone("051-1234567,42", PhoneKind.WORK)), found.phones)
        assertEquals("Plot 7, Street 3, Sector H-8, Islamabad 44000", found.address)
    }

    @Test
    fun `gaps the recogniser puts into addresses are closed`() {
        val found = card("Omar Farooq" to 20, "Photographer" to 12, "omar @lightbox. studio" to 10, "www. lightbox.studio" to 10, "0300 7654321" to 10)
        assertEquals(listOf("omar@lightbox.studio"), found.emails)
        assertEquals(listOf("www.lightbox.studio"), found.websites)
        assertEquals("Omar Farooq", found.name)
    }

    @Test
    fun `after www any ending makes a web address`() {
        assertEquals(listOf("www.lightbox.photography"), card("Omar Farooq" to 20, "www.lightbox.photography" to 10).websites)
        assertEquals(listOf("www.lightbox.berlin/omar"), card("Omar Farooq" to 20, "www. lightbox.berlin/omar" to 10).websites)
        assertEquals(emptyList<String>(), card("Omar Farooq" to 20, "Lightbox.photography since 1998" to 10).websites)
    }

    @Test
    fun `two numbers on one line are two numbers, a tax number is none`() {
        val found = card("Bilal Ahmed" to 20, "Proprietor" to 12, "0321-1234567 / 0333-7654321" to 10, "NTN: 1234567-8" to 8)
        assertEquals(listOf("0321-1234567", "0333-7654321"), found.phones.map { it.number })
    }

    @Test
    fun `a private address does not name a company`() {
        val found = card("Maria Rossi" to 20, "Interior Designer" to 14, "maria.rossi@gmail.com" to 10, "+39 333 1234567" to 10)
        assertEquals("Maria Rossi", found.name)
        assertEquals(null, found.company)
    }

    @Test
    fun `an empty card has nothing`() {
        assertTrue(BusinessCardReader.read(emptyList()).isEmpty)
        assertTrue(BusinessCardReader.read(listOf(CardLine("~~"))).isEmpty)
    }

    @Test
    fun `a CV starts like a card but is none`() {
        val top = listOf("Ayesha Khan", "Software Engineer", "ayesha@example.com", "+92 300 1234567")
        assertTrue(BusinessCardReader.looksLikeCard(top))
        assertFalse(BusinessCardReader.looksLikeCard(top + listOf("Experience", "Acme, 2020 to 2026")))
    }
}
