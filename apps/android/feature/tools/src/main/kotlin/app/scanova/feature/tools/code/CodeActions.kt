package app.scanova.feature.tools.code

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import app.scanova.core.codes.ScannedCode
import app.scanova.core.codes.WifiSecurity
import app.scanova.feature.tools.R

/** Something a code can be used for: [label] on the button, [intent] when it is tapped. */
internal data class CodeAction(@StringRes val label: Int, val intent: Intent)

internal object CodeActions {

    /**
     * What people usually want from a code of this kind; null when there is
     * nothing but its text. Every action opens a screen of another app where
     * the user still decides: nothing is called, sent, joined or saved here.
     */
    fun main(code: ScannedCode): CodeAction? = when (code) {
        is ScannedCode.Link -> CodeAction(R.string.feature_tools_code_open_link, Intent(Intent.ACTION_VIEW, Uri.parse(code.url)))
        is ScannedCode.Wifi -> wifi(code)
        is ScannedCode.Contact -> CodeAction(R.string.feature_tools_code_add_contact, contact(code))
        is ScannedCode.Phone ->
            CodeAction(R.string.feature_tools_code_call, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", code.number, null)))
        is ScannedCode.Email -> CodeAction(
            R.string.feature_tools_code_write_email,
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", code.address, null))
                .putExtra(Intent.EXTRA_SUBJECT, code.subject)
                .putExtra(Intent.EXTRA_TEXT, code.body),
        )
        is ScannedCode.Product -> CodeAction(
            R.string.feature_tools_code_search,
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, code.raw),
        )
        is ScannedCode.Text -> null
    }

    private fun wifi(code: ScannedCode.Wifi): CodeAction =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && code.security != WifiSecurity.WEP && isValidWifi(code)) {
            CodeAction(R.string.feature_tools_code_join_wifi, joinWifi(code))
        } else {
            CodeAction(R.string.feature_tools_code_wifi_settings, Intent(Settings.ACTION_WIFI_SETTINGS))
        }

    /** Android refuses (with a crash) names and passwords no network can have. */
    private fun isValidWifi(code: ScannedCode.Wifi): Boolean =
        code.network.toByteArray().size in 1..MAX_SSID_BYTES &&
            (code.security == WifiSecurity.OPEN || code.password.length in WpaPasswordLength && code.password.all { it.code in PrintableAscii })

    @RequiresApi(Build.VERSION_CODES.R)
    private fun joinWifi(code: ScannedCode.Wifi): Intent {
        val network = WifiNetworkSuggestion.Builder()
            .setSsid(code.network)
            .apply { if (code.security == WifiSecurity.WPA) setWpa2Passphrase(code.password) }
            .build()
        return Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
            .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network))
    }

    private fun contact(code: ScannedCode.Contact): Intent =
        Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.NAME, code.name)
            putExtra(ContactsContract.Intents.Insert.COMPANY, code.organization)
            code.phones.getOrNull(0)?.let { putExtra(ContactsContract.Intents.Insert.PHONE, it) }
            code.phones.getOrNull(1)?.let { putExtra(ContactsContract.Intents.Insert.SECONDARY_PHONE, it) }
            code.emails.getOrNull(0)?.let { putExtra(ContactsContract.Intents.Insert.EMAIL, it) }
            code.emails.getOrNull(1)?.let { putExtra(ContactsContract.Intents.Insert.SECONDARY_EMAIL, it) }
        }

    private const val MAX_SSID_BYTES = 32
    private val WpaPasswordLength = 8..63
    private val PrintableAscii = 32..126
}
