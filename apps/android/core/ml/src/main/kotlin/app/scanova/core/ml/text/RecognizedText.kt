package app.scanova.core.ml.text

/**
 * What text recognition found on an image, reduced to what the app uses:
 * the lines in reading order with ML Kit's per-line angle and confidence.
 * Plain Kotlin, so the orientation logic runs in JVM unit tests.
 */
data class RecognizedText(val lines: List<RecognizedLine>) {
    /** All lines, one per row, in the order the recogniser returned them. */
    val text: String get() = lines.joinToString("\n") { it.text }

    companion object {
        val EMPTY = RecognizedText(emptyList())
    }
}

data class RecognizedLine(
    val text: String,
    /**
     * Rotation of the line in degrees, clockwise, as ML Kit reports it
     * (`Text.Line.getAngle`, -180..180). About 0 for text that reads upright
     * in the image as it was given to the recogniser.
     */
    val angle: Float,
    /** ML Kit's confidence for the line, 0..1; [Float.NaN] or 0 when the recogniser gave none. */
    val confidence: Float,
    /** The line's words and where they are, in pixels of the image as it was read; empty when unknown. */
    val words: List<RecognizedWord> = emptyList(),
)

/** A word's upright box on the image, in pixels. */
data class RecognizedWord(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

/** A word's place on its page, as fractions (0..1) of the page's width and height. */
data class PlacedWord(val text: String, val left: Float, val top: Float, val width: Float, val height: Float)
