package app.scanova.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import app.scanova.android.R
import app.scanova.android.entry.EntryIntents

/**
 * Scanova on the home screen: Scan, ID card, Book and Import, each one tap away.
 *
 * Everyone who picks up the phone sees the home screen, with the app lock on or
 * off, so the widget has buttons only and names no document. A tap goes the way
 * of the shortcuts, through [app.scanova.android.entry.EntryActivity].
 */
class ScanWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, views(context, appWidgetManager.getAppWidgetOptions(id)))
        }
    }

    /** Resized, or the home screen was turned or unfolded. */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        appWidgetManager.updateAppWidget(appWidgetId, views(context, newOptions))
    }

    /** The widget for every size the home screen may show it at; the phone picks among them by itself. */
    private fun views(context: Context, options: Bundle): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                .orEmpty()
                .distinct()
                .take(MAX_SIZES)
            if (sizes.isNotEmpty()) return RemoteViews(sizes.associateWith { views(context, WidgetLook.of(it.width, it.height)) })
        }
        // Older versions report the two ways up as the narrowest and the widest.
        val upright = lookOf(options, AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val sideways = lookOf(options, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        return RemoteViews(views(context, sideways), views(context, upright))
    }

    private fun lookOf(options: Bundle, width: String, height: String): WidgetLook =
        WidgetLook.of(options.getInt(width).toFloat(), options.getInt(height).toFloat())

    private fun views(context: Context, look: WidgetLook): RemoteViews {
        val panel = look.shape == WidgetShape.PANEL
        val alone = look.shape == WidgetShape.BUTTON
        val views = RemoteViews(context.packageName, if (panel) R.layout.widget_scan_panel else R.layout.widget_scan_row)
        if (alone) {
            // The button is the widget: no frame around it, so all of it can be hit.
            views.setViewPadding(android.R.id.background, 0, 0, 0, 0)
            views.setInt(android.R.id.background, "setBackgroundResource", 0)
        }
        for (button in WidgetButton.entries) {
            val intent = EntryIntents.entry(context, button.action)
            views.setOnClickPendingIntent(button.view, PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            views.setViewVisibility(button.label, if (look.showsLabels) View.VISIBLE else View.GONE)
            if (button != WidgetButton.SCAN) {
                views.setViewVisibility(button.view, if (alone) View.GONE else View.VISIBLE)
            }
        }
        return views
    }

    companion object {
        /** What one set of [RemoteViews] can hold. */
        private const val MAX_SIZES = 16

        /** Whether this phone's home screen lets an app offer its widget. */
        fun canBeOffered(context: Context): Boolean = manager(context)?.isRequestPinAppWidgetSupported == true

        /** Asks the home screen to add the widget; it shows it and lets the user decide. */
        fun offer(context: Context) {
            manager(context)?.requestPinAppWidget(ComponentName(context, ScanWidgetProvider::class.java), null, null)
        }

        /** Null on devices without widgets. */
        private fun manager(context: Context): AppWidgetManager? = context.getSystemService(AppWidgetManager::class.java)
    }
}

private enum class WidgetButton(val view: Int, val label: Int, val action: String) {
    SCAN(R.id.widget_scan, R.id.widget_scan_label, EntryIntents.ACTION_SCAN),
    ID_CARD(R.id.widget_id_card, R.id.widget_id_card_label, EntryIntents.ACTION_SCAN_ID_CARD),
    BOOK(R.id.widget_book, R.id.widget_book_label, EntryIntents.ACTION_SCAN_BOOK),
    IMPORT(R.id.widget_import, R.id.widget_import_label, EntryIntents.ACTION_CHOOSE_FILES),
}
