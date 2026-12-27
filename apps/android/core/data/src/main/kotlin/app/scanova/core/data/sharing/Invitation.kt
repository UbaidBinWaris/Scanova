package app.scanova.core.data.sharing

import java.net.URLDecoder

/** An invitation to a shared folder, taken from its address. [secret] is what lets someone in. */
data class Invitation(val id: String, val secret: String) {
    override fun toString(): String = "Invitation($id)"

    companion object {
        /** What the website's "Open in the Scanova app" opens; the invitation's address follows. */
        const val APP_LINK = "scanova://join"
        private const val APP_LINK_PARAMETER = "address="

        private const val ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
        private val ADDRESS = Regex(
            "https?://[^\\s/]+/app/join/($ID)/?#([A-Za-z0-9_-]{22})(?![A-Za-z0-9_-])",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Finds an invitation in [text]: its address, a message around it, or an
         * app link that carries it. Null when there is none, or when it is not
         * complete.
         */
        fun parse(text: String): Invitation? {
            val address = if (text.trim().startsWith(APP_LINK, ignoreCase = true)) addressIn(text.trim()) else text
            val (id, secret) = ADDRESS.find(address ?: return null)?.destructured ?: return null
            return Invitation(id.lowercase(), secret)
        }

        private fun addressIn(appLink: String): String? {
            val parameter = appLink.substringAfter('?', "").split('&').firstOrNull { it.startsWith(APP_LINK_PARAMETER) }
            return try {
                parameter?.let { URLDecoder.decode(it.removePrefix(APP_LINK_PARAMETER), "UTF-8") }
            } catch (e: IllegalArgumentException) {
                null
            }
        }
    }
}
