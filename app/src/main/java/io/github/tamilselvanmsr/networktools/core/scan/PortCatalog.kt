package io.github.tamilselvanmsr.networktools.core.scan

object PortCatalog {
    private val tcp: Map<Int, String> = parse(
        """
        7 echo|9 discard|13 daytime|17 qotd|19 chargen|20 ftp-data|21 ftp|22 ssh|23 telnet|25 smtp|37 time|43 whois|49 tacacs|53 dns|70 gopher|79 finger|80 http
        81 http-alt|82 http-alt|83 http-alt|84 http-alt|85 http-alt|88 kerberos|106 pop3pw|110 pop3|111 rpcbind|113 ident|119 nntp|123 ntp|135 msrpc|137 netbios-ns
        139 netbios-ssn|143 imap|161 snmp|179 bgp|194 irc|199 smux|264 bgmp|311 osx-server|389 ldap|427 slp|443 https|444 snpp|445 smb|464 kpasswd|465 smtps
        500 isakmp|502 modbus|512 exec|513 login|514 shell|515 printer|543 klogin|544 kshell|548 afp|554 rtsp|587 submission|593 http-rpc|623 ipmi|631 ipp|636 ldaps
        646 ldp|853 dns-tls|873 rsync|880 http-alt|888 http-alt|902 vmware-auth|990 ftps|992 telnets|993 imaps|995 pop3s|1022 ssh-alt|1025 msrpc|1026 msrpc|1027 msrpc
        1028 msrpc|1029 msrpc|1080 socks|1099 rmi|1110 nfsd-status|1194 openvpn|1400 sonos|1433 mssql|1434 mssql-monitor|1521 oracle|1701 l2tp|1720 h323|1723 pptp
        1755 wms|1812 radius|1883 mqtt|1900 upnp|2000 cisco-sccp|2001 dc|2022 ssh-alt|2049 nfs|2082 cpanel|2083 cpanels|2086 whm|2087 whms|2121 ftp-alt|2179 hyper-v
        2181 zookeeper|2222 ssh-alt|2323 telnet-alt|2375 docker|2376 docker-tls|2379 etcd|2380 etcd-peer|2483 oracle|2601 zebra|2717 pn-requester|2869 upnp-events
        3000 http-dev|3001 http-dev|3074 xbox-live|3128 squid|3260 iscsi|3268 ldap-gc|3283 apple-remote|3306 mysql|3389 rdp|3478 stun|3480 vera|3483 slimproto
        3493 nut-ups|3632 distcc|3689 daap|3690 svn|3702 ws-discovery|3986 mapper|4000 remoteanything|4022 ssh-alt|4040 spark-ui|4070 spotify-connect|4145 socks4|4190 sieve
        4343 http-alt|4369 epmd|4433 https-alt|4443 https-alt|4444 krb524|4500 ipsec-nat|4567 http-alt|4786 smart-install|4840 opc-ua|4848 glassfish|4899 radmin
        5000 http-upnp|5001 iperf-synology|5005 avtransport|5009 airport-admin|5038 asterisk|5050 mmcc|5051 ida-agent|5060 sip|5061 sips|5101 admdog|5190 aol|5201 iperf3
        5222 xmpp|5223 xmpps|5228 google-fcm|5269 xmpp-server|5280 xmpp-http|5353 mdns|5357 wsd|5432 postgresql|5555 adb|5601 kibana|5631 pcanywhere|5666 nrpe|5671 amqps
        5672 amqp|5683 coap|5800 vnc-http|5900 vnc|5901 vnc-1|5902 vnc-2|5938 teamviewer|5984 couchdb|5985 winrm|5986 winrms|6000 x11|6001 x11-1|6052 esphome|6053 esphome-api
        6379 redis|6443 kubernetes|6466 androidtv-remote|6467 androidtv-pair|6646 mcafee|6666 irc|6667 irc|6668 tuya|6697 ircs|6881 bittorrent|7000 airplay|7001 weblogic
        7070 realserver|7100 font-service|7443 https-alt|7474 neo4j|7547 tr-069|7676 samsung-tv|7680 delivery-opt|7777 http-alt|7878 radarr|8000 http-alt|8001 samsung-tv-api
        8002 samsung-tv-tls|8006 proxmox|8008 chromecast|8009 chromecast-tls|8010 http-alt|8060 roku|8080 http-proxy|8081 http-alt|8082 http-alt|8083 http-alt|8086 influxdb
        8088 http-alt|8089 splunk|8090 http-alt|8096 jellyfin|8112 deluge|8123 home-assistant|8140 puppet|8161 activemq|8181 http-alt|8200 dlna|8291 mikrotik-winbox
        8333 bitcoin|8384 syncthing|8443 https-alt|8500 consul|8554 rtsp-alt|8728 mikrotik-api|8729 mikrotik-api-tls|8834 nessus|8883 mqtts|8888 http-alt|8899 onvif-alt
        8989 sonarr|9000 http-alt|9001 tor-orport|9042 cassandra|9080 http-alt|9090 cockpit|9091 transmission|9092 kafka|9093 alertmanager|9100 jetdirect|9117 jackett
        9150 tor-socks|9197 samsung-dmr|9200 elasticsearch|9300 elastic-node|9418 git|9443 https-alt|9999 kasa-smart|10000 webmin|10001 ubiquiti|10250 kubelet|11211 memcached
        11434 ollama|15672 rabbitmq|16992 intel-amt|16993 intel-amt-tls|18789 http-alt|20000 dnp3|22000 syncthing|25565 minecraft|27015 steam|27017 mongodb|27036 steam-link
        28017 mongodb-http|32400 plex|32469 plex-dlna|32768 rpc|34567 dvr-xmeye|37777 dahua-dvr|44818 ethernet-ip|47808 bacnet|47984 gamestream|47989 gamestream|48010 gamestream
        49152 upnp-dynamic|49153 upnp-dynamic|49154 msrpc-dynamic|49155 msrpc-dynamic|49156 msrpc-dynamic|49157 msrpc-dynamic|50000 sap|50070 hadoop|51820 wireguard
        55443 yeelight|62078 iphone-sync|64738 mumble
        """,
    )

    private val udp: Map<Int, String> = parse(
        """
        7 echo|17 qotd|19 chargen|53 dns|67 dhcp-server|68 dhcp-client|69 tftp|88 kerberos|111 rpcbind|123 ntp|137 netbios-ns|138 netbios-dgm|161 snmp|162 snmp-trap|177 xdmcp
        389 cldap|427 slp|443 quic|500 isakmp|514 syslog|520 rip|623 ipmi|1194 openvpn|1434 mssql-browser|1645 radius|1701 l2tp|1812 radius|1813 radius-acct|1900 ssdp
        2049 nfs|3283 apple-remote|3389 rdp-udp|3478 stun|3702 ws-discovery|4500 ipsec-nat|5004 rtp|5060 sip|5353 mdns|5355 llmnr|5683 coap|6881 bittorrent|10001 ubiquiti
        11211 memcached|17185 vxworks|19132 minecraft-be|27015 steam|33434 traceroute|37020 hikvision|47808 bacnet|51820 wireguard|54321 miio
        """,
    )

    private fun parse(text: String): Map<Int, String> = text.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        .associate { it.substringBefore(' ').toInt() to it.substringAfter(' ') }

    fun nameOf(port: Int, protocol: Protocol): String = (if (protocol == Protocol.TCP) tcp[port] else udp[port]).orEmpty()

    /** Ports that say the most about a device, for a quick look at every device on a network. */
    val fingerprint: IntArray = intArrayOf(
        21, 22, 23, 53, 80, 81, 88, 111, 135, 139, 143, 443, 445, 515, 548, 554, 631, 1400, 1883, 1900, 2049, 2869, 3000, 3283, 3306, 3389, 3689, 5000, 5001, 5060, 5201, 5353,
        5357, 5432, 5555, 5900, 5985, 6053, 6379, 6466, 6668, 7000, 7547, 7676, 7680, 8000, 8001, 8002, 8006, 8008, 8009, 8060, 8080, 8081, 8096, 8123, 8200, 8291, 8443,
        8554, 8728, 8883, 8888, 9000, 9090, 9100, 9197, 9999, 10001, 27036, 32400, 32469, 34567, 37777, 47989, 49152, 55443, 62078,
    )

    /** One of these answers, or refuses, on nearly anything that is switched on. */
    val discovery: IntArray = intArrayOf(80, 443, 22, 445, 53, 62078, 8080, 7000, 5555, 139, 8008, 9100, 135, 23)

    val common: IntArray = tcp.keys.sorted().toIntArray()
    val commonUdp: IntArray = udp.keys.sorted().toIntArray()

    enum class Preset(val label: String, val summary: String) {
        QUICK("Quick", "${fingerprint.size} most telling ports"),
        COMMON("Common", "${common.size} known services"),
        SYSTEM("1–1024", "All system ports"),
        ALL("All", "1–65535, takes minutes"),
        WEB("Web", "HTTP and HTTPS ports"),
        REMOTE("Remote", "SSH, RDP, VNC, Telnet"),
        DATA("Databases", "SQL, NoSQL, caches"),
        SMART("Smart home", "IoT, TVs, cameras"),
        CUSTOM("Custom", "Your own list"),
        ;

        fun ports(protocol: Protocol, custom: String): IntArray = when (this) {
            QUICK -> if (protocol == Protocol.TCP) fingerprint else intArrayOf(53, 67, 69, 111, 123, 137, 161, 500, 1194, 1434, 1900, 3478, 3702, 5060, 5353, 5355, 5683, 11211)
            COMMON -> if (protocol == Protocol.TCP) common else commonUdp
            SYSTEM -> (1..1024).toList().toIntArray()
            ALL -> (1..65535).toList().toIntArray()
            WEB -> intArrayOf(80, 81, 82, 83, 84, 85, 88, 443, 591, 880, 888, 3000, 3001, 4343, 4433, 4443, 4567, 5000, 5001, 7443, 7777, 8000, 8001, 8006, 8008, 8010, 8080, 8081, 8082, 8083, 8088, 8090, 8181, 8443, 8888, 9000, 9080, 9090, 9443, 10000)
            REMOTE -> intArrayOf(22, 23, 513, 514, 902, 1022, 2022, 2222, 2323, 3283, 3389, 4022, 4899, 5555, 5800, 5900, 5901, 5902, 5938, 5985, 5986, 6000, 8291, 9090, 10000, 16992)
            DATA -> intArrayOf(1433, 1434, 1521, 2379, 2483, 3306, 5432, 5601, 5984, 6379, 7474, 8086, 9042, 9092, 9200, 9300, 11211, 27017, 28017, 50000)
            SMART -> intArrayOf(80, 443, 554, 1400, 1883, 1900, 2323, 3480, 4070, 5353, 5683, 6052, 6053, 6466, 6467, 6668, 7000, 7676, 8001, 8002, 8008, 8009, 8060, 8080, 8123, 8554, 8883, 8899, 9197, 9999, 34567, 37020, 37777, 49152, 54321, 55443)
            CUSTOM -> PortParser.parse(custom)
        }
    }
}

object PortParser {
    /** Reads lists such as "22, 80, 8000-8100". */
    fun parse(text: String): IntArray {
        val ports = sortedSetOf<Int>()
        for (token in text.split(',', ' ', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }) {
            val from = token.substringBefore('-').ifEmpty { "1" }.toIntOrNull()
            val to = if (token.contains('-')) token.substringAfter('-').ifEmpty { "65535" }.toIntOrNull() else from
            require(from != null && to != null && from in 1..65535 && to in from..65535) { "\"$token\" is not a valid port or range" }
            ports.addAll(from..to)
        }
        require(ports.isNotEmpty()) { "Enter at least one port" }
        return ports.toIntArray()
    }
}
