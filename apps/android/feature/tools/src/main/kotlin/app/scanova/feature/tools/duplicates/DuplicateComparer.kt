package app.scanova.feature.tools.duplicates

import android.graphics.Bitmap
import android.graphics.Color
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.DocumentContent
import app.scanova.core.ml.insight.PicturePrint
import app.scanova.core.ml.insight.TextPrint
import app.scanova.feature.tools.common.CoverLoader
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Compares documents on the phone, by what is on it already: nothing is downloaded, so a document
 * without text whose pages were never on this phone is not compared.
 */
internal class DuplicateComparer @Inject constructor(
    private val documents: DocumentRepository,
    private val covers: CoverLoader,
    private val dispatchers: AppDispatchers,
) {
    private class Prints(val fileHash: String?, val text: TextPrint, val cover: PicturePrint?)

    /** @param onProgress how many of [contents] have been looked at */
    suspend fun groups(contents: List<DocumentContent>, onProgress: (Int) -> Unit): List<DuplicateGroup> = withContext(dispatchers.default) {
        val prints = HashMap<String, Prints>()
        contents.forEachIndexed { index, content ->
            currentCoroutineContext().ensureActive()
            val text = TextPrint.of(content.text)
            prints[content.document.id] = Prints(content.fileHash, text, if (text.isTelling) null else covers.cover(content.document.id)?.let(::print))
            onProgress(index + 1)
        }
        Duplicates.groups(contents.map { it.document }) { one, other -> same(one, prints.getValue(one.id), other, prints.getValue(other.id)) }
    }

    private suspend fun same(one: Document, print: Prints, other: Document, otherPrint: Prints): SameBy? {
        currentCoroutineContext().ensureActive()
        val likely = when {
            print.fileHash != null && print.fileHash == otherPrint.fileHash -> return SameBy.PAGES
            print.text.isTelling || otherPrint.text.isTelling -> SameBy.TEXT.takeIf { print.text.matches(otherPrint.text) }
            else -> SameBy.PICTURE.takeIf { print.cover != null && otherPrint.cover != null && looksSame(one, print.cover, other, otherPrint.cover) }
        } ?: return null
        return if (hasSamePages(one, other)) SameBy.PAGES else likely
    }

    private suspend fun looksSame(one: Document, cover: PicturePrint, other: Document, otherCover: PicturePrint): Boolean =
        one.pageCount == other.pageCount && cover.matches(otherCover) && (1 until one.pageCount).all { index ->
            val page = covers.page(one.id, index)?.let(::print)
            val otherPage = covers.page(other.id, index)?.let(::print)
            page != null && otherPage != null && page.matches(otherPage)
        }

    /** The pictures of all pages are the same to the last byte: one file or photo, brought in twice. */
    private suspend fun hasSamePages(one: Document, other: Document): Boolean {
        if (one.pageCount != other.pageCount) return false
        val pages = documents.observePages(one.id).first()
        val otherPages = documents.observePages(other.id).first()
        return pages.isNotEmpty() && pages.size == otherPages.size && pages.zip(otherPages).all { (page, otherPage) ->
            val image = documents.loadPageImage(page.id)
            val otherImage = documents.loadPageImage(otherPage.id)
            image is AppResult.Success && otherImage is AppResult.Success && image.value.contentEquals(otherImage.value)
        }
    }

    private fun print(bitmap: Bitmap): PicturePrint {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val grid = PicturePrint.GRID
        return PicturePrint.of(
            IntArray(grid * grid) { at ->
                val columns = part(at % grid, width)
                val rows = part(at / grid, height)
                var sum = 0L
                for (y in rows) for (x in columns) sum += brightness(pixels[y * width + x])
                (sum / (rows.count() * columns.count())).toInt()
            },
        )
    }

    /** The pixels of square [index] along a side of [size] pixels; at least one. */
    private fun part(index: Int, size: Int): IntRange {
        val first = index * size / PicturePrint.GRID
        return first until maxOf(first + 1, (index + 1) * size / PicturePrint.GRID)
    }

    private fun brightness(color: Int): Int = (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000
}
