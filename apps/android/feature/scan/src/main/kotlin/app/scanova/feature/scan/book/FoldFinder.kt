package app.scanova.feature.scan.book

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the fold of an open book on its flattened spread: the shadow that runs
 * from top to bottom near the middle.
 *
 * Each column near the middle is described by its bright pixels (the level
 * three quarters of it lie below). Lines of text leave white gaps, so a column
 * through text still reads as paper; the shadow at the spine is dark all the
 * way down. The fold is the column that is clearly darker than the paper on
 * **both** sides: one page lying in the shade is a step, not a fold. Thin
 * printed lines are averaged away.
 *
 * Without a clear fold (a flat booklet, a picture across both pages) the answer
 * is null, and the middle is used.
 *
 * Pure Kotlin, unit-tested.
 */
internal object FoldFinder {
    /** How far from the middle the fold is looked for, as a fraction of the width. */
    private const val REACH = 0.11

    /** The paper beside the fold is looked for this close to it, and up to this far. */
    private const val SHOULDER_FROM = 0.015
    private const val SHOULDER_TO = 0.10
    private const val SMOOTHING = 0.012
    private const val BRIGHT_SHARE = 0.75

    /** The fold is darker than the paper on both sides by at least this share. */
    private const val MIN_DEPTH = 0.07

    /** A dark column at the end of the reach counts for this much less than one in the middle. */
    private const val EDGE_DISCOUNT = 0.5

    /** The outermost rows show the table and the book's cover, not the pages. */
    private const val EDGE_ROWS = 0.06

    /** How far the ends of a slanted fold may lie from its middle. */
    private const val SLANT = 0.035
    private const val MIN_WIDTH = 64
    private const val MIN_HEIGHT = 24

    /** The fold in a flattened spread of [width] × [height] brightness values (one byte each, row by row), or null when none is clear. */
    fun find(luminance: ByteArray, width: Int, height: Int): Fold? {
        if (width < MIN_WIDTH || height < MIN_HEIGHT || luminance.size < width * height) return null
        val top = (height * EDGE_ROWS).roundToInt()
        val bottom = height - top
        val middle = foldIn(luminance, width, top, bottom, 0.5 - REACH, 0.5 + REACH) ?: return null
        // The same again in the upper and the lower third, close to what was found: the fold may lie at a slant.
        val third = (bottom - top) / 3
        val upper = foldIn(luminance, width, top, top + third, middle - SLANT, middle + SLANT) ?: middle
        val lower = foldIn(luminance, width, bottom - third, bottom, middle - SLANT, middle + SLANT) ?: middle
        // From the middles of the two thirds (1/6 and 5/6 of the way down) out to the edges.
        val slope = (lower - upper) / (2.0 / 3.0)
        fun at(y: Double) = (upper + slope * (y - 1.0 / 6.0)).coerceIn(middle - SLANT, middle + SLANT)
        return Fold(at(0.0), at(1.0))
    }

    /** The clearest fold among the columns [from]..[to] (fractions), judged on rows [top] until [bottom]; null when there is none. */
    private fun foldIn(luminance: ByteArray, width: Int, top: Int, bottom: Int, from: Double, to: Double): Double? {
        val shoulderTo = (width * SHOULDER_TO).roundToInt()
        val shoulderFrom = max(1, (width * SHOULDER_FROM).roundToInt())
        val first = max(0, (width * from).roundToInt())
        val last = min(width - 1, (width * to).roundToInt())
        // Brightness of every column that is needed, shoulders included.
        val start = max(0, first - shoulderTo)
        val end = min(width - 1, last + shoulderTo)
        if (last <= first || end - start < 2 * shoulderTo) return null
        val column = IntArray(bottom - top)
        val levels = DoubleArray(end - start + 1) { index ->
            for (row in top until bottom) column[row - top] = luminance[row * width + start + index].toInt() and 0xFF
            column.sort()
            column[((column.size - 1) * BRIGHT_SHARE).roundToInt()].toDouble()
        }
        val smooth = smoothed(levels, max(1, (width * SMOOTHING / 2).roundToInt()))

        var best: Double? = null
        var bestScore = 0.0
        for (x in first..last) {
            val index = x - start
            val left = brightest(smooth, index - shoulderTo, index - shoulderFrom)
            val right = brightest(smooth, index + shoulderFrom, index + shoulderTo)
            val paper = min(left, right)
            if (paper <= 0.0) continue
            val depth = 1.0 - smooth[index] / paper
            if (depth < MIN_DEPTH) continue
            val position = (x + 0.5) / width
            val score = depth * (1.0 - EDGE_DISCOUNT * min(1.0, abs(position - 0.5) / REACH))
            if (score > bestScore) {
                bestScore = score
                best = position
            }
        }
        return best
    }

    /** The highest of [values] in [from]..[to], or 0 when that lies outside. */
    private fun brightest(values: DoubleArray, from: Int, to: Int): Double {
        var highest = 0.0
        for (index in max(0, from)..min(values.lastIndex, to)) highest = max(highest, values[index])
        return highest
    }

    /** A running average over [radius] columns on either side. */
    private fun smoothed(values: DoubleArray, radius: Int): DoubleArray = DoubleArray(values.size) { index ->
        var sum = 0.0
        val from = max(0, index - radius)
        val to = min(values.lastIndex, index + radius)
        for (i in from..to) sum += values[i]
        sum / (to - from + 1)
    }
}
