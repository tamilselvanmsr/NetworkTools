# The tools in detail

[← Back to the overview](../README.md)

| Tool | What it does |
|---|---|
| **Local network** | Finds the devices on your network: name, maker, model, system, MAC and IPv6 addresses, services, response time, and who is online. Tap a service to open it, in this app or in the right one. Pick the network to look at: Wi-Fi, Ethernet, your hotspot, mobile data, a VPN and what lies behind it, the provider's network after your router, or one that you type in. *Aggressive* checks up to 10,000 ports per device and asks services for more detail. |
| **Port scanner** | TCP and UDP, for a name, an address, a range (`192.168.1.1-50`) or a block (`192.168.1.0/24`). Identifies services by their banner, web title, certificate and version. |
| **Wi-Fi scanner** | Your own Wi-Fi connection with its speed, addresses and the devices on it. All networks in reach by name, with their access points, channel, width, Wi-Fi generation, security, maker and signal history. A page for each access point puts everything it announces into words and shows the bytes. Also a channel graph, and the quietest channels. *Saved* lists the networks that you have used or added: password, last connection, how often and how long, best speed and addresses, each with a QR code. See [below](#saved-networks). |
| **Who's home** | Watches which devices are on your home Wi-Fi, and tells with sound and vibration when one connects or loses the connection. See [below](#whos-home). |
| **Find my device** | Leads you to earbuds, a watch, a tracker or anything else with Bluetooth: the phone vibrates faster and a circle grows, the closer you get. See [below](#find-my-device). |
| **Cell towers** | The base station in use and its neighbours: operator, eNodeB/gNodeB, sector, cell ID, tracking area, band, exact frequencies, channel width, combined carriers, every signal value, and distance where the modem reports it. Says how good each value is, how busy the cell seems and what speed to expect. Tap a cell or a SIM for everything the phone knows, and any value to read what it means. Counts the packets over mobile data, keeps a log of cell changes, and can place cells on a map. |
| **Wi-Fi map** | Shows on a map where the Wi-Fi is weak and where the router might be better off. See [below](#wi-fi-map). |
| **Ping** | ICMP or TCP, with latency, jitter, loss and a graph. |
| **Traceroute** | ICMP or UDP, with the owner and location of each router, and continuous measuring like `mtr`. |
| **Speed test** | Download, upload, latency, and how much latency suffers under load. Uses Cloudflare or your own LibreSpeed server. |
| **iPerf3** | Client and server. TCP and UDP, up to 16 streams, both directions. Results in Mbps, MB/s and MB. |
| **Connection info** | Every connection with its interface, and which one is active. Addresses, gateway, DNS, link speed, public IP and provider. Tap a tag such as *CGNAT* to read what its range is for. |
| **Packet capture** | Which app contacts which host, on which port, and how much it sends. Every packet with its layers and bytes. Saves PCAP or PCAPNG files, which can be opened in the app again, shared, or read in Wireshark. |
| **App data usage** | Download and upload of every app today, in 7 or in 30 days, on Wi-Fi or mobile data. |
| **Firewall** | Keeps apps offline on Wi-Fi or mobile data, and blocks hosts, addresses and ports. *Has to be unlocked.* |
| **Malware detection** | Warns when an app contacts a host known for malware, phishing or crime, and blocks it. *Has to be unlocked.* |
| **More** | DNS lookup (also over HTTPS), Whois, web and TLS inspector, subnet calculator, Wake-on-LAN. |
| **Problem reports** | Appears among the tools once the app has crashed, and says what went wrong and where. You can read the report, share it or delete it. Nothing is sent by itself. |

Addresses have a colour for what they are: public ones are blue, CGNAT is yellow, and each private block has its own, with the letter
of its class: *Private A* (`10.x`) is pink, *B* (`172.16` to `172.31`) teal, and *C* (`192.168.x`) green. Tap the tag to read more.

The colours follow the phone's light or dark theme. The dark one is truly black, so an OLED screen leaves those pixels off.

## How devices are recognised

- **Phones, tablets and TVs** by their model code, looked up in Google Play's list: `RMX3853` becomes *realme GT 6T*. The
  names they announce are shown too.
- **Smart bulbs and plugs** by their own protocols: WiZ, Kasa, Tapo, LIFX, Xiaomi, Yeelight, Govee, Tuya and Magic Home.
- **Macs, iPhones, iPads and Apple TVs** by the model that they tell over AirPlay or Bonjour, by the ports that only they have open, and by
  Apple's own version of screen sharing. A printer that a computer shares no longer turns the computer into a printer.
- **Routers** by provider and maker: *Airtel router*, by Nokia. The app reads the certificate, the web page and its headers, UPnP, SNMP, the
  signal and the name of the Wi-Fi, and the maker of the MAC address. A name that you gave the router comes first.
- **Everything else** by what it announces (mDNS, UPnP, NetBIOS, SNMP), its open ports and the maker of its MAC address.

Each clue has a weight, and what an earlier scan has learnt from strong ones is not lost in a quick look. A device's page lists them under
**How the app knows**, and says *Probably* where it is a guess. **Correct** there sets the name and the type by hand. That always wins.

The router's page shows what is **connected to the router**, if there is anything to show:

- the box that the Wi-Fi comes from, if that is not the router itself. The app compares their MAC addresses, for which it needs the location
  permission and the first of the two builds.
- access points by Ubiquiti, which answer a question of their own.
- the ports of managed switches that deliver power, if the switch answers to SNMP with the community `public`. *Aggressive* asks for this.

Power over the network cable (PoE) cannot be seen over Wi-Fi. Only such a switch knows for certain. Elsewhere the app says *Probably*, and only
for access points that are sold with no other supply and for an Airtel connection whose router and Wi-Fi box have two makers.

The app remembers the devices of each network on the phone, so it can say when each was first and last seen.

## Who's home

Touch *This Wi-Fi is my home* once. From then on, the app writes down which devices are there. It does so by itself, and does not need *Look around
in the background*. A high-priority notification with vibration tells you when a device connects or loses the connection. When more than three do so at once, as
after a restart of the router, one notification names them all.

- **Instant:** the app asks everybody every two seconds and hears what devices announce when they join. You learn of somebody who connects within a
  second or two, and of somebody who leaves after about ten. A device that never answers a ping takes up to a minute longer. The phone stays awake for
  this while it is at home, which takes noticeably more battery. Android wants a quiet line in the notification panel for it, which you can turn off
  while the watch goes on.
- **Every 5 minutes:** spares the battery and needs no line in the panel. Android can stretch the pause to fifteen minutes while the phone lies still. A
  device counts as gone after three looks in a row without an answer.
- **While the page is open,** the app looks all the time, whatever you have chosen. When it cannot look, since this phone is not on your home Wi-Fi or Android
  has stopped it, the list says *Was here at …* instead of claiming that somebody still is.
- **Sleeping phones** often stay silent for a while. In the instant watch, the app learns which ones do that and waits longer for them, up to a minute.
  The time you see is when a device was last heard.
- **People:** turn on *Belongs to somebody* for a phone, and give it a name. It then stands at the top.
- **How long and since when:** each device says how long it has been here or away.
- **The day in one picture:** below the list, all devices stand under each other with the same hours from midnight to midnight. Green is at home, grey is
  away, and slanted lines mean that nobody was watching, such as while this phone was elsewhere. The number at the right is the time at home that was really
  seen. Touch a bar for the exact times, and the arrows for the days before.
- **One device:** touch it for its last seven days in the same picture, and every stay with its beginning, its end and its length. Breaks of less than five
  minutes do not end a stay.
- **Quiet devices:** touch a device to turn off its notifications, or turn them all off at the top.
- **While you are away**, this phone cannot see who is at home. What has changed in the meantime is written down without a notification.

The history covers 30 days and stays on the phone. Tell the people you live with that you use it.

## Find my device

Choose a device from the list, or touch *Find it* on the page of a Bluetooth device. Walk slowly and stop now and then: the signal takes a second or
two to follow you, and it jumps by itself when somebody stands in the way.

It only works while the device is on and sends something. Earbuds in a closed case are silent. Headphones that are connected to this phone are
often silent for a search as well. For those, *Play a tone* helps. Phones and some trackers change their address every few minutes, so they can only
be followed for as long as they keep it.

## Wi-Fi map

The square stands for your home seen from above. Go to a room, touch where you stand on the square, name the room and wait six seconds. The app
measures the signal, the speed of the link and the delay to the router. After four places it says what would help: nothing, another place for the
router, or a second access point. For that, mark where the router stands.

The colours between the measured places and the advice are guesses from distances. The app knows nothing of your walls, so measure again after a
change. Each floor can have a map of its own.

## Mobile, VPN and provider networks

- **Mobile data** shows this phone's address, the provider's routers and its DNS servers. The other addresses belong to
  strangers, so a scan greets up to 256 of them and leaves their ports alone. Most mobile networks keep phones apart anyway.
- **Provider's network** appears when there are private or CGNAT addresses between your router and the internet.
- **VPN** covers the VPN's own block, and each private network that it leads to.
- While the page is open, the app keeps mobile data awake next to Wi-Fi, if it is turned on.

## Saved networks

Android shows its own list of saved networks, and their passwords, to no other app. So this app keeps a list of its own, which is
under *Saved* in the Wi-Fi scanner:

- **Networks you use** are added while the app is running, with the time, the access point, the speed and the addresses.
- **Passwords** come in by a QR code. In Android's Wi-Fi settings, open a network, tap *Share*, take a screenshot, and share the picture with
  Network Tools. Or type the password in.
- **With root**, the app can read Android's list as a whole, if you ask it to.
- **Android's saved networks** opens the original list in the settings.

Passwords are encrypted like those of servers, and are only shown after the screen lock.

## Port scanner options

- **Ports:** quick, common, 1–1024, all 65,535, web, remote access, databases, smart home, or your own list.
- **Speed:** from *Gentle* (8 connections) to *Aggressive* (512 connections, two retries).
- **Skip host check:** scan even if the host does not answer, as many devices hide from ping. The same as `nmap -Pn`.
- **Skip name lookup:** do not ask DNS for names. The same as `nmap -n`.
- **Random order:** mix up the ports.

Scan only networks and devices that you own or have permission to test.

## How the traffic tools work

Packet capture, firewall and malware detection need no root. They use Android's VPN interface, which hands them the packets
of all apps. There is no VPN server: everything goes straight to where the app wanted it to go.

- Android runs only one VPN at a time, so these tools do not work together with another VPN app.
- What apps encrypt stays encrypted. The names of hosts come from DNS and from the first bytes of a connection.
- With *Private DNS* set to a provider, all lookups are encrypted. Hosts are then recognised only when a connection names
  them, which most web connections do. The setting *Automatic* leaves no such gap.
- TCP, UDP and pings get through. Android gives an app without root no way to pass on other protocols.
- Captures show the packets between the apps and Network Tools. On the wire, their sizes and acknowledgments differ.
- The firewall and the malware detection start again with the phone. To cover the first moments as well, choose Network Tools
  as *Always-on VPN* in Android's settings.
