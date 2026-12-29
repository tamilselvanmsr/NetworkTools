package io.github.tamilselvanmsr.networktools.core.checkup

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** The links of the chain between a person and a web page, the nearest first. */
enum class Stage(val label: String) { PHONE("Phone"), WIFI("Wi-Fi"), ROUTER("Router"), PROVIDER("Provider"), INTERNET("Internet") }

enum class Health(val label: String) { UNKNOWN("Not measured"), GOOD("Good"), FAIR("Could be better"), BAD("Trouble") }

enum class Medium(val label: String) { NONE("No connection"), WIFI("Wi-Fi"), MOBILE("Mobile data"), CABLE("Cable"), VPN("VPN") }

/** What came back of a number of pings. */
data class Delay(val sent: Int, val received: Int, val median: Double = 0.0, val jitter: Double = 0.0) {
    val loss: Double get() = if (sent == 0) 0.0 else (sent - received).toDouble() / sent
    val lost: Int get() = sent - received

    companion object {
        /** @param times in milliseconds, null for each one that was lost */
        fun of(times: List<Double?>): Delay {
            val good = times.filterNotNull()
            if (good.isEmpty()) return Delay(times.size, 0)
            return Delay(times.size, good.size, good.sorted()[good.size / 2], good.zipWithNext { a, b -> abs(a - b) }.let { if (it.isEmpty()) 0.0 else it.average() })
        }
    }
}

/** Everything that one check-up has measured. Null stands for what could not be measured, or was left out. */
data class Readings(
    val at: Long = 0,
    /** The name of the Wi-Fi or of the mobile operator. */
    val network: String = "",
    val medium: Medium = Medium.NONE,
    /** Whether the network wants people to sign in on a page of its own first. */
    val wantsLogin: Boolean = false,
    val rssi: Int? = null,
    val frequency: Int = 0,
    /** What phone and router have agreed on, in Mbps. */
    val linkMbps: Int? = null,
    /** Strong networks of others on the same channel. */
    val rivals: Int? = null,
    /** Whether the same network can be heard well on a faster band. */
    val hasFasterBand: Boolean = false,
    val router: Delay? = null,
    val internet: Delay? = null,
    /** How long the network's own name server takes, in milliseconds. */
    val ownDns: Double? = null,
    val ownDnsFails: Boolean = false,
    val publicDns: Double? = null,
    val sitesUp: Int = 0,
    val sites: Int = 0,
    val sitesDown: List<String> = emptyList(),
    /** The same two while the line is busy, in whichever direction was worse. */
    val busyRouter: Delay? = null,
    val busyInternet: Delay? = null,
    val downBps: Double? = null,
    val upBps: Double? = null,
) {
    /** What the internet adds to the way to the router. */
    val beyond: Double? get() = internet?.takeIf { it.received > 0 }?.let { it.median - (router?.takeIf { near -> near.received > 0 }?.median ?: 0.0) }?.coerceAtLeast(0.0)

    fun toJson(): JSONObject = JSONObject().put("at", at).put("network", network).put("medium", medium.name).put("login", wantsLogin).putOpt("rssi", rssi).put("frequency", frequency).putOpt("link", linkMbps).putOpt("rivals", rivals).put("faster", hasFasterBand)
        .putOpt("router", router?.let(::write)).putOpt("internet", internet?.let(::write)).putOpt("dns", ownDns).put("dnsFails", ownDnsFails).putOpt("publicDns", publicDns).put("up", sitesUp).put("sites", sites).put("sitesDown", JSONArray(sitesDown))
        .putOpt("busyRouter", busyRouter?.let(::write)).putOpt("busyInternet", busyInternet?.let(::write)).putOpt("down", downBps).putOpt("upload", upBps)

    companion object {
        private fun write(delay: Delay) = JSONObject().put("s", delay.sent).put("r", delay.received).put("m", delay.median).put("j", delay.jitter)

        fun fromJson(json: JSONObject): Readings {
            fun number(key: String) = if (json.has(key)) json.optDouble(key).takeUnless { it.isNaN() } else null
            fun delay(key: String) = json.optJSONObject(key)?.let { Delay(it.optInt("s"), it.optInt("r"), it.optDouble("m", 0.0), it.optDouble("j", 0.0)) }
            return Readings(
                json.optLong("at"), json.optString("network"), Medium.entries.firstOrNull { it.name == json.optString("medium") } ?: Medium.NONE, json.optBoolean("login"), number("rssi")?.toInt(), json.optInt("frequency"), number("link")?.toInt(), number("rivals")?.toInt(), json.optBoolean("faster"),
                delay("router"), delay("internet"), number("dns"), json.optBoolean("dnsFails"), number("publicDns"), json.optInt("up"), json.optInt("sites"), json.optJSONArray("sitesDown")?.let { list -> (0..<list.length()).map { list.optString(it) } }.orEmpty(),
                delay("busyRouter"), delay("busyInternet"), number("down"), number("upload"),
            )
        }

        /** The latest first. What cannot be read is left out. */
        fun parse(text: String): List<Readings> = runCatching { JSONArray(text).let { array -> (0..<array.length()).mapNotNull { index -> array.optJSONObject(index)?.let(::fromJson) } } }.getOrDefault(emptyList())
        fun write(all: List<Readings>): String = JSONArray(all.map { it.toJson() }).toString()
    }
}

/**
 * Something that the check-up has noticed.
 *
 * @param title the matter in a few words
 * @param text what was measured, and what that means
 * @param advice what a person can do about it, or ""
 */
data class Finding(val stage: Stage, val health: Health, val title: String, val text: String, val advice: String = "")

/** @param findings the one that explains the most comes first */
class Report(val readings: Readings, val findings: List<Finding>) {
    private val measured: Set<Stage> = buildSet {
        add(Stage.PHONE)
        if (readings.rssi != null) add(Stage.WIFI)
        if ((readings.router?.received ?: 0) > 0) add(Stage.ROUTER)
        if ((readings.internet?.received ?: 0) > 0 && readings.beyond != null) add(Stage.PROVIDER)
        if (readings.sites > 0) add(Stage.INTERNET)
    }

    /** What most deserves attention. Null if everything is well. */
    val main: Finding? get() = findings.firstOrNull { it.health != Health.GOOD }
    val headline: String get() = main?.title ?: "Your connection is healthy"
    val health: Health get() = main?.health ?: Health.GOOD
    val summary: String get() = main?.text ?: listOfNotNull(readings.downBps?.let { "${speed(it)} down" }, readings.upBps?.let { "${speed(it)} up" }, readings.internet?.takeIf { it.received > 0 }?.let { "${it.median.roundToInt()} ms to the internet" }).joinToString(", ").ifEmpty { "Every step to the internet answers as it should" } + "."

    fun healthOf(stage: Stage): Health = findings.filter { it.stage == stage }.maxOfOrNull { it.health } ?: if (stage in measured) Health.GOOD else Health.UNKNOWN

    /** For a message to the provider or to a friend who knows about such things. */
    fun write(time: String): String = buildString {
        appendLine("Internet check-up, $time")
        appendLine(listOf(readings.medium.label, readings.network).filter { it.isNotEmpty() }.joinToString(": "))
        appendLine()
        appendLine(headline)
        for (finding in findings) {
            appendLine("- ${finding.stage.label}: ${finding.title}. ${finding.text}")
            if (finding.advice.isNotEmpty()) appendLine("  ${finding.advice}")
        }
        appendLine()
        for ((name, value) in facts) appendLine("$name: $value")
    }.trimEnd()

    /** The bare numbers. */
    val facts: List<Pair<String, String>>
        get() = with(readings) {
            fun text(delay: Delay) = if (delay.received == 0) "No answer" else "${delay.median.roundToInt()} ms, ${delay.lost} of ${delay.sent} lost"
            listOfNotNull(
                downBps?.let { "Download" to speed(it) }, upBps?.let { "Upload" to speed(it) }, rssi?.let { "Wi-Fi signal" to "$it dBm" }, linkMbps?.takeIf { it > 0 }?.let { "Link speed" to "$it Mbps" }, rivals?.let { "Others on the channel" to "$it" },
                router?.let { "To the router" to text(it) }, internet?.let { "To the internet" to text(it) }, busyRouter?.takeIf { it.received > 0 }?.let { "To the router, line busy" to text(it) }, busyInternet?.takeIf { it.received > 0 }?.let { "To the internet, line busy" to text(it) },
                if (ownDnsFails) "Name lookup" to "Fails" else ownDns?.let { "Name lookup" to "${it.roundToInt()} ms" }, publicDns?.let { "Name lookup at 1.1.1.1" to "${it.roundToInt()} ms" }, if (sites > 0) "Websites" to "$sitesUp of $sites answer" else null,
            )
        }

    companion object {
        fun speed(bps: Double): String = (bps / 1e6).let { if (it >= 10) "${it.roundToInt()} Mbps" else "%.1f Mbps".format(Locale.US, it) }
    }
}

/** Finds the weakest link. It looks from the phone outwards, since trouble nearby makes everything behind it look bad as well. */
object Doctor {
    /** @param earlier check-ups from before, to tell a slow line from a slow day */
    fun examine(readings: Readings, earlier: List<Readings> = emptyList()): Report = Report(readings, find(readings, earlier).sortedWith(compareByDescending<Finding> { it.health }.thenBy { it.stage }))

    private fun find(r: Readings, earlier: List<Readings>): List<Finding> {
        // Without these two, nothing else can work, so nothing else is worth a word.
        if (r.medium == Medium.NONE) return listOf(Finding(Stage.PHONE, Health.BAD, "The phone is not connected", "It is on no Wi-Fi and has no mobile data.", "Turn on Wi-Fi or mobile data, and check that airplane mode is off."))
        if (r.wantsLogin) return listOf(Finding(Stage.ROUTER, Health.BAD, "This network wants you to sign in", "It lets nobody through before that. Hotels, trains and cafés do so.", "Open the browser, or tap Android's notification about the network, and sign in."))
        val wifi = wifi(r)
        val road = road(r, isWifiWeak = wifi.any { it.health == Health.BAD })
        if (road.any { it.title == DEAD || it.title == SILENT }) return wifi + road
        return wifi + road + names(r) + sites(r) + busy(r) + speed(r, wifi, earlier)
    }

    private const val DEAD = "There is no internet behind your router"
    private const val SILENT = "The router does not answer"
    private const val MOVE = "Move closer to the router, or put it higher and away from metal and walls. In a large home, a second access point helps."

    private fun wifi(r: Readings): List<Finding> = buildList {
        if (r.medium != Medium.WIFI) return@buildList
        val isSlowBand = r.frequency in 1..<4900
        r.rssi?.let { rssi ->
            if (rssi < -77) add(Finding(Stage.WIFI, Health.BAD, "Your Wi-Fi signal is weak here", "Only $rssi dBm arrive. Below −75 the phone has to repeat much of what it sends.", MOVE))
            else if (rssi < -69) add(Finding(Stage.WIFI, Health.FAIR, "Your Wi-Fi signal could be stronger", "$rssi dBm arrive. That does for web pages, but not for full speed.", MOVE))
        }
        if (isSlowBand && r.hasFasterBand) add(Finding(Stage.WIFI, Health.FAIR, "The phone uses the slower Wi-Fi band", "It is on 2.4 GHz, although your network can be heard well on 5 or 6 GHz, which is much faster.", "Turn Wi-Fi off and on again. If that does not help, give the faster band a name of its own in the router and join that one."))
        if ((r.rivals ?: 0) >= 4) add(Finding(Stage.WIFI, Health.FAIR, "Your Wi-Fi channel is crowded", "${r.rivals} strong networks of others share it, and only one can send at a time.", if (isSlowBand) "Use the 5 GHz band, or choose channel 1, 6 or 11 in the router, whichever is quietest. The Wi-Fi scanner shows it under Channels." else "Choose another channel in the router. The Wi-Fi scanner shows the quietest ones under Channels."))
        r.router?.takeIf { it.received > 0 }?.let { near ->
            // One lost packet is normal over the air.
            if (near.loss >= 0.1 && near.lost >= 3) add(Finding(Stage.WIFI, Health.BAD, "Your Wi-Fi loses data", "${near.lost} of ${near.sent} packets never reached the router or never came back.", if ((r.rssi ?: 0) < -69) MOVE else "Something disturbs the air, or the router is overloaded. Restart the router and try another channel or band."))
            else if (near.median > 40) add(Finding(Stage.WIFI, Health.BAD, "Your Wi-Fi is slow to answer", "The router next to you takes ${near.median.roundToInt()} ms. A few would be normal.", "Many devices, a crowded channel or a weak signal cause this. Try the 5 GHz band, and restart the router."))
            else if (near.median > 20 || near.jitter > 30) add(Finding(Stage.WIFI, Health.FAIR, "Your Wi-Fi answers unevenly", "The router takes ${near.median.roundToInt()} ms, and from one time to the next that differs by ${near.jitter.roundToInt()}.", "Calls and games suffer first. The 5 GHz band or a cable is steadier."))
        }
    }

    /** From the router on: whether anything gets through, and how fast. */
    private fun road(r: Readings, isWifiWeak: Boolean): List<Finding> = buildList {
        val far = r.internet ?: return@buildList
        val isCut = far.received == 0 && r.sitesUp == 0
        val nearAnswers = (r.router?.received ?: 0) > 0
        if (isCut && r.router != null && !nearAnswers) {
            add(Finding(Stage.ROUTER, Health.BAD, SILENT, "The phone is connected to it, but gets nothing back from it, and nothing from the internet either.", "Restart the router: pull its plug, wait ten seconds, and give it three minutes."))
            return@buildList
        }
        if (isCut) {
            add(
                if (r.medium == Medium.MOBILE) Finding(Stage.PROVIDER, Health.BAD, "Mobile data does not get through", "The phone has a connection to ${r.network.ifEmpty { "the operator" }}, but nothing on the internet answers.", "Turn airplane mode on and off. If that does not help, your data may be used up, or the operator has a fault.")
                else if (r.medium == Medium.VPN) Finding(Stage.PROVIDER, Health.BAD, "Nothing gets through the VPN", "The VPN is on, but nothing on the internet answers.", "Turn the VPN off and check again. If it works then, the VPN is to blame.")
                else Finding(Stage.PROVIDER, Health.BAD, DEAD, "The router answers, but nothing beyond it does. So your Wi-Fi is fine, and the line or the provider is not.", "Look at the lights of the router or modem, and restart it. If that does not help within five minutes, call your provider and tell them this."),
            )
            return@buildList
        }
        if (far.received == 0) return@buildList
        val lostBeyond = far.loss - (r.router?.takeIf { nearAnswers }?.loss ?: 0.0)
        // What a weak Wi-Fi loses on the way is not the provider's fault.
        if (!isWifiWeak && far.lost >= 3 && lostBeyond >= 0.1) add(Finding(Stage.PROVIDER, Health.BAD, if (r.medium == Medium.MOBILE) "The mobile network loses data" else "Data gets lost behind your router", "${far.lost} of ${far.sent} packets to the internet were lost${if (nearAnswers) ", but only ${r.router!!.lost} on the way to the router" else ""}.", if (r.medium == Medium.MOBILE) "Go to a window or outdoors. If it stays like this in many places, tell the operator." else "Restart the router once. If it stays like this, share this report with your provider."))
        val slow = if (r.medium == Medium.MOBILE) 200 else 150
        val beyond = r.beyond ?: return@buildList
        if (beyond > slow) add(Finding(Stage.PROVIDER, Health.BAD, "The way to the internet is long", "Answers take ${beyond.roundToInt()} ms more than from the router. Below 50 is usual.", if (r.medium == Medium.VPN) "Choose a VPN server that is nearer." else "Somebody at home may be using the whole line right now. If not, the provider's network is overloaded: compare with a check-up early in the morning."))
        else if (beyond > slow / 2) add(Finding(Stage.PROVIDER, Health.FAIR, "Answers from the internet take a while", "They need ${beyond.roundToInt()} ms more than those of the router. Web pages feel a little slow, and games do so more.", "Satellite and some wireless connections are always like this. Otherwise, check again at another time of day."))
    }

    private fun names(r: Readings): List<Finding> = buildList {
        val fix = "In Android's settings, search for “Private DNS” and enter one.one.one.one or dns.google."
        val public = r.publicDns
        if (r.ownDnsFails && public != null) add(Finding(Stage.ROUTER, Health.BAD, "Looking up names fails", "Your network's name server (DNS) does not answer, while a public one does. Apps then seem to be offline although the line is fine.", fix))
        else if (r.ownDns != null && r.ownDns > 120 && (public == null || public * 2 < r.ownDns)) add(Finding(Stage.ROUTER, Health.FAIR, "Looking up names is slow", "Your network's name server (DNS) takes ${r.ownDns.roundToInt()} ms${if (public != null) ", a public one ${public.roundToInt()}" else ""}. Every new page waits for that.", fix))
    }

    private fun sites(r: Readings): List<Finding> = when {
        r.sites == 0 || r.sitesUp == r.sites -> emptyList()
        r.sitesUp == 0 -> listOf(Finding(Stage.INTERNET, Health.BAD, "Websites do not open", "Pings get through, but none of ${r.sites} large websites answers.", "A firewall, a VPN or an ad blocker may be in the way. Check the phone's date and time as well: if they are wrong, no secure page opens."))
        else -> listOf(Finding(Stage.INTERNET, Health.FAIR, "Not every website answers", "${r.sitesDown.joinToString(" and ").ifEmpty { "One of them" }} cannot be reached, while the others can. So the fault is out there, or something blocks just that.", "Wait a while. It is not your connection."))
    }

    /** What happens to everybody else while somebody downloads. */
    private fun busy(r: Readings): List<Finding> {
        val idle = r.internet?.takeIf { it.received > 0 } ?: return emptyList()
        val busy = r.busyInternet?.takeIf { it.received > 0 } ?: return emptyList()
        val added = busy.median - idle.median
        if (added < 60) return emptyList()
        val near = r.busyRouter?.takeIf { it.received > 0 }?.let { it.median - (r.router?.takeIf { calm -> calm.received > 0 }?.median ?: 0.0) }
        val health = if (added >= 200) Health.BAD else Health.FAIR
        val what = "While the line is busy, answers take ${busy.median.roundToInt()} ms instead of ${idle.median.roundToInt()}. Calls and games then stutter as soon as anybody downloads."
        return listOf(
            if (r.medium == Medium.WIFI && near != null && near >= added / 2) Finding(Stage.WIFI, health, "Your Wi-Fi chokes when it is busy", "$what Most of the wait is between the phone and the router.", "Use the 5 GHz band, go nearer, or connect what downloads a lot by cable.")
            else if (r.medium == Medium.MOBILE) Finding(Stage.PROVIDER, health, "The mobile network chokes when it is busy", what, "Pause downloads during calls.")
            else Finding(Stage.ROUTER, health, "Your router chokes when the line is busy", "$what The wait builds up in the router or modem.", "Look for “SQM”, “Smart Queue” or “QoS” in the router and turn it on. Without that, pause large uploads and downloads during calls."),
        )
    }

    private fun speed(r: Readings, wifi: List<Finding>, earlier: List<Readings>): List<Finding> {
        val down = r.downBps ?: return emptyList()
        // Nobody can tell how fast the line is through a Wi-Fi that hardly gets through itself.
        if (wifi.any { it.health == Health.BAD }) return emptyList()
        val before = earlier.filter { it.network == r.network && it.medium == r.medium && it.at != r.at }.mapNotNull { it.downBps }.take(10).sorted()
        val usual = if (before.size >= 3) before[before.size / 2] else null
        val link = r.linkMbps?.takeIf { it > 0 && r.medium == Medium.WIFI }
        val text = Report.speed(down)
        // Over the air, about half of the link speed is left for data.
        if (link != null && link < 200 && down / 1e6 > link * 0.4) {
            return if (down < 60e6) listOf(Finding(Stage.WIFI, Health.FAIR, "The Wi-Fi is what limits your speed", "$text get through, about as much as this Wi-Fi connection of $link Mbps can carry. Your line may be faster.", wifi.firstOrNull { it.health != Health.GOOD }?.advice ?: "Go nearer to the router, or use its 5 GHz band.")) else emptyList()
        }
        if (usual != null && down < usual * 0.5) return listOf(Finding(Stage.PROVIDER, if (down < 5e6) Health.BAD else Health.FAIR, "Slower than usual here", "$text now, while ${Report.speed(usual)} is usual on this network.", "Somebody may be downloading, or many people are online at this hour. If it stays like this, share the report with your provider."))
        if (down < 5e6) return listOf(Finding(Stage.PROVIDER, Health.BAD, "Your line is slow", "Only $text arrive. Videos in high resolution need 5 to 25.", if (r.medium == Medium.MOBILE) "Go to a window or outdoors, or use Wi-Fi. Some plans are slowed down once their data is used up." else "Compare this with what your plan promises, and share the report with your provider if it is far below."))
        return emptyList()
    }
}
