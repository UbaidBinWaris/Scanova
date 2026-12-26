package app.scanova.core.data.export

import app.scanova.core.data.model.Document
import app.scanova.core.data.model.ReminderKind
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val LIST_FILE_NAME = "Documents.csv"
internal const val PROBLEMS_FILE_NAME = "Not everything is here.txt"

/** Why a document is not, or not completely, in the archive. The texts travel with it, so they are not translated. */
internal enum class ArchiveProblem(val text: String) {
    NOT_DOWNLOADED("It is only on the server, and could not be downloaded."),
    UNREADABLE("The phone could not read the file."),
    DAMAGED("The file is damaged. Only the first part of it is here."),
}

/** @property file its path in the archive; null when it has no file there */
internal data class ArchivedDocument(val document: Document, val file: String?, val problem: ArchiveProblem?)

private val COLUMNS = listOf(
    "File",
    "Title",
    "Folder",
    "Tags",
    "Favourite",
    "Scanned (UTC)",
    "Pages",
    "Note",
    "Reminder date",
    "Reminder about",
    "Remind days before",
    "Problem",
)

private const val LINE_END = "\r\n"

/** Makes Excel read the file as UTF-8. */
private const val BYTE_ORDER_MARK = '\uFEFF'

private val SCANNED_AT: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC)

/**
 * What a PDF cannot carry (folder, tags, note, reminder), as a table every spreadsheet
 * program opens. The same table as the server's (`apps/api/src/export/document-list.ts`).
 */
internal fun documentList(documents: List<ArchivedDocument>): ByteArray {
    val rows = documents.map { (document, file, problem) ->
        val reminder = document.reminder
        listOf(
            file.orEmpty(),
            document.title,
            document.folder,
            document.tags.joinToString(", "),
            if (document.favorite) "Yes" else "",
            SCANNED_AT.format(document.capturedAt),
            document.pageCount.toString(),
            document.note,
            reminder?.date?.toString().orEmpty(),
            when (reminder?.kind) {
                null -> ""
                ReminderKind.DUE -> "Due"
                ReminderKind.EXPIRY -> "Expires"
                ReminderKind.OTHER -> "Reminder"
            },
            reminder?.daysBefore?.toString().orEmpty(),
            problem?.text.orEmpty(),
        )
    }
    return buildString {
        append(BYTE_ORDER_MARK)
        for (cells in listOf(COLUMNS) + rows) {
            cells.joinTo(this, ",", transform = ::csvCell)
            append(LINE_END)
        }
    }.toByteArray(Charsets.UTF_8)
}

/** Says in plain words what is missing; null when everything is there. */
internal fun problemList(documents: List<ArchivedDocument>): ByteArray? {
    val lines = documents.mapNotNull { (document, _, problem) ->
        problem?.let { "- ${document.title.replace(Regex("\\s+"), " ")}: ${it.text}" }
    }
    if (lines.isEmpty()) return null
    val text = listOf("These documents are missing here, or not complete:", "") +
        lines + listOf("", "Everything else was saved.", "")
    return (BYTE_ORDER_MARK + text.joinToString(LINE_END)).toByteArray(Charsets.UTF_8)
}

/**
 * A cell that starts like a formula would be run by a spreadsheet program; an apostrophe
 * in front makes it text again.
 */
private fun csvCell(value: String): String {
    val text = if (value.isNotEmpty() && value.first() in "=+-@\t\r") "'$value" else value
    return if (text.any { it in "\",;\r\n" }) "\"${text.replace("\"", "\"\"")}\"" else text
}
