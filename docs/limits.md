# What Android does not allow

[← Back to the overview](../README.md)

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
