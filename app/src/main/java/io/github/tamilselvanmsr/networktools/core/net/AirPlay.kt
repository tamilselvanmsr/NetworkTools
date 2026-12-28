package io.github.tamilselvanmsr.networktools.core.net

/** What an AirPlay receiver tells everybody about itself: Macs, Apple TVs, HomePods and many televisions. */
object AirPlay {
    data class Info(val name: String = "", /** "Mac16,12", or what another maker calls it. */ val model: String = "", val mac: String? = null, val version: String = "", val manufacturer: String = "")

    /** Null if it says nothing, as a Mac does that lets only its owner use AirPlay. */
    fun info(host: String, port: Int = 7000, timeoutMs: Int = 2000, binder: NetBinder = NetBinder.Default): Info? =
        listOf("HTTP/1.1", "RTSP/1.0").firstNotNullOfOrNull { version ->
            runCatching { HttpProbe.fetch(host, port, false, "/info", timeoutMs, binder, version = version, headers = mapOf("CSeq" to "1")) }.getOrNull()?.takeIf { it.status == 200 }?.let { parse(it.bytes) }
        }

    fun parse(bytes: ByteArray): Info? {
        val table = BinaryPlist.parse(bytes) as? Map<*, *> ?: return null
        fun text(key: String) = (table[key] as? String)?.trim()?.take(120).orEmpty()
        val mac = listOf("macAddress", "deviceID").firstNotNullOfOrNull { key -> Mac.normalize(text(key))?.takeIf(Mac::isUsable) }
        return Info(text("name"), text("model"), mac, text("sourceVersion"), text("manufacturer")).takeIf { it.name.isNotEmpty() || it.model.isNotEmpty() || it.mac != null }
    }
}

/** Apple's own codes for its devices, such as "Mac16,12". */
object AppleModels {
    enum class Family { MAC, IPHONE, IPAD, TV, SPEAKER, OTHER }

    private val code = Regex("""(iPhone|iPad|iPod|AppleTV|AudioAccessory|Watch|RealityDevice|iMacPro|iMac|MacBookPro|MacBookAir|MacBook|Macmini|MacPro|Mac)\d+,\d+""")

    /** Null unless [text] is such a code and nothing else. File servers call themselves "MacSamba" or "MacPro7,1@ECOLOR=…" to get an icon. */
    fun family(text: String): Family? = code.matchEntire(text)?.groupValues?.get(1)?.let {
        when {
            it == "iPhone" || it == "iPod" -> Family.IPHONE
            it == "iPad" -> Family.IPAD
            it == "AppleTV" -> Family.TV
            it == "AudioAccessory" -> Family.SPEAKER
            it.contains("Mac") -> Family.MAC
            else -> Family.OTHER
        }
    }

    /** From Apple's support pages. What is not here is only called by its family. */
    private val names: Map<String, String> = """
        17,7 17,9=MacBook Pro 14 (M5 Pro/Max)|17,6 17,8=MacBook Pro 16 (M5 Pro/Max)|17,2=MacBook Pro 14 (M5)|16,1 16,6 16,8=MacBook Pro 14 (2024)|16,5 16,7=MacBook Pro 16 (2024)
        15,3 15,6 15,8 15,10=MacBook Pro 14 (Nov 2023)|15,7 15,9 15,11=MacBook Pro 16 (Nov 2023)|14,5 14,9=MacBook Pro 14 (2023)|14,6 14,10=MacBook Pro 16 (2023)|14,7=MacBook Pro 13 (M2, 2022)
        17,4=MacBook Air 15 (M5)|17,3=MacBook Air 13 (M5)|16,13=MacBook Air 15 (M4, 2025)|16,12=MacBook Air 13 (M4, 2025)|15,13=MacBook Air 15 (M3, 2024)|15,12=MacBook Air 13 (M3, 2024)
        14,15=MacBook Air 15 (M2, 2023)|14,2=MacBook Air (M2, 2022)|18,3 18,4=iMac 24 (M6)|16,2 16,3=iMac 24 (2024)|15,4 15,5=iMac 24 (2023)
        17,14 17,15=Mac Studio (M5)|16,9 15,14=Mac Studio (2025)|14,13 14,14=Mac Studio (2023)|13,1 13,2=Mac Studio (2022)
    """.trim().split('|', '\n').flatMap { entry -> entry.substringBefore('=').trim().split(' ').map { "Mac$it" to entry.substringAfter('=').trim() } }.toMap() + mapOf(
        "MacBookPro18,3" to "MacBook Pro 14 (2021)", "MacBookPro18,4" to "MacBook Pro 14 (2021)", "MacBookPro18,1" to "MacBook Pro 16 (2021)", "MacBookPro18,2" to "MacBook Pro 16 (2021)", "MacBookPro17,1" to "MacBook Pro 13 (M1, 2020)",
        "MacBookAir10,1" to "MacBook Air (M1, 2020)", "iMac21,1" to "iMac 24 (M1, 2021)", "iMac21,2" to "iMac 24 (M1, 2021)",
    )

    private val families = listOf("MacBookPro" to "MacBook Pro", "MacBookAir" to "MacBook Air", "MacBook" to "MacBook", "iMac" to "iMac", "Macmini" to "Mac mini", "MacPro" to "Mac Pro", "Mac" to "Mac", "iPhone" to "iPhone", "iPad" to "iPad", "AppleTV" to "Apple TV", "AudioAccessory" to "HomePod")

    /** "MacBook Air 13 (M4, 2025)", or "Mac" for one that is not in the list. */
    fun nameOf(text: String): String? = if (family(text) == null) null else names[text] ?: typeOf(text)

    /** "MacBook Air", without the size and the year. */
    fun typeOf(text: String): String? = if (family(text) == null) null else (names[text] ?: text).let { name -> families.firstOrNull { (start, label) -> name.startsWith(start) || name.startsWith(label) }?.second }
}
