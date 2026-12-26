package app.scanova.android.widget

/** How the widget arranges its buttons. */
internal enum class WidgetShape {
    /** Only Scan, filling the widget. */
    BUTTON,

    /** All four side by side. */
    ROW,

    /** Scan across the top, the others beneath it. */
    PANEL,
}

/** What fits in the space the widget was given, with every button large enough to hit. */
internal data class WidgetLook(val shape: WidgetShape, val showsLabels: Boolean) {
    companion object {
        /** The look for a widget of [width] × [height] dp. */
        fun of(width: Float, height: Float): WidgetLook {
            // Not placed yet, or a home screen that does not tell.
            if (width <= 0f || height <= 0f) return WidgetLook(WidgetShape.ROW, showsLabels = true)
            val shape = when {
                width >= across(PANEL_BUTTONS) && height >= across(PANEL_ROWS) -> WidgetShape.PANEL
                width >= across(ROW_BUTTONS) -> WidgetShape.ROW
                else -> WidgetShape.BUTTON
            }
            val buttonHeight = when (shape) {
                WidgetShape.BUTTON -> height
                WidgetShape.ROW -> height - 2 * GAP
                WidgetShape.PANEL -> (height - (PANEL_ROWS + 1) * GAP) / PANEL_ROWS
            }
            return WidgetLook(shape, showsLabels = buttonHeight >= LABELLED_BUTTON)
        }

        /** The space [count] of the smallest buttons take, with the gaps between and around them. */
        private fun across(count: Int): Float = count * SMALLEST_BUTTON + (count + 1) * GAP

        private const val SMALLEST_BUTTON = 48f

        /** An icon and a word under it. */
        private const val LABELLED_BUTTON = 52f

        /** As `widget_gap` in the resources. */
        private const val GAP = 8f
        private const val ROW_BUTTONS = 4
        private const val PANEL_BUTTONS = 3
        private const val PANEL_ROWS = 2
    }
}
