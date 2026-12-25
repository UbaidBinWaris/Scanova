package app.scanova.core.codes

import java.net.URI
import java.net.URISyntaxException

/** What a QR code or barcode says. [raw] is always the exact text in the code. */
sealed interface ScannedCode {
    val raw: String

    /** A web address. [host] is the site it really leads to, to check before opening it. */
    data class Link(override val raw: String, val url: String, val host: String) : ScannedCode

    data class Wifi(
        override val raw: String,
        val network: String,
        val password: String,
        val security: WifiSecurity,
    ) : ScannedCode

    data class Contact(
        override val raw: String,
        val name: String,
        val organization: String,
        val phones: List<String>,
        val emails: List<String>,
    ) : ScannedCode

    data class Phone(override val raw: String, val number: String) : ScannedCode

    data class Email(override val raw: String, val address: String, val subject: String, val body: String) : ScannedCode

    /** The number under a product's barcode (EAN, UPC, ISBN). */
    data class Product(override val raw: String) : ScannedCode

    /** Anything else, including addresses that are not for a web browser. */
    data class Text(override val raw: String) : ScannedCode
}

enum class WifiSecurity { OPEN, WPA, WEP }

/**
 * [url] as a link, or as plain text when it is not a web address. Only http and
 * https open from a code: other schemes can start payments or other apps, and
 * the user could not tell from the text what would happen.
 */
fun linkOrText(raw: String, url: String): ScannedCode {
    val typed = url.trim()
    val address = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(typed)) typed else "https://$typed"
    val parsed = try {
        URI(address)
    } catch (e: URISyntaxException) {
        return ScannedCode.Text(raw)
    }
    val scheme = parsed.scheme?.lowercase()
    val host = parsed.host?.lowercase()
    if (host.isNullOrEmpty() || (scheme != "http" && scheme != "https")) return ScannedCode.Text(raw)
    return ScannedCode.Link(raw, address, host)
}
