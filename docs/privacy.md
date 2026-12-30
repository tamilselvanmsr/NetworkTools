# Permissions and privacy

[← Back to the overview](../README.md)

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

Your scenes, the history of *Who's home*, the map of your Wi-Fi and the Bluetooth devices the phone has heard stay on the phone, too. Each of them can be
deleted in the app.

Captured packets, and the hosts that your apps contact, stay on the phone. The lists of harmful hosts are downloaded as a
whole and compared there. A capture leaves the app only when you share or save it.

## Permissions

| Permission | Why |
|---|---|
| Location | Android counts nearby Wi-Fi networks and cell towers as location. Only those two tools, *Connection info* and the saved networks (for the name of your Wi-Fi) ask for it. Up to Android 11, looking for Bluetooth devices needs it, too. |
| Bluetooth, nearby devices | Optional. Finds and controls devices over Bluetooth, and makes the phone a keyboard. |
| Infrared | Not asked for. Sends the codes of remote controls. |
| Microphone | Optional. Asked for when you first touch *Speak* on the remote of an Android TV. The phone listens from that touch until you stop, at most about 30 seconds, and what you say goes straight to your TV. The app keeps none of it. The TV passes it on to its own assistant. |
| Phone | Optional. Shows both SIMs and the type of mobile network. |
| VPN connection | Android asks when you first start the packet capture, the firewall or the malware detection. |
| Usage access | Optional. *App data usage* needs it. You give it in Android's settings. |
| Notifications | Optional. Shows that a traffic tool, a terminal, a transfer or one of the servers is running, how far a transfer is, which new devices are around and which are connected, who comes home and leaves, and which scene has started by itself, and warns of harmful hosts. |
| Storage | Android 8 and 9 only, for downloads from servers. |
| All files | Optional, and only in the first of the two builds. Lets the FTP server offer the whole storage instead of one folder, and the shell read it. |
| List of apps | Not asked for. Names and icons for the traffic tools. |
| Start with the phone | Not asked for. Brings the firewall, the malware detection, the search for new devices and the times of your scenes back. |
| Exact alarms | Optional. Starts scenes on the minute, and keeps the pauses of *Who's home*. Without it, Android may be some minutes late. |
| Vibration | Not asked for. For buttons, notifications and *Find my device*. |
