package app.scanova.feature.tools.form

import app.scanova.core.data.forms.FormField
import app.scanova.core.data.forms.FormFieldKind
import app.scanova.core.data.forms.PdfForm

/**
 * What a person filled in, as short lines ("page:field:kind:content"). Android may end the
 * app while they look something up elsewhere; these lines bring the form back as it was.
 */
internal object FormEntries {
    private const val TEXT = "t"
    private const val TICK = "c"
    private const val CHOICE = "o"

    /** A line for every field of [now] whose content is not what it was [before]. */
    fun of(before: List<FormField>, now: List<FormField>): List<String> = now.mapNotNull { field ->
        val original = before.firstOrNull(field::isSameAs) ?: return@mapNotNull null
        if (original.value == field.value && original.checked == field.checked && original.options == field.options) return@mapNotNull null
        val chosen = field.options.indices.filter { field.options[it].selected }
        val (kind, content) = when {
            field.kind == FormFieldKind.CHECK_BOX || field.kind == FormFieldKind.RADIO -> TICK to field.checked.toString()
            field.takesText && chosen.isEmpty() -> TEXT to field.value
            else -> CHOICE to chosen.joinToString(",")
        }
        "${field.page}:${field.index}:$kind:$content"
    }

    /** Fills [form], whose [fields] are as the PDF has them, in again. Lines that do not fit it are left out. */
    fun fillIn(form: PdfForm, fields: List<FormField>, entries: List<String>) {
        for (entry in entries) {
            val parts = entry.split(':', limit = 4).takeIf { it.size == 4 } ?: continue
            val field = fields.firstOrNull { it.page == parts[0].toIntOrNull() && it.index == parts[1].toIntOrNull() } ?: continue
            val content = parts[3]
            when (parts[2]) {
                TEXT -> if (field.takesText) form.setText(field, content)
                TICK -> when {
                    content.toBoolean() == field.checked -> Unit
                    field.kind == FormFieldKind.CHECK_BOX -> form.press(field)
                    // Choosing one radio button lets go of the others by itself.
                    field.kind == FormFieldKind.RADIO && !field.checked -> form.press(field)
                }
                CHOICE -> {
                    val chosen = content.split(',').mapNotNull(String::toIntOrNull).filter(field.options.indices::contains).toSet()
                    if (field.options.isNotEmpty() && (chosen.isNotEmpty() || content.isEmpty())) form.choose(field, chosen)
                }
            }
        }
    }
}
