package io.github.tamilselvanmsr.networktools.core.control

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject

/** Remote controls to choose from. The buttons of each are read only when somebody asks for them. */
class IrLibrary private constructor(val entries: List<Entry>) {
    /** @param index stays the same for one version of the library */
    class Entry internal constructor(val index: Int, val kind: GadgetKind, val brand: String, val model: String, private val lines: List<String>) {
        val remote: IrRemote by lazy { IrRemote(brand, model, kind, lines.mapNotNull { line -> IrCode.parse(line.substringAfter('\t'))?.let { IrButton(line.substringBefore('\t'), it) } }) }
        val title: String get() = listOf(brand, model).filter { it.isNotEmpty() }.joinToString(" ")
        val count: Int get() = lines.size

        /** The button that shows best whether this is the right remote. Recorded codes are long, so this reads no more than it has to. */
        internal val probe: IrButton? by lazy {
            fun button(line: String): IrButton? = IrCode.parse(line.substringAfter('\t'))?.let { IrButton(line.substringBefore('\t'), it) }
            val named = lines.groupBy { Key.named(it.substringBefore('\t')) }
            probes.firstNotNullOfOrNull { key -> named[key]?.firstNotNullOfOrNull(::button) } ?: lines.firstNotNullOfOrNull(::button)
        }

        internal fun at(place: Int) = Entry(place, kind, brand, model, lines)
        internal val name: String get() = "$kind ${brand.lowercase()} ${model.lowercase()}"
    }

    /** Both together. What is in both comes from [other]. */
    operator fun plus(other: IrLibrary): IrLibrary {
        if (other.entries.isEmpty()) return this
        val there = other.entries.mapTo(HashSet()) { it.name }
        return IrLibrary((entries.filter { it.name !in there } + other.entries).mapIndexed { index, entry -> entry.at(index) })
    }

    /**
     * What to send to find out which remote control fits: every power button there is, the likeliest first. Many
     * remotes share one, so far fewer signals are needed than there are remotes.
     */
    fun guesses(kind: GadgetKind, brand: String? = null): List<Guess> {
        val byCode = LinkedHashMap<IrCode, Pair<IrButton, MutableList<Entry>>>()
        for (entry in entries) if (entry.kind == kind && (brand == null || entry.brand.equals(brand, ignoreCase = true))) entry.probe?.let { button -> byCode.getOrPut(button.code) { button to mutableListOf() }.second += entry }
        return byCode.values.map { (button, entries) -> Guess(button, entries.sortedByDescending { it.count }) }.sortedByDescending { it.entries.size }
    }

    /**
     * What else to try when the codes of a brand do nothing: those of the brands that the same factory makes, and then all others. A small brand
     * buys its remotes where the big ones do, so one of them often fits.
     */
    fun others(kind: GadgetKind, brand: String): List<Guess> {
        val tried = guesses(kind, brand).mapTo(HashSet()) { it.code }
        val family = families.filter { names -> names.any { it.equals(brand, ignoreCase = true) } }.flatten()
        return guesses(kind).filter { it.code !in tried }.sortedByDescending { guess -> guess.entries.any { entry -> family.any { it.equals(entry.brand, ignoreCase = true) } } }
    }

    /** @param button what the signal should do @param entries the remotes that have it, the most complete first */
    data class Guess(val button: IrButton, val entries: List<Entry>) {
        val code: IrCode get() = button.code
    }

    companion object {
        val Empty = IrLibrary(emptyList())
        /** Brands that share a factory or a kind of box. The first line is made in India by one company. */
        private val families = listOf(
            listOf("Westinghouse", "White Westinghouse", "Kodak", "Thomson", "Blaupunkt", "Reconnect", "VEON"),
            listOf("Airtel", "Tata Play", "d2h", "Videocon", "Dish TV", "Sun Direct", "Jio"),
            listOf("Videocon", "Sansui", "Akai", "Onida", "BPL"),
        )
        private val probes = listOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF, Key.COOL, Key.MUTE, Key.PLAY_PAUSE, Key.VOLUME_UP, Key.OK)
        fun load(input: InputStream): IrLibrary = parse(GZIPInputStream(input).bufferedReader().use { it.readText() })

        /** Reads the list that comes with the app: a line "=kind|brand|model" for each remote, and the buttons below it. */
        fun parse(text: String): IrLibrary = IrLibrary(
            sections(text.lineSequence()).mapNotNull { (head, lines) ->
                val (kind, brand, model) = head.split('|')
                GadgetKind.entries.firstOrNull { it.name == kind }?.let { Entry(0, it, brand, model, lines) }
            }.mapIndexed { index, entry -> entry.at(index) }.toList(),
        )

        /** The remotes of the collection, in its order. */
        internal fun of(files: List<IrCollection.Item>): IrLibrary = IrLibrary(files.filter { it.lines.isNotEmpty() }.mapNotNull { file -> IrOnline.entry(file.path)?.let { Entry(0, it.kind, it.brand, it.model, file.lines) } }.mapIndexed { index, entry -> entry.at(index) })

        /** What stands below each line with "=" in front. */
        internal fun sections(lines: Sequence<String>): Sequence<Pair<String, List<String>>> = sequence {
            var head: String? = null
            var below = mutableListOf<String>()
            for (line in lines) if (line.startsWith("=")) {
                head?.let { yield(it to below) }
                head = line.drop(1)
                below = mutableListOf()
            } else if (line.isNotEmpty()) below += line
            head?.let { yield(it to below) }
        }
    }
}

/** The big collection on the web that owners of the Flipper Zero have put together, and still add to. The app looks there only when asked to. */
object IrOnline {
    const val HOME = "https://github.com/Lucaslhm/Flipper-IRDB"

    /** Everything at once. */
    const val ARCHIVE = "https://codeload.github.com/Lucaslhm/Flipper-IRDB/zip/refs/heads/main"

    /** The names of all files with a mark that changes along with their content. */
    const val INDEX = "https://api.github.com/repos/Lucaslhm/Flipper-IRDB/git/trees/main?recursive=1"

    data class Entry(val path: String, val kind: GadgetKind, val brand: String, val model: String) {
        val title: String get() = "$brand $model"
    }

    fun url(path: String): String = "https://raw.githubusercontent.com/Lucaslhm/Flipper-IRDB/main/" + path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private val kinds = mapOf(
        "ACs" to GadgetKind.AIR, "Air_Purifiers" to GadgetKind.CLIMATE, "Audio_and_Video_Receivers" to GadgetKind.SPEAKER, "Bidet" to GadgetKind.OTHER, "Blu-Ray" to GadgetKind.PLAYER, "CCTV" to GadgetKind.CAMERA, "CD_Players" to GadgetKind.PLAYER, "Cable_Boxes" to GadgetKind.BOX, "Cameras" to GadgetKind.CAMERA,
        "Computers" to GadgetKind.COMPUTER, "Consoles" to GadgetKind.BOX, "DVB-T" to GadgetKind.BOX, "DVD_Players" to GadgetKind.PLAYER, "Digital_Signs" to GadgetKind.TV, "Fans" to GadgetKind.FAN, "Fireplaces" to GadgetKind.CLIMATE, "Head_Units" to GadgetKind.SPEAKER, "Heaters" to GadgetKind.CLIMATE,
        "Humidifiers" to GadgetKind.CLIMATE, "LED_Lighting" to GadgetKind.LIGHT, "Laserdisc" to GadgetKind.PLAYER, "MiniDisc" to GadgetKind.PLAYER, "Monitors" to GadgetKind.TV, "Multimedia" to GadgetKind.BOX, "Projectors" to GadgetKind.PROJECTOR, "SoundBars" to GadgetKind.SPEAKER, "Speakers" to GadgetKind.SPEAKER,
        "Streaming_Devices" to GadgetKind.BOX, "TV_Tuner" to GadgetKind.BOX, "TVs" to GadgetKind.TV, "Touchscreen_Displays" to GadgetKind.TV, "VCR" to GadgetKind.PLAYER, "Vacuum_Cleaners" to GadgetKind.VACUUM, "Videoconferencing" to GadgetKind.CAMERA, "Whiteboards" to GadgetKind.TV,
    )

    /** Folders with a line in front hold what programs have converted from elsewhere, tens of thousands of codes that nobody has tried. */
    fun isRemote(path: String): Boolean = path.endsWith(".ir") && '/' in path && !path.startsWith("_")

    /** @param json the list of all files, as GitHub gives it out @return the mark of each remote by its place */
    fun parseIndex(json: String): Map<String, String> {
        val files = JSONObject(json).getJSONArray("tree")
        return (0..<files.length()).map(files::getJSONObject).filter { isRemote(it.optString("path")) }.associate { it.getString("path") to it.optString("sha") }
    }

    /** "TVs/Samsung/Samsung_BN59.ir". */
    fun entry(path: String): Entry? {
        val folders = path.split('/')
        if (!isRemote(path)) return null
        fun plain(text: String) = text.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        val file = plain(folders.last().removeSuffix(".ir"))
        val brand = if (folders.size > 2) plain(folders[1]) else file.substringBefore(' ')
        val model = if (file.length > brand.length && file.startsWith(brand, ignoreCase = true)) file.drop(brand.length).trimStart(' ', '-') else file
        return Entry(path, kinds[folders[0]] ?: GadgetKind.OTHER, brand, model)
    }
}

/**
 * A copy of the collection that stays on the phone, so that all of it works without the internet.
 *
 * @param version what GitHub calls the state of its list at the last look, or ""
 */
class IrCollection(files: List<Item>, val version: String = "") {
    /** @param mark tells whether the file on the web is still the same @param lines one for each button, none if the app cannot read them */
    class Item(val path: String, val mark: String, val lines: List<String>)

    val files: List<Item> = files.sortedBy { it.path.lowercase() }
    val library: IrLibrary by lazy { IrLibrary.of(this.files) }

    /** What to fetch to be like the list on the web, and what is not there any more. */
    class Changes(val added: List<String>, val changed: List<String>, val gone: List<String>) {
        val wanted: List<String> get() = added + changed
    }

    /** @param index from [IrOnline.parseIndex] */
    fun changes(index: Map<String, String>): Changes {
        val here = files.associate { it.path to it.mark }
        return Changes(index.keys.filter { it !in here }, index.filter { (path, mark) -> here[path]?.let { it != mark } == true }.keys.toList(), here.keys.filter { it !in index })
    }

    fun updated(changes: Changes, fresh: List<Item>, version: String): IrCollection {
        val out = (changes.gone + fresh.map { it.path }).toSet()
        return IrCollection(files.filter { it.path !in out } + fresh, version)
    }

    fun write(out: OutputStream) = GZIPOutputStream(out).bufferedWriter().use { writer ->
        writer.write("$version\n")
        for (file in files) {
            writer.write("=${file.mark} ${file.path}\n")
            for (line in file.lines) writer.write("$line\n")
        }
    }

    companion object {
        private const val LARGEST = 4 * 1024 * 1024
        private const val MOST = 20_000

        fun read(input: InputStream): IrCollection = GZIPInputStream(input).bufferedReader().use { reader ->
            val version = reader.readLine().orEmpty()
            IrCollection(IrLibrary.sections(reader.lineSequence()).map { (head, lines) -> Item(head.substringAfter(' '), head.substringBefore(' '), lines) }.toList(), version)
        }

        /** @param bytes a file of the collection as it is */
        fun item(path: String, bytes: ByteArray): Item {
            val digest = MessageDigest.getInstance("SHA-1")
            // The way git marks a file, so that it can be compared with the list later.
            digest.update("blob ${bytes.size}\u0000".toByteArray())
            val buttons = IrFile.parse(bytes.decodeToString())
            return Item(path, digest.digest(bytes).joinToString("") { "%02x".format(it) }, buttons.map { "${it.name.replace('\t', ' ').ifBlank { "Button" }.let { name -> if (name.startsWith("=")) " $name" else name }}\t${it.code.write()}" })
        }

        /** Reads the archive with everything, and stops as soon as the rest is of no use. */
        fun unpack(archive: InputStream): IrCollection {
            val files = mutableListOf<Item>()
            val zip = ZipInputStream(archive)
            while (true) {
                val path = (zip.nextEntry ?: break).name.substringAfter('/')
                // The folders come in the order of their names, and those with a line in front after all others.
                if (path.startsWith("_") && files.isNotEmpty()) break
                if (!IrOnline.isRemote(path) || '\n' in path) continue
                val bytes = zip.readBytes(LARGEST) ?: continue
                files += item(path, bytes)
                if (files.size > MOST) break
            }
            if (files.isEmpty()) throw IOException("The collection does not look the way the app knows it")
            return IrCollection(files)
        }

        /** Null if there are more than [most]. */
        private fun InputStream.readBytes(most: Int): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = read(buffer)
                if (count < 0) return out.toByteArray()
                out.write(buffer, 0, count)
                if (out.size() > most) return null
            }
        }
    }
}

/** Tells how much has come so far. */
class CountingStream(input: InputStream, private val onCount: (Long) -> Unit) : FilterInputStream(input) {
    private var count = 0L

    private fun note(more: Int): Int {
        if (more > 0) {
            count += more
            onCount(count)
        }
        return more
    }

    override fun read(): Int = super.read().also { if (it >= 0) note(1) }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = note(super.read(buffer, offset, length))
}
