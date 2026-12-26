# NetworkTools

An Android app for looking at networks: what is on your Wi-Fi, which ports are open, how fast and how stable the
connection is, and which cell towers the phone can hear. No ads, no accounts, no tracking.

Needs Android 8.0 or later.

## Tools

| | |
|---|---|
| **Local network** | Finds the devices on your network with their names, MAC addresses and makers. *Aggressive* also collects open ports, services, models, serial numbers and operating systems. |
| **Port scanner** | TCP and UDP, for a name, an address, a range (`192.168.1.1-50`) or a block (`192.168.1.0/24`). Identifies services by their banner, web title, certificate and version. |
| **Wi-Fi scanner** | Access points with channel, width, Wi-Fi generation, security, WPS, maker and signal history, a channel graph, and the quietest channels. |
| **Cell towers** | The base station in use and its neighbours: operator, eNodeB/gNodeB, sector, cell ID, tracking area, band, frequency, signal, and distance where the modem reports it. Can place them on a map. |
| **Ping** | ICMP or TCP, with latency, jitter, loss and a graph. |
| **Traceroute** | ICMP or UDP, with the owner and location of each router, and continuous measuring like `mtr`. |
| **Speed test** | Download, upload, latency, and how much latency suffers under load. Uses Cloudflare or your own LibreSpeed server. |
| **iPerf3** | Client and server. TCP and UDP, up to 16 streams, both directions. |
| **Connection info** | Addresses, gateway, DNS, link speed, public IP and provider. |
| **More** | DNS lookup (also over HTTPS), Whois, web and TLS inspector, subnet calculator, Wake-on-LAN. |

### Port scanner options

- **Ports:** quick, common, 1–1024, all 65,535, web, remote access, databases, smart home, or your own list.
- **Speed:** from *Gentle* (8 connections) to *Aggressive* (512 connections, two retries).
- **Skip host check:** scan even if the host does not answer, as many devices hide from ping. The same as `nmap -Pn`.
- **Skip name lookup:** do not ask DNS for names. The same as `nmap -n`.
- **Random order:** mix up the ports.

Scan only networks and devices that you own or have permission to test.

## Which APK to install

Every push builds two APKs. Open the run under **Actions** and download one from *Artifacts*.

| | NetworkTools | NetworkTools-play |
|---|---|---|
| For | Installing yourself | Publishing in a store |
| Target | Android 12 (API 31) | Android 16 (API 36) |
| MAC addresses of other devices | Yes | Only from devices that announce their own |

Android hides MAC addresses from apps that target newer versions, and Google Play accepts only apps that do. That is
the only reason for two builds. Play Protect may warn that the first one was made for an older version of Android.

Both are signed with the key in this repository, which is public, so anyone can sign with it. Before you publish the
app, sign it with a key of your own: set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` when building.

## Permissions

| Permission | Why |
|---|---|
| Location | Android counts nearby Wi-Fi networks and cell towers as location. Only those two tools and *Connection info* (for the name of your Wi-Fi) ask for it. |
| Phone | Optional. Shows both SIMs and the type of mobile network. |

## What leaves the phone

Nothing, until you open a tool that needs the internet. Each service gets only what you look up, and your IP address.
*Connection info* asks for your public address as soon as you open it.

| Service | Used by |
|---|---|
| Cloudflare | Speed test, DNS over HTTPS |
| ipwho.is | Public IP, address details, router locations |
| Team Cymru, through your DNS server | Network owners in traceroute |
| Whois servers | Whois |
| BeaconDB | Locating cell towers, after you press the button |

## Limits

- Android allows four Wi-Fi scans every two minutes. *Wi-Fi scan throttling* in Developer options turns that off.
- An app without root cannot send raw packets, so there is no SYN scan and no monitor mode.
- Phones report only the towers their modem shares. Many list the current one and few details about its neighbours.
- A 5G cell ID does not say how it is divided. The app assumes a 24-bit gNodeB number, the most common choice.
- Phones and laptops often use a random MAC address, which names no maker.

## Building

You need JDK 17 or later and the Android SDK with `platforms;android-36.1`.

```sh
./gradlew assembleFullRelease       # app/build/outputs/apk/full/release/
./gradlew assemblePlayRelease       # app/build/outputs/apk/play/release/
./gradlew testFullDebugUnitTest     # add NETWORK_TOOLS_LIVE=1 to include the tests that use the internet
```

Written in Kotlin with Jetpack Compose. Protocols and scanning are in `core`, without Android code, so they run in plain
unit tests. `platform` holds what needs Android, and `ui` the screens. `tools/build_oui.py` refreshes the list of MAC
address makers from the IEEE.

A pushed tag also publishes the APK as a GitHub release.
