package io.github.tamilselvanmsr.networktools.core.remote

import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mdns
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A server on the local network that this app can connect to. */
data class NearbyServer(val host: String, val port: Int, val kind: RemoteKind, val protection: Protection = Protection.NONE, /** What it calls itself. */ val name: String = "", val software: String = "", val path: String = "") {
    val key: String get() = "$kind $host $port"
}

/** Looks for file servers and terminals: at the usual ports, and among those who announce themselves. */
object Discovery {
    private val ports = intArrayOf(21, 22, 23, 80, 443, 445, 990, 2022, 2121, 2222, 2323, 5005, 5006, 8022, 8080, 8443)
    val portCount: Int get() = ports.size
    private val webPorts = mapOf(80 to false, 443 to true, 5005 to false, 5006 to true, 8080 to false, 8443 to true)

    /** @param onChecked counts the ports that have been looked at. There are [portCount] on every device */
    suspend fun search(addresses: List<InetAddress>, binder: NetBinder = NetBinder.Default, onChecked: () -> Unit = {}, onFound: (NearbyServer) -> Unit) = coroutineScope {
        val seen = ConcurrentHashMap.newKeySet<String>()
        fun found(server: NearbyServer) {
            if (seen.add(server.key)) onFound(server)
        }
        launch(Dispatchers.IO) {
            val told = ConcurrentHashMap.newKeySet<String>()
            Mdns.browse(6000, binder, { isActive }) { result ->
                for (service in result.services) {
                    val (kind, protection) = kindOf(service.typeName) ?: continue
                    if (service.port <= 0 || service.isUdp || Ip.parseV4(service.address) == null || !told.add("$kind ${service.address} ${service.port}")) continue
                    found(NearbyServer(service.address, service.port, kind, protection, service.label.substringAfter('@'), path = service.txt["path"].orEmpty()))
                    // Where there are files over SSH, there is nearly always a terminal, and the other way round.
                    if (kind == RemoteKind.SSH) found(NearbyServer(service.address, service.port, RemoteKind.SFTP, name = service.label.substringAfter('@')))
                }
            }
        }
        PortScanner.multi(addresses, ports, connections = 256, timeoutMs = 1200, retries = 1, binder = binder) { result ->
            onChecked()
            if (result.state == PortState.OPEN) launch(Dispatchers.IO) { look(result.host, result.port, binder).forEach(::found) }
        }
    }

    private fun kindOf(type: String): Pair<RemoteKind, Protection>? = when (type) {
        "ssh" -> RemoteKind.SSH to Protection.NONE
        "sftp-ssh" -> RemoteKind.SFTP to Protection.NONE
        "smb" -> RemoteKind.SMB to Protection.NONE
        "ftp" -> RemoteKind.FTP to Protection.NONE
        "telnet" -> RemoteKind.TELNET to Protection.NONE
        "webdav" -> RemoteKind.WEBDAV to Protection.NONE
        "webdavs" -> RemoteKind.WEBDAV to Protection.TLS
        else -> null
    }

    /** Asks an open port what it is, instead of believing its number. */
    internal fun look(host: String, port: Int, binder: NetBinder): List<NearbyServer> {
        webPorts[port]?.let { tls ->
            val reply = runCatching { HttpProbe.fetch(host, port, tls, method = "OPTIONS", binder = binder) }.getOrNull() ?: return emptyList()
            if (reply.header("DAV") == null) return emptyList()
            return listOf(NearbyServer(host, port, RemoteKind.WEBDAV, if (tls) Protection.TLS else Protection.NONE, reply.tls?.commonName.orEmpty(), reply.header("Server").orEmpty()))
        }
        if (port == 445) return listOf(NearbyServer(host, port, RemoteKind.SMB))
        if (port == 990) return listOf(NearbyServer(host, port, RemoteKind.FTP, Protection.TLS))
        val service = ServiceDetector.detect(host, port, 2500, binder)
        val software = listOf(service?.product, service?.detail).firstOrNull { !it.isNullOrBlank() }.orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        return when {
            service?.name == "ssh" -> listOf(NearbyServer(host, port, RemoteKind.SSH, software = software), NearbyServer(host, port, RemoteKind.SFTP, software = software))
            service?.name == "ftp" -> listOf(NearbyServer(host, port, RemoteKind.FTP, software = software))
            service?.name == "telnet" || port == 23 -> listOf(NearbyServer(host, port, RemoteKind.TELNET, software = software))
            else -> emptyList()
        }
    }
}

/** An address to offer while somebody types one. */
data class AddressHint(val host: String, val port: Int?, val title: String, val detail: String, /** Has been seen to offer what is wanted. */ val fits: Boolean, val server: NearbyServer? = null)

object AddressHints {
    /** A device on the network, by address and name. */
    data class Device(val ip: String, val name: String, val isOnline: Boolean)

    /**
     * @param typed what is there already. Empty shows only what surely fits.
     * @param used addresses from before
     */
    fun of(typed: String, kind: RemoteKind, servers: List<NearbyServer>, devices: List<Device>, used: List<String>, most: Int = 6): List<AddressHint> {
        val text = typed.trim().substringAfter("://").substringAfter('@').trimStart('\\', '[').substringBefore('/').substringBefore('\\').lowercase()
        val names = devices.associate { it.ip to it.name }
        val found = servers.filter { it.kind == kind }.map { AddressHint(it.host, it.port, names[it.host].orEmpty().ifEmpty { it.name.ifEmpty { it.host } }, listOf(it.host + if (it.port == kind.port) "" else ":${it.port}", it.software).filter { part -> part.isNotEmpty() }.joinToString("  ·  "), true, it) }
        val before = used.filter { address -> found.none { it.host == address } }.map { AddressHint(it, null, names[it] ?: it, if (names[it] == null) "Used before" else "$it  ·  used before", false) }
        val others = if (text.isEmpty()) emptyList() else devices.filter { device -> found.none { it.host == device.ip } && device.ip !in used }.sortedByDescending { it.isOnline }.map { AddressHint(it.ip, null, it.name, it.ip + if (it.isOnline) "" else "  ·  offline", false) }
        fun rank(hint: AddressHint): Int = when {
            text.isEmpty() -> 0
            hint.host.startsWith(text) -> 0
            hint.title.lowercase().startsWith(text) -> 1
            hint.host.contains(text) || hint.title.lowercase().contains(text) -> 2
            else -> 9
        }
        return (found + before + others).filter { rank(it) < 9 && !(it.host == text && it.port == null) }.sortedWith(compareBy({ !it.fits }, ::rank)).take(most)
    }
}
