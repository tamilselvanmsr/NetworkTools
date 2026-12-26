package io.github.tamilselvanmsr.networktools.core.capture

import io.github.tamilselvanmsr.networktools.core.net.Ip
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress

/**
 * Hosts and addresses known to be harmful, small enough for a phone: a name is kept as a 64-bit number, so a hundred
 * thousand of them take less than a megabyte.
 */
class ThreatList private constructor(private val hosts: LongArray, /** Unsigned IPv4 addresses where ranges start, in order, and where each ends. */ private val starts: LongArray, private val ends: LongArray, private val others: List<AddressBlock>) {
    val hostCount: Int get() = hosts.size
    val addressCount: Int get() = starts.size + others.size
    val size: Int get() = hostCount + addressCount

    /** Whether it lists a name or one of the domains above it. */
    operator fun contains(host: String): Boolean = Firewall.parentsOf(host.lowercase()).any { name -> name.contains('.') && hosts.binarySearch(hash(name)) >= 0 }

    operator fun contains(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size != 4) return others.any { bytes in it }
        val value = Ip.fromBytes(bytes).toLong() and 0xFFFFFFFFL
        val found = starts.binarySearch(value)
        val at = if (found >= 0) found else -found - 2
        return at >= 0 && value <= ends[at]
    }

    fun write(output: DataOutputStream) {
        output.writeInt(VERSION)
        output.writeInt(hosts.size)
        hosts.forEach(output::writeLong)
        output.writeInt(starts.size)
        for (index in starts.indices) output.writeLong((starts[index] shl 32) or ends[index])
        output.writeInt(others.size)
        others.forEach { output.writeUTF(it.toString()) }
        output.flush()
    }

    companion object {
        private const val VERSION = 1
        val Empty = ThreatList(LongArray(0), LongArray(0), LongArray(0), emptyList())

        fun read(input: DataInputStream): ThreatList {
            require(input.readInt() == VERSION) { "Made by another version" }
            val hosts = LongArray(input.readInt()) { input.readLong() }
            val ranges = LongArray(input.readInt()) { input.readLong() }
            val others = List(input.readInt()) { AddressBlock.parse(input.readUTF()) }.filterNotNull()
            return ThreatList(hosts, LongArray(ranges.size) { ranges[it] ushr 32 }, LongArray(ranges.size) { ranges[it] and 0xFFFFFFFFL }, others)
        }

        private val cidr = Regex(""""cidr":"([^"]+)"""")

        /** Reads host files, plain lists of names or addresses, ad blocker rules and Spamhaus' JSON lines. */
        fun parse(lines: Sequence<String>): ThreatList {
            var hosts = LongArray(1024)
            var count = 0
            val ranges = ArrayList<LongArray>()
            val others = ArrayList<AddressBlock>()
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line[0] in "#!;[") continue
                val first = if (line[0] == '{') cidr.find(line)?.groupValues?.get(1) ?: continue else line.substringBefore('#').substringBefore(';').trim()
                val words = first.split(' ', '\t').filter { it.isNotEmpty() }
                // "0.0.0.0 bad.example" in a host file is about the name.
                val item = (if (words.size > 1 && words[0] in listOf("0.0.0.0", "127.0.0.1", "::", "::1")) words[1] else words.firstOrNull() ?: continue).removePrefix("||").removeSuffix("^").substringAfter("://").let { if (it.count { c -> c == '/' } == 1 && AddressBlock.parse(it) != null) it else it.substringBefore('/') }
                val block = AddressBlock.parse(item)
                if (block != null) {
                    if (block.isIpv4) {
                        val start = Ip.fromBytes(block.first).toLong() and 0xFFFFFFFFL
                        val size = 1L shl (32 - block.bits)
                        ranges += longArrayOf(start, start + size - 1)
                    } else {
                        others += block
                    }
                    continue
                }
                val name = item.lowercase().removePrefix("*.").trim('.')
                if (!name.contains('.') || name.any { !it.isLetterOrDigit() && it !in ".-_" }) continue
                if (count == hosts.size) hosts = hosts.copyOf(count * 2)
                hosts[count++] = hash(name)
            }
            ranges.sortBy { it[0] }
            val merged = ArrayList<LongArray>(ranges.size)
            for (range in ranges) if (merged.isNotEmpty() && range[0] <= merged.last()[1] + 1) merged.last()[1] = maxOf(merged.last()[1], range[1]) else merged += range
            return ThreatList(hosts.copyOf(count).also { it.sort() }.distinctSorted(), LongArray(merged.size) { merged[it][0] }, LongArray(merged.size) { merged[it][1] }, others)
        }

        private fun LongArray.distinctSorted(): LongArray {
            var kept = 0
            for (index in indices) if (index == 0 || this[index] != this[index - 1]) this[kept++] = this[index]
            return copyOf(kept)
        }

        /** FNV-1a. */
        private fun hash(name: String): Long {
            var value = -0x340d631b7bdddcdbL
            for (char in name) value = (value xor char.code.toLong()) * 0x100000001b3L
            return value
        }
    }
}
