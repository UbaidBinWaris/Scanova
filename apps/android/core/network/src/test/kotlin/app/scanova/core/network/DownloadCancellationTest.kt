package app.scanova.core.network

import app.scanova.core.common.result.AppResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DownloadCancellationTest {

    private val authority = TestAuthority()
    private val server = MockWebServer()
    private lateinit var remote: ScanovaRemote

    @Before
    fun setUp() {
        server.startHttps(authority)
        remote = remoteFor(
            ServerConfig(server.address(), authority.root.certificate),
            InMemoryTokenStore(storedTokens("access-1", "refresh-1")),
        )
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `a download that is no longer wanted does not run to its end`() = runBlocking {
        // 20 seconds, if it were read to the end.
        server.enqueue(
            MockResponse.Builder()
                .body(Buffer().write(ByteArray(SIZE)))
                .throttleBody(SIZE / 200L, 100, TimeUnit.MILLISECONDS)
                .build(),
        )
        val arriving = CompletableDeferred<Unit>()
        var read = 0
        var finished = false
        val download = launch(Dispatchers.IO) {
            remote.downloadFile("d1", searchable = false) { input ->
                val buffer = ByteArray(1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    read += count
                    arriving.complete(Unit)
                }
                finished = true
            }
        }
        arriving.await()
        val started = System.nanoTime()
        download.cancelAndJoin()

        assertTrue(download.isCancelled)
        assertFalse(finished)
        assertTrue("read $read", read < SIZE / 2)
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 10)
    }

    @Test
    fun `a download that is wanted arrives whole`() = runBlocking {
        val bytes = ByteArray(300_000) { it.toByte() }
        server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())

        val result = remote.downloadFile("d1", searchable = false) { it.readBytes() }

        assertTrue(bytes.contentEquals((result as AppResult.Success).value))
        assertEquals("/api/v1/documents/d1/file?variant=original", server.takeRequest().target)
    }

    private companion object {
        const val SIZE = 1_000_000
    }
}
