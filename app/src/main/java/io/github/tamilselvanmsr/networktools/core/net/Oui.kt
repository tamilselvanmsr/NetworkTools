package io.github.tamilselvanmsr.networktools.core.net

import java.io.InputStream
import java.util.zip.GZIPInputStream

/** MAC address prefix to manufacturer, from the IEEE registries packed by tools/build_oui.py. */
class OuiDatabase private constructor(private val vendors: Map<String, String>) {
    val size: Int get() = vendors.size

    fun lookup(mac: String): String? {
        val hex = Mac.digits(mac) ?: return null
        return vendors[hex.substring(0, 9)] ?: vendors[hex.substring(0, 7)] ?: vendors[hex.substring(0, 6)]
    }

    companion object {
        fun load(input: InputStream): OuiDatabase {
            val map = HashMap<String, String>(80_000)
            GZIPInputStream(input, 32_768).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val tab = line.indexOf('\t')
                    if (tab > 0) map[line.substring(0, tab)] = line.substring(tab + 1)
                }
            }
            return OuiDatabase(map)
        }

        val Empty = OuiDatabase(emptyMap())
    }
}

object Mac {
    /** The twelve hex digits in upper case, or null if [text] is not a MAC address. */
    fun digits(text: String): String? {
        val hex = text.filter { it.isLetterOrDigit() }.uppercase()
        return hex.takeIf { it.length == 12 && it.all { char -> char in '0'..'9' || char in 'A'..'F' } }
    }

    fun format(bytes: ByteArray, offset: Int = 0): String = (0 until 6).joinToString(":") { "%02X".format(bytes[offset + it]) }

    fun normalize(text: String): String? = digits(text)?.chunked(2)?.joinToString(":")

    fun isUsable(mac: String): Boolean {
        val hex = digits(mac) ?: return false
        return hex != "000000000000" && hex != "FFFFFFFFFFFF" && hex != "020000000000"
    }

    /** Phones and laptops make up a private address per network; those have the "locally administered" bit set. */
    fun isRandomized(mac: String): Boolean = digits(mac)?.let { it.substring(0, 2).toInt(16) and 0x02 != 0 } ?: false

    /** The MAC embedded in an EUI-64 IPv6 address, if there is one. */
    fun fromEui64(address: ByteArray): String? {
        if (address.size != 16 || address[11] != 0xFF.toByte() || address[12] != 0xFE.toByte()) return null
        return format(byteArrayOf((address[8].toInt() xor 0x02).toByte(), address[9], address[10], address[13], address[14], address[15]))
    }
}
