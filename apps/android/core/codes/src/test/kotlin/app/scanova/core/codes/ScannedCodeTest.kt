package app.scanova.core.codes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannedCodeTest {

    @Test
    fun `a web address names the site it leads to`() {
        val raw = "https://Example.com/menu?table=4"
        assertEquals(ScannedCode.Link(raw, raw, "example.com"), linkOrText(raw, raw))
    }

    @Test
    fun `an address without a scheme opens securely`() {
        assertEquals(
            ScannedCode.Link("example.com/menu", "https://example.com/menu", "example.com"),
            linkOrText("example.com/menu", "example.com/menu"),
        )
    }

    @Test
    fun `the site shown is the real one, not a name put in front of it`() {
        val raw = "https://mybank.com@evil.example/login"
        assertEquals("evil.example", (linkOrText(raw, raw) as ScannedCode.Link).host)
    }

    @Test
    fun `addresses for other apps are only text`() {
        listOf("intent://pay#Intent;end", "upi://pay?pa=x", "javascript:alert(1)", "file:///sdcard/a", "content://x/y").forEach {
            assertTrue(it, linkOrText(it, it) is ScannedCode.Text)
        }
    }

    @Test
    fun `a broken address is only text`() {
        listOf("https://", "http://exa mple.com", "https:///path").forEach {
            assertTrue(it, linkOrText(it, it) is ScannedCode.Text)
        }
    }
}
