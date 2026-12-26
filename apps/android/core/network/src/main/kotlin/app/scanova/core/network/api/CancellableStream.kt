package app.scanova.core.network.api

import java.io.FilterInputStream
import java.io.InputStream
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.ResponseBody

/**
 * The bytes of this body, for as long as the calling coroutine is active. Reading blocks, so
 * without this a download that nobody wants any more would first run to its end.
 */
internal suspend fun ResponseBody.cancellableStream(): InputStream = CancellableStream(byteStream(), currentCoroutineContext())

/** Throws the coroutine's cancellation from the next read. */
private class CancellableStream(input: InputStream, private val context: CoroutineContext) : FilterInputStream(input) {
    override fun read(): Int {
        context.ensureActive()
        return super.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        context.ensureActive()
        return super.read(b, off, len)
    }
}
