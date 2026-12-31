<p align="center">
  <img src="docs/images/banner.png" alt="Network Tools: see every device around you, measure every connection, and control what you find" width="100%">
</p>

<p align="center">
  <a href="https://github.com/tamilselvanmsr/NetworkTools/releases/latest"><img src="https://img.shields.io/github/v/release/tamilselvanmsr/NetworkTools?label=latest&color=0e3d7e&style=flat-square" alt="Latest release"></a>
  <a href="https://github.com/tamilselvanmsr/NetworkTools/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/tamilselvanmsr/NetworkTools/android.yml?branch=master&label=build&style=flat-square" alt="Build"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-34a853?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 or later">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=flat-square&logo=kotlin&logoColor=white" alt="Written in Kotlin with Jetpack Compose">
  <img src="https://img.shields.io/badge/ads%20·%20accounts%20·%20tracking-none-0f9d8a?style=flat-square" alt="No ads, no accounts, no tracking">
</p>

<p align="center">
  <b><a href="https://github.com/tamilselvanmsr/NetworkTools/releases/latest/download/NetworkTools.apk">⬇ Download the APK</a></b> &nbsp;·&nbsp;
  <a href="#a-look-inside">A look inside</a> &nbsp;·&nbsp;
  <a href="#every-tool">Every tool</a> &nbsp;·&nbsp;
  <a href="#install">Install</a> &nbsp;·&nbsp;
  <a href="#privacy">Privacy</a> &nbsp;·&nbsp;
  <a href="#guides">Guides</a> &nbsp;·&nbsp;
  <a href="#build-it-yourself">Build</a>
</p>

---

**Network Tools turns an Android phone into a network lab and a remote control.** It finds every device on your Wi-Fi and tells you
what it is, measures how fast and how stable your connection is, opens terminals and shared folders, shows which app talks to
whom, and switches the TV on while it is at it.

<table>
  <tr>
    <td width="33%" valign="top"><h3>🔎 Discover</h3>Devices by name, maker, model and system. Open ports and what runs on them. Wi-Fi networks and cell towers in reach.</td>
    <td width="33%" valign="top"><h3>📈 Measure</h3>Speed test, ping, traceroute and iPerf3, with graphs, jitter, loss and the delay under load.</td>
    <td width="33%" valign="top"><h3>🎛️ Control</h3>TVs, lights, speakers, plugs, fans and air conditioners, over Wi-Fi, Bluetooth and infrared.</td>
  </tr>
  <tr>
    <td valign="top"><h3>🗂️ Connect</h3>SSH and Telnet terminals. Files over SMB, FTP, SFTP and WebDAV. The phone can be the server, too.</td>
    <td valign="top"><h3>🛡️ Protect</h3>Packet capture without root, a firewall for each app, and warnings about harmful hosts.</td>
    <td valign="top"><h3>🏠 At hand</h3>Scenes for several devices at once, who is home, four home screen widgets, and notifications that keep your devices one touch away.</td>
  </tr>
</table>

## A look inside

<sub>The networks, devices and addresses in these pictures are made up. The app follows the light or dark theme of the phone.</sub>

### See your network

The **Overview** draws the way to the internet, hop by hop, with the delay of each step and the kind of every address. **Local network**
names what is connected: maker, model, system, services and response time. Tap a service to open it.

<table>
  <tr>
    <td width="33%"><img src="docs/images/overview.png" alt="The overview: phone, router, provider and public address, each with its delay"></td>
    <td width="33%"><img src="docs/images/network.png" alt="The local network: a list of devices with their names, addresses and services"></td>
    <td width="33%"><img src="docs/images/device.png" alt="The page of a storage server with its services"></td>
  </tr>
  <tr>
    <td align="center"><b>Overview</b><br><sub>Where your traffic goes, live</sub></td>
    <td align="center"><b>Local network</b><br><sub>Every device, by name</sub></td>
    <td align="center"><b>A device</b><br><sub>Services, ways to reach it, and how the app knows</sub></td>
  </tr>
</table>

### Control what you find

**Scan everything nearby** looks on the Wi-Fi and over Bluetooth at the same time. The page says how many devices are connected
and how many are available, and each of them gets the buttons, sliders or colour wheel that fit it.

<table>
  <tr>
    <td width="25%"><img src="docs/images/control.png" alt="The Control page with connected headphones, a mouse, a TV and a lamp"></td>
    <td width="25%"><img src="docs/images/tv.png" alt="The remote control of a TV"></td>
    <td width="25%"><img src="docs/images/lamp.png" alt="A lamp with brightness and a colour wheel"></td>
    <td width="25%"><img src="docs/images/headset.png" alt="Headphones with volume, playback and battery level"></td>
  </tr>
  <tr>
    <td align="center"><b>Everything around</b></td>
    <td align="center"><b>TVs and boxes</b></td>
    <td align="center"><b>Lights</b></td>
    <td align="center"><b>Headphones</b></td>
  </tr>
</table>

- **Wi-Fi:** Android TV, Samsung, LG, Sony, Philips, Roku, Fire TV, Chromecast and Kodi. Hue, WiZ, Yeelight, LIFX, Kasa, Tapo, Govee, Shelly
  and more. Sonos, Denon, Yamaha, Bose and other speakers.
- **Bluetooth:** headphones, mice, keyboards, LED strips and sensors, with battery and signal.
- **Infrared:** 266 remotes come with the app. About 2,000 more can be saved for use without the internet.
- **Phone as keyboard:** a Bluetooth keyboard, touchpad and remote for TVs, consoles and computers.
- **[Scenes](docs/control.md#scenes):** one button for several devices, also by the clock or when you come home.
- **[Find my device](docs/tools.md#find-my-device):** the phone vibrates faster, the closer you get to your earbuds or watch.

### Keep it on the home screen

The widgets work while the app is closed. For the curious, the **developer log** shows every signal, code and port that went back
and forth, in plain words and in bytes. It never holds passwords or typed text.

<table>
  <tr>
    <td width="33%"><img src="docs/images/widgets.png" alt="Widgets on the home screen: my devices, a remote and the network"></td>
    <td width="33%"><img src="docs/images/log.png" alt="The developer log with sent and received messages"></td>
    <td width="33%"><img src="docs/images/tools.png" alt="The Tools page"></td>
  </tr>
  <tr>
    <td align="center"><b>Widgets</b><br><sub>Devices, a remote, the network</sub></td>
    <td align="center"><b>Developer log</b><br><sub>What was sent, and what came back</sub></td>
    <td align="center"><b>Tools</b><br><sub>All of them on one page</sub></td>
  </tr>
</table>

### Look into the air

The **Wi-Fi scanner** groups access points by network, graphs the channels and finds the quietest one. **Cell towers** explains the station
that you use and its neighbours: band, cell, signal, and how good each value is.

<table>
  <tr>
    <td width="33%"><img src="docs/images/wifi.png" alt="The Wi-Fi scanner with the own connection and the networks in reach"></td>
    <td width="33%"><img src="docs/images/channels.png" alt="The channel graph"></td>
    <td width="33%"><img src="docs/images/cells.png" alt="Cell towers with signal values"></td>
  </tr>
  <tr>
    <td align="center"><b>Wi-Fi scanner</b></td>
    <td align="center"><b>Channels</b></td>
    <td align="center"><b>Cell towers</b></td>
  </tr>
</table>

### Watch and protect

See which app talks to whom, keep apps offline on Wi-Fi or mobile data, and be warned when one contacts a host known for malware or
phishing. All of this works without root and without a VPN server: the packets never take a detour.

<table>
  <tr>
    <td width="33%"><img src="docs/images/capture.png" alt="Packet capture with the traffic of each app"></td>
    <td width="33%"><img src="docs/images/firewall.png" alt="The firewall with switches for Wi-Fi and mobile data of each app"></td>
    <td width="33%"><img src="docs/images/malware.png" alt="Malware detection with its lists of harmful hosts"></td>
  </tr>
  <tr>
    <td align="center"><b>Packet capture</b></td>
    <td align="center"><b>Firewall</b> 🔑</td>
    <td align="center"><b>Malware detection</b> 🔑</td>
  </tr>
</table>

### Measure, and get to work

The **speed test** also tells how much the delay suffers while the line is busy. **Traceroute** names the owner and the place of every
router. **Servers** keeps your terminals and shared folders, and finds those nearby.

<table>
  <tr>
    <td width="25%"><img src="docs/images/speed.png" alt="A speed test with graphs for download and upload"></td>
    <td width="25%"><img src="docs/images/route.png" alt="A traceroute with the owner and place of each router"></td>
    <td width="25%"><img src="docs/images/servers.png" alt="Saved servers and those found nearby"></td>
    <td width="25%"><img src="docs/images/terminal.png" alt="A terminal with colours and extra keys"></td>
  </tr>
  <tr>
    <td align="center"><b>Speed test</b></td>
    <td align="center"><b>Traceroute</b></td>
    <td align="center"><b>Servers</b></td>
    <td align="center"><b>Terminal</b></td>
  </tr>
</table>

## Every tool

| Group | Tools |
|---|---|
| **Discover** | Local network · Port scanner (TCP and UDP, names, ranges and blocks) · Wi-Fi scanner · Cell towers |
| **Watch and protect** | Packet capture (PCAP and PCAPNG) · App data usage · Firewall 🔑 · Malware detection 🔑 |
| **Measure** | Ping (ICMP and TCP) · Traceroute (like `mtr`) · Speed test (Cloudflare or your own LibreSpeed) · iPerf3 client and server |
| **Look up** | Connection info · DNS, also over HTTPS · Whois · Web and TLS inspector · Subnet calculator · Wake-on-LAN |
| **Servers** | SMB, FTP, FTPS, SFTP and WebDAV files · SSH and Telnet terminals · SSH and FTP server on the phone · SSH keys |
| **Control** | Devices on the Wi-Fi · Bluetooth devices · Infrared remotes · Record or import a remote · Phone as keyboard · Search in the background |

🔑 has to be [unlocked](docs/building.md#unlocking). None of the tools needs root.

> [!IMPORTANT]
> Scan only networks and devices that you own or have permission to test.

## Install

1. Download [**NetworkTools.apk**](https://github.com/tamilselvanmsr/NetworkTools/releases/latest/download/NetworkTools.apk) on the phone. It needs Android 8.0 or later.
2. Open the file, and allow your browser to install apps if Android asks.
3. Start with the *Overview*. Tap the names at the bottom, or swipe, to get to *Servers*, *Control* and *Tools*.

Play Protect may warn that the app was made for an older version of Android. That is on purpose: only such apps get to see the MAC
addresses of other devices. A second build follows the rules of Google Play instead. [How the two differ](docs/building.md#the-two-builds)

## Privacy

- **Nothing about you is collected.** There is no account, no advertisement and no server of ours.
- **Commands stay at home.** They go straight to your devices, and never through a maker's cloud.
- **Secrets are encrypted** with a key in the phone's security hardware: passwords, private keys, and what a TV has agreed with the phone.
- **Outside services get only what you look up**, and your IP address. [All of them, one by one](docs/privacy.md#what-leaves-the-phone)
- **Permissions are asked for when a tool needs them**, and most are optional. [What each is for](docs/privacy.md#permissions)

## Guides

| Guide | What is in it |
|---|---|
| 🎛️ [Remote control](docs/control.md) | Which devices, how to pair them, infrared, Bluetooth, background search, scenes, widgets and the developer log |
| 🧰 [Tools](docs/tools.md) | Every tool in detail, who's home, the Wi-Fi map, how devices are recognised, port scanner options, how capture and firewall work |
| 🗂️ [Servers](docs/servers.md) | Files, terminals, keys, and the servers on the phone |
| 🔒 [Permissions and privacy](docs/privacy.md) | What leaves the phone, and why |
| 🚧 [Limits](docs/limits.md) | What Android does not allow |
| 🔧 [Building](docs/building.md) | The two builds, signing and unlocking |

## Build it yourself

You need JDK 17 or later and the Android SDK with `platforms;android-36.1` and `ndk;28.2.13676358`.

```sh
git clone https://github.com/tamilselvanmsr/NetworkTools.git
cd NetworkTools
./gradlew assembleFullRelease       # app/build/outputs/apk/full/release/
./gradlew testFullDebugUnitTest     # the unit tests
```

```
core       protocols and scanning, plain Kotlin without Android, so it runs in unit tests
platform   what needs Android: networks, Bluetooth, services, widgets
ui         the screens, in Jetpack Compose
cpp        the few lines of C that open a terminal
tools      scripts for the lists of makers, models and remotes
```

Every push is built and tested. A pushed tag, or a commit on master that names one, also publishes the APK as a release. [More about building](docs/building.md)

## Credits

**Libraries**

- [JSch](https://github.com/mwiede/jsch), the fork by Matthias Wiedemann, for SSH and SFTP (BSD and ISC licences)
- [smbj](https://github.com/hierynomus/smbj) by Jeroen van Erp for SMB (Apache License 2.0), with
  [MBassador](https://github.com/bennidi/mbassador) and [SLF4J](https://www.slf4j.org/) (MIT licence)
- [Apache MINA SSHD](https://mina.apache.org/sshd-project/) for the SSH server (Apache License 2.0)
- [Bouncy Castle](https://www.bouncycastle.org/) for the ciphers that Android lacks (MIT licence)

**Names of makers and models**

Downloaded only when you ask for them, and then kept on your phone:

- [bluetooth-numbers-database](https://github.com/NordicSemiconductor/bluetooth-numbers-database) by Nordic Semiconductor
- [usb.ids](https://github.com/usbids/usbids), the list of USB vendors and devices

**Pictures**

The pictures in widgets and notifications are [Material icons](https://github.com/google/material-design-icons) by Google
(Apache License 2.0).

**Infrared codes**

- The remotes in the app are a table of our own (`tools/remotes.txt`), whose numbers for some TVs and boxes come from public
  lists, among them the converted ones in the collection named next, and those parts of
  [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) that their authors have put into the public domain (CC0 1.0). The
  rest of that collection is downloaded only when you ask for it, and is then kept on your phone.

**Lists of harmful hosts**

- [URLhaus](https://urlhaus.abuse.ch/) by abuse.ch, and a phishing list from OpenPhish, PhishTank and IPThreat, both
  prepared by [malware-filter](https://gitlab.com/malware-filter)
- [DROP](https://www.spamhaus.org/blocklists/do-not-route-or-peer/) by The Spamhaus Project
- [Threat Intelligence Feeds](https://github.com/hagezi/dns-blocklists) by HaGeZi
