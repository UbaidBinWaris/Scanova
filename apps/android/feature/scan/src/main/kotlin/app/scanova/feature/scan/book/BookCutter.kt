package app.scanova.feature.scan.book

import android.graphics.Bitmap
import android.graphics.Rect
import app.scanova.core.data.model.PageEdit
import app.scanova.feature.scan.camera.GlareSpotFinder
import app.scanova.feature.scan.geometry.PixelSize
import app.scanova.feature.scan.geometry.Quad
import app.scanova.feature.scan.imaging.Bitmaps
import app.scanova.feature.scan.intake.PageIntake
import app.scanova.feature.scan.render.PageRecipeRenderer
import app.scanova.feature.scan.render.RecipeGeometry
import app.scanova.feature.scan.session.PageFinisher
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

/** One page of an open book, cut out of the photo: a picture of its own, upright, with some room around the page. */
internal class BookPage(
    /** The page's untouched picture, at the photo's full sharpness. */
    val original: ByteArray,
    /** The reduced copy a scan renders from. */
    val working: ByteArray,
    /** The page within that picture, in fractions of it. */
    val outline: Quad,
    /** Size of [working]. */
    val size: PixelSize,
    /** A small flattened image of the page. */
    val preview: Bitmap,
)

/**
 * Cuts a photo of an open book into its two pages.
 *
 * Each page is cut from the full photo, not from the reduced copy a single page
 * gets: two pages share one photo, and half of a reduced copy would leave too
 * little for small print. From then on each is a page like any other, with its
 * own crop, look and flattening. Heavy work: call it on a background dispatcher.
 */
internal class BookCutter @Inject constructor(
    private val renderer: PageRecipeRenderer,
    private val intake: PageIntake,
) {
    /** The left page, then the right one, and the open book as a small image. */
    class Cut(val pages: List<BookPage>, val preview: Bitmap)

    /**
     * [photo] (as stored) turned [rotationDegrees] clockwise is upright.
     * [findBook] looks for the open book in the upright photo, given its
     * width / height, and returns its outline. Null when the photo cannot be read.
     */
    fun cut(photo: ByteArray, rotationDegrees: Int, findBook: (upright: Bitmap, aspect: Double) -> Quad): Cut? {
        val stored = Bitmaps.boundsOf(photo) ?: return null
        val decoded = Bitmaps.decodeWithin(photo, SEARCH_LONG_EDGE, MIN_SEARCH_LONG_EDGE) ?: return null
        val upright = Bitmaps.rotate(decoded, rotationDegrees)
        try {
            val book = findBook(upright, upright.width.toDouble() / upright.height)
            val (left, right) = BookSpread.split(book, foldOf(upright, book))
            val pages = listOf(left, right).map { page -> cutPage(photo, stored, rotationDegrees, page) ?: return null }
            return Cut(pages, intake.quickPreview(upright, book))
        } finally {
            upright.recycle()
        }
    }

    private fun foldOf(upright: Bitmap, book: Quad): Fold {
        val flat = renderer.geometry(upright, PageEdit(crop = RecipeGeometry.toCrop(book)), FOLD_LONG_EDGE)
        try {
            val pixels = IntArray(flat.width * flat.height)
            flat.getPixels(pixels, 0, flat.width, 0, 0, flat.width, flat.height)
            return FoldFinder.find(GlareSpotFinder.luminanceOf(pixels), flat.width, flat.height) ?: Fold.MIDDLE
        } finally {
            flat.recycle()
        }
    }

    private fun cutPage(photo: ByteArray, stored: PixelSize, rotationDegrees: Int, page: Quad): BookPage? {
        val region = BookSpread.regionOf(page)
        val inStored = region.asStored(rotationDegrees)
        val area = Rect(
            (inStored.left * stored.width).roundToInt(),
            (inStored.top * stored.height).roundToInt(),
            (inStored.right * stored.width).roundToInt(),
            (inStored.bottom * stored.height).roundToInt(),
        )
        val cut = Bitmaps.decodeArea(photo, area, ORIGINAL_LONG_EDGE, MIN_PAGE_LONG_EDGE) ?: return null
        var picture = Bitmaps.rotate(cut, rotationDegrees)
        try {
            val original = Bitmaps.toJpeg(picture, ORIGINAL_JPEG_QUALITY)
            val working = if (max(picture.width, picture.height) <= PageFinisher.CAPTURE_LONG_EDGE) {
                original
            } else {
                picture = Bitmaps.scaleDown(picture, PageFinisher.CAPTURE_LONG_EDGE)
                Bitmaps.toJpeg(picture, PageIntake.WORKING_JPEG_QUALITY)
            }
            val outline = region.local(page)
            return BookPage(original, working, outline, PixelSize(picture.width, picture.height), intake.quickPreview(picture, outline))
        } finally {
            picture.recycle()
        }
    }

    private companion object {
        /** Long side of the copy the book and its fold are looked for in. */
        const val SEARCH_LONG_EDGE = 1920
        const val MIN_SEARCH_LONG_EDGE = 800
        const val FOLD_LONG_EDGE = 640

        /** More than a page ever needs; keeps a 50-megapixel photo's half within memory. */
        const val ORIGINAL_LONG_EDGE = 4096
        const val MIN_PAGE_LONG_EDGE = 900
        const val ORIGINAL_JPEG_QUALITY = 95
    }
}
