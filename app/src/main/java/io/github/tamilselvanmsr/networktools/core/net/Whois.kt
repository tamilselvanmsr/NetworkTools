package io.github.tamilselvanmsr.networktools.core.net

object Whois {
    data class Result(val server: String, val text: String)

    /** Starts at IANA and follows referrals to the registry and then the registrar. */
    fun lookup(query: String, timeoutMs: Int = 8000, onStep: (Result) -> Unit = {}): List<Result> {
        val subject = TargetParser.hostOf(query)
        val results = mutableListOf<Result>()
        val visited = mutableSetOf<String>()
        var server: String? = "whois.iana.org"
        while (server != null && visited.add(server) && results.size < 4) {
            val result = try {
                Result(server, ask(server, subject, timeoutMs))
            } catch (error: java.io.IOException) {
                if (results.isEmpty()) throw error
                break
            }
            results += result
            onStep(result)
            server = referral(result.text)
        }
        return results
    }

    private fun ask(server: String, subject: String, timeoutMs: Int): String =
        NetBinder.Default.openTcp(server, 43, timeoutMs).use { socket ->
            val request = when (server) {
                "whois.arin.net" -> "n + $subject"
                "whois.denic.de" -> "-T dn,ace $subject"
                else -> subject
            }
            socket.getOutputStream().write("$request\r\n".toByteArray())
            socket.getInputStream().bufferedReader().readText().trim()
        }

    internal fun referral(text: String): String? {
        val pattern = Regex("""^\s*(?:refer|whois|Registrar WHOIS Server|ReferralServer)\s*:\s*(\S+)""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        return pattern.find(text)?.groupValues?.get(1)?.substringAfter("://")?.substringBefore('/')?.substringBefore(':')
            ?.lowercase()?.takeIf { it.contains('.') }
    }

    /** The handful of lines people usually look for. */
    fun summary(results: List<Result>): List<Pair<String, String>> {
        val wanted = listOf(
            "Domain" to listOf("Domain Name", "domain"),
            "Registrar" to listOf("Registrar", "registrar"),
            "Organisation" to listOf("OrgName", "org-name", "Registrant Organization", "organisation", "descr"),
            "Network" to listOf("NetRange", "inetnum", "CIDR", "route"),
            "Country" to listOf("Registrant Country", "Country", "country"),
            "Created" to listOf("Creation Date", "created", "RegDate"),
            "Updated" to listOf("Updated Date", "last-modified", "Updated", "changed"),
            "Expires" to listOf("Registry Expiry Date", "Registrar Registration Expiration Date", "paid-till", "expires"),
            "Status" to listOf("Domain Status", "status"),
        )
        val lines = results.asReversed().flatMap { it.text.lines() }.mapNotNull { line ->
            val key = line.substringBefore(':', "").trim()
            val value = line.substringAfter(':', "").trim()
            if (key.isEmpty() || value.isEmpty()) null else key to value
        }
        return wanted.mapNotNull { (label, keys) ->
            keys.firstNotNullOfOrNull { key -> lines.firstOrNull { it.first.equals(key, ignoreCase = true) } }?.let { label to it.second.substringBefore(" http") }
        }
    }
}

object WakeOnLan {
    fun packet(mac: String): ByteArray {
        val hex = Mac.digits(mac) ?: throw IllegalArgumentException("Enter a MAC address such as AA:BB:CC:DD:EE:FF")
        val address = ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return ByteArray(102) { if (it < 6) 0xFF.toByte() else address[(it - 6) % 6] }
    }

    fun send(mac: String, broadcast: String, port: Int = 9, binder: NetBinder = NetBinder.Default) {
        val packet = packet(mac)
        val address = java.net.InetAddress.getByName(broadcast)
        binder.openUdp().use { socket ->
            socket.broadcast = true
            repeat(3) { socket.send(java.net.DatagramPacket(packet, packet.size, address, port)) }
        }
    }
}
