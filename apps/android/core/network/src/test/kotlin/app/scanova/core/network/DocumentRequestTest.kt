package app.scanova.core.network

import app.scanova.core.network.api.ApiJson
import app.scanova.core.network.api.DocumentDto
import app.scanova.core.network.api.DocumentReminderDto
import app.scanova.core.network.api.UpdateDocumentRequest
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentRequestTest {
    private val stored = """"id":"a","title":"Bill","status":"READY","capturedAt":"","createdAt":"","updatedAt":"""""

    @Test
    fun `a reminder is removed with an explicit null, and left alone when it is absent`() {
        val removed = UpdateDocumentRequest(note = "", reminder = JsonNull)
        assertEquals("""{"note":"","reminder":null}""", ApiJson.encodeToString(removed))
        assertEquals("""{"note":"Paid"}""", ApiJson.encodeToString(UpdateDocumentRequest(note = "Paid")))
    }

    @Test
    fun `a server from before notes is told apart from an empty note`() {
        assertNull(ApiJson.decodeFromString<DocumentDto>("{$stored}").note)
        val current = ApiJson.decodeFromString<DocumentDto>(
            """{$stored,"note":"","reminder":{"date":"2027-01-12","kind":"DUE","daysBefore":3}}""",
        )
        assertEquals("", current.note)
        assertEquals(DocumentReminderDto("2027-01-12", "DUE", 3), current.reminder)
        assertNull(ApiJson.decodeFromString<DocumentDto>("""{$stored,"note":"","reminder":null}""").reminder)
    }

    @Test
    fun `whether a document is private is said either way, and a server that does not know is told apart`() {
        assertEquals("""{"private":false}""", ApiJson.encodeToString(UpdateDocumentRequest(private = false)))
        assertNull(ApiJson.decodeFromString<DocumentDto>("{$stored}").private)
        assertEquals(true, ApiJson.decodeFromString<DocumentDto>("""{$stored,"private":true}""").private)
    }
}
