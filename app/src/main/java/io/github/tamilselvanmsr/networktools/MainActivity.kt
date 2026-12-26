package io.github.tamilselvanmsr.networktools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.tamilselvanmsr.networktools.ui.App
import io.github.tamilselvanmsr.networktools.ui.theme.NetworkToolsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { NetworkToolsTheme { App() } }
    }
}
