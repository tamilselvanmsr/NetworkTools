package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.commonNameOf

/**
 * Whose router it is, as far as it can be told.
 *
 * @param provider who runs the connection, such as "Airtel"
 * @param maker who built the box, such as "Nokia"
 * @param clues how the app knows, in sentences
 */
data class RouterIdentity(val provider: String = "", val maker: String = "", val clues: List<String> = emptyList())

/** Providers and makers of routers, and the many places in which a router gives them away. */
object RouterBrands {
    /** @param words how texts and host names mention it @param networks what its Wi-Fi is called when it comes from the factory, if that is not one of the words */
    private class Brand(val name: String, words: String, networks: String = "") {
        private val text = Regex("(?<![a-z])(?:$words)(?![a-z])", RegexOption.IGNORE_CASE)
        private val network = Regex("^(?:$words${if (networks.isEmpty()) "" else "|$networks"})(?:[-_ 0-9]|$)", RegexOption.IGNORE_CASE)

        fun isIn(value: String) = text.containsMatchIn(value)
        fun isNetwork(ssid: String) = network.containsMatchIn(ssid)
        fun without(value: String) = text.replace(value, " ")
    }

    private val providers = listOf(
        // India
        Brand("Airtel", "airtel|bharti|airtelbroadband"), Brand("Jio", "jio|jiofiber|jiofibre|jioairfiber|jiocentrum|jiofi|reliance jio|jiofinet"), Brand("BSNL", "bsnl|bharat sanchar|bharatfiber"), Brand("MTNL", "mtnl"),
        Brand("ACT", "act ?fibernet|actcorp|atria convergence|actbroadband", "act"), Brand("Vi", "vodafone ?idea|vi ?fiber|myvi"), Brand("Tata Play", "tata ?play|tata ?play ?fiber|tatasky|tata sky"), Brand("Hathway", "hathway"), Brand("Excitel", "excitel"),
        Brand("Asianet", "asianet"), Brand("RailWire", "railwire|railtel"), Brand("Alliance Broadband", "alliance ?broadband"), Brand("GTPL", "gtpl"), Brand("DEN", "den ?broadband|dennetworks"), Brand("YOU Broadband", "you ?broadband"), Brand("Spectra", "spectranet"),
        Brand("Kerala Vision", "kerala ?vision"), Brand("Netplus", "netplus"), Brand("Tikona", "tikona"), Brand("Meghbela", "meghbela"),
        // Europe
        Brand("Vodafone", "vodafone"), Brand("Telekom", "deutsche telekom|telekom|t-online|speedport|magenta ?wlan"), Brand("o2", "o2 ?online|telefonica germany|o2-wlan|o2 homebox"), Brand("1&1", "1&1|1und1"), Brand("BT", "british telecom[a-z]*|bthub|bt ?home ?hub|bt smart hub|bthomehub"),
        Brand("Sky", "sky uk|skyrouter|sky broadband|sky hub", "sky[a-z0-9]{5}"), Brand("Virgin Media", "virgin ?media", "vm[0-9]{6,}"), Brand("TalkTalk", "talktalk"), Brand("EE", "ee limited|ee ?hub|brightbox"), Brand("Orange", "orange(?! ?pi)|livebox"), Brand("Free", "freebox"),
        Brand("SFR", "sfr|neufbox"), Brand("Bouygues", "bouygues|bbox"), Brand("KPN", "kpn"), Brand("Ziggo", "ziggo"), Brand("Proximus", "proximus|belgacom"), Brand("Swisscom", "swisscom"), Brand("Sunrise", "sunrise communications"), Brand("A1", "a1 telekom", "a1-[0-9a-f]{6}"),
        Brand("Magenta", "magenta telekom|upc"), Brand("TIM", "telecom italia|timhub|alicegate"), Brand("Fastweb", "fastweb"), Brand("WindTre", "windtre|infostrada"), Brand("Iliad", "iliad|iliadbox"), Brand("Movistar", "movistar"), Brand("MEO", "altice portugal|meo"),
        Brand("NOS", "nos comunica[a-z]*"), Brand("Telia", "telia"), Brand("Telenor", "telenor"), Brand("Turk Telekom", "turk ?telekom|ttnet"), Brand("Superonline", "superonline"),
        // The Americas
        Brand("Xfinity", "xfinity|comcast"), Brand("AT&T", "at&t|sbcglobal|attlocal", "att"), Brand("Verizon", "verizon|fios|myfiosgateway"), Brand("Spectrum", "charter communications|spectrumsetup|myspectrumwifi"), Brand("Cox", "cox communications|coxwifi"), Brand("CenturyLink", "centurylink|lumen technologies"),
        Brand("T-Mobile", "t-?mobile"), Brand("Frontier", "frontier communications"), Brand("Optimum", "optimum online|altice ?usa"), Brand("Google Fiber", "google ?fiber"), Brand("Rogers", "rogers"), Brand("Bell", "bell canada|bell ?hub"), Brand("Telus", "telus"), Brand("Shaw", "shaw communications|shaw cable", "shaw"),
        Brand("Videotron", "videotron"), Brand("Vivo Fibra", "vivo ?fibra|telefonica brasil"), Brand("Claro", "claro"), Brand("Telmex", "telmex|infinitum"), Brand("Izzi", "izzi"), Brand("Totalplay", "totalplay"),
        // Asia, Africa and the Pacific
        Brand("Telstra", "telstra|bigpond"), Brand("Optus", "optus"), Brand("TPG", "tpg telecom|iinet"), Brand("Spark", "spark new zealand|spark nz"), Brand("Singtel", "singtel"), Brand("StarHub", "starhub"), Brand("Unifi (TM)", "telekom malaysia"), Brand("Maxis", "maxis"),
        Brand("PLDT", "pldt[a-z]*"), Brand("Globe", "globe ?at ?home|globe telecom"), Brand("Converge", "converge ict"), Brand("Telkom Indonesia", "indihome|telkom indonesia"), Brand("Viettel", "viettel"), Brand("VNPT", "vnpt"), Brand("FPT", "fpt telecom"), Brand("True", "true ?online|truemove|true_home"),
        Brand("AIS", "ais ?fibre"), Brand("SoftBank", "softbank"), Brand("NTT", "ntt|flets"), Brand("KT", "olleh|kt ?giga"), Brand("SK Broadband", "sk ?broadband"), Brand("Chunghwa Telecom", "chunghwa|hinet"), Brand("China Telecom", "china ?telecom|chinanet"), Brand("China Unicom", "china ?unicom"), Brand("China Mobile", "china ?mobile|cmcc"),
        Brand("Etisalat", "etisalat|elife"), Brand("STC", "saudi telecom|stc"), Brand("Ooredoo", "ooredoo"), Brand("Zain", "zain"), Brand("Dialog", "dialog axiata|dialog ?4g"), Brand("SLT", "sri lanka telecom|slt-?mobitel|slt ?fibre"), Brand("PTCL", "ptcl"), Brand("StormFiber", "storm ?fiber"), Brand("Grameenphone", "grameenphone"),
        Brand("WorldLink", "worldlink"), Brand("Safaricom", "safaricom"), Brand("MTN", "mtn"), Brand("Starlink", "starlink|spacex"),
    )

    private val makers = listOf(
        Brand("Nokia", "nokia|nokiawifi|alcatel-?lucent"), Brand("Zyxel", "zyxel"), Brand("Huawei", "huawei|hilink"), Brand("ZTE", "zte|zxhn|zxv10"), Brand("Mercusys", "mercusys|mwlogin"), Brand("TP-Link", "tp-?link|tplinkwifi|tplinklogin|omada"), Brand("D-Link", "d-?link|dlinkrouter"),
        Brand("Netgear", "netgear|routerlogin|orbilogin|orbi"), Brand("Asus", "asus|asustek|asusrouter"), Brand("Linksys", "linksys|linksyssmartwifi|myrouter\\.local"), Brand("Tenda", "tenda|tendawifi"), Brand("Xiaomi", "xiaomi|miwifi|redmi"), Brand("MikroTik", "mikrotik|routeros|routerboard|mikrotikls"),
        Brand("Ubiquiti", "ubiquiti|ubnt|unifi|edgeos|edgerouter|dream machine"), Brand("Sercomm", "sercomm"), Brand("Arcadyan", "arcadyan"), Brand("Askey", "askey"), Brand("Sagemcom", "sagemcom|sagem"), Brand("Technicolor", "technicolor|vantiva|thomson telecom"), Brand("Arris", "arris|commscope|surfboard"),
        Brand("AVM", "avm|fritz!?box|fritz"), Brand("Cisco", "cisco|meraki"), Brand("Juniper", "juniper"), Brand("Aruba", "aruba"), Brand("Ruckus", "ruckus"), Brand("Cambium", "cambium"), Brand("Syrotech", "syrotech"), Brand("Netlink", "netlink ict"), Brand("Genexis", "genexis"), Brand("Dasan Zhone", "dasan|dzs|zhone"),
        Brand("Skyworth", "skyworth"), Brand("T&W", "t&w electronics|twsz"), Brand("Binatone", "binatone"), Brand("iBall", "iball"), Brand("Digisol", "digisol"), Brand("Google", "google|nest wifi"), Brand("eero", "eero"), Brand("Teltonika", "teltonika"), Brand("Peplink", "peplink|pepwave"), Brand("DrayTek", "draytek|vigor"),
        Brand("Fortinet", "fortinet|fortigate"), Brand("GL.iNet", "gl\\.?inet|gl-inet|goodcloud"), Brand("Edimax", "edimax"), Brand("Totolink", "totolink"), Brand("Buffalo", "buffalo"), Brand("Humax", "humax"), Brand("Compal", "compal"), Brand("Hitron", "hitron"), Brand("Ubee", "ubee"), Brand("Actiontec", "actiontec"),
        Brand("Calix", "calix"), Brand("Adtran", "adtran"), Brand("FiberHome", "fiberhome"), Brand("V-SOL", "v-?sol"), Brand("Raisecom", "raisecom"), Brand("Alpha Networks", "alpha networks"), Brand("Wistron NeWeb", "wistron neweb"), Brand("Inseego", "inseego"), Brand("Tozed", "tozed"), Brand("Oppo", "oppo"),
        Brand("Samsung", "samsung"), Brand("Gemtek", "gemtek"), Brand("Kaon", "kaon"), Brand("Keenetic", "keenetic"), Brand("Belkin", "belkin"), Brand("NEC", "nec platforms|aterm"), Brand("Cudy", "cudy"), Brand("Vodafone", "vodafone station"), Brand("Devolo", "devolo"), Brand("Motorola", "motorola"),
    )

    /** What a router is called when nobody has given it a name. */
    private val placeholder = Regex(
        "(?:_?gateway|unit|routers?|modem|ont|onu|olt|hgu|hgw|igd|cpe|odu|idu|home|homerouter|homegateway|dsldevice|device|main|host|default|local|localhost|localdomain|lan|wlan|wan|router1|box|hub|ap|access ?point|wi-?fi|wireless|broadband|residential|internet|" +
            "adsl|vdsl|dsl|fib(?:er|re)|gpon|epon|xgs|pon|ftth|lte|4g|5g|indoor|outdoor|dual ?band|n|ac|ax|the|my|web|login|admin|setup|server|www|com|net|org|in|html|unknown|null|none|test|user|root|linux|series|model|basic|system|name|sysname|voip)",
        RegexOption.IGNORE_CASE,
    )

    /** Whether a name is only a word for the thing, or the name of its provider or maker with a number: "Unit", "Airtel-CPE-0001". */
    fun isNoName(name: String): Boolean = (providers + makers).fold(name) { left, brand -> brand.without(left) }.split(Regex("[^\\p{L}]+")).none { it.length > 1 && !placeholder.matches(it) }

    /** WPS names that come from the maker of the chip, or from nobody. */
    fun isJunk(text: String): Boolean = text.length < 2 || Regex("^(?:ralink.*|realtek.*|rtl.*|broadcom.*|mediatek.*|atheros.*|qualcomm.*|wps.*|manufacturer|model|n/?a|[0-9.: -]+|wireless ap|wap)$", RegexOption.IGNORE_CASE).matches(text) || text.none(Char::isDigit) && isNoName(text) && makerIn(text) == null

    fun providerIn(text: String): String? = providers.firstOrNull { it.isIn(text) }?.name
    fun makerIn(text: String): String? = makers.firstOrNull { it.isIn(text) }?.name

    private val corporate = Regex(""",? \(?(Communications?|Technolog(y|ies)|Electronics?|Solutions|Systems|Networks?|Networking|Mobile|Mobility|Telecom(munications?)?|International|Precision|Semiconductors?|Microelectronics|Industr(y|ies|ial)|Group|Holdings?|India|China|Shenzhen|Trading|Digital|Devices|Information|Intelligent)\b.*$""", RegexOption.IGNORE_CASE)

    /** "Xiaomi" for "Xiaomi Communications". */
    fun short(vendor: String): String = vendor.replace(corporate, "").ifEmpty { vendor }

    /** Pages of many makers use these. */
    private val commonHosts = Regex("google|gstatic|youtube|facebook|apple|microsoft|cloudflare|jquery|amazonaws", RegexOption.IGNORE_CASE)

    /** The names on the certificates of its web pages. */
    fun certificateNames(device: LanDevice): List<String> = device.ports.mapNotNull { it.service?.tls?.chain?.firstOrNull()?.subject }.map(::commonNameOf).filter { it.isNotBlank() && it != device.ip }.distinct()

    /** Goes through everything that a router says, the most reliable first. The name of the Wi-Fi comes late, since people change it. */
    fun identify(device: LanDevice): RouterIdentity {
        val services = device.ports.mapNotNull { it.service }
        val certificates = services.mapNotNull { it.tls?.chain?.firstOrNull() }
        val known = device.remembered
        val sources = listOf(
            "Its certificate names" to certificates.map { "${it.subject} ${it.names.joinToString(" ")}" },
            "The issuer of its certificate is" to certificates.map { it.issuer },
            "Its web page is titled by" to services.filter { it.name.startsWith("http") && !it.detail.startsWith("→") }.map { it.detail },
            "Its login asks in the name of" to services.map { it.realm },
            "Its web server is by" to services.filter { it.name.startsWith("http") }.map { it.product },
            "Its web page refers to hosts of" to services.flatMap { it.hosts }.filterNot { commonHosts.containsMatchIn(it) },
            "Its SSH or Telnet greeting names" to services.filter { it.name.startsWith("ssh") || it.name.startsWith("telnet") }.flatMap { listOf(it.product, it.detail, it.banner) },
            "Over UPnP it names" to device.upnp.flatMap { listOf(it.manufacturer, it.friendlyName, it.model, it.modelDescription) },
            "Over SNMP it names" to listOfNotNull(device.snmp?.description, device.snmp?.name, device.snmp?.contact),
            "Its name contains" to device.names,
            "Its Wi-Fi signal names" to listOfNotNull(device.wifi?.maker, device.wifi?.model, device.wifi?.name),
        )
        fun find(search: (String) -> String?): Pair<String, String>? = sources.firstNotNullOfOrNull { (how, texts) -> texts.firstNotNullOfOrNull { text -> search(text)?.let { it to "$how $it" } } }

        val provider = find(::providerIn)
            ?: known?.provider?.takeIf { it.isNotEmpty() }?.let { it to "An earlier scan has found out that it belongs to $it" }
            ?: providers.firstOrNull { it.isNetwork(device.ssid) }?.let { it.name to "The Wi-Fi is called “${device.ssid}”, as those of ${it.name} are at first" }
        val maker = find(::makerIn)
            ?: makers.firstOrNull { device.wifi != null && it.isNetwork(device.ssid) }?.let { it.name to "The Wi-Fi is called “${device.ssid}”, as those of ${it.name} are at first" }
            ?: known?.manufacturer?.takeIf { it.isNotEmpty() && makerIn(it) != device.vendor?.let(::makerIn) }?.let { (makerIn(it) ?: short(it)) to "An earlier scan has found out that ${makerIn(it) ?: short(it)} made it" }
            ?: device.vendor?.let { (makerIn(it) ?: short(it)) to "Its MAC address is registered to $it" }
        return RouterIdentity(provider?.first.orEmpty(), maker?.first.orEmpty(), listOfNotNull(provider?.second, maker?.second).distinct())
    }
}
