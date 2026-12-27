package app.scanova.core.ml.insight

import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What a document says, made ready to tell whether another one is the same paper scanned again.
 *
 * Two scans of one paper never read exactly alike, and two papers can be nearly alike: last
 * month's bill has all the words of this month's. So most of the words and numbers have to be the
 * same, and what tells one bill from the next, its dates and its total, must not contradict.
 * When in doubt the answer is no: a duplicate that is missed costs nothing.
 */
class TextPrint private constructor(
    private val words: List<String>,
    private val numbers: List<String>,
    private val dates: Set<String>,
    private val total: BigDecimal?,
) {
    /** There is enough text to go by. */
    val isTelling: Boolean get() = words.size >= MIN_WORDS

    fun matches(other: TextPrint): Boolean =
        isTelling && other.isTelling &&
            // The quick questions first: nearly every pair of documents ends here.
            !contradict(dates, other.dates) &&
            (total == null || other.total == null || total.compareTo(other.total) == 0) &&
            share(numbers, other.numbers, MIN_NUMBERS_SHARED) &&
            share(words, other.words, MIN_WORDS_SHARED)

    companion object {
        private const val MIN_WORDS = 12
        private const val MIN_WORDS_SHARED = 0.75
        private const val MIN_NUMBERS_SHARED = 0.85

        fun of(text: String): TextPrint {
            // Single letters and digits are mostly specks and counts.
            val (numbers, words) = MatchText.fold(text).split(' ').filter { it.length > 1 }.partition { word -> word.any(Char::isDigit) }
            return TextPrint(
                words = words.sorted(),
                numbers = numbers.sorted(),
                dates = DateFinder.find(text).mapTo(HashSet()) { it.format() },
                total = text.lineSequence().flatMap(Money::find).filter { it.looksLikeMoney }.maxOfOrNull { it.value },
            )
        }

        /** Each has a date the other lacks. If only one does, the recogniser has missed it on the other. */
        private fun contradict(some: Set<String>, others: Set<String>): Boolean = !some.containsAll(others) && !others.containsAll(some)

        /**
         * Whether [least] (0 to 1) of what is in two sorted lists is in both. What is in one twice
         * has to be in the other twice.
         */
        private fun share(some: List<String>, others: List<String>, least: Double): Boolean {
            val needed = (some.size + others.size) * least / 2
            if (min(some.size, others.size) < needed) return false
            var i = 0
            var j = 0
            var common = 0
            while (i < some.size && j < others.size) {
                val order = some[i].compareTo(others[j])
                if (order == 0) common++
                if (order <= 0) i++
                if (order >= 0) j++
            }
            return common >= needed
        }
    }
}

/**
 * What a page looks like from far away: where it gets lighter and where darker, and how much. For
 * pages with too little text to go by, such as photos, drawings and handwriting. The same page
 * scanned again, darker or a little shifted, still gives nearly the same print.
 */
class PicturePrint private constructor(private val slopes: IntArray) {

    /** There is enough on the page to go by: nearly empty pages all look alike. */
    val isTelling: Boolean = slopes.count { abs(it) >= NOTICEABLE } >= MIN_NOTICEABLE

    private val length = sqrt(slopes.sumOf { it.toDouble() * it })

    fun matches(other: PicturePrint): Boolean = isTelling && other.isTelling && likeness(other) >= MIN_LIKENESS

    /** 1 when it gets lighter and darker in the same places and proportions, about 0 for unrelated pages. */
    private fun likeness(other: PicturePrint): Double = slopes.indices.sumOf { slopes[it].toDouble() * other.slopes[it] } / (length * other.length)

    companion object {
        /** The page is looked at as this many squares across and down. */
        const val GRID = 17
        private const val STEPS = GRID - 1

        /** Smaller differences than this, of 255, are paper grain and shadows. */
        private const val NOTICEABLE = 6
        private const val MIN_NOTICEABLE = 40

        /** One hard edge, such as the table beside the paper, must not outweigh everything else. */
        private const val MAX_SLOPE = 48

        /**
         * Measured on 150 made-up pages (ruled and plain notes, short and long, and photos), each
         * against itself with moved corners, other light and noise, and against the others: two
         * different ones reached 0.80, and nine of ten of the same were above 0.86.
         */
        private const val MIN_LIKENESS = 0.85

        /** @param brightness of each of the [GRID] × [GRID] squares, row by row, 0 (black) to 255 */
        fun of(brightness: IntArray): PicturePrint {
            require(brightness.size == GRID * GRID)
            val slopes = IntArray(2 * STEPS * STEPS)
            for (y in 0 until STEPS) {
                for (x in 0 until STEPS) {
                    val here = brightness[y * GRID + x]
                    val at = 2 * (y * STEPS + x)
                    slopes[at] = (brightness[y * GRID + x + 1] - here).coerceIn(-MAX_SLOPE, MAX_SLOPE)
                    slopes[at + 1] = (brightness[(y + 1) * GRID + x] - here).coerceIn(-MAX_SLOPE, MAX_SLOPE)
                }
            }
            return PicturePrint(slopes)
        }
    }
}
