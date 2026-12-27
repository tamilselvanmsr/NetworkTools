package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import org.json.JSONArray
import org.json.JSONObject

/** A device as last seen on one network. */
data class KnownDevice(
    val ip: String,
    val mac: String?,
    val vendor: String?,
    val ipv6: List<String>,
    val isGateway: Boolean,
    val details: Remembered,
    val firstSeen: Long,
    val lastSeen: Long,
) {
    fun toDevice(): LanDevice = DeviceClassifier.classify(LanDevice(ip, mac, vendor, isGateway = isGateway, ipv6 = ipv6, remembered = details))
}

/**
 * Remembers who has been on a network, and when. A device is recognised by its MAC address, or by its IP address
 * where Android keeps the MAC address to itself.
 */
class DeviceBook(devices: List<KnownDevice> = emptyList()) {
    /** Never the same address and MAC address twice. */
    val devices: List<KnownDevice> = devices.distinctBy { it.ip to it.mac }

    fun find(ip: String, mac: String?): KnownDevice? = find(devices, ip, mac)

    /** Behind a Wi-Fi extender many devices share one MAC address, so the one with the same IP address comes first. */
    private fun find(among: List<KnownDevice>, ip: String, mac: String?): KnownDevice? =
        among.firstOrNull { it.ip == ip && it.mac == mac } ?: among.firstOrNull { mac != null && it.mac == mac } ?: among.firstOrNull { it.ip == ip && (it.mac == null || mac == null) }

    /** @param checked the ports a scan has looked at, empty for a mere sign of life */
    fun record(present: List<LanDevice>, now: Long, checked: Set<Int> = emptySet()): DeviceBook {
        if (present.isEmpty()) return this
        val here = present.distinctBy { it.ip }
        val left = devices.toMutableList()
        // Those that are where they were keep their entries. Only then may somebody who has moved claim one of the others.
        val same = here.associateWith { device -> left.firstOrNull { it.ip == device.ip && it.mac == device.mac }?.also { left -= it } }
        val updated = here.map { device ->
            val before = same[device] ?: find(left, device.ip, device.mac)?.also { left -= it }
            KnownDevice(
                device.ip, device.mac ?: before?.mac, device.vendor ?: before?.vendor, (device.ipv6 + before?.ipv6.orEmpty()).distinct().sortedBy { it.startsWith("fe80") }.take(8),
                device.isGateway, device.remember(checked), before?.firstSeen ?: now, now,
            )
        }
        // An address now used by someone else says nothing about where its former owner went, so that entry stays. One without a MAC address,
        // however, was known by nothing but this address.
        val addresses = updated.mapTo(HashSet()) { it.ip }
        left.removeAll { it.mac == null && it.ip in addresses }
        return DeviceBook((updated + left).sortedByDescending { it.lastSeen }.take(MAX_DEVICES))
    }

    fun without(ip: String, mac: String?): DeviceBook = find(ip, mac)?.let { DeviceBook(devices - it) } ?: this

    fun toJson(): String {
        val array = JSONArray()
        for (device in devices) {
            val details = device.details
            array.put(
                JSONObject().put("ip", device.ip).putOpt("mac", device.mac).putOpt("vendor", device.vendor).put("ipv6", JSONArray(device.ipv6)).put("gateway", device.isGateway)
                    .put("first", device.firstSeen).put("last", device.lastSeen).put("name", details.name).put("aliases", JSONArray(details.aliases)).put("maker", details.manufacturer)
                    .put("model", details.model).put("kind", details.kind.name).put("os", details.os)
                    .put(
                        "services",
                        JSONArray(details.services.map { JSONObject().put("port", it.port).put("udp", it.protocol == Protocol.UDP).put("name", it.name).put("title", it.title).put("software", it.software) }),
                    ),
            )
        }
        return array.toString()
    }

    companion object {
        private const val MAX_DEVICES = 400

        fun parse(text: String): DeviceBook = runCatching {
            val array = JSONArray(text)
            DeviceBook((0 until array.length()).map { array.getJSONObject(it) }.map { json ->
                fun strings(key: String) = json.optJSONArray(key)?.let { list -> (0 until list.length()).map { list.getString(it) } }.orEmpty()
                val services = json.optJSONArray("services")?.let { list -> (0 until list.length()).map { list.getJSONObject(it) } }.orEmpty().map {
                    DeviceService(it.getInt("port"), if (it.optBoolean("udp")) Protocol.UDP else Protocol.TCP, it.optString("name"), it.optString("title"), it.optString("software"))
                }
                KnownDevice(
                    json.getString("ip"), json.optString("mac").ifEmpty { null }, json.optString("vendor").ifEmpty { null }, strings("ipv6"), json.optBoolean("gateway"),
                    Remembered(
                        json.optString("name"), strings("aliases"), json.optString("maker"), json.optString("model"), DeviceKind.entries.firstOrNull { it.name == json.optString("kind") } ?: DeviceKind.UNKNOWN, json.optString("os"), services,
                    ),
                    json.getLong("first"), json.getLong("last"),
                )
            })
        }.getOrDefault(DeviceBook())
    }
}
