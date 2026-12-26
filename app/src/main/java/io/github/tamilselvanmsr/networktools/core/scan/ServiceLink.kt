package io.github.tamilselvanmsr.networktools.core.scan

/** A link that another app on the phone can open. */
data class ServiceLink(val uri: String, val action: String, /** What to look for in an app store when nothing opens it. */ val appKind: String)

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
    )

    /** Names of protocols are often short codes, so an unknown one is shown as it is. */
    fun of(name: String): String = names[name] ?: name.ifEmpty { "Unknown service" }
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
