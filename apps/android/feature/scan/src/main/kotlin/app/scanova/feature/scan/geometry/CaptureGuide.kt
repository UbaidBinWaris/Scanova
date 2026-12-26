package app.scanova.feature.scan.geometry

/**
 * The frame drawn over the camera preview for things of a known shape (an ID
 * card, an open book): the user fits the thing into it. Pure Kotlin, unit-tested.
 */
internal object CaptureGuide {
    private const val PORTRAIT_FRAME = 3.0 / 4.0

    /**
     * A centred rectangle of proportions [aspect] (width / height), in
     * fractions of the upright frame whose width / height is [frameAspect]:
     * [widthFraction] of the frame wide, less where it would be taller than
     * [maxHeightFraction] of the frame (landscape frames).
     */
    fun centred(frameAspect: Double, aspect: Double, widthFraction: Double, maxHeightFraction: Double): Quad {
        val frame = frameAspect.takeIf { it.isFinite() && it > 0.0 } ?: PORTRAIT_FRAME
        var width = widthFraction
        // The guide's height as a fraction of the frame height.
        var height = width * frame / aspect
        if (height > maxHeightFraction) {
            width *= maxHeightFraction / height
            height = maxHeightFraction
        }
        val left = (1.0 - width) / 2.0
        val top = (1.0 - height) / 2.0
        return Quad(
            Point2(left, top),
            Point2(left + width, top),
            Point2(left + width, top + height),
            Point2(left, top + height),
        )
    }
}
