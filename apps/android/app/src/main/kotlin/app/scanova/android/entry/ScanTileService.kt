package app.scanova.android.entry

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** "Scan" in the phone's quick settings: opens the camera from anywhere. */
class ScanTileService : TileService() {
    override fun onStartListening() {
        // A button, not a switch: never drawn as "on".
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(::openCamera) else openCamera()
    }

    // The Intent form is the only one before Android 14.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openCamera() {
        val intent = Intent(this, EntryActivity::class.java)
            .setAction(EntryIntents.ACTION_SCAN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
