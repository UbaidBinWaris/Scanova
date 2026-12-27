package app.scanova.feature.documents.sharing

import android.graphics.Bitmap
import android.util.LruCache
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.sharing.FolderDocument
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.feature.documents.common.decodeCover
import javax.inject.Inject
import kotlinx.coroutines.withContext

/**
 * Small first pages of documents in a shared folder, straight from the server.
 * Kept in memory for as long as the screen lives, and never written to storage:
 * they may belong to someone else.
 */
internal class SharedPreviews @Inject constructor(
    private val sharing: SharingRepository,
    private val dispatchers: AppDispatchers,
) {
    private val cache by lazy {
        object : LruCache<String, Bitmap>(CACHE_BYTES) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }
    }

    /** The first page of [document], or null when there is no picture of it. */
    suspend fun cover(folderId: String, document: FolderDocument): Bitmap? {
        if (!document.hasPreview) return null
        val key = "${document.id}@${document.contentSha256}"
        cache.get(key)?.let { return it }
        val jpeg = (sharing.preview(folderId, document.id) as? AppResult.Success)?.value ?: return null
        val bitmap = withContext(dispatchers.default) { decodeCover(jpeg) } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    fun clear() = cache.evictAll()

    private companion object {
        const val CACHE_BYTES = 8 * 1024 * 1024
    }
}
