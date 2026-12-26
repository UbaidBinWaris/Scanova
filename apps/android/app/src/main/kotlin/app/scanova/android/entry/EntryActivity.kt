package app.scanova.android.entry

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.AndroidRuntimeException
import android.widget.Toast
import app.scanova.android.R
import app.scanova.core.common.log.ScanovaLog

/**
 * The door for the share menu, the shortcuts, the widget and the quick-settings tile. It
 * shows nothing and passes the request to the app's own window, so files shared
 * from a chat never open a second Scanova inside that chat's window.
 */
class EntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = intent.action.orEmpty()
        if (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) {
            importShared(EntryIntents.sharedFiles(this, intent))
        } else {
            startActivities(EntryIntents.open(this, action))
        }
        finish()
    }

    private fun importShared(files: List<Uri>) {
        try {
            if (files.isNotEmpty()) return startActivities(EntryIntents.importFiles(this, files))
        } catch (e: SecurityException) {
            // The other app shared files without allowing anyone to read them.
            ScanovaLog.warn(TAG, "shared_files_not_readable", e)
        } catch (e: AndroidRuntimeException) {
            // The same, as newer Android versions report it when several intents start together.
            ScanovaLog.warn(TAG, "shared_files_not_readable", e)
        }
        Toast.makeText(this, R.string.shared_files_unreadable, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val TAG = "Entry"
    }
}
