package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.NameLibrary
import io.github.tamilselvanmsr.networktools.core.control.Names
import io.github.tamilselvanmsr.networktools.core.control.UsbNames
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Copies of two public collections on GitHub: the official numbers of Bluetooth, and those of USB devices. With them, the app knows by name
 * who made a device, which services it offers and which model it is. They are only fetched when somebody wants that.
 */
class NameShelf(context: Context, private val store: Store) {
    /** @param names how many are here, or 0 before the first time @param checkedAt when the app has last compared them with the web */
    data class Stock(val names: Int = 0, val checkedAt: Long = 0)

    private class Source(val file: String, val address: String, val looksRight: (String) -> Boolean)

    private val folder = File(context.filesDir, "library/names")
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val lock = Mutex()
    private val known = MutableStateFlow(Stock())
    val stock: StateFlow<Stock> = known

    /** Whether the app compares both collections, and the one with infrared remotes, with the web once a week by itself. */
    val renewsItself = MutableStateFlow(store.flag(AUTO, false))

    fun renewItself(isOn: Boolean) {
        renewsItself.value = isOn
        store.setFlag(AUTO, isOn)
    }

    /** Puts what has been fetched earlier to use. */
    suspend fun load() = lock.withLock { withContext(Dispatchers.IO) { read() } }

    private fun read() {
        fun text(name: String) = File(folder, name).takeIf { it.exists() }?.readText()
        fun numbers(name: String, parse: (String) -> Map<Int, String>) = text(name)?.let { runCatching { parse(it) }.getOrNull() }.orEmpty()
        val library = NameLibrary(numbers(COMPANIES, NameLibrary::companies), numbers(SERVICES, NameLibrary::numbers), numbers(VALUES, NameLibrary::numbers), numbers(LOOKS, NameLibrary::looks))
        val usb = File(folder, USB)
        Names.library = library
        Names.usb = { vendor, product -> if (!usb.exists()) "" to "" else runCatching { usb.useLines { UsbNames.find(it, vendor, product) } }.getOrDefault("" to "") }
        Names.forget()
        val models = if (usb.exists()) usb.useLines { UsbNames.count(it) } else 0
        known.value = Stock(library.size + models, store.text(CHECKED).toLongOrNull() ?: 0)
    }

    /** Fetches what is new. @return how many names have come in addition */
    suspend fun renew(): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            val before = known.value.names
            var isNew = false
            folder.mkdirs()
            for (source in sources) {
                val file = File(folder, source.file)
                val text = fetch(source, if (file.exists()) store.text(VERSION + source.file) else "") ?: continue
                if (!source.looksRight(text)) throw IOException("One of the lists does not look the way the app knows it")
                // The old one stays until the new one is complete.
                val draft = File(file.path + ".new")
                draft.writeText(text)
                if (!draft.renameTo(file)) throw IOException("The phone did not save the names")
                isNew = true
            }
            store.setText(CHECKED, "${System.currentTimeMillis()}")
            if (isNew) read() else known.value = known.value.copy(checkedAt = System.currentTimeMillis())
            (known.value.names - before).coerceAtLeast(0)
        }
    }

    /** @return null if the web has nothing newer than [version] */
    private fun fetch(source: Source, version: String): String? {
        val connection = URL(source.address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "NetworkTools")
            if (version.isNotEmpty()) connection.setRequestProperty("If-None-Match", version)
            val code = connection.responseCode
            Journal.heard("raw.githubusercontent.com", "HTTPS 443", "$code for ${source.address.substringAfter(".com/")}")
            return when (code) {
                200 -> connection.inputStream.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size > MOST) throw IOException("The answer is too long")
                    store.setText(VERSION + source.file, connection.getHeaderField("ETag").orEmpty())
                    String(bytes)
                }
                304 -> null
                403, 429 -> throw IOException("GitHub takes no more questions from this address for now. Try again in an hour.")
                else -> throw IOException("The names could not be read ($code)")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Once a week, over a network that costs nothing, and only if somebody has asked for it. */
    suspend fun keepFresh(shelf: RemoteShelf) {
        if (!renewsItself.value || System.currentTimeMillis() - known.value.checkedAt < WEEK) return
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork ?: return) ?: return
        if (!network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) || !network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
        attempt { renew() }
        // The remotes only when they are here already: the first time, there are many megabytes to fetch.
        attempt { if (shelf.stock().fromWeb > 0) shelf.renew { } }
    }

    companion object {
        /** About how much has to be fetched the first time. */
        const val SIZE = 1_100_000L
        private const val WEEK = 7 * 86_400_000L
        private const val MOST = 8 * 1024 * 1024
        private const val AUTO = "names.auto"
        private const val CHECKED = "names.checked"
        private const val VERSION = "names.version."
        private const val COMPANIES = "company_ids.json"
        private const val SERVICES = "service_uuids.json"
        private const val VALUES = "characteristic_uuids.json"
        private const val LOOKS = "gap_appearance.json"
        private const val USB = "usb.ids"
        private const val BLUETOOTH = "https://raw.githubusercontent.com/NordicSemiconductor/bluetooth-numbers-database/master/v1/"
        private val sources = listOf(COMPANIES, SERVICES, VALUES, LOOKS).map { name -> Source(name, BLUETOOTH + name) { it.trimStart().startsWith("[") && it.trimEnd().endsWith("]") } } +
            Source(USB, "https://raw.githubusercontent.com/usbids/usbids/master/usb.ids") { "# Vendors, devices and interfaces" in it || "\n05ac " in it }
    }
}
