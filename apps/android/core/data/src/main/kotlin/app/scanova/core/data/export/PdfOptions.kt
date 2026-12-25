package app.scanova.core.data.export

/**
 * What a shared or saved PDF gets, chosen each time. The document in the
 * library never changes: these only shape the copy that leaves the app.
 */
data class PdfOptions(
    /** The recognised words lie over each page, so the text can be searched, selected and read aloud. */
    val selectableText: Boolean = true,
    val pageNumbers: Boolean = false,
    /** Needed to open the PDF; blank for none. */
    val password: String = "",
    /** Written across every page; blank for none. */
    val watermark: String = "",
) {
    /** More than selectable text was asked for: the PDF must be made anew even from a PDF that has its text already. */
    internal val changesPages: Boolean get() = pageNumbers || password.isNotEmpty() || watermark.isNotBlank()

    companion object {
        const val MAX_PASSWORD_LENGTH = 64
        const val MAX_WATERMARK_LENGTH = 40

        /** The PDF exactly as it is in the library. */
        val AS_STORED = PdfOptions(selectableText = false)
    }
}
