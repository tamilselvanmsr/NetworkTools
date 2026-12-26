package io.github.tamilselvanmsr.networktools.core.capture

import io.github.tamilselvanmsr.networktools.core.net.Ip
import java.net.InetAddress

/** A block of addresses such as 10.0.0.0/8. A single address is a block of one. */
class AddressBlock private constructor(private val start: ByteArray, private val prefix: Int) {
    operator fun contains(address: ByteArray): Boolean {
        if (address.size != start.size) return false
        val whole = prefix / 8
        for (index in 0 until whole) if (address[index] != start[index]) return false
        val rest = prefix % 8
        return rest == 0 || (address[whole].toInt() xor start[whole].toInt()) and 0xFF ushr (8 - rest) == 0
    }

    val isIpv4: Boolean get() = start.size == 4
    val first: ByteArray get() = start

    /** How many of the leading bits are fixed. */
    val bits: Int get() = prefix

    override fun toString(): String = InetAddress.getByAddress(start).hostAddress.orEmpty() + if (prefix == start.size * 8) "" else "/$prefix"

    companion object {
        fun parse(text: String): AddressBlock? {
            val address = text.substringBefore('/').trim()
            if (!Ip.isLiteral(address) || address.contains('%')) return null
            val bytes = runCatching { InetAddress.getByName(address).address }.getOrNull() ?: return null
            val prefix = if (text.contains('/')) text.substringAfter('/').trim().toIntOrNull() ?: return null else bytes.size * 8
            return if (prefix in 0..bytes.size * 8) AddressBlock(bytes, prefix) else null
        }
    }
}

enum class RuleKind(val label: String, val example: String) {
    APP("App", ""),
    HOST("Host", "example.com"),
    ADDRESS("Address", "203.0.113.7 or 203.0.113.0/24"),
    PORT("Port", "25 or 6881-6889"),
}

/** Something that may not connect. Apps can be held back on one kind of network only. */
data class Rule(val kind: RuleKind, val value: String, val onWifi: Boolean = true, val onMobile: Boolean = true) {
    val reason: String
        get() = when (kind) {
            RuleKind.APP -> "The firewall blocks this app" + if (onWifi && onMobile) "" else if (onWifi) " on Wi-Fi" else " on mobile data"
            RuleKind.HOST -> "The firewall blocks $value"
            RuleKind.ADDRESS -> "The firewall blocks the address $value"
            RuleKind.PORT -> "The firewall blocks port $value"
        }

    fun toLine(): String = "${kind.name}|$value|${if (onWifi) 1 else 0}|${if (onMobile) 1 else 0}"

    companion object {
        /** Tidies up what somebody typed. Null if it makes no sense for this [kind]. */
        fun of(kind: RuleKind, text: String): Rule? {
            val clean = text.trim().lowercase()
            return when (kind) {
                RuleKind.APP -> text.trim().takeIf { it.isNotEmpty() }
                RuleKind.HOST -> clean.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("*.").trim('.').takeIf { host -> host.contains('.') && AddressBlock.parse(host) == null && host.all { it.isLetterOrDigit() || it in ".-_" } }
                RuleKind.ADDRESS -> AddressBlock.parse(clean)?.toString()
                RuleKind.PORT -> rangeOf(clean)?.let { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" }
            }?.let { Rule(kind, it) }
        }

        fun parse(line: String): Rule? {
            val parts = line.split('|')
            if (parts.size != 4) return null
            return Rule(RuleKind.entries.firstOrNull { it.name == parts[0] } ?: return null, parts[1], parts[2] == "1", parts[3] == "1")
        }

        internal fun rangeOf(text: String): IntRange? {
            val from = text.substringBefore('-').trim().toIntOrNull() ?: return null
            val to = if (text.contains('-')) text.substringAfter('-').trim().toIntOrNull() ?: return null else from
            return if (from in 1..65535 && to in from..65535) from..to else null
        }
    }
}

/** The rules in a form that answers quickly. */
class Firewall(rules: List<Rule>) {
    private val apps = rules.filter { it.kind == RuleKind.APP }.associateBy { it.value }
    private val hosts = rules.filter { it.kind == RuleKind.HOST }.associateBy { it.value }
    private val blocks = rules.filter { it.kind == RuleKind.ADDRESS }.mapNotNull { rule -> AddressBlock.parse(rule.value)?.let { it to rule } }
    private val ports = rules.filter { it.kind == RuleKind.PORT }.mapNotNull { rule -> Rule.rangeOf(rule.value)?.let { it to rule } }

    /** The rule that forbids a connection. */
    fun match(flow: Flow, onMobile: Boolean): Rule? {
        fun Rule.applies() = if (onMobile) this.onMobile else onWifi
        flow.app?.let { app -> apps[app.packageName]?.takeIf { it.applies() }?.let { return it } }
        if (hosts.isNotEmpty()) for (name in parentsOf(flow.host)) hosts[name]?.takeIf { it.applies() }?.let { return it }
        if (blocks.isNotEmpty()) flow.remote.address.let { address -> blocks.firstOrNull { address in it.first && it.second.applies() }?.let { return it.second } }
        return if (flow.hasPorts) ports.firstOrNull { flow.remotePort in it.first && it.second.applies() }?.second else null
    }

    companion object {
        /** "a.b.c" itself, "b.c" and "c". */
        fun parentsOf(host: String): Sequence<String> = if (host.isEmpty()) emptySequence() else generateSequence(host) { name -> name.substringAfter('.', "").takeIf { it.isNotEmpty() } }

        /** Endings that whole countries share, as in "bbc.co.uk". */
        private val shared = setOf("co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "gen", "firm", "nic", "res", "mil", "ltd", "plc", "me")

        /** The part of a name that somebody has registered: "example.com" for "www.example.com". Empty if [host] is not longer than that. */
        fun domainOf(host: String): String {
            val parts = host.split('.')
            val size = if (parts.size > 2 && parts.last().length == 2 && parts[parts.size - 2] in shared) 3 else 2
            return if (parts.size > size) parts.takeLast(size).joinToString(".") else ""
        }
    }
}
