package io.github.tamilselvanmsr.networktools.core.scan

/** A link that another app on the phone can open. */
data class ServiceLink(val uri: String, val action: String, /** What to look for in an app store when nothing opens it. */ val appKind: String)

/** What a service is for. Services of one family share a colour. */
enum class ServiceFamily(val label: String) {
    SECURE_WEB("Secure web"),
    WEB("Web"),
    SHELL("Command line"),
    FILES("Files"),
    SCREEN("Remote screen"),
    MEDIA("Media"),
    HOME("Smart home"),
    PRINT("Printing"),
    DATA("Databases"),
    MAIL("Mail and calls"),
    NETWORK("Network"),
    OTHER("Other"),
    ;

    companion object {
        private val known: Map<String, ServiceFamily> = listOf(
            SECURE_WEB to "https https-alt tls",
            WEB to "http http-alt http-dev http-proxy http-upnp http2 http-rpc squid quic cockpit webmin proxmox cpanel cpanels whm whms glassfish",
            SHELL to "ssh ssh-alt telnet telnet-alt telnets adb adb-tls-connect adb-tls-pairing shell login exec klogin kshell",
            FILES to "ftp ftp-alt ftp-data ftps tftp sftp-ssh smb netbios-ssn afp afpovertcp nfs rsync iscsi syncthing daap bittorrent transmission deluge",
            SCREEN to "rdp rdp-udp vnc vnc-1 vnc-2 vnc-http rfb teamviewer radmin x11 x11-1 pcanywhere apple-remote gamestream steam-link",
            MEDIA to "rtsp rtsp-alt rtp googlecast googlezone googlerpc chromecast chromecast-tls airplay raop spotify-connect sonos roku dlna plex plexmediasvr plex-dlna jellyfin androidtvremote2 androidtv-remote androidtv-pair samsung-tv samsung-tv-api samsung-tv-tls samsung-dmr amzn-wplay onvif-alt dvr-xmeye dahua-dvr hikvision",
            HOME to "mqtt mqtts matter matterc matterd meshcop trel homekit hap hue home-assistant esphome esphome-api esphomelib wled tuya kasa-smart yeelight miio coap ewelink shelly homedroid",
            PRINT to "ipp ipps printer pdl-datastream jetdirect scanner uscan uscans",
            DATA to "mysql postgresql mssql mssql-monitor mssql-browser oracle redis mongodb mongodb-http memcached elasticsearch elastic-node cassandra couchdb influxdb neo4j kafka amqp amqps rabbitmq etcd etcd-peer zookeeper",
            MAIL to "smtp smtps submission imap imaps pop3 pop3s sip sips xmpp xmpps xmpp-server irc ircs stun",
            NETWORK to "dns dns-tls mdns llmnr dhcp-server dhcp-client snmp snmp-trap ntp upnp upnp-dynamic upnp-events ssdp wsd ws-discovery netbios-ns netbios-dgm tr-069 radius ldap ldaps kerberos openvpn wireguard isakmp ipsec-nat pptp l2tp syslog traceroute ping mikrotik-winbox mikrotik-api ubiquiti",
        ).flatMap { (family, names) -> names.split(' ').map { it to family } }.toMap()

        fun of(name: String): ServiceFamily = known[name] ?: OTHER
    }
}

/** Names that people recognise for services that are known by a code. */
object ServiceNames {
    private val names = mapOf(
        "http" to "Web page", "https" to "Secure web page", "http-alt" to "Web page", "https-alt" to "Secure web page", "http2" to "HTTP/2 service", "ssh" to "SSH", "sftp-ssh" to "SFTP", "ftp" to "FTP", "telnet" to "Telnet", "dns" to "DNS",
        "smb" to "File sharing (SMB)", "netbios-ssn" to "File sharing (NetBIOS)", "afpovertcp" to "File sharing (AFP)", "nfs" to "File sharing (NFS)", "msrpc" to "Windows RPC", "rdp" to "Remote Desktop", "vnc" to "Screen sharing (VNC)", "rfb" to "Screen sharing (VNC)",
        "rtsp" to "Video stream (RTSP)", "ipp" to "Printing (IPP)", "ipps" to "Secure printing (IPP)", "printer" to "Printing (LPD)", "pdl-datastream" to "Raw printing", "jetdirect" to "Raw printing", "scanner" to "Scanner", "uscan" to "Scanner", "uscans" to "Scanner",
        "googlecast" to "Google Cast", "chromecast" to "Google Cast", "chromecast-tls" to "Google Cast", "airplay" to "AirPlay", "raop" to "AirPlay audio", "companion-link" to "Apple Companion", "apple-mobdev2" to "Apple Wi-Fi sync", "homekit" to "HomeKit", "hap" to "HomeKit",
        "androidtvremote2" to "Android TV remote", "androidtv-remote" to "Android TV remote", "androidtv-pair" to "Android TV pairing", "spotify-connect" to "Spotify Connect", "sonos" to "Sonos", "roku" to "Roku", "FC9F5ED42C8A" to "Quick Share", "adb" to "Android debugging",
        "adb-tls-connect" to "Wireless debugging", "adb-tls-pairing" to "Wireless debugging pairing", "matter" to "Matter", "matterc" to "Matter setup", "meshcop" to "Thread border router", "mqtt" to "MQTT", "mqtts" to "MQTT (secure)", "home-assistant" to "Home Assistant",
        "esphomelib" to "ESPHome", "esphome-api" to "ESPHome", "hue" to "Philips Hue", "wled" to "WLED", "tuya" to "Tuya", "upnp" to "UPnP", "upnp-dynamic" to "UPnP", "upnp-events" to "UPnP events", "wsd" to "Windows device discovery", "sip" to "SIP phone", "workstation" to "Workstation",
        "device-info" to "Device info", "plex" to "Plex", "plexmediasvr" to "Plex", "iphone-sync" to "iPhone sync", "delivery-opt" to "Windows update sharing", "tr-069" to "Provider remote management", "iperf3" to "iPerf3 server", "amzn-wplay" to "Fire TV", "homedroid" to "Homedroid",
        "quic" to "QUIC (HTTP/3)", "tls" to "Encrypted (TLS)", "dns-tls" to "Encrypted DNS", "mdns" to "Device discovery (mDNS)", "ssdp" to "Device discovery (SSDP)", "ntp" to "Time (NTP)", "ping" to "Ping", "stun" to "Call setup (STUN)", "google-fcm" to "Google push messages",
        "imap" to "Mail (IMAP)", "imaps" to "Mail (IMAP)", "pop3" to "Mail (POP3)", "pop3s" to "Mail (POP3)", "smtp" to "Mail (SMTP)", "smtps" to "Mail (SMTP)", "submission" to "Mail (SMTP)", "wireguard" to "WireGuard", "openvpn" to "OpenVPN", "bittorrent" to "BitTorrent",
    )

    /** Names of protocols are often short codes, so an unknown one is shown as it is. */
    fun of(name: String): String = names[name] ?: name.ifEmpty { "Unknown service" }

    private val shorts: Map<String, String> = (
        "http,http-alt,http-dev,http-proxy,http-upnp,http2,http-rpc=HTTP|https,https-alt=HTTPS|ssh,ssh-alt=SSH|sftp-ssh=SFTP|telnet,telnet-alt,telnets=Telnet|ftp,ftp-alt,ftp-data=FTP|adb,adb-tls-connect,adb-tls-pairing=ADB|" +
            "netbios-ssn,netbios-ns,netbios-dgm=NetBIOS|afp,afpovertcp=AFP|msrpc,msrpc-dynamic,rpcbind,rpc=RPC|rdp,rdp-udp=RDP|vnc,vnc-1,vnc-2,vnc-http,rfb=VNC|rtsp,rtsp-alt=RTSP|googlecast,googlezone,googlerpc,chromecast,chromecast-tls=Cast|" +
            "airplay,raop=AirPlay|spotify-connect=Spotify|plex,plexmediasvr,plex-dlna=Plex|androidtvremote2,androidtv-remote,androidtv-pair=Android TV|samsung-tv,samsung-tv-api,samsung-tv-tls,samsung-dmr=Samsung TV|amzn-wplay=Fire TV|ipp,ipps=IPP|printer=LPD|" +
            "pdl-datastream,jetdirect=Print|scanner,uscan,uscans=Scan|FC9F5ED42C8A=Quick Share|matter,matterc,matterd=Matter|meshcop,trel=Thread|mqtt,mqtts=MQTT|home-assistant=Home Assistant|esphome,esphome-api,esphomelib=ESPHome|hue=Hue|homekit,hap=HomeKit|" +
            "kasa-smart=Kasa|upnp,upnp-dynamic,upnp-events=UPnP|wsd,ws-discovery=WSD|dns-tls=DNS (TLS)|mdns=mDNS|iphone-sync,apple-mobdev2=iPhone sync|companion-link=Companion|delivery-opt=Windows update|tr-069=TR-069|iperf3=iPerf3|smtp,smtps,submission=SMTP|" +
            "imap,imaps=IMAP|pop3,pop3s=POP3|sip,sips=SIP|mysql=MySQL|postgresql=PostgreSQL|mssql,mssql-monitor,mssql-browser=SQL Server|redis=Redis|mongodb,mongodb-http=MongoDB|dhcp-server,dhcp-client=DHCP|quic=QUIC|ping=Ping|tuya=Tuya|roku=Roku|sonos=Sonos|" +
            "workstation=Workstation|device-info=Device info|mikrotik-winbox,mikrotik-api,mikrotik-api-tls=MikroTik|google-fcm=Google push|openvpn=OpenVPN|wireguard=WireGuard"
        ).split('|').flatMap { entry -> entry.substringBefore('=').split(',').map { it to entry.substringAfter('=') } }.toMap()

    /** As short as it gets, for labels: "HTTPS", "SMB", "Cast". */
    fun short(name: String): String = shorts[name] ?: if (name.length <= 5) name.uppercase() else name.replaceFirstChar(Char::uppercase)

    /** The short name, with the port where it is not the usual one: "HTTP 8801". */
    fun labelOf(name: String, port: Int, protocol: Protocol): String {
        if (name.isEmpty()) return "Port $port"
        val isUsual = PortCatalog.nameOf(port, protocol) == name && !name.startsWith("http-") && !name.endsWith("-alt")
        // The names of the other families say enough.
        return if (isUsual || ServiceFamily.of(name) > ServiceFamily.SCREEN) short(name) else "${short(name)} $port"
    }
}

object ServiceLinks {
    /** Ports that hold a web page on nearly every device, for when nobody has looked at what answers. */
    private val webPorts = setOf(80, 81, 82, 83, 84, 85, 88, 591, 880, 888, 3000, 3001, 5000, 5601, 6052, 7070, 7474, 7777, 7878, 8000, 8010, 8080, 8081, 8082, 8083, 8088, 8090, 8096, 8112, 8123, 8161, 8181, 8384, 8888, 8989, 9000, 9080, 9090, 9091, 9117, 10000, 32400)
    private val secureWebPorts = setOf(443, 4343, 4433, 4443, 5001, 7443, 8006, 8443, 8834, 9443)

    /**
     * @param name the service as detected, or as the port's number suggests
     * @param detected whether somebody has really talked to it
     */
    fun of(host: String, port: Int, name: String, protocol: Protocol = Protocol.TCP, detected: Boolean = false): ServiceLink? {
        if (protocol == Protocol.UDP) return if (name == "sip") ServiceLink("sip:$host:$port", "Call", "SIP phone") else null
        val at = if (host.contains(':')) "[$host]" else host
        fun address(standard: Int) = if (port == standard) at else "$at:$port"
        val kind = name.lowercase()
        return when {
            kind == "https" || !detected && port in secureWebPorts -> ServiceLink("https://${address(443)}/", "Open web page", "web browser")
            kind == "http" || !detected && port in webPorts -> ServiceLink("http://${address(80)}/", "Open web page", "web browser")
            kind.startsWith("ssh") || kind == "sftp-ssh" -> ServiceLink("ssh://${address(22)}", "Open in SSH app", "SSH client")
            kind.startsWith("telnet") && kind != "telnets" -> ServiceLink("telnet://${address(23)}", "Open in Telnet app", "Telnet client")
            kind == "ftp" || kind == "ftp-alt" -> ServiceLink("ftp://${address(21)}/", "Browse files", "FTP client")
            kind == "smb" || kind == "netbios-ssn" -> ServiceLink("smb://$at/", "Browse shared files", "SMB file manager")
            kind.startsWith("rtsp") -> ServiceLink("rtsp://${address(554)}/", "Play stream", "RTSP video player")
            kind.startsWith("vnc") || kind == "rfb" -> ServiceLink("vnc://$at:$port", "Control screen", "VNC viewer")
            kind == "rdp" -> ServiceLink("rdp://full%20address=s:$at:$port", "Open remote desktop", "Remote Desktop")
            kind == "sip" -> ServiceLink("sip:$at:$port", "Call", "SIP phone")
            else -> null
        }
    }
}
