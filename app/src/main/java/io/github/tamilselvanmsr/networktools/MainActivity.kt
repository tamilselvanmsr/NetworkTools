package io.github.tamilselvanmsr.networktools

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.App
import io.github.tamilselvanmsr.networktools.ui.Destination
import io.github.tamilselvanmsr.networktools.ui.HardKeys
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.theme.NetworkToolsTheme

class MainActivity : ComponentActivity() {
    private var asked by mutableStateOf<Destination?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) asked = destination(intent)
        // A firewall that was left on should be on, whatever has stopped it.
        val services = (application as NetworkToolsApp).services
        services.guard.resume()
        // The same goes for the search for new devices. Some phones end everything that runs in the background.
        services.nearby.resume()
        services.home.resume()
        setContent { NetworkToolsTheme { App(asked) { asked = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = destination(intent)
    }

    private fun destination(intent: Intent): Destination? {
        // A screenshot with the QR code of a Wi-Fi network, shared from another app.
        if (intent.action == Intent.ACTION_SEND) return IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { Destination(Tool.SAVED_WIFI.name, "picture $it") }
        return intent.getStringExtra(PAGE)?.let { Destination(it, intent.getStringExtra(ARGUMENT).orEmpty()) }
    }

    // Android's own function. Lint takes it for an internal one of the library in between.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handler = HardKeys.onVolume
        if (handler == null || event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event)
        val isDown = event.action == KeyEvent.ACTION_DOWN
        if (!isDown || event.repeatCount == 0) handler(event.keyCode == KeyEvent.KEYCODE_VOLUME_UP, isDown)
        return true
    }

    companion object {
        /** The page that a notification leads to. */
        const val PAGE = "page"

        /** What that page is to show, such as one device among many. */
        const val ARGUMENT = "argument"
    }
}
