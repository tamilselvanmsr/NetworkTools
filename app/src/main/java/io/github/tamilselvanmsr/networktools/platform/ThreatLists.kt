package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tamilselvanmsr.networktools.core.capture.ThreatList
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where lists of harmful hosts come from. All of them may be used for free; [credit] names who keeps them. */
enum class ThreatFeed(val title: String, val summary: String, val credit: String, val site: String, vararg val addresses: String) {
    MALWARE("Malware", "Hosts that hand out malware right now", "URLhaus by abuse.ch, prepared by malware-filter", "https://urlhaus.abuse.ch/", "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-hosts-online.txt"),
    PHISHING("Phishing", "Sites that pretend to be a bank, a shop or a mail provider", "OpenPhish, PhishTank and IPThreat, prepared by malware-filter (CC BY-SA 4.0)", "https://gitlab.com/malware-filter/phishing-filter", "https://malware-filter.gitlab.io/malware-filter/phishing-filter-hosts.txt"),
    NETWORKS("Criminal networks", "Address blocks that are hijacked or rented out for crime", "DROP by The Spamhaus Project", "https://www.spamhaus.org/blocklists/do-not-route-or-peer/", "https://www.spamhaus.org/drop/drop_v4.json", "https://www.spamhaus.org/drop/drop_v6.json"),
    WIDE("Wide list", "Some 125,000 hosts of malware, fraud and spyware. About 1 MB per update", "Threat Intelligence Feeds by HaGeZi", "https://github.com/hagezi/dns-blocklists", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/tif.mini-onlydomains.txt"),
}

/** What is known about one list. */
data class FeedState(val size: Int, val updated: Long, val problem: String = "")

/** Keeps the lists of harmful hosts on the phone and looks things up in them. Nothing that is looked up leaves the phone. */
class ThreatLists(context: Context, private val store: Store) {
    private val folder by lazy { File(context.filesDir, "threats") }
    private val lock = Mutex()

    @Volatile private var lists: Map<ThreatFeed, ThreatList> = emptyMap()
    val states = mutableStateMapOf<ThreatFeed, FeedState>()
    var chosen by mutableStateOf(ThreatFeed.entries.filter { store.flag("threats.${it.name}", true) }.toSet())
        private set
    var updating by mutableStateOf(false)
        private set
    private var loaded = false

    /** Which list names this host or address. */
    fun match(host: String, address: InetAddress): ThreatFeed? = lists.entries.firstOrNull { (_, list) -> host.isNotEmpty() && host in list || address in list }?.key

    /** Reads the stored lists, once. */
    suspend fun load() = lock.withLock {
        if (loaded) return@withLock
        withContext(Dispatchers.IO) {
            for (feed in ThreatFeed.entries) {
                val list = runCatching { DataInputStream(fileOf(feed).inputStream().buffered(64 * 1024)).use(ThreatList::read) }.getOrNull() ?: continue
                keep(feed, list)
                states[feed] = FeedState(list.size, fileOf(feed).lastModified())
            }
        }
        loaded = true
    }

    suspend fun choose(feed: ThreatFeed, wanted: Boolean) {
        chosen = if (wanted) chosen + feed else chosen - feed
        store.setFlag("threats.${feed.name}", wanted)
        if (wanted) {
            val list = withContext(Dispatchers.IO) { runCatching { DataInputStream(fileOf(feed).inputStream().buffered(64 * 1024)).use(ThreatList::read) }.getOrNull() }
            if (list != null) keep(feed, list) else update(force = false)
        } else {
            lists = lists - feed
        }
    }

    private fun keep(feed: ThreatFeed, list: ThreatList) {
        if (feed in chosen) lists = lists + (feed to list)
    }

    private fun fileOf(feed: ThreatFeed) = File(folder, "${feed.name.lowercase()}.bin")

    val isEmpty: Boolean get() = states.values.none { it.size > 0 }

    /** Whether a chosen list is missing or older than a day. */
    val needsUpdate: Boolean get() = chosen.any { feed -> System.currentTimeMillis() - (states[feed]?.updated ?: 0) > DAY }

    /** Downloads the chosen lists again. Without [force], only those that are missing or older than a day. */
    suspend fun update(force: Boolean) {
        load()
        lock.withLock {
            updating = true
            try {
                for (feed in chosen) {
                    val before = states[feed]
                    if (!force && before != null && System.currentTimeMillis() - before.updated < DAY) continue
                    try {
                        val list = withContext(Dispatchers.IO) { download(feed) }
                        keep(feed, list)
                        states[feed] = FeedState(list.size, System.currentTimeMillis())
                    } catch (error: IOException) {
                        Log.w("NetworkTools", "The list ${feed.name} could not be updated", error)
                        states[feed] = FeedState(before?.size ?: 0, before?.updated ?: 0, "The last update did not work")
                    }
                }
            } finally {
                updating = false
            }
        }
    }

    private fun download(feed: ThreatFeed): ThreatList {
        val lines = ArrayList<String>()
        for (address in feed.addresses) {
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "NetworkTools")
            try {
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.bufferedReader().useLines { all -> for (line in all) if (lines.size < MOST_LINES) lines += line }
            } finally {
                connection.disconnect()
            }
        }
        val list = ThreatList.parse(lines.asSequence())
        // An error page or an empty answer must not replace a good list.
        if (list.size < FEWEST) throw IOException("Only ${list.size} entries")
        folder.mkdirs()
        val fresh = File(folder, "${feed.name.lowercase()}.new")
        DataOutputStream(fresh.outputStream().buffered(64 * 1024)).use(list::write)
        if (!fresh.renameTo(fileOf(feed))) throw IOException("Could not be stored")
        return list
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
        const val MOST_LINES = 600_000
        const val FEWEST = 20
    }
}
