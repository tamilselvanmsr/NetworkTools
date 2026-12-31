# Remote control, scenes, widgets and the developer log

[← Back to the overview](../README.md)

The third page makes the phone a remote control. **Scan everything nearby** looks on the Wi-Fi and over Bluetooth at the same
time. Tap a device to get the buttons, sliders, colour wheel or touchpad that fit it. The volume keys of the phone work there,
too.

The top of the page says how many devices are **connected** and how many are **available**, for the Wi-Fi and for Bluetooth.
Below that, the page lists them in this order: *Connected now*, *My devices*, *Available, not connected*, and *Paired, not
connected*. Each device appears once. *Disconnect* is on the page of the device, and for those without a battery level or a power
button also in the list.

**Look around in the background**, near the end of the page, does the same by itself, also while the app is closed. A notification
names each new device, with a button to connect, pair or see its details. *Stop* in the notification or the switch on the page ends
it. The first look at a network only takes stock and reports nobody.

*Automatic* spares the battery: it looks every 30 seconds while devices come and go, and ever less often while nothing changes, down
to every 5 minutes. You can also choose a fixed time from 10 seconds to 10 minutes. With the screen off, the phone looks at most every
5 minutes, and with the battery saver every 10. Looks in the background listen lightly. *Look now* and *Scan everything nearby* use
all that the radios can do.

A device stays connected after you leave its page, and has a notification of its own, with its battery level, buttons for the volume or the power, and
*Disconnect*. Tap it to get to the device's page. Each device keeps its own icon there. None of
them takes up the island around the camera.

The phone **vibrates** with what you do: a click for each button, a stronger one for on and off, and a notch now and then while you drag a
slider or turn a dial. A device that connects is felt as a short and a long buzz, one that disconnects as a single shorter one, and a failure
as three quick ones. *Turn vibration off* is in the menu of every device's page.

| Way | Devices | The first time |
|---|---|---|
| **Wi-Fi** | *TVs and boxes:* Android TV and Google TV, Samsung, LG, Sony, Philips, Panasonic, Vizio, Roku, Fire TV, Chromecast, Kodi | Some TVs ask on the screen, or show a code to type in |
| | *Lights and plugs:* WiZ, Philips Hue, Yeelight, LIFX, Kasa, Tapo, Govee, Nanoleaf, Elgato, Shelly, Tasmota, WLED, Magic Home | Hue and Nanoleaf: press the button on the device. Tapo: the login of its app |
| | *Speakers and receivers:* Google Cast, Sonos and other UPnP players, Denon, Marantz, Yamaha, Onkyo, Pioneer, Bose SoundTouch | Nothing |
| **Bluetooth** | LED strips and bulbs (Lotus Lantern, Triones, LEDnetWF, Govee, iLink, SP110E, Playbulb and more), SwitchBot | Nothing, not even pairing |
| **Infrared** | TVs, boxes, fans, speakers, projectors, lights: 266 remotes come with the app, and about 2,000 more can be saved for offline use. Air conditioners by their makers' 17 schemes | Point and try until the device reacts |
| **Phone as keyboard** | Anything that takes a Bluetooth keyboard: TVs, consoles, computers. With a touchpad | Pair once |

- **Infrared remotes** finds the right codes: choose the device and its brand, and the app sends one power code after the other
  until you say that it reacted. After the codes of your brand it goes on with those of the brands from the same factory, and then with all
  others, since small brands often share a remote. It needs a phone with an infrared lamp, or a Broadlink hub.
- **Speech, apps and writing on an infrared remote:** infrared only carries buttons. If the box is on the Wi-Fi as well, touch *It is …* below the
  infrared remote to join the two. From then on the remote sends its buttons by infrared, and the rest over the Wi-Fi.
- **Change the buttons** of an infrared remote with the pen at the top: touch one to try it, copy its code, give it another meaning or another code, or delete it. Where a
  meaning is taken, the two buttons change places. Faint buttons have no code yet; touch one to paste a code or to search for it.
- **Find missing buttons** below an infrared remote sends the codes that are still free, one by one, and you say when something happens. That way you find
  buttons whose codes nobody has published. A code may also open a menu or change a setting, so stop when that is not what you want.
- **Deep search** is for a TV or box that no list knows, such as many small brands. The app makes up power codes from the addresses and commands that real
  TVs have, about nine a second, for up to 17 minutes. Turn the TV on by its own button, lay the phone in front of it, and touch the large button as soon
  as the TV goes off. Up to eight questions then find the right code. It only ever sends power codes.
- **Boxes in India:** Airtel Digital TV, Tata Play and d2h come with the app. Nobody has published codes for Jio, Dish TV, Sun Direct and the Airtel
  Xstream box. Boxes with Android TV need no infrared: the app controls them over the Wi-Fi.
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
- The card with the **names** fetches two public lists from GitHub (about 1.1 MB): the official numbers of Bluetooth, and those of
  USB devices. With them, the app names more makers, services and models. Tap it to check for new ones, or to do that once a week.
- **Headsets and speakers** get a page with volume, playback and battery. Both addresses of a headset that speaks the old and the new
  kind of Bluetooth, such as those by Jabra, appear as one device.
- Bluetooth devices that the app does not know can be opened as well: it lists the values that they let anybody read and write.
  Thermometers and sensors show what they measure without a connection.

Some devices only obey their maker's app, such as those by Tuya (Smart Life) and Xiaomi, which want a secret key, and those that
belong to Apple Home or Matter. The app shows them with the reason. It does not break into anything: what asks for a
confirmation or a login gets one from you.

## What stays connected

- **Connected now** lists what really is connected at this moment. Your devices on the Wi-Fi move there by themselves as soon as they answer while the
  Control page is open, and each gets a quiet notification.
- **Without Wi-Fi,** the app rests: it tries nothing, and sends nothing over mobile data. The devices go back to *My devices* and say *Not on your Wi-Fi*.
  When the phone is back and you open the app, those that were connected before come back.
- **Disconnect** counts until you open the page of that device again.
- A device that does not answer for a minute, such as a lamp behind a wall switch, goes back to *My devices* as well.

## Android TV and Google TV

These often answer in two ways at the same address. That is one TV, so the app shows one device, and its page lets you choose the way. Each way has
an icon at the top of the page, and the cards before you pair say what it is good for. **Android TV remote** wants a code from the screen once, and then has all the buttons, the apps and speech.
**Google Cast** needs no code, but only controls the volume and what was sent to it.

The code only appears on the TV after you touch **Connect and pair** on its page. The same goes for all devices that ask something first, such as TVs by
Samsung, LG and Sony, the bridge of Philips Hue, and Tapo. Everything else, Google Cast included, connects as soon as you open its page.

- **The whole remote fits into the window.** *123* puts the numbers in the place of the arrows, and *Apps* shows all apps. Volume and channels stand beside
  the arrows, and the apps that your TV has in a row below. What few people need, such as the coloured buttons, stands further down.
- **Apps in colour are on your TV, grey ones are not, or nobody knows yet.** An Android TV never tells a remote what it has. The app remembers what it has
  seen, and *Find* opens each of the others for a moment to find out. A touch on a grey one opens it, or its page in the Play Store.
- **Speak** passes what you say into the phone on to the TV's assistant. That takes about a second to open and to silence the film. The phone
  vibrates and shows *Speak now* when it is ready. It ends by itself about two seconds after your last word, or when the TV has heard enough. Then the microphone
  is off, and the TV looks for the answer.
- **Apps:** Google has broken the common way to open an app by its name. The app therefore uses the link that each app has of its own, looks on the TV
  whether the right one has come up, and tries the next way if not. What has worked is used first the next time.
- **Apps that the TV does not have:** some TVs hang up when nobody there knows a link. The app then connects again by itself and never sends that link
  to this TV again. An app that does not open in any way moves to the end of the list as *Not on this TV*, and a touch shows its page in the TV's
  Play Store, if the TV allows it. Once it comes up on the TV, the mark goes away.
- **A short touch is a short press, and holding a button is a long one.** Hold *OK* for the options of an app on the home screen. *Menu* only does
  something inside some apps, and boxes without a tuner ignore the buttons for channels, inputs and teletext.

## Scenes

A scene puts several devices into place with one touch: *Film night* turns the TV on, dims the lamp and stops the fan. Set your devices
the way you like them, touch **New scene** on the Control page, and tick each device that belongs to it. The scene then keeps it as it is now.

Touch the name of a device for everything it can do. Its own page opens, with colours, warmth, light scenes such as *Warm white*, *Daylight* or
*Night light*, volume, inputs, apps, the temperature of an air conditioner and every button. Whatever you touch there becomes a part of the scene,
and stands at the top as a word that you can take away again. While *Show it on the device* is on, the device follows at once.

Every scene has a large button at the top of the Control page and in a widget of its own. **The first touch starts it, the next one puts everything
back** the way it was. If you have turned one of the devices on or off yourself since, or after 16 hours, the touch starts the scene again. Where the
app cannot know how a device was before, it turns off what the scene has turned on, and leaves the rest alone.

The button shows how many devices have followed, and names those that did not answer. A TV that sleeps gets a wake-up call first, which
can take half a minute. A device with a single button for on and off is only switched when it says whether it is on. Infrared devices never
say that, so the scene presses the buttons that you choose.

A scene can also start by itself:

- **At a time of the day**, on the days you choose. Android may be up to ten minutes late, or later while the phone sleeps, unless you allow
  exact alarms.
- **When you come home**, which means when this phone joins your home Wi-Fi after at least 15 minutes away. It only happens between two
  times that you choose, so that no light goes on at night. The app knows your home by its router, and needs no location for that.

A quiet notification then says what has happened. Your devices have to be reachable from this phone: a scene at 23:00 does nothing at
home while you are elsewhere.

## Widgets

Four widgets for the home screen. *Widgets*, among the cards of the Control page, shows how they look and adds them.

| Widget | What it shows and does |
|---|---|
| **My devices** | How many devices are connected and available: your own that answer, others on the network, and Bluetooth devices in range. Those that do not answer come last. One line for each, with its state, its battery and the buttons it needs most |
| **Remote** | The remote control of one device. The arrow goes on to the next one |
| **Scenes** | One large button for each scene, with what has become of it |
| **Network** | The connection, the delay to the router and to the internet, how many devices are online, and the last speed test |

The buttons also work while the app is closed. While it runs, the widgets are always up to date. Otherwise they look every half an
hour, or when you touch the arrow.

## Developer log

At the end of the Control page and of every device's page, the app writes down what goes back and forth: searches, pairing and
connecting, each order, the exact bytes, codes and messages, the port and the way they went, and what came back. The panel there shows the latest lines, sifts them by what was sent, received or failed, and pauses the log. *Search and share
the whole log* leads to all of it, where you can also filter by device and share it as a file.

Passwords, keys and typed text are never written down. The log stays in memory: it holds the last 2,000 lines and ends with the app.
