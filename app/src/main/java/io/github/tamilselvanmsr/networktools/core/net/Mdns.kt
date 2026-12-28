package io.github.tamilselvanmsr.networktools.core.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

data class MdnsService(
    val instance: String,
    val type: String,
    val host: String,
    val address: String,
    val port: Int,
    val txt: Map<String, String>,
) {
    /** "Living Room TV", without the service type and the DNS escapes. */
    val label: String get() = instance.removeSuffix(".$type").removeSuffix(".").replace("\\.", ".").replace("\\\\", "\\")

    /** "homedroid", for the type "_homedroid._tcp.local". */
    val typeName: String get() = type.substringBefore("._").removePrefix("_")

    val isUdp: Boolean get() = type.contains("._udp")
}

/** Everything is keyed by IPv4 address. [ipv6] holds the other addresses that the same host name has. */
data class MdnsResult(val services: List<MdnsService>, val hostNames: Map<String, String>, val macs: Map<String, String>, val ipv6: Map<String, Set<String>> = emptyMap())

/** Multicast DNS / DNS-SD browser (Bonjour, Avahi, Chromecast, AirPlay, printers, HomeKit, Matter...). */
object Mdns {
    private const val GROUP = "224.0.0.251"
    private const val PORT = 5353
    private const val DIRECTORY = "_services._dns-sd._udp.local"

    val commonTypes = listOf(
        "_http._tcp", "_https._tcp", "_workstation._tcp", "_device-info._tcp", "_smb._tcp", "_afpovertcp._tcp", "_nfs._tcp", "_ssh._tcp", "_sftp-ssh._tcp",
        "_rfb._tcp", "_googlecast._tcp", "_airplay._tcp", "_raop._tcp", "_companion-link._tcp", "_apple-mobdev2._tcp", "_remotepairing._tcp", "_homekit._tcp", "_hap._tcp",
        "_ipp._tcp", "_ipps._tcp", "_printer._tcp", "_pdl-datastream._tcp", "_scanner._tcp", "_uscan._tcp", "_spotify-connect._tcp", "_sonos._tcp",
        "_androidtvremote2._tcp", "_amzn-wplay._tcp", "_amzn-alexa._tcp", "_hue._tcp", "_esphomelib._tcp", "_shelly._tcp", "_miio._udp", "_mqtt._tcp",
        "_matter._tcp", "_matterc._udp", "_meshcop._udp", "_home-assistant._tcp", "_plexmediasvr._tcp", "_rtsp._tcp", "_axis-video._tcp", "_nvstream._tcp",
        "_adb-tls-connect._tcp", "_adb._tcp", "_FC9F5ED42C8A._tcp", "_homedroid._tcp", "_ewelink._tcp", "_dyson_mqtt._tcp", "_touch-able._tcp", "_daap._tcp", "_ftp._tcp", "_webdav._tcp", "_octoprint._tcp", "_sleep-proxy._udp", "_wled._tcp", "_tuya._tcp", "_viziocast._tcp", "_roku-rcp._tcp", "_philipstv_rpc._tcp",
        "_xbmc-jsonrpc._tcp", "_xbmc-jsonrpc-h._tcp", "_nanoleafapi._tcp", "_elg._tcp", "_soundtouch._tcp", "_philipstv_s_rpc._tcp",
    )

    /** Listens for [durationMs], asking again about every service type and instance it hears of. */
    fun browse(durationMs: Long, binder: NetBinder = NetBinder.Default, isActive: () -> Boolean = { true }, onUpdate: (MdnsResult) -> Unit = {}): MdnsResult {
        val state = State()
        // A socket on a random port makes this a "one-shot" querier: devices answer it directly by unicast.
        binder.openUdp(250).use { socket ->
            socket.broadcast = true
            val asked = mutableSetOf<Pair<String, Int>>()
            fun ask(questions: List<Pair<String, Int>>) {
                val fresh = questions.filter { asked.add(it) }
                for (batch in fresh.chunked(12)) send(socket, batch)
            }

            ask(listOf(DIRECTORY to DnsType.PTR.code))
            ask(commonTypes.map { "$it.local" to DnsType.PTR.code })
            val deadline = System.nanoTime() + durationMs * 1_000_000
            var repeatAt = System.nanoTime() + durationMs * 1_000_000 / 3
            val buffer = ByteArray(9000)
            while (System.nanoTime() < deadline && isActive()) {
                if (System.nanoTime() > repeatAt) {
                    // Multicast over Wi-Fi is lossy and sleeping devices miss the first question.
                    repeatAt = Long.MAX_VALUE
                    asked.clear()
                    ask(listOf(DIRECTORY to DnsType.PTR.code))
                    ask(commonTypes.map { "$it.local" to DnsType.PTR.code })
                }
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val message = runCatching { DnsCodec.parse(buffer, packet.length) }.getOrNull() ?: continue
                if (!message.isResponse) continue
                val source = packet.address.hostAddress.orEmpty()
                state.add(message, source)
                val next = mutableListOf<Pair<String, Int>>()
                for (record in message.all) {
                    when (record.type) {
                        DnsType.PTR.code ->
                            if (record.name.equals(DIRECTORY, ignoreCase = true)) {
                                next += record.target to DnsType.PTR.code
                            } else if (state.needsDetails(record.target)) {
                                next += record.target to DnsType.SRV.code
                                next += record.target to DnsType.TXT.code
                            }
                        DnsType.SRV.code -> {
                            if (!state.hasAddress(record.target)) next += record.target to DnsType.A.code
                            next += record.target to DnsType.AAAA.code
                        }
                        DnsType.A.code -> next += record.name to DnsType.AAAA.code
                    }
                }
                ask(next)
                onUpdate(state.snapshot())
            }
        }
        return state.snapshot()
    }

    private fun send(socket: DatagramSocket, questions: List<Pair<String, Int>>) {
        val request = DnsCodec.query(0, questions, recursion = false, unicastReply = true)
        runCatching { socket.send(DatagramPacket(request, request.size, InetAddress.getByName(GROUP), PORT)) }
    }

    /** Asks one device for its own ".local" name. */
    fun reverse(address: String, timeoutMs: Int = 600, binder: NetBinder = NetBinder.Default): String? = runCatching {
        val value = Ip.parseV4(address) ?: return null
        val request = DnsCodec.query(1, listOf(Ip.reverseName(value) to DnsType.PTR.code), recursion = false, unicastReply = true)
        binder.openUdp(timeoutMs).use { socket ->
            socket.send(DatagramPacket(request, request.size, InetAddress.getByName(address), PORT))
            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            DnsCodec.parse(buffer, packet.length).answers.firstOrNull { it.type == DnsType.PTR.code }?.target?.trimEnd('.')?.removeSuffix(".local")
        }
    }.getOrNull()

    internal class State {
        private data class Instance(val type: String, var source: String, var host: String = "", var port: Int = 0, var txt: Map<String, String> = emptyMap())

        private val instances = LinkedHashMap<String, Instance>()
        private val addresses = HashMap<String, MutableSet<String>>()
        private val addresses6 = HashMap<String, MutableSet<String>>()
        private val sources = HashMap<String, String>()
        private val eui = HashMap<String, String>()

        fun needsDetails(instance: String) = instances[instance.lowercase()].let { it == null || it.host.isEmpty() }

        fun hasAddress(host: String) = addresses.containsKey(host.lowercase())

        private val names = HashMap<String, String>()

        fun add(message: DnsMessage, source: String) {
            for (record in message.all) {
                val key = record.name.lowercase()
                when (record.type) {
                    DnsType.PTR.code -> if (!record.name.equals(DIRECTORY, ignoreCase = true) && !key.endsWith(".arpa") && !record.name.contains("._sub.")) {
                        names[record.target.lowercase()] = record.target
                        instances.getOrPut(record.target.lowercase()) { Instance(record.name, source) }
                    }
                    DnsType.SRV.code -> {
                        names.putIfAbsent(key, record.name)
                        val instance = instances.getOrPut(key) { Instance(record.name.substring(typeStart(record.name)), source) }
                        instance.host = record.target
                        instance.port = record.port
                        instance.source = source
                    }
                    DnsType.TXT.code -> {
                        names.putIfAbsent(key, record.name)
                        val instance = instances.getOrPut(key) { Instance(record.name.substring(typeStart(record.name)), source) }
                        instance.txt = record.txt.filter { it.isNotBlank() }.associate { it.substringBefore('=') to it.substringAfter('=', "") }
                    }
                    DnsType.A.code -> {
                        addresses.getOrPut(key) { linkedSetOf() } += record.data
                        sources[source] = record.name
                    }
                    DnsType.AAAA.code -> runCatching { InetAddress.getByName(record.data) }.getOrNull()?.let { address ->
                        addresses6.getOrPut(key) { linkedSetOf() } += address.hostAddress.orEmpty().substringBefore('%')
                        Mac.fromEui64(address.address)?.let { eui[source] = it }
                    }
                }
            }
        }

        private fun typeStart(name: String): Int = Regex("""_[^.]+\._(tcp|udp)""").find(name)?.range?.first ?: 0

        fun snapshot(): MdnsResult {
            val services = instances.map { (key, instance) ->
                val known = addresses[instance.host.lowercase()]
                val address = known?.firstOrNull { it == instance.source } ?: known?.firstOrNull() ?: instance.source
                MdnsService(names[key] ?: key, instance.type.trimEnd('.'), instance.host.trimEnd('.'), address, instance.port, instance.txt)
            }
            val hostNames = HashMap<String, String>()
            for ((host, list) in addresses) for (address in list) hostNames[address] = sources.values.firstOrNull { it.equals(host, ignoreCase = true) } ?: host
            val ipv6 = HashMap<String, Set<String>>()
            for ((host, list) in addresses) addresses6[host]?.let { others -> for (address in list) ipv6[address] = ipv6[address].orEmpty() + others }
            val macs = HashMap(eui)
            for (service in services) macFrom(service)?.let { macs[service.address] = it }
            return MdnsResult(services, hostNames.mapValues { it.value.trimEnd('.').removeSuffix(".local") }, macs, ipv6)
        }

        /** Some services publish the hardware address, which is the only source of it on newer Android versions. */
        private fun macFrom(service: MdnsService): String? {
            val candidates = buildList {
                if (service.type.startsWith("_raop.")) add(service.label.substringBefore('@'))
                if (service.type.startsWith("_airplay.")) service.txt["deviceid"]?.let { add(it) }
                if (service.type.startsWith("_workstation.")) add(service.label.substringAfter('[', "").substringBefore(']'))
                for (name in listOf("mac", "macaddress", "bssid", "hwaddr")) service.txt.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.let { add(it.value) }
            }
            return candidates.firstNotNullOfOrNull { Mac.normalize(it)?.takeIf(Mac::isUsable) }
        }
    }
}
