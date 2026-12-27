package io.github.tamilselvanmsr.networktools.core.control

import java.io.InputStream
import java.net.URLEncoder
import java.util.zip.GZIPInputStream
import org.json.JSONObject

/** Remote controls to choose from. The buttons of each are read only when somebody asks for them. */
class IrLibrary(text: String) {
    /** @param index stays the same for one version of the app */
    class Entry internal constructor(val index: Int, val kind: GadgetKind, val brand: String, val model: String, private val lines: List<String>) {
        val remote: IrRemote by lazy { IrRemote(brand, model, kind, lines.mapNotNull { line -> IrCode.parse(line.substringAfter('\t'))?.let { IrButton(line.substringBefore('\t'), it) } }) }
        val title: String get() = listOf(brand, model).filter { it.isNotEmpty() }.joinToString(" ")
        val count: Int get() = lines.size
    }

    val entries: List<Entry>

    init {
        val found = mutableListOf<Entry>()
        var head: List<String>? = null
        var lines = mutableListOf<String>()
        fun finish() {
            val (kind, brand, model) = head ?: return
            GadgetKind.entries.firstOrNull { it.name == kind }?.let { found += Entry(found.size, it, brand, model, lines) }
            lines = mutableListOf()
        }
        for (line in text.lineSequence()) if (line.startsWith("=")) {
            finish()
            head = line.drop(1).split('|')
        } else if (line.isNotEmpty()) lines += line
        finish()
        entries = found
    }

    /**
     * What to send to find out which remote control fits: every power button there is, the likeliest first. Many
     * remotes share one, so far fewer signals are needed than there are remotes.
     */
    fun guesses(kind: GadgetKind, brand: String? = null): List<Guess> {
        val fitting = entries.filter { it.kind == kind && (brand == null || it.brand.equals(brand, ignoreCase = true)) }
        val byCode = LinkedHashMap<IrCode, MutableList<Entry>>()
        for (entry in fitting) {
            val (key, code) = probes.firstNotNullOfOrNull { key -> entry.remote[key]?.let { key to it } } ?: continue
            byCode.getOrPut(code) { mutableListOf() } += entry
            tested[code] = key
        }
        return byCode.map { (code, entries) -> Guess(code, tested.getValue(code), entries.sortedByDescending { it.count }) }.sortedByDescending { it.entries.size }
    }

    private val tested = HashMap<IrCode, Key>()

    /** @param key what the signal should do @param entries the remotes that have it, the most complete first */
    data class Guess(val code: IrCode, val key: Key, val entries: List<Entry>)

    companion object {
        val Empty = IrLibrary("")
        private val probes = listOf(Key.POWER, Key.POWER_ON, Key.MUTE, Key.PLAY_PAUSE, Key.VOLUME_UP, Key.OK)
        fun load(input: InputStream): IrLibrary = IrLibrary(GZIPInputStream(input).bufferedReader().use { it.readText() })
    }
}

/** The big collection on the web that owners of the Flipper Zero have put together. The app looks there only when asked to. */
object IrOnline {
    const val HOME = "https://github.com/Lucaslhm/Flipper-IRDB"
    const val INDEX = "https://api.github.com/repos/Lucaslhm/Flipper-IRDB/git/trees/main?recursive=1"

    data class Entry(val path: String, val kind: GadgetKind, val brand: String, val model: String) {
        val title: String get() = "$brand $model"
        val url: String get() = "https://raw.githubusercontent.com/Lucaslhm/Flipper-IRDB/main/" + path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    }

    private val kinds = mapOf(
        "ACs" to GadgetKind.AIR, "Air_Purifiers" to GadgetKind.CLIMATE, "Audio_and_Video_Receivers" to GadgetKind.SPEAKER, "Bidet" to GadgetKind.OTHER, "Blu-Ray" to GadgetKind.PLAYER, "CCTV" to GadgetKind.CAMERA, "CD_Players" to GadgetKind.PLAYER, "Cable_Boxes" to GadgetKind.BOX, "Cameras" to GadgetKind.CAMERA,
        "Computers" to GadgetKind.COMPUTER, "Consoles" to GadgetKind.BOX, "DVB-T" to GadgetKind.BOX, "DVD_Players" to GadgetKind.PLAYER, "Digital_Signs" to GadgetKind.TV, "Fans" to GadgetKind.FAN, "Fireplaces" to GadgetKind.CLIMATE, "Head_Units" to GadgetKind.SPEAKER, "Heaters" to GadgetKind.CLIMATE,
        "Humidifiers" to GadgetKind.CLIMATE, "LED_Lighting" to GadgetKind.LIGHT, "Laserdisc" to GadgetKind.PLAYER, "MiniDisc" to GadgetKind.PLAYER, "Monitors" to GadgetKind.TV, "Multimedia" to GadgetKind.BOX, "Projectors" to GadgetKind.PROJECTOR, "SoundBars" to GadgetKind.SPEAKER, "Speakers" to GadgetKind.SPEAKER,
        "Streaming_Devices" to GadgetKind.BOX, "TV_Tuner" to GadgetKind.BOX, "TVs" to GadgetKind.TV, "Touchscreen_Displays" to GadgetKind.TV, "VCR" to GadgetKind.PLAYER, "Vacuum_Cleaners" to GadgetKind.VACUUM, "Videoconferencing" to GadgetKind.CAMERA, "Whiteboards" to GadgetKind.TV,
    )

    /** @param json the list of all files, as GitHub gives it out */
    fun parseIndex(json: String): List<Entry> {
        val files = JSONObject(json).getJSONArray("tree")
        return (0..<files.length()).mapNotNull { entry(files.getJSONObject(it).optString("path")) }.sortedWith(compareBy({ it.kind }, { it.brand.lowercase() }, { it.model.lowercase() }))
    }

    /** "TVs/Samsung/Samsung_BN59.ir". */
    fun entry(path: String): Entry? {
        val folders = path.split('/')
        if (!path.endsWith(".ir") || folders.size < 2 || folders[0].startsWith("_")) return null
        fun plain(text: String) = text.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        val file = plain(folders.last().removeSuffix(".ir"))
        val brand = if (folders.size > 2) plain(folders[1]) else file.substringBefore(' ')
        val model = if (file.length > brand.length && file.startsWith(brand, ignoreCase = true)) file.drop(brand.length).trimStart(' ', '-') else file
        return Entry(path, kinds[folders[0]] ?: GadgetKind.OTHER, brand, model)
    }
}
