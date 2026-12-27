package app.scanova.core.data.forms

/** What a person does with a field of a PDF form. */
enum class FormFieldKind {
    /** Type something. */
    TEXT,

    /** Tick or untick. */
    CHECK_BOX,

    /** Choose this one of a group. */
    RADIO,

    /** Choose from a list; with [FormField.editable] something else may be typed too. */
    DROP_DOWN,

    /** Choose from a list, several with [FormField.multiSelect]. */
    LIST,

    /** A place to sign. Not filled in here: the signature goes on the finished page. */
    SIGNATURE,
}

/** One field of a PDF form and what is in it. */
data class FormField(
    /** The page it is on, from 0. */
    val page: Int,
    /** Its number on that page, by which the PDF knows it. */
    val index: Int,
    val kind: FormFieldKind,
    /** Where it is, as fractions (0..1) of the page's width and height. */
    val area: FormArea,
    /** What the form calls it, made readable ([FormLabels]); null when the form does not say. */
    val label: String?,
    /** The text typed or chosen; empty for boxes to tick. */
    val value: String = "",
    /** For [FormFieldKind.CHECK_BOX] and [FormFieldKind.RADIO]. */
    val checked: Boolean = false,
    /** For [FormFieldKind.DROP_DOWN] and [FormFieldKind.LIST]. */
    val options: List<FormOption> = emptyList(),
    val multiLine: Boolean = false,
    /** The most characters the field takes; null for no limit. */
    val maxLength: Int? = null,
    val multiSelect: Boolean = false,
    val editable: Boolean = false,
    val readOnly: Boolean = false,
) {
    /** Text can be typed into it. */
    val takesText: Boolean get() = kind == FormFieldKind.TEXT || (kind == FormFieldKind.DROP_DOWN && editable)

    fun isSameAs(other: FormField): Boolean = page == other.page && index == other.index
}

data class FormOption(val label: String, val selected: Boolean)

/** A place on a page, as fractions (0..1) of its width and height. */
data class FormArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}
