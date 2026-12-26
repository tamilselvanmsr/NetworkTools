package io.github.tamilselvanmsr.networktools.platform

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tamilselvanmsr.networktools.BuildConfig
import io.github.tamilselvanmsr.networktools.core.unlock.Unlock

/** Whether the paid features are open on this phone. */
class Unlocker(private val context: Context, private val store: Store) {
    /** In a store build these features have to be sold by the store. */
    val takesTokens: Boolean get() = BuildConfig.FLAVOR != "play"

    private val unlock = Unlock(Unlock.PUBLIC_KEY)

    /** What a token is made for. It belongs to this phone and this app, and stays the same after a reinstallation. */
    @get:SuppressLint("HardwareIds")
    val code: String by lazy { Unlock.codeFor(Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()) }

    var isUnlocked by mutableStateOf(takesTokens && store.text(TOKEN).let { it.isNotEmpty() && unlock.accepts(it, code) })
        private set

    /** @return whether the token fits this phone */
    fun enter(token: String): Boolean {
        if (!takesTokens || !unlock.accepts(token, code)) return false
        store.setText(TOKEN, token.filterNot { it.isWhitespace() })
        isUnlocked = true
        return true
    }

    private companion object {
        const val TOKEN = "unlock.token"
    }
}
