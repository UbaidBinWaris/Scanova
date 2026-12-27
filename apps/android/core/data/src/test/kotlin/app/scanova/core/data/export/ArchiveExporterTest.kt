package app.scanova.core.data.export

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.data.model.SyncState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipInputStream
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private val SCANNED = Instant.parse("2026-12-26T08:42:54Z")

private fun document(
    id: String,
    title: String = id,
    folder: String = "",
    stored: Boolean = true,
    isPrivate: Boolean = false,
) = Document(
    id = id,
    title = title,
    tags = emptyList(),
    pageCount = 2,
    sizeBytes = 10,
    capturedAt = SCANNED,
    updatedAt = SCANNED,
    syncState = SyncState.SYNCED,
    hasUnsyncedChanges = false,
    syncError = null,
    storedOnDevice = stored,
    folder = folder,
    isPrivate = isPrivate,
)

private object Unconfined : AppDispatchers {
    override val main: CoroutineDispatcher = Dispatchers.Unconfined
    override val io: CoroutineDispatcher = Dispatchers.Unconfined
    override val default: CoroutineDispatcher = Dispatchers.Unconfined
}

/** Hands out [start], then breaks like a file whose rest does not authenticate. */
private class BrokenAfter(start: ByteArray) : InputStream() {
    private val bytes = ByteArrayInputStream(start)

    override fun read(): Int = bytes.read().also { if (it < 0) throw IOException("damaged") }

    override fun read(b: ByteArray, off: Int, len: Int): Int =
        bytes.read(b, off, len).also { if (it < 0) throw IOException("damaged") }
}

class ArchiveExporterTest {

    /** The library: what opening each document's PDF gives. */
    private val files = mutableMapOf<String, () -> AppResult<InputStream>>()
    private val opened = mutableListOf<String>()

    private fun exporter(documents: List<Document>) = ArchiveExporter(
        documents = { withPrivate -> documents.filter { withPrivate || !it.isPrivate } },
        readPdf = { id, block ->
            opened += id
            when (val file = files.getValue(id)()) {
                is AppResult.Failure -> file
                is AppResult.Success -> try {
                    AppResult.Success(block(file.value))
                } catch (e: IOException) {
                    AppResult.Failure(AppError.LocalStorage)
                }
            }
        },
        dispatchers = Unconfined,
        clock = object : TimeSource {
            override fun now(): Instant = SCANNED
        },
    )

    private fun readable(id: String, content: ByteArray = "pdf of $id".toByteArray()) {
        files[id] = { AppResult.Success(ByteArrayInputStream(content)) }
    }

    private fun failing(id: String, error: AppError) {
        files[id] = { AppResult.Failure(error) }
    }

    private suspend fun save(documents: List<Document>): Pair<ArchiveSummary, Map<String, ByteArray>> {
        val output = ByteArrayOutputStream()
        val result = exporter(documents).writeTo(output) { _, _ -> }
        return (result as AppResult.Success).value to entriesOf(output.toByteArray())
    }

    private fun entriesOf(zip: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                put(entry.name, input.readBytes())
            }
        }
    }

    @Test
    fun `every document is there, in its folder, with a list`() = runTest {
        val large = Random(1).nextBytes(300_000)
        readable("a", large)
        readable("b")
        val (summary, entries) = save(listOf(document("a", "Miete 🏠", "Home"), document("b", "Receipt")))

        assertEquals(ArchiveSummary(saved = 2, problems = emptyList()), summary)
        assertEquals(listOf("Home/Miete 🏠.pdf", "Receipt.pdf", "Documents.csv"), entries.keys.toList())
        assertArrayEquals(large, entries["Home/Miete 🏠.pdf"])
    }

    @Test
    fun `private documents are left out unless they are asked for, and then keep to themselves`() = runTest {
        readable("a")
        readable("b")
        val library = listOf(document("a", "Lease", "Home"), document("b", "Diagnosis", "Home", isPrivate = true))
        assertEquals(setOf("Home/Lease.pdf", "Documents.csv"), save(library).second.keys)
        assertEquals(listOf("a"), opened)

        val output = ByteArrayOutputStream()
        exporter(library).writeTo(output, withPrivate = true) { _, _ -> }
        assertEquals(
            listOf("Home/Lease.pdf", "Private/Diagnosis.pdf", "Documents.csv"),
            entriesOf(output.toByteArray()).keys.toList(),
        )
    }

    @Test
    fun `an empty library still gives a list`() = runTest {
        val (summary, entries) = save(emptyList())
        assertEquals(0, summary.saved)
        assertEquals(setOf("Documents.csv"), entries.keys)
    }

    @Test
    fun `one unreadable document does not cost the others`() = runTest {
        readable("a")
        failing("b", AppError.LocalStorage)
        files["c"] = { AppResult.Success(BrokenAfter("first part".toByteArray())) }
        readable("d")
        val (summary, entries) = save(listOf("a", "b", "c", "d").map { document(it) })

        assertEquals(ArchiveSummary(saved = 2, problems = listOf("b", "c")), summary)
        assertEquals(listOf("a.pdf", "c.pdf", "d.pdf", "Documents.csv", "Not everything is here.txt"), entries.keys.toList())
        assertEquals("first part", entries["c.pdf"]?.decodeToString())
        val problems = entries.getValue("Not everything is here.txt").decodeToString()
        assertTrue("- b: The phone could not read the file." in problems)
        assertTrue("- c: The file is damaged. Only the first part of it is here." in problems)
    }

    @Test
    fun `a file replaced by a sync is opened once more`() = runTest {
        var tries = 0
        files["a"] = {
            tries++
            if (tries == 1) AppResult.Failure(AppError.LocalStorage) else AppResult.Success(ByteArrayInputStream(byteArrayOf(1)))
        }
        assertEquals(ArchiveSummary(saved = 1, problems = emptyList()), save(listOf(document("a"))).first)
    }

    @Test
    fun `a document deleted meanwhile is not a problem`() = runTest {
        failing("a", AppError.NotFound)
        readable("b")
        val (summary, entries) = save(listOf(document("a"), document("b")))
        assertEquals(ArchiveSummary(saved = 1, problems = emptyList()), summary)
        assertFalse("a" in entries.getValue("Documents.csv").decodeToString().lines()[1])
    }

    @Test
    fun `without a connection it stops asking the server, and still saves what is here`() = runTest {
        val remote = (1..5).map { document("r$it", stored = false) }
        remote.forEach { failing(it.id, AppError.NoConnection) }
        readable("a")
        readable("b")
        val (summary, _) = save(remote.take(2) + document("a") + remote.drop(2) + document("b"))

        assertEquals(ArchiveSummary(saved = 2, problems = remote.map { it.title }), summary)
        assertEquals(listOf("r1", "r2", "a", "b"), opened)
    }

    @Test
    fun `a destination that is full ends it`() = runTest {
        readable("a", ByteArray(500_000))
        readable("b")
        val full = object : OutputStream() {
            var room = 100_000

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                room -= len
                if (room < 0) throw IOException("no space left")
            }
        }
        val result = exporter(listOf(document("a"), document("b"))).writeTo(full) { _, _ -> }
        assertTrue(result is AppResult.Failure)
        assertEquals(listOf("a"), opened)
    }

    @Test
    fun `stopping leaves nothing that opens like a finished archive`() = runTest {
        readable("a")
        readable("b")
        val output = ByteArrayOutputStream()
        try {
            coroutineScope {
                exporter(listOf(document("a"), document("b"))).writeTo(output) { done, _ -> if (done == 1) cancel() }
            }
            fail("not stopped")
        } catch (_: CancellationException) {
            // As it should be.
        }
        // The end record every ZIP reader looks for first.
        val end = byteArrayOf(0x50, 0x4B, 0x05, 0x06).toString(Charsets.ISO_8859_1)
        assertFalse(end in output.toByteArray().toString(Charsets.ISO_8859_1))
    }

    @Test
    fun `progress counts the documents`() = runTest {
        readable("a")
        readable("b")
        val seen = mutableListOf<Pair<Int, Int>>()
        exporter(listOf(document("a"), document("b"))).writeTo(ByteArrayOutputStream()) { done, total -> seen += done to total }
        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), seen)
    }

    @Test
    fun `the suggested name has the day`() {
        assertEquals("Scanova 2026-12-26.zip", ArchiveExporter.fileName(LocalDate.of(2026, 12, 26)))
    }
}

// document-list.test.ts has the same examples.
class ArchiveListsTest {

    private fun lines(vararg rows: ArchivedDocument): List<String> = documentList(rows.toList()).decodeToString().split("\r\n")

    @Test
    fun `the list has what a PDF cannot carry`() {
        val lease = document("a", "Lease", "Home").copy(
            tags = listOf("rent", "signed"),
            favorite = true,
            note = "He said \"yes\",\nin March",
            reminder = Reminder(LocalDate.of(2027, 1, 31), ReminderKind.EXPIRY, daysBefore = 30),
        )
        val (head, first) = lines(ArchivedDocument(lease, "Home/Lease.pdf", problem = null))
        assertEquals(
            "\uFEFFFile,Title,Folder,Tags,Favourite,Scanned (UTC),Pages,Note,Reminder date,Reminder about,Remind days before,Problem",
            head,
        )
        assertEquals(
            "Home/Lease.pdf,Lease,Home,\"rent, signed\",Yes,2026-12-26 08:42,2,\"He said \"\"yes\"\",\nin March\",2027-01-31,Expires,30,",
            first,
        )
    }

    @Test
    fun `a spreadsheet program never gets a formula`() {
        val risky = document("a", "=HYPERLINK(\"http://x\")").copy(note = "-1+2")
        val first = lines(ArchivedDocument(risky, "a.pdf", problem = null))[1]
        assertTrue("\"'=HYPERLINK(\"\"http://x\"\")\"" in first)
        assertTrue(",'-1+2," in first)
    }

    @Test
    fun `problems are only listed when something is missing`() {
        val fine = ArchivedDocument(document("a", "Lease"), "Lease.pdf", problem = null)
        assertNull(problemList(listOf(fine)))
        val lost = ArchivedDocument(document("b", "Old\nscan"), file = null, problem = ArchiveProblem.UNREADABLE)
        val text = problemList(listOf(fine, lost))?.decodeToString().orEmpty()
        assertTrue("- Old scan: The phone could not read the file." in text)
        assertFalse("Lease" in text)
    }
}
