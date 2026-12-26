package io.github.tamilselvanmsr.networktools.core.net

import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Ties sockets to one network. Android routes through the "default" network, which is mobile data whenever
 * Wi-Fi has no internet, so LAN tools have to pin their sockets to the Wi-Fi or Ethernet link themselves.
 */
interface NetBinder {
    fun bind(socket: Socket) = Unit
    fun bind(socket: DatagramSocket) = Unit

    object Default : NetBinder
}

fun NetBinder.openTcp(host: String, port: Int, timeoutMs: Int): Socket {
    val socket = Socket()
    try {
        bind(socket)
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(host, port), timeoutMs)
        socket.soTimeout = timeoutMs
        return socket
    } catch (error: Throwable) {
        socket.closeQuietly()
        throw error
    }
}

fun NetBinder.openUdp(timeoutMs: Int = 1000): DatagramSocket = DatagramSocket().also {
    bind(it)
    it.soTimeout = timeoutMs
}

fun AutoCloseable.closeQuietly() {
    runCatching { close() }
}
