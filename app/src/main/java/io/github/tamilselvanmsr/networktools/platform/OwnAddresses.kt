package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom

/** Where this phone's own servers can be reached, and where they must not be. */
class OwnAddresses(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /** The addresses that belong to mobile data. */
    @Suppress("DEPRECATION")
    private fun mobile(): Set<InetAddress> = connectivity?.allNetworks.orEmpty().filter { connectivity?.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true }
        .flatMap { connectivity?.getLinkProperties(it)?.linkAddresses.orEmpty() }.map { it.address }.toSet()

    /** Nobody gets in over the mobile network, where the phone may have an address that the whole world can reach. */
    fun isWelcome(own: InetAddress): Boolean = own.isLoopbackAddress || own !in mobile()

    /** One IPv6 address is enough, phones have several of them. */
    fun list(): List<String> {
        val mobile = mobile()
        val all = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty().filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }.flatMap { it.inetAddresses.toList() }.filter { it !in mobile && !it.isLinkLocalAddress }
        val (short, long) = all.partition { it is Inet4Address }
        return (short + long.take(1)).map { it.hostAddress.orEmpty().substringBefore('%') }
    }
}

/** Easy to read and to type. */
fun newPassword(length: Int = 10): String = SecureRandom().let { random -> (1..length).map { "abcdefghjkmnpqrstuvwxyz23456789"[random.nextInt(31)] }.joinToString("") }
