# NetworkTools

An Android app for looking at networks: what is on your Wi-Fi, which ports are open, how fast and how stable the
connection is, which cell towers the phone can hear, and which app talks to whom. It also connects to what it finds: SSH
terminals and files over SMB, FTP, SFTP and WebDAV. The phone can be such a server too. And it is a remote control for TVs,
lights, speakers, fans and air conditioners, with widgets for the home screen. No ads, no accounts, no tracking.

The app has four pages: *Overview*, *Servers*, *Control* and *Tools*. Tap their names at the bottom, or swipe from one to the next.

Needs Android 8.0 or later.

## Overview

The first page shows how this phone reaches the internet: the phone, the router, the provider's routers and the public
address, each with its delay and whether the address is private, CGNAT or public. Below it are the state of seven big
web services, the Wi-Fi signal, the traffic and the devices on your network. Tap the traffic to see it app by app.

## Servers

The second page keeps the servers you have saved, those found on your network, open terminals and running transfers.

| | |
|---|---|
| **Files** | Browses SMB shares, FTP (also over TLS), SFTP and WebDAV: open, download, upload, share, rename, delete, whole folders too. Transfers go on in the background and show progress, speed and time left. |
| **Terminal** | SSH and Telnet with colours, full-screen programs, extra keys and several sessions. Logs in with a password, a key or one-time codes. |
| **Servers nearby** | Finds SMB, FTP, SFTP, WebDAV, SSH and Telnet servers on your network. |
| **Terminal on this phone** | A shell on the phone itself, with the rights of this app. |
| **SSH server** | Lets a computer on the same network log in to this phone: a shell, commands, and files over SFTP. With a password, with keys, or both. |
| **FTP server** | Offers a folder of this phone to computers on the same network, read-only unless you allow changes, with TLS if you like. |
| **SSH keys** | Makes Ed25519, ECDSA and RSA keys, or takes in yours. Shares the public key, puts it on a server for you, and keeps the private one encrypted. |

## Widgets

Three widgets for the home screen. *Home screen widgets*, at the end of the Control page, shows how they look and adds them.

| Widget | What it shows and does |
|---|---|
| **My devices** | How many devices are connected and available. One line for each, with its state, its battery and the buttons it needs most |
| **Remote** | The remote control of one device. The arrow goes on to the next one |
| **Network** | The connection, the delay to the router and to the internet, how many devices are online, and the last speed test |

The buttons also work while the app is closed. While it runs, the widgets are always up to date. Otherwise they look every half an
hour, or when you touch the arrow.

## Developer log

At the end of the Control page and of every device's page, the app writes down what goes back and forth: searches, pairing and
connecting, each order, the exact bytes, codes and messages, the port and the way they went, and what came back. *Open* leads to
the whole log, where you can search, filter by device or kind, pause it, and share it as a file.

Passwords, keys and typed text are never written down. The log stays in memory: it holds the last 2,000 lines and ends with the app.

## Control

The third page makes the phone a remote control. **Scan everything nearby** looks on the Wi-Fi and over Bluetooth at the same
time. Tap a device to get the buttons, sliders, colour wheel or touchpad that fit it. The volume keys of the phone work there,
too.

The top of the page says how many devices are **connected** and how many are **available**, for the Wi-Fi and for Bluetooth.
Below that, the page lists them in this order: *Connected now*, *My devices*, *Available, not connected*, and *Paired, not
connected*. Each device appears once. *Disconnect* is on the page of the device, and for those without a battery level or a power
button also in the list.

**Look around in the background**, at the end of the page, does the same by itself every 10, 30 or 60 seconds, or every 5 or 10 minutes, also while the app is
closed. A notification names each new device, with a button to connect, pair or see its details. *Stop* in the notification
or on the page ends it. The first look at a network only takes stock and reports nobody. While the screen is off, the phone looks
at most every 5 minutes, which spares the battery.

A device stays connected after you leave its page, and has a notification of its own, with its battery level, buttons for the volume or the power, and
*Disconnect*. Tap it to get to the device's page.

| Way | Devices | The first time |
|---|---|---|
| **Wi-Fi** | *TVs and boxes:* Android TV and Google TV, Samsung, LG, Sony, Philips, Panasonic, Vizio, Roku, Fire TV, Chromecast, Kodi | Some TVs ask on the screen, or show a code to type in |
| | *Lights and plugs:* WiZ, Philips Hue, Yeelight, LIFX, Kasa, Tapo, Govee, Nanoleaf, Elgato, Shelly, Tasmota, WLED, Magic Home | Hue and Nanoleaf: press the button on the device. Tapo: the login of its app |
| | *Speakers and receivers:* Google Cast, Sonos and other UPnP players, Denon, Marantz, Yamaha, Onkyo, Pioneer, Bose SoundTouch | Nothing |
| **Bluetooth** | LED strips and bulbs (Lotus Lantern, Triones, LEDnetWF, Govee, iLink, SP110E, Playbulb and more), SwitchBot | Nothing, not even pairing |
| **Infrared** | TVs, boxes, fans, speakers, projectors, lights: 212 remotes come with the app, and about 2,000 more can be saved for offline use. Air conditioners by their makers' 17 schemes | Point and try until the device reacts |
| **Phone as keyboard** | Anything that takes a Bluetooth keyboard: TVs, consoles, computers. With a touchpad | Pair once |

- **Infrared remotes** finds the right codes: choose the device and its brand, and the app sends one power code after the other
  until you say that it reacted. It needs a phone with an infrared lamp, or a Broadlink hub.
- **Get the collection** there fetches a public collection of about 2,000 more remotes once (13 MB) and keeps it on the phone, with
  all codes, so that it works without the internet. People keep adding to it: **Check for new remotes** compares your copy
  with the web and fetches only what is new or changed.
- **Own remote** records the buttons of a real remote control and shows the frequency, scheme and code of each. Phones can only
  send infrared, not receive it, so a Broadlink hub has to listen. Its larger models record radio remotes of 315 and 433 MHz, too.
- **Import a remote** reads the `.ir` files of the Flipper Zero, Pronto codes and Broadlink codes. Every remote can be shared as
  such a file.
- **Bluetooth devices** each have a page with their signal, distance, battery, services and history. Mice, keyboards,
  trackpads, gamepads, pens, cars, printers, locks and trackers are told apart by their class, their name and what Android makes
  of their buttons. For a keyboard, mouse or gamepad, the page also names the exact model and has a field to try it.
- Android keeps disconnecting a mouse, keyboard or gamepad to itself. *Disconnect* therefore opens Android's page for that very
  device, where one more touch does it.
- **Know more devices by name** fetches two public lists from GitHub (about 1.1 MB): the official numbers of Bluetooth, and those
  of USB devices. With them, the app names more makers, services and models. It can check for new ones once a week.
- **Headsets and speakers** get a page with volume, playback and battery. Both addresses of a headset that speaks the old and the new
  kind of Bluetooth, such as those by Jabra, appear as one device.
- Bluetooth devices that the app does not know can be opened as well: it lists the values that they let anybody read and write.
  Thermometers and sensors show what they measure without a connection.

Some devices only obey their maker's app, such as those by Tuya (Smart Life) and Xiaomi, which want a secret key, and those that
belong to Apple Home or Matter. The app shows them with the reason. It does not break into anything: what asks for a
confirmation or a login gets one from you.

## Tools

| | |
|---|---|
| **Local network** | Finds the devices on your network: name, maker, model, system, MAC and IPv6 addresses, services, response time, and who is online. Tap a service to open it, in this app or in the right one. Pick the network to look at: Wi-Fi, Ethernet, your hotspot, mobile data, a VPN and what lies behind it, the provider's network after your router, or one that you type in. *Aggressive* checks up to 10,000 ports per device and asks services for more detail. |
| **Port scanner** | TCP and UDP, for a name, an address, a range (`192.168.1.1-50`) or a block (`192.168.1.0/24`). Identifies services by their banner, web title, certificate and version. |
| **Wi-Fi scanner** | Your own Wi-Fi connection with its speed, addresses and the devices on it. All networks in reach by name, with their access points, channel, width, Wi-Fi generation, security, maker and signal history. A page for each access point puts everything it announces into words and shows the bytes. Also a channel graph, and the quietest channels. *Saved* lists the networks that you have used or added: password, last connection, how often and how long, best speed and addresses, each with a QR code. See [below](#saved-networks). |
| **Cell towers** | The base station in use and its neighbours: operator, eNodeB/gNodeB, sector, cell ID, tracking area, band, exact frequencies, channel width, combined carriers, every signal value, and distance where the modem reports it. Says how good each value is, how busy the cell seems and what speed to expect. Tap a cell or a SIM for everything the phone knows, and any value to read what it means. Counts the packets over mobile data, keeps a log of cell changes, and can place cells on a map. |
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

### How devices are recognised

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

### Mobile, VPN and provider networks

- **Mobile data** shows this phone's address, the provider's routers and its DNS servers. The other addresses belong to
  strangers, so a scan greets up to 256 of them and leaves their ports alone. Most mobile networks keep phones apart anyway.
- **Provider's network** appears when there are private or CGNAT addresses between your router and the internet.
- **VPN** covers the VPN's own block, and each private network that it leads to.
- While the page is open, the app keeps mobile data awake next to Wi-Fi, if it is turned on.

### Saved networks

Android shows its own list of saved networks, and their passwords, to no other app. So this app keeps a list of its own, which is
under *Saved* in the Wi-Fi scanner:

- **Networks you use** are added while the app is running, with the time, the access point, the speed and the addresses.
- **Passwords** come in by a QR code. In Android's Wi-Fi settings, open a network, tap *Share*, take a screenshot, and share the picture with
  Network Tools. Or type the password in.
- **With root**, the app can read Android's list as a whole, if you ask it to.
- **Android's saved networks** opens the original list in the settings.

Passwords are encrypted like those of servers, and are only shown after the screen lock.

### Port scanner options

- **Ports:** quick, common, 1–1024, all 65,535, web, remote access, databases, smart home, or your own list.
- **Speed:** from *Gentle* (8 connections) to *Aggressive* (512 connections, two retries).
- **Skip host check:** scan even if the host does not answer, as many devices hide from ping. The same as `nmap -Pn`.
- **Skip name lookup:** do not ask DNS for names. The same as `nmap -n`.
- **Random order:** mix up the ports.

Scan only networks and devices that you own or have permission to test.

### Working with servers

- The app suggests addresses while you type: servers it has found, devices on your network, and what you used before. You can
  also paste a link such as `sftp://me@nas:2222/media` or `\\nas\media`.
- Saved passwords and private keys are encrypted with a key in the phone's security hardware. They are left out of
  backups. You can also save a server without its password.
- The first time you connect to an SSH server, or to one with a certificate that nobody vouches for, the app shows the
  fingerprint and asks. It warns if the key ever changes.
- Private keys can be in OpenSSH, PEM or PuTTY form, with or without a passphrase.
- *Default login* fills in the user name and the password of every new server.
- Before a download, the app asks where to save it: in *Download/Network Tools* or in a folder of your choice. Tick *Always
  save here, without asking* to be asked no more. The default is at the bottom of the **Servers** page.
- SMB means versions 2 and 3. The first version is unsafe, and the app does not speak it.
- The FTP and the SSH server turn away whoever comes over mobile data. Without TLS, FTP passwords and files can be read on
  the way.
- Whoever logs in to the SSH server can do what this app can: read its files, the shared storage if you have allowed that,
  and use the network. The app makes up a password for it. Six wrong ones lock an address out for a minute.
- To log in without a password, turn on one of your keys on the server's page and share its private half with your
  computer, or put the computer's own key on the phone: `ssh-copy-id -p 8022 phone@<address>`.
- The shell is the one that Android brings along, with its usual small commands. There is no root and no package manager.

### How the traffic tools work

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

### Unlocking

Firewall, malware detection and PCAPNG files are paid features. Outside Google Play, a token unlocks them. It is made for one
phone and checked without a server:

1. The user opens **Unlock** and sends you the installation code shown there.
2. You make the token: `java tools/UnlockToken.java issue ABCD-EFGH-JKLM-NPQR`
3. The user enters the token.

The token `BYPASS` unlocks everything on any phone. Anyone who reads this page can use it, so take it out of `Unlock.kt`
before you sell anything.

Only the holder of the private key can make tokens. If you publish your own version of the app, make a key pair of your own
once with `java tools/UnlockToken.java new-key`. The private key is stored in `.network-tools` in your home folder. Never
commit it, and keep a copy: with a new key, all earlier tokens stop working.

An installation code survives a reinstallation, but not a factory reset or a different signing key. Purchases through
Google Play are not set up yet, so these features stay locked in the store build.

## Which APK to install

Every push builds two APKs. Open the run under **Actions** and download one from *Artifacts*.

| | NetworkTools | NetworkTools-play |
|---|---|---|
| For | Installing yourself | Publishing in a store |
| Target | Android 12 (API 31) | Android 16 (API 36) |
| MAC addresses of other devices | Yes | Only from devices that announce their own |
| Apps known by name | All | Those with an icon |
| Paid features | With a token | Not yet |

Android hides MAC addresses from apps that target newer versions, and Google Play accepts only apps that do. That is
the main reason for two builds. Play Protect may warn that the first one was made for an older version of Android.

Both are signed with the key in this repository, which is public, so anyone can sign with it. Before you publish the
app, sign it with a key of your own: set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` when building.

## Permissions

| Permission | Why |
|---|---|
| Location | Android counts nearby Wi-Fi networks and cell towers as location. Only those two tools, *Connection info* and the saved networks (for the name of your Wi-Fi) ask for it. Up to Android 11, looking for Bluetooth devices needs it, too. |
| Bluetooth, nearby devices | Optional. Finds and controls devices over Bluetooth, and makes the phone a keyboard. |
| Infrared | Not asked for. Sends the codes of remote controls. |
| Phone | Optional. Shows both SIMs and the type of mobile network. |
| VPN connection | Android asks when you first start the packet capture, the firewall or the malware detection. |
| Usage access | Optional. *App data usage* needs it. You give it in Android's settings. |
| Notifications | Optional. Shows that a traffic tool, a terminal, a transfer or one of the servers is running, how far a transfer is, which new devices are around and which are connected, and warns of harmful hosts. |
| Storage | Android 8 and 9 only, for downloads from servers. |
| All files | Optional, and only in the first of the two builds. Lets the FTP server offer the whole storage instead of one folder, and the shell read it. |
| List of apps | Not asked for. Names and icons for the traffic tools. |
| Start with the phone | Not asked for. Brings the firewall, the malware detection and the search for new devices back. |

## What leaves the phone

Each service gets only what you look up, and your IP address. The overview, *Connection info* and the page of a device ask
for your public address and measure the delay to the internet while they are open. Other tools wait until you start them.

| Service | Used by |
|---|---|
| Cloudflare | Speed test, DNS over HTTPS, public IP, and pings to 1.1.1.1 while one of those pages is open |
| Google | Pings to 8.8.8.8 while one of those pages is open |
| ipify, Amazon | Public IP, if Cloudflare does not answer |
| ipwho.is | Provider and location of the public IP, address details, router locations |
| Cloudflare, Google, GitHub, Docker Hub, npm, Microsoft, Amazon | One request a minute while the overview is open, to see whether they answer |
| Team Cymru, through your DNS server | Network owners in traceroute |
| Whois servers | Whois |
| BeaconDB | Locating cell towers, after you press the button |
| GitLab, Spamhaus, GitHub | Lists of harmful hosts, once a day while the malware detection is on |
| GitHub | The list of infrared remotes, and each remote you try from it, after you ask for them. The names of makers and models too, and once a week if you turn that on |

Terminals and file servers connect straight to the server you enter, and to nobody else. What you save about them stays on
the phone. The same goes for the devices you control: commands go straight to them, and never through a maker's cloud. What a
TV or light has agreed with the phone is stored encrypted.

Captured packets, and the hosts that your apps contact, stay on the phone. The lists of harmful hosts are downloaded as a
whole and compared there. A capture leaves the app only when you share or save it.

## Limits

- Android allows four Wi-Fi scans every two minutes. *Wi-Fi scan throttling* in Developer options turns that off.
- An app without root cannot send raw packets, so there is no SYN scan and no monitor mode.
- Phones report only the towers their modem shares. Many list the current one and few details about its neighbours.
- The messages between the phone and a tower are out of reach for apps. Reading them takes root and a chipset that has a
  diagnostic port. What Android tells about cells and connections is all there.
- A 5G cell ID does not say how it is divided. The app assumes a 24-bit gNodeB number, the most common choice.
- Phones and laptops often use a random MAC address, which names no maker. Their open ports and names still tell some of them apart. One that
  keeps everything closed is *Probably phone or tablet*.
- Since version 11, Android tells no app the phone's own MAC address. You can copy it from the Wi-Fi settings once per
  network, and the app remembers it.
- Infrared is a one-way street: no device answers, so the app cannot tell whether a command has arrived, and it cannot search for
  devices that way.
- On Android 10 and 11, the search for new devices finds those with Bluetooth only while the app is open.
- Android has no official way for an app to connect or disconnect a headset. The app tries the unofficial one. Where the phone does not
  allow it, the app says so and opens Android's Bluetooth settings.
- Many Bluetooth devices change their address every few minutes. Without a name, nobody can tell whether such a device is a new one, so the app
  reports only those with a name.
- The malware detection finds apps by the hosts they contact. It does not examine the apps themselves.

## Building

You need JDK 17 or later and the Android SDK with `platforms;android-36.1` and `ndk;28.2.13676358`. Gradle fetches what is
missing once you have accepted the licences.

```sh
./gradlew assembleFullRelease       # app/build/outputs/apk/full/release/
./gradlew assemblePlayRelease       # app/build/outputs/apk/play/release/
./gradlew testFullDebugUnitTest     # add NETWORK_TOOLS_LIVE=1 to include the tests that use the internet
```

Written in Kotlin with Jetpack Compose. Protocols and scanning are in `core`, without Android code, so they run in plain
unit tests. `platform` holds what needs Android, `ui` the screens, and `cpp` the few lines of C that open a
terminal on the phone. `tools/build_oui.py` refreshes the list of MAC
address makers from the IEEE, `tools/build_models.py` the list of model names from Google Play, and `tools/build_remotes.py`
the infrared remotes.

A pushed tag also publishes the APK as a GitHub release.

## Libraries

- [JSch](https://github.com/mwiede/jsch), the fork by Matthias Wiedemann, for SSH and SFTP (BSD and ISC licences)
- [smbj](https://github.com/hierynomus/smbj) by Jeroen van Erp for SMB (Apache License 2.0), with
  [MBassador](https://github.com/bennidi/mbassador) and [SLF4J](https://www.slf4j.org/) (MIT licence)
- [Apache MINA SSHD](https://mina.apache.org/sshd-project/) for the SSH server (Apache License 2.0)
- [Bouncy Castle](https://www.bouncycastle.org/) for the ciphers that Android lacks (MIT licence)

## Names of makers and models

Downloaded only when you ask for them, and then kept on your phone:

- [bluetooth-numbers-database](https://github.com/NordicSemiconductor/bluetooth-numbers-database) by Nordic Semiconductor
- [usb.ids](https://github.com/usbids/usbids), the list of USB vendors and devices

## Pictures

The pictures in widgets and notifications are [Material icons](https://github.com/google/material-design-icons) by Google
(Apache License 2.0).

## Infrared codes

- The remotes in the app are a table of our own (`tools/remotes.txt`) and those parts of
  [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) that their authors have put into the public domain (CC0 1.0). The
  rest of that collection is downloaded only when you ask for it, and is then kept on your phone.

## Lists of harmful hosts

- [URLhaus](https://urlhaus.abuse.ch/) by abuse.ch, and a phishing list from OpenPhish, PhishTank and IPThreat, both
  prepared by [malware-filter](https://gitlab.com/malware-filter)
- [DROP](https://www.spamhaus.org/blocklists/do-not-route-or-peer/) by The Spamhaus Project
- [Threat Intelligence Feeds](https://github.com/hagezi/dns-blocklists) by HaGeZi
