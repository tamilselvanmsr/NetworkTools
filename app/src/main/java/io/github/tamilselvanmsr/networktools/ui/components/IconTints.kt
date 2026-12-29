package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.tamilselvanmsr.networktools.ui.theme.Tint

/** What belongs together has the same colour: radio is blue and teal, protection green, time yellow, danger red. */
private val tints: Map<String, Tint> = buildMap {
    fun add(tint: Tint, names: String) = names.split(' ').forEach { put(it, tint) }
    add(Tint.BLUE, "Wifi WifiFind SettingsEthernet Tv Computer Language Info Bluetooth BluetoothConnected Description Android Article Laptop DesktopWindows Bedtime Work Input NetworkWifi MenuBook")
    add(Tint.TEAL, "Lan Hub Devices DevicesOther AccountTree WifiTethering Route Router Air WaterDrop Public Explore TravelExplore Cloud CloudDownload CloudOff Image")
    add(Tint.INDIGO, "Dns Storage NetworkPing SettingsRemote LiveTv Keyboard CallReceived Badge Numbers Smartphone PhoneAndroid NetworkCheck Functions PictureAsPdf")
    add(Tint.VIOLET, "Radar Speaker GraphicEq Sensors Headphones Headset MusicNote Audiotrack Business Fingerprint Apps Extension GridOn AltRoute AudioFile")
    add(Tint.GREEN, "Shield Security Power PowerSettingsNew BatteryFull CheckCircle Payments Verified Home PlayArrow SignalCellularAlt VerifiedUser Eco Map")
    add(Tint.ORANGE, "CellTower Speed SwapVert Radio CallMade Thermostat SettingsInputAntenna Upload DriveFolderUpload Factory Bolt Cast Memory DeveloperBoard Code Archive FolderZip")
    add(Tint.YELLOW, "Folder Lightbulb EmojiObjects Key VpnKey Lock Schedule Timer Event History Star LockOpen Password WbSunny Notifications Restaurant")
    add(Tint.PINK, "ManageSearch Search Print Videocam SportsEsports DataUsage Album Slideshow Person Movie VideoFile Watch Category AutoAwesome Vibration")
    add(Tint.RED, "GppMaybe Block Warning Error LocationOn BugReport Flag FiberManualRecord RadioButtonChecked Report")
    add(Tint.LIME, "Terminal Calculate Straighten AspectRatio Label Update SocialDistance Tune Cable")
    add(Tint.SLATE, "DeviceUnknown Settings HelpOutline InsertDriveFile FilterAlt")
}
private val others = listOf(Tint.BLUE, Tint.TEAL, Tint.VIOLET, Tint.ORANGE, Tint.PINK, Tint.INDIGO, Tint.LIME, Tint.GREEN)

/** The colour of a picture, the same everywhere in the app. */
val ImageVector.tint: Tint
    get() {
        val short = name.substringAfterLast('.')
        return tints[short] ?: others[Math.floorMod(short.hashCode(), others.size)]
    }
