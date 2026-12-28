package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.DnsAnswer
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.DnsRecord
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.HttpReply
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.IpInfo
import io.github.tamilselvanmsr.networktools.core.net.IpInfoClient
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.net.TargetParser
import io.github.tamilselvanmsr.networktools.core.net.Tls
import io.github.tamilselvanmsr.networktools.core.net.WakeOnLan
import io.github.tamilselvanmsr.networktools.core.net.Whois
import io.github.tamilselvanmsr.networktools.core.net.commonNameOf
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RangeRow
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.date
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.millisText
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.net.InetAddress
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

// ---- DNS ----

enum class DnsServerChoice(val label: String, val address: String) {
    SYSTEM("This network's", ""),
    CLOUDFLARE("1.1.1.1", "1.1.1.1"),
    GOOGLE("8.8.8.8", "8.8.8.8"),
    QUAD9("9.9.9.9", "9.9.9.9"),
    HTTPS("Encrypted (HTTPS)", "https://cloudflare-dns.com/dns-query"),
    CUSTOM("Other", ""),
}

class DnsModel(application: Application) : ToolModel(application) {
    var name by mutableStateOf("")
    var type by mutableStateOf<DnsType?>(null)
    var server by mutableStateOf(DnsServerChoice.SYSTEM)
    var custom by mutableStateOf("")
    var answers by mutableStateOf<List<DnsAnswer>>(emptyList())
        private set
    val recents: List<String> get() = services.store.recents("host")

    override fun accept(argument: String) {
        name = argument
        run()
    }

    fun run() = begin {
        answers = emptyList()
        val subject = TargetParser.hostOf(name).trimEnd('.')
        require(subject.isNotEmpty()) { "Enter a name or an address." }
        val address = if (server == DnsServerChoice.CUSTOM) custom.trim() else server.address.ifEmpty { services.network.dnsServer() }
        require(address.isNotEmpty()) { "Enter the address of a DNS server." }
        services.store.remember("host", subject)
        val literal = Ip.isLiteral(subject)
        val question = if (literal) Ip.reverseName(InetAddress.getByName(subject)) else subject
        val types = if (literal) listOf(DnsType.PTR) else type?.let { listOf(it) } ?: listOf(DnsType.A, DnsType.AAAA, DnsType.CNAME, DnsType.MX, DnsType.NS, DnsType.TXT, DnsType.SOA, DnsType.CAA, DnsType.HTTPS)
        val results = withContext(Dispatchers.IO) {
            types.map { kind ->
                async { runCatching { if (address.startsWith("https://")) DnsClient.queryHttps(address, question, kind.code) else DnsClient.query(address, question, kind.code) } }
            }.awaitAll()
        }
        answers = results.mapNotNull { it.getOrNull() }
        if (answers.isEmpty()) results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
    }

    val records: List<DnsRecord> get() = answers.flatMap { it.message.answers }.distinctBy { Triple(it.name, it.type, it.data) }
}

@Composable
fun DnsScreen(entry: Entry, onBack: () -> Unit, model: DnsModel = viewModel()) {
    val context = LocalContext.current
    Arrive(model, entry)
    val records = model.records
    ToolScreen(
        Tool.DNS.title, onBack,
        actions = { if (records.isNotEmpty()) IconButton(onClick = { context.shareText("DNS records", records.joinToString("\n") { "${it.name}  ${it.ttl}  ${it.typeName}  ${it.data}" }) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the records") } },
    ) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(model.name, { model.name = it }, "Name or address", recents = model.recents, onGo = model::run)
                    Choices(listOf<DnsType?>(null) + DnsType.entries.filter { it != DnsType.ANY }, model.type, { model.type = it }, title = "Record type") { it?.name ?: "All" }
                    Choices(DnsServerChoice.entries, model.server, { model.server = it }, title = "Ask") { it.label }
                    if (model.server == DnsServerChoice.CUSTOM) HostField(model.custom, { model.custom = it }, "Server address, or https:// URL")
                    RunButton(model.running, "Look up", model::run, model::stop, enabled = model.name.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (model.answers.isEmpty() && !model.running && model.error == null) item { EmptyState(Icons.Rounded.Dns, "Look up any record", "Type a name for its records, or an address to find the name behind it.") }
        model.answers.firstOrNull()?.let { first ->
            item { SectionTitle(if (records.isEmpty()) "No records" else count(records.size, "record"), trailing = "${first.server} · ${first.transport} · ${millisText(model.answers.map { it.elapsedMs }.average())}") }
            if (first.message.rcode != 0) item { Notice(if (first.message.rcode == 3) "This name does not exist." else "The server answered ${first.message.rcodeName}.", Tone.WARNING) }
        }
        itemsIndexed(records, key = { index, record -> "$index-${record.type}" }) { index, record ->
            ListRow(index == 0, index == records.lastIndex) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tag(record.typeName)
                        Text(record.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${record.ttl} s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SelectionContainer { Text(record.data, style = AppTheme.mono) }
                }
            }
        }
    }
}

// ---- Whois and IP ----

class WhoisModel(application: Application) : ToolModel(application) {
    var subject by mutableStateOf("")
    var results by mutableStateOf<List<Whois.Result>>(emptyList())
        private set
    var place by mutableStateOf<IpInfo?>(null)
        private set
    val recents: List<String> get() = services.store.recents("host")

    override fun accept(argument: String) {
        subject = argument
        run()
    }

    fun run() = begin {
        results = emptyList()
        place = null
        val host = TargetParser.hostOf(subject)
        require(host.isNotEmpty()) { "Enter a domain or an address." }
        services.store.remember("host", host)
        withContext(Dispatchers.IO) {
            val lookup = async {
                val address = if (Ip.isLiteral(host)) host else runCatching { InetAddress.getByName(host).hostAddress }.getOrNull()
                if (address != null && Ip.isPublic(address)) place = runCatching { IpInfoClient.lookup(address) }.getOrNull()
            }
            // Registries know domains, not the hosts inside them.
            val domain = if (Ip.isLiteral(host) || host.count { it == '.' } < 2 || !host.startsWith("www.")) host else host.removePrefix("www.")
            Whois.lookup(domain) { results = results + it }
            lookup.await()
        }
    }
}

@Composable
fun WhoisScreen(entry: Entry, onBack: () -> Unit, model: WhoisModel = viewModel()) {
    val context = LocalContext.current
    var raw by rememberSaveable { mutableStateOf(false) }
    Arrive(model, entry)
    ToolScreen(
        Tool.WHOIS.title, onBack,
        actions = { if (model.results.isNotEmpty()) IconButton(onClick = { context.shareText("whois record", model.results.last().text) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the record") } },
    ) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(model.subject, { model.subject = it }, "Domain or IP address", recents = model.recents, onGo = model::run)
                    RunButton(model.running, "Look up", model::run, model::stop, enabled = model.subject.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        model.place?.let { place ->
            item {
                FactPanel(
                    "Address", fact("IP address", place.ip, true), fact("Location", place.place), fact("Provider", place.isp), fact("Organisation", place.organisation.takeIf { it != place.isp }), fact("Network", place.asn?.let { "AS$it" }),
                    fact("Time zone", place.timezone), fact("Coordinates", place.latitude?.let { "%.3f, %.3f".format(it, place.longitude) }, true),
                )
            }
        }
        if (model.results.isNotEmpty()) {
            item { FactPanel("Registration", *Whois.summary(model.results).map { fact(it.first, it.second) }.toTypedArray()) }
            item { Choices(listOf(false, true), raw, { raw = it }) { if (it) "Full record" else "Summary" } }
            if (raw) {
                for (result in model.results.asReversed()) item {
                    Panel {
                        Text(result.server, style = MaterialTheme.typography.titleSmall)
                        SelectionContainer { Text(result.text.take(12_000), Modifier.padding(top = 8.dp), style = AppTheme.mono.merge(MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily))) }
                    }
                }
            }
        }
    }
}

// ---- Web inspector ----

class WebModel(application: Application) : ToolModel(application) {
    var address by mutableStateOf("")
    var reply by mutableStateOf<HttpReply?>(null)
        private set
    var versions by mutableStateOf<Map<String, Boolean?>>(emptyMap())
        private set
    var elapsed by mutableStateOf<Double?>(null)
        private set
    var host by mutableStateOf("")
        private set
    val recents: List<String> get() = services.store.recents("web")

    override fun accept(argument: String) {
        address = argument
        run()
    }

    fun run() = begin {
        reply = null
        versions = emptyMap()
        val text = address.trim()
        val uri = runCatching { URI(if (text.contains("://")) text else "https://$text") }.getOrNull()
        val name = requireNotNull(uri?.host?.removeSurrounding("[", "]")) { "Enter a web address such as example.com." }
        val secure = uri!!.scheme.equals("https", ignoreCase = true)
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
        host = name
        services.store.remember("web", text)
        val local = services.network.lanTarget()?.takeIf { name in it }
        val started = System.nanoTime()
        reply = withContext(Dispatchers.IO) {
            HttpProbe.fetch(name, port, secure, uri.rawPath.ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: ""), 8000, local?.binder ?: NetBinder.Default)
        }
        elapsed = (System.nanoTime() - started) / 1e6
        if (secure) versions = withContext(Dispatchers.IO) { Tls.supportedVersions(name, port) }
    }
}

private val protections = listOf(
    "Strict-Transport-Security" to "Forces HTTPS", "Content-Security-Policy" to "Limits scripts", "X-Content-Type-Options" to "Stops type guessing", "X-Frame-Options" to "Stops framing", "Referrer-Policy" to "Hides referrers",
    "Permissions-Policy" to "Limits device access",
)

@Composable
fun WebScreen(entry: Entry, onBack: () -> Unit, model: WebModel = viewModel()) {
    Arrive(model, entry)
    ToolScreen(Tool.WEB.title, onBack) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(model.address, { model.address = it }, "Web address", recents = model.recents, onGo = model::run)
                    RunButton(model.running, "Inspect", model::run, model::stop, enabled = model.address.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        val reply = model.reply
        if (reply == null) {
            if (!model.running && model.error == null) item { EmptyState(Icons.Rounded.TravelExplore, "Look behind a web page", "Shows the response, the certificate and which TLS versions a server accepts. Works with devices on your own network too.") }
            return@ToolScreen
        }
        item { FactPanel("Response", fact("Status", "${reply.status} ${reply.reason}".trim()), fact("Title", reply.title), fact("Server", reply.header("Server")), fact("Redirects to", reply.header("Location"), true), fact("Type", reply.header("Content-Type")), fact("Time", model.elapsed?.let(::millisText))) }
        reply.tls?.let { tls ->
            item { if (tls.trustProblem == null) Notice("The certificate is valid and trusted.", Tone.GOOD) else Notice("${tls.trustProblem}.", Tone.WARNING) }
            tls.chain.firstOrNull()?.let { leaf ->
                val days = (leaf.validUntil - System.currentTimeMillis()) / 86_400_000
                item {
                    FactPanel(
                        "Certificate", fact("Issued to", commonNameOf(leaf.subject)), fact("Issued by", commonNameOf(leaf.issuer)), fact("Valid from", date(leaf.validFrom)), fact("Valid until", "${date(leaf.validUntil)} (${if (days >= 0) "$days days left" else "expired"})"),
                        fact("Names", leaf.names.take(12).joinToString("\n") + if (leaf.names.size > 12) "\nand ${leaf.names.size - 12} more" else "", true), fact("Key", leaf.keyType), fact("Signature", leaf.signature), fact("Serial", leaf.serial, true), fact("SHA-256", leaf.sha256, true),
                    )
                }
            }
            if (tls.chain.size > 1) item { FactPanel("Chain", *tls.chain.drop(1).mapIndexed { index, item -> fact("${index + 1}", commonNameOf(item.subject)) }.toTypedArray()) }
            item {
                FactPanel(
                    "Encryption", fact("In use", tls.protocol), fact("Cipher", tls.cipher, true),
                    *model.versions.map { (version, accepted) ->
                        val old = version == "TLSv1" || version == "TLSv1.1"
                        fact(version.replace("v", " "), if (accepted == null) "This phone cannot test it" else if (accepted) (if (old) "Accepted, but outdated" else "Accepted") else "Not accepted")
                    }.toTypedArray(),
                )
            }
        }
        item { FactPanel("Protection headers", *protections.map { (name, purpose) -> fact(name, if (reply.header(name) != null) "Set" else "Missing: $purpose") }.toTypedArray()) }
        item { FactPanel("All headers", *reply.headers.map { fact(it.first, it.second.take(300), true) }.toTypedArray()) }
    }
}

// ---- Subnet calculator ----

@Composable
fun SubnetScreen(onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("192.168.1.0/24") }
    var split by rememberSaveable { mutableStateOf(0) }
    val subnet = if (text.contains('/')) Subnet.parse(text) else null
    ToolScreen(Tool.SUBNET.title, onBack) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(text, { text = it }, "Address and prefix or mask", keyboard = KeyboardType.Text)
                    Choices(listOf(8, 16, 20, 22, 23, 24, 25, 26, 27, 28, 29, 30), subnet?.prefix ?: -1, { text = "${text.substringBefore('/')}/$it" }, title = "Prefix length") { "/$it" }
                }
            }
        }
        if (subnet == null) {
            item { Notice("Enter an address with a prefix or mask, such as 10.0.0.0/22 or 10.0.0.0/255.255.252.0.") }
            ranges { text = it }
            return@ToolScreen
        }
        val scope = AddressRanges.scopeOf(subnet)
        val range = AddressRanges.of(Ip.format(subnet.network))
        item {
            FactPanel(
                "Block", fact("Network", subnet.toString(), true), fact("Mask", Ip.format(subnet.mask), true), fact("Wildcard", Ip.format(subnet.wildcard), true), fact("First host", Ip.format(subnet.firstHost), true), fact("Last host", Ip.format(subnet.lastHost), true),
                fact("Broadcast", if (subnet.prefix >= 31) null else Ip.format(subnet.broadcast), true), fact("Usable hosts", "%,d".format(subnet.hostCount)), fact("Kind", scope?.label ?: "Mixed: it spans several kinds of range"), fact("Class", AddressRanges.classOf(Ip.format(subnet.network))?.name), fact("Part of", range?.takeIf { scope != null }?.let { "${it.block}, ${it.standard}" }), fact("Mask in binary", (3 downTo 0).joinToString(".") { (subnet.mask ushr it * 8 and 0xFF).toString(2).padStart(8, '0') }, true),
            )
        }
        if (scope != null) item { Notice(scope.summary, if (scope == AddressScope.CGNAT) Tone.WARNING else Tone.INFO) }
        if (subnet.prefix < 32) {
            val options = (subnet.prefix + 1..minOf(32, subnet.prefix + 8)).toList()
            val chosen = split.takeIf { it in options } ?: options.first()
            item { Choices(options, chosen, { split = it }, title = "Split into blocks of") { "/$it" } }
            val parts = subnet.split(chosen).take(256).toList()
            item { SectionTitle(count(1 shl (chosen - subnet.prefix), "block"), trailing = "%,d hosts each".format(parts.first().hostCount)) }
            itemsIndexed(parts, key = uniqueKeys(parts) { part -> part.network }) { index, part ->
                ListRow(index == 0, index == parts.lastIndex) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(part.toString(), style = AppTheme.mono)
                        Text("${Ip.format(part.firstHost)} – ${Ip.format(part.lastHost)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        ranges { text = it }
    }
}

/** Which addresses are private, shared, public or special. An IPv4 range opens in the calculator. */
private fun LazyListScope.ranges(onChoose: (String) -> Unit) {
    for ((title, list) in listOf("IPv4 ranges" to AddressRanges.v4, "IPv6 ranges" to AddressRanges.v6)) {
        item(key = title) { SectionTitle(title, trailing = if (title.startsWith("IPv4")) "All others are public" else "") }
        itemsIndexed(list, key = uniqueKeys(list) { range -> range.block }) { index, range ->
            ListRow(index == 0, index == list.lastIndex) {
                RangeRow(range, (if (range.isIpv4) Modifier.clickable(onClickLabel = "Open in the calculator") { onChoose(range.block) } else Modifier).padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
    }
}

// ---- Wake-on-LAN ----

class WakeModel(application: Application) : ToolModel(application) {
    var mac by mutableStateOf("")
    var broadcast by mutableStateOf("")
    var port by mutableStateOf(9)
    var sent by mutableStateOf("")
        private set
    val recents: List<String> get() = services.store.recents("wake")

    override fun accept(argument: String) {
        mac = argument
        sent = ""
    }

    fun send() = begin {
        sent = ""
        WakeOnLan.packet(mac)
        val lan = services.network.lanTarget() ?: throw java.io.IOException("Connect to the same network as the computer first.")
        val address = broadcast.trim().ifEmpty { Ip.format(lan.target.subnet.broadcast) }
        withContext(Dispatchers.IO) { WakeOnLan.send(mac, address, port, lan.binder) }
        services.store.remember("wake", mac)
        sent = "Sent to $address. The computer may need a minute to start."
    }
}

@Composable
fun WakeScreen(entry: Entry, onBack: () -> Unit, model: WakeModel = viewModel()) {
    Arrive(model, entry)
    ToolScreen(Tool.WAKE.title, onBack) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(model.mac, { model.mac = it }, "MAC address", recents = model.recents, keyboard = KeyboardType.Text, onGo = model::send)
                    HostField(model.broadcast, { model.broadcast = it }, "Broadcast address (found automatically)")
                    Choices(listOf(9, 7), model.port, { model.port = it }, title = "Port") { "$it" }
                    RunButton(model.running, "Send wake signal", model::send, model::stop, enabled = model.mac.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (model.sent.isNotEmpty()) item { Notice(model.sent, Tone.GOOD) }
        item { Notice("The computer has to be on the same network, usually by cable, with Wake-on-LAN enabled in its BIOS and network adapter settings. Nothing confirms that it worked, so check with a ping.") }
    }
}
