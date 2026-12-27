package io.github.tamilselvanmsr.networktools

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.App
import io.github.tamilselvanmsr.networktools.ui.HardKeys
import io.github.tamilselvanmsr.networktools.ui.theme.NetworkToolsTheme

class MainActivity : ComponentActivity() {
    private var asked by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) asked = intent.getStringExtra(PAGE)
        // A firewall that was left on should be on, whatever has stopped it.
        (application as NetworkToolsApp).services.guard.resume()
        setContent { NetworkToolsTheme { App(asked) { asked = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = intent.getStringExtra(PAGE)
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
    }
}
