package io.github.tamilselvanmsr.networktools.core.control

import org.json.JSONArray
import org.json.JSONObject

/** A Bluetooth device that has been around at some time. The times are in milliseconds since 1970. */
data class SeenDevice(val address: String, val name: String, val maker: String, val kind: GadgetKind, val isClassic: Boolean, val signal: Int?, val first: Long, val last: Long) {
    val title: String get() = name.ifEmpty { if (maker.isEmpty()) "Without a name" else "$maker device" }

    /** The device as it was, for a list with those that are here. */
    fun toBeacon(): Beacon = Beacon(address, name, maker, kind, null, canConnect = false, obeys = false, isClassic = isClassic)
}

/**
 * Remembers the Bluetooth devices that have been around, so that newcomers stand out and absent ones stay listed. Only those with a name
 * get in: the others change their address every few minutes, and nobody could tell them apart.
 */
class SeenBook(val devices: List<SeenDevice> = emptyList()) {
    fun find(address: String): SeenDevice? = devices.firstOrNull { it.address == address }

    /** @return the book with everybody who is here now, and those among them who have never been seen before */
    fun record(present: Collection<Beacon>, now: Long): Pair<SeenBook, List<Beacon>> {
        val here = present.filter { it.name.isNotEmpty() && it.isHere }.distinctBy { it.address }
        if (here.isEmpty()) return this to emptyList()
        val left = devices.toMutableList()
        val same = here.associateWith { beacon -> left.firstOrNull { it.address == beacon.address || it.address == beacon.twin }?.also { left -= it } }
        val fresh = mutableListOf<Beacon>()
        val updated = here.map { beacon ->
            // Somebody of that name who is not at the old address any more has given itself another one.
            val before = same[beacon] ?: left.firstOrNull { it.name == beacon.name }?.also { left -= it }
            if (before == null) fresh += beacon
            SeenDevice(beacon.address, beacon.name, beacon.maker.ifEmpty { before?.maker.orEmpty() }, if (beacon.kind == GadgetKind.OTHER) before?.kind ?: beacon.kind else beacon.kind, beacon.isClassic || before?.isClassic == true, beacon.signal ?: before?.signal, before?.first ?: now, now)
        }
        return SeenBook((updated + left).sortedByDescending { it.last }.take(MOST)) to fresh
    }

    fun without(address: String): SeenBook = SeenBook(devices.filterNot { it.address == address })

    fun toJson(): String = JSONArray(
        devices.map { device ->
            JSONObject().put("a", device.address).put("n", device.name).put("m", device.maker).put("k", device.kind.name).put("c", device.isClassic).putOpt("s", device.signal).put("f", device.first).put("l", device.last)
        },
    ).toString()

    companion object {
        private const val MOST = 200

        fun parse(text: String): SeenBook = runCatching {
            val array = JSONArray(text)
            SeenBook(
                (0..<array.length()).mapNotNull(array::optJSONObject).map { json ->
                    SeenDevice(json.getString("a"), json.optString("n"), json.optString("m"), GadgetKind.entries.firstOrNull { it.name == json.optString("k") } ?: GadgetKind.OTHER, json.optBoolean("c"), if (json.has("s")) json.getInt("s") else null, json.getLong("f"), json.getLong("l"))
                },
            )
        }.getOrDefault(SeenBook())
    }
}
