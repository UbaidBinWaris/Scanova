package app.scanova.feature.scan.book

import app.scanova.feature.scan.geometry.CaptureGuide
import app.scanova.feature.scan.geometry.Homography
import app.scanova.feature.scan.geometry.Point2
import app.scanova.feature.scan.geometry.Quad
import app.scanova.feature.scan.render.RecipeGeometry
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Where the fold of an open book crosses the spread's upper and lower edge, in
 * fractions of the spread's width (0.5 = the middle).
 */
internal data class Fold(val top: Double, val bottom: Double) {
    companion object {
        val MIDDLE = Fold(0.5, 0.5)
    }
}

/** An axis-aligned part of a picture, in fractions of it. */
internal data class Region(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width: Double get() = right - left
    val height: Double get() = bottom - top

    /** [quad] (fractions of the whole picture) in fractions of this part. */
    fun local(quad: Quad): Quad = quad.map { Point2((it.x - left) / width, (it.y - top) / height) }.clampTo(1.0, 1.0)

    /** This part of the upright picture, in fractions of the picture as stored ([rotationDegrees] clockwise makes it upright). */
    fun asStored(rotationDegrees: Int): Region {
        val a = RecipeGeometry.uprightToRaw(Point2(left, top), rotationDegrees)
        val b = RecipeGeometry.uprightToRaw(Point2(right, bottom), rotationDegrees)
        return Region(left = min(a.x, b.x), top = min(a.y, b.y), right = max(a.x, b.x), bottom = max(a.y, b.y))
    }
}

/**
 * Two pages in one photo: the guide an open book is fitted into, and how the
 * photo is divided at the fold into a left and a right page.
 *
 * Pure Kotlin, unit-tested.
 */
internal object BookSpread {
    /** Two A-size pages side by side are 1.41, most novels 1.3 to 1.4. */
    private const val ASPECT = 1.4
    private const val GUIDE_WIDTH_FRACTION = 0.92
    private const val GUIDE_MAX_HEIGHT_FRACTION = 0.86

    /** A single page in the guide has its centre a quarter of the guide off: well outside this. */
    private const val CENTER_SLACK_X = 0.12
    private const val CENTER_SLACK_Y = 0.25
    private const val MIN_WIDTH_RATIO = 0.6
    private const val MAX_WIDTH_RATIO = 1.3
    private const val MIN_HEIGHT_RATIO = 0.5

    /** Kept around each page, as a fraction of the page's size, so its crop can still be moved outwards. */
    private const val MARGIN = 0.12

    /** The guide over the preview, in fractions of the upright frame whose width / height is [frameAspect]. */
    fun guide(frameAspect: Double): Quad =
        CaptureGuide.centred(frameAspect, ASPECT, GUIDE_WIDTH_FRACTION, GUIDE_MAX_HEIGHT_FRACTION)

    /**
     * Whether a detected outline is the open book in the guide, both pages of
     * it, rather than one of its pages, a sheet of paper or the table.
     */
    fun matchesGuide(detected: Quad, guide: Quad, frameAspect: Double): Boolean {
        val book = boundsOf(detected)
        val frame = boundsOf(guide)
        val centred = abs((book.left + book.right) - (frame.left + frame.right)) / 2.0 <= frame.width * CENTER_SLACK_X &&
            abs((book.top + book.bottom) - (frame.top + frame.bottom)) / 2.0 <= frame.height * CENTER_SLACK_Y
        val wide = book.width * frameAspect > book.height
        return centred && wide &&
            book.width / frame.width in MIN_WIDTH_RATIO..MAX_WIDTH_RATIO &&
            book.height / frame.height >= MIN_HEIGHT_RATIO
    }

    /**
     * The left and the right page of [spread], divided at [fold]. The fold is
     * given on the flattened spread, so perspective is taken into account: in
     * a photo taken at an angle, the middle of the book is not halfway along its edge.
     */
    fun split(spread: Quad, fold: Fold): Pair<Quad, Quad> {
        val unit = Quad.inset(1.0, 1.0, 0.0)
        val toPhoto = Homography.between(unit, spread)
        val top = toPhoto?.map(Point2(fold.top, 0.0)) ?: between(spread.topLeft, spread.topRight, fold.top)
        val bottom = toPhoto?.map(Point2(fold.bottom, 1.0)) ?: between(spread.bottomLeft, spread.bottomRight, fold.bottom)
        return Quad(spread.topLeft, top, bottom, spread.bottomLeft) to Quad(top, spread.topRight, spread.bottomRight, bottom)
    }

    /** The part of the photo kept as [page]'s own picture: the page with some room around it. */
    fun regionOf(page: Quad): Region {
        val bounds = boundsOf(page)
        val marginX = bounds.width * MARGIN
        val marginY = bounds.height * MARGIN
        return Region(
            left = max(0.0, bounds.left - marginX),
            top = max(0.0, bounds.top - marginY),
            right = min(1.0, bounds.right + marginX),
            bottom = min(1.0, bounds.bottom + marginY),
        )
    }

    private fun boundsOf(quad: Quad) = Region(
        left = quad.corners.minOf { it.x },
        top = quad.corners.minOf { it.y },
        right = quad.corners.maxOf { it.x },
        bottom = quad.corners.maxOf { it.y },
    )

    private fun between(from: Point2, to: Point2, share: Double) = from + (to - from) * share
}
