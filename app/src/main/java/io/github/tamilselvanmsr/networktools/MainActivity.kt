package io.github.tamilselvanmsr.networktools

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.App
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

    companion object {
        /** The page that a notification leads to. */
        const val PAGE = "page"
    }
}
