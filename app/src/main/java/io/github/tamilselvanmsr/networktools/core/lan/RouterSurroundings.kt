package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.Mac
import kotlin.math.abs

/** What the Wi-Fi in use tells about the box that it comes from. The last three are from the beacon, where it has them. */
data class WifiPoint(val ssid: String = "", val bssid: String = "", val vendor: String = "", val name: String = "", val maker: String = "", val model: String = "")

/** How sure it is that something gets its power over the network cable. */
enum class CablePower(val label: String) {
    NONE(""),
    LIKELY("Probably powered over the network cable (PoE)"),
    CERTAIN("Powered over the network cable (PoE)"),
}

/** Something that hangs on the router. [ip] is empty for a box without an address of its own. */
data class Attachment(val what: What, val name: String, val detail: String = "", val ip: String = "", val mac: String = "", val power: CablePower = CablePower.NONE) {
    enum class What(val label: String) { WIFI("Wi-Fi point"), ACCESS_POINT("Access point"), PORT("Switch port") }
}

/** Finds out whether the Wi-Fi comes from the router itself or from another box, and what else is connected to the router. */
object RouterSurroundings {
    /** How near two hardware addresses are to each other. */
    enum class Kinship { UNKNOWN, STRANGERS, SAME_MAKER, SAME_BLOCK, NEIGHBOURS }

    private const val CLOSE = 16
    private const val LOCAL = 0x02L shl 40

    /**
     * Boxes number their connections one after the other, and mark further Wi-Fi networks in the first byte.
     *
     * @param vendor who the first address is registered to
     */
    fun kinship(mac: String?, vendor: String?, bssid: String, bssidVendor: String?): Kinship {
        val one = mac?.let(Mac::digits)?.toLong(16) ?: return Kinship.UNKNOWN
        val other = Mac.digits(bssid)?.toLong(16) ?: return Kinship.UNKNOWN
        if (!Mac.isUsable(mac) || !Mac.isUsable(bssid)) return Kinship.UNKNOWN
        fun middle(value: Long) = value shr 24 and 0xFFFF
        fun last(value: Long) = value and 0xFFFFFF
        return when {
            middle(one) == middle(other) && abs(last(one) - last(other)) < CLOSE -> Kinship.NEIGHBOURS
            one and LOCAL.inv() shr 24 == other and LOCAL.inv() shr 24 -> Kinship.SAME_BLOCK
            vendor.isNullOrEmpty() || bssidVendor.isNullOrEmpty() -> Kinship.UNKNOWN
            brand(vendor) == brand(bssidVendor) -> Kinship.SAME_MAKER
            else -> Kinship.STRANGERS
        }
    }

    private fun brand(vendor: String) = (RouterBrands.makerIn(vendor) ?: RouterBrands.short(vendor)).lowercase()

    /** The address under which a maker is registered, even if the box has marked it as one of its own making. */
    fun registered(bssid: String): String? = Mac.digits(bssid)?.let { "%012X".format(it.toLong(16) and LOCAL.inv()) }?.chunked(2)?.joinToString(":")

    /** Tells the router and the box of the Wi-Fi what they are to each other. Leaves everybody else as they are. */
    fun arrange(devices: List<LanDevice>, wifi: WifiPoint?): List<LanDevice> {
        val gateway = devices.firstOrNull { it.isGateway }
        // Many boxes only carry the name of their chip there, or a row of digits.
        fun useful(text: String) = text.takeUnless(RouterBrands::isJunk).orEmpty()
        val point = wifi?.takeIf { it.bssid.isNotEmpty() }?.let { it.copy(name = useful(it.name), maker = useful(it.maker), model = useful(it.model)) }
        val others = devices.filter { !it.isGateway && !it.isSelf }
        fun kin(device: LanDevice) = if (point == null) Kinship.UNKNOWN else kinship(device.mac, device.vendor, point.bssid, point.vendor)
        val own = gateway?.let(::kin) ?: Kinship.UNKNOWN
        val box = when {
            point == null || own == Kinship.NEIGHBOURS -> null
            else -> others.firstOrNull { kin(it) == Kinship.NEIGHBOURS }
                // One of the same block is only taken for the box if nothing makes it something else.
                ?: others.filter { own < Kinship.SAME_MAKER && kin(it) == Kinship.SAME_BLOCK }.singleOrNull()?.takeIf { it.kind in setOf(DeviceKind.UNKNOWN, DeviceKind.ACCESS_POINT, DeviceKind.ROUTER) }
        }
        val isOneBox = box == null && own >= Kinship.SAME_MAKER
        val arranged = devices.map { device ->
            val holdsWifi = if (device.isGateway) isOneBox else device === box
            val after = device.copy(wifi = point.takeIf { holdsWifi }, ssid = if (device.isGateway) wifi?.ssid.orEmpty() else "")
            if (after == device) device else DeviceClassifier.classify(after)
        }
        val router = arranged.firstOrNull { it.isGateway } ?: return arranged
        val isApart = box != null || own == Kinship.STRANGERS
        val attached = attachments(arranged, router, point.takeIf { isApart }, isKnown = isApart || isOneBox)
        return arranged.map { if (it.isGateway) it.copy(attached = attached) else it }
    }

    private fun attachments(devices: List<LanDevice>, router: LanDevice, point: WifiPoint?, /** Whether it is clear where the Wi-Fi comes from. */ isKnown: Boolean): List<Attachment> {
        val box = devices.firstOrNull { !it.isGateway && it.wifi != null }
        val earlier = router.remembered?.attached.orEmpty()
        val wifi = point?.let {
            val maker = listOf(box?.router?.maker.orEmpty(), RouterBrands.makerIn(it.maker).orEmpty(), RouterBrands.makerIn(it.vendor) ?: RouterBrands.short(it.vendor)).firstOrNull(String::isNotEmpty).orEmpty()
            val routerMaker = router.router.maker
            val areTwoMakers = maker.isNotEmpty() && routerMaker.isNotEmpty() && maker != routerMaker
            val power = when {
                box?.ubiquiti?.needsPoe == true -> CablePower.LIKELY
                // Airtel's wireless connection has one box outside and one inside, by different makers, and a single cable between them.
                router.router.provider == "Airtel" && areTwoMakers -> CablePower.LIKELY
                else -> CablePower.NONE
            }
            val name = box?.name ?: listOf(maker.takeUnless { word -> it.model.contains(word, ignoreCase = true) }.orEmpty(), it.model.ifEmpty { "Wi-Fi point" }).filter(String::isNotEmpty).joinToString(" ")
            val why = if (areTwoMakers) "The Wi-Fi comes from this box by $maker, while the router is by $routerMaker." else "The Wi-Fi comes from this box, not from the router itself."
            Attachment(Attachment.What.WIFI, name, why + if (power == CablePower.LIKELY && box?.ubiquiti == null) " With Airtel AirFiber, one cable carries the data and the power between the box outside and the one inside." else "", box?.ip.orEmpty(), it.bssid, power)
        }
        val points = devices.filter { it.ubiquiti?.isAccessPoint == true && !it.isGateway && it !== box }.map { device ->
            Attachment(Attachment.What.ACCESS_POINT, device.name, "Answers as a Ubiquiti ${device.ubiquiti?.model.orEmpty()}".trim(), device.ip, device.mac.orEmpty(), if (device.ubiquiti?.needsPoe == true) CablePower.LIKELY else CablePower.NONE)
        }
        val ports = devices.flatMap { device ->
            device.powered.map { port ->
                Attachment(Attachment.What.PORT, "Port ${port.number} of ${device.name}", "The switch says that this port delivers power." + if (port.neighbour.isEmpty()) "" else " On it may be ${port.neighbour}; switches do not always number their lists alike.", power = CablePower.CERTAIN)
            }
        }
        // A quick look asks nobody about these two, and one of them may miss a greeting. So what the last scan has found stands.
        fun orEarlier(found: List<Attachment>, what: Attachment.What) = found + if (router.isScanned) emptyList() else earlier.filter { old -> old.what == what && (listOfNotNull(wifi) + found).none { it.name == old.name || it.mac.isNotEmpty() && it.mac == old.mac || it.ip.isNotEmpty() && it.ip == old.ip } }
        return listOfNotNull(wifi) + (if (isKnown) emptyList() else earlier.filter { it.what == Attachment.What.WIFI }) + orEarlier(points, Attachment.What.ACCESS_POINT) + orEarlier(ports, Attachment.What.PORT)
    }
}
