package com.mw.churchattendance.base

import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.mw.churchattendance.BuildConfig
import com.mw.churchattendance.R
import com.mw.churchattendance.util.NfcTagScannedListener
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
open class BaseActivity : AppCompatActivity() {

    private companion object {
        const val SCAN_LOG = "NFC_SCAN"
    }

    private var nfcAdapter: NfcAdapter? = null
    private var pendingIntent: PendingIntent? = null

    /**
     * NFC is how tags are scanned, and its absence is not fatal.
     *
     * This used to `finish()` the activity outright, which meant a phone or tablet without an
     * NFC radio could not open the app at all — not even to look a family up or correct a phone
     * number, neither of which involves a tag. The manifest has always declared the feature
     * `required="false"`; the code disagreed, and the code won.
     *
     * Say so once and carry on. Every screen that needs a scan already deals with never
     * receiving one, because that is also what happens when nobody presents a tag.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        if (nfcAdapter == null) {
            Toast.makeText(this, R.string.nfc_unavailable, Toast.LENGTH_LONG).show()
            return
        }

        pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    override fun onResume() {
        super.onResume()
        // Guarded on the PendingIntent too: a device with a radio that is switched off returns
        // an adapter but throws from enableForegroundDispatch.
        val intent = pendingIntent ?: return
        runCatching { nfcAdapter?.enableForegroundDispatch(this, intent, null, null) }
            .onFailure { Log.w(SCAN_LOG, "foreground dispatch unavailable: ${it.message}") }
    }

    override fun onPause() {
        super.onPause()
        if (pendingIntent == null) return
        runCatching { nfcAdapter?.disableForegroundDispatch(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (NfcAdapter.ACTION_TAG_DISCOVERED == intent.action) {
            val tag: Tag? = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
            val tagId = tag?.id?.joinToString("") { String.format("%02X", it) }

            onNfcTagScanned(tagId)
        }
    }

    /**
     * A scan means nothing on its own — what a tag does depends on the screen it is scanned on
     * and on who is currently holding it. So the activity just forwards the id and lets the
     * visible fragment decide.
     */
    open fun onNfcTagScanned(tagId: String?) {
        if (tagId == null) return

        // Whatever is on top gets the scan: a bottom sheet over the nav destination, otherwise
        // the destination itself. Anything added later sits higher, so the last match wins.
        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment)
        val candidates = supportFragmentManager.fragments +
            (navHost?.childFragmentManager?.fragments ?: emptyList())

        val listener = candidates
            .filter { it.isAdded && !it.isHidden }
            .filterIsInstance<NfcTagScannedListener>()
            .lastOrNull()

        // Debug only: tag ids are harmless, but never let this path log names or numbers.
        if (BuildConfig.DEBUG) {
            Log.d(SCAN_LOG, "scan ·${tagId.takeLast(6)} -> ${listener?.javaClass?.simpleName ?: "nobody listening"}")
        }

        if (listener != null) {
            listener.onNfcTagScanned(tagId)
        } else {
            Toast.makeText(this, "Scanned Tag: $tagId", Toast.LENGTH_SHORT).show()
        }
    }
}
