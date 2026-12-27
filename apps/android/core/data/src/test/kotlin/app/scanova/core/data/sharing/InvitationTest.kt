package app.scanova.core.data.sharing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class InvitationTest {

    private val id = "9e0b1e3e-7e8a-4fdd-bb7a-02567a05f30f"
    private val secret = "aB3_-".repeat(5).take(22)
    private val address = "https://scanova.example.org/app/join/$id#$secret"
    private val invitation = Invitation(id, secret)

    @Test
    fun `reads an address as it was sent`() {
        assertEquals(invitation, Invitation.parse(address))
        assertEquals(invitation, Invitation.parse("  $address\n"))
        assertEquals(invitation, Invitation.parse("https://home.lan:8443/app/join/$id#$secret"))
    }

    @Test
    fun `finds the address in the message around it`() {
        assertEquals(invitation, Invitation.parse("Hi! Our flat's papers are here: $address. See you"))
        assertEquals(invitation, Invitation.parse("“$address”"))
    }

    @Test
    fun `reads the app link the website makes`() {
        val link = "scanova://join?address=https%3A%2F%2Fscanova.example.org%2Fapp%2Fjoin%2F$id%23$secret"
        assertEquals(invitation, Invitation.parse(link))
        assertEquals(invitation, Invitation.parse(link.replace("join?", "join?from=web&")))
    }

    @Test
    fun `takes nothing that is not a complete invitation`() {
        val refused = listOf(
            "",
            "https://scanova.example.org/app/join/$id",
            address.dropLast(1),
            address + "x",
            "https://scanova.example.org/s/$id#$secret",
            "https://scanova.example.org/app/join/42#$secret",
            "scanova://join",
            "scanova://join?address=%ZZ",
            "scanova://pair?address=" + "x",
        )
        refused.forEach { assertNull(it, Invitation.parse(it)) }
    }

    @Test
    fun `keeps the secret out of logs`() {
        assertFalse(invitation.toString().contains(secret))
        assertFalse(NewInvitation(FolderAccess.VIEWER, address, null).toString().contains(secret))
    }

    @Test
    fun `gives an unknown role the least access`() {
        assertEquals(FolderAccess.CONTRIBUTOR, FolderAccess.of("CONTRIBUTOR"))
        assertEquals(FolderAccess.VIEWER, FolderAccess.of("EDITOR"))
        assertFalse(FolderAccess.VIEWER.canAdd)
    }
}
