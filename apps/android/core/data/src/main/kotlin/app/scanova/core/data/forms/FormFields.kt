package app.scanova.core.data.forms

import kotlin.math.hypot
import kotlin.math.max

/** Rules about a form's fields as a whole: their order on the page and which one a tap means. */
object FormFields {

    /**
     * Fields in the order a person fills them in: page by page, row by row,
     * each row from the left. PDFs list their fields in the order they were
     * drawn, which need not be that. Fields whose middles lie within each
     * other's height are one row.
     */
    fun inReadingOrder(fields: List<FormField>): List<FormField> =
        fields.groupBy { it.page }.toSortedMap().values.flatMap { onPage ->
            val rows = mutableListOf<MutableList<FormField>>()
            for (field in onPage.sortedBy { it.area.centerY }) {
                val row = rows.lastOrNull()?.takeIf { row -> row.first().sharesRowWith(field) }
                if (row != null) row += field else rows += mutableListOf(field)
            }
            rows.flatMap { row -> row.sortedBy { it.area.left } }
        }

    private fun FormField.sharesRowWith(other: FormField): Boolean =
        other.area.centerY in area.top..area.bottom && area.centerY in other.area.top..other.area.bottom

    /**
     * The field a tap at ([x], [y]) on a page means: the one under the finger, or else the
     * nearest within [reach]. Fields are often smaller than a fingertip. All in the same unit;
     * [width] and [height] are the page's size in it.
     */
    fun at(fields: List<FormField>, x: Float, y: Float, width: Float, height: Float, reach: Float): FormField? =
        fields.map { it to distance(it.area, x, y, width, height) }
            .filter { (_, distance) -> distance <= reach }
            // Under the finger there can be two, a small one on a big one: the small one is meant.
            .minWithOrNull(compareBy({ it.second }, { it.first.area.width * it.first.area.height }))
            ?.first

    private fun distance(area: FormArea, x: Float, y: Float, width: Float, height: Float): Float {
        val dx = max(0f, max(area.left * width - x, x - area.right * width))
        val dy = max(0f, max(area.top * height - y, y - area.bottom * height))
        return hypot(dx, dy)
    }
}

/**
 * Makes what a form calls its fields fit to show. A good form describes them
 * ("Date of birth"); many only carry the name a program gave them
 * ("full_name", "topmostSubform[0].Page1[0].f1_01[0]", "Text12").
 */
object FormLabels {
    private val NUMBERED = Regex("^(?:text|field|textfield|text field|check ?box|radio ?button|combo ?box|list ?box|untitled|undefined|f|c|fill|group|button|date)[\\s\\d_.-]*$", RegexOption.IGNORE_CASE)
    private val CAMEL = Regex("(?<=[a-z])(?=[A-Z])")
    private const val MAX_LENGTH = 120

    /** [raw] as words, or null when it says nothing to a person. */
    fun readable(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // A sentence somebody wrote is left as it is.
        if (text.any(Char::isWhitespace) && !text.contains("[0]")) {
            return text.replace(Regex("\\s+"), " ").take(MAX_LENGTH).takeUnless(NUMBERED::matches)
        }
        val last = text.replace(Regex("\\[\\d+]"), "").substringAfterLast('.')
        val words = last.split('_', '-', ' ').flatMap { it.split(CAMEL) }.filter { it.isNotEmpty() }
        if (words.isEmpty() || NUMBERED.matches(words.joinToString(" "))) return null
        if (words.none { word -> word.count(Char::isLetter) >= 2 }) return null
        val joined = words.joinToString(" ") { word -> if (word.all { it.isUpperCase() || it.isDigit() }) word else word.lowercase() }
        return joined.replaceFirstChar(Char::uppercase).take(MAX_LENGTH)
    }
}
