package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Factory
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SocialDistance
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.ui.graphics.vector.ImageVector

/** The picture beside a fact, the same everywhere in the app. Null for facts that have none. */
fun factIcon(label: String): ImageVector? = with(Icons.Rounded) {
    when (label) {
        "IPv4", "IP address", "Address", "Seen by the app as", "First host", "Last host", "Source", "Destination" -> SettingsEthernet
        "IPv6" -> Hub
        "Public IPv4", "Public IPv6", "Reachable", "Server" -> Public
        "Gateway", "IPv6 gateway", "Router" -> Router
        "Subnet", "Network", "Part of", "Broadcast", "Tracking area", "Location area" -> Lan
        "Mask", "Wildcard", "Prefix" -> GridOn
        "Room for", "Usable hosts", "Connected devices" -> Devices
        "DNS", "DNS name", "Private DNS", "Name servers", "Names", "Server name" -> Dns
        "Search domains" -> Search
        "DHCP server" -> AccountTree
        "MTU", "Bandwidth", "Size", "Total length" -> Straighten
        "Interface" -> DeveloperBoard
        "MAC address", "BSSID", "Hardware address" -> Memory
        "MAC registered to", "Manufacturer", "Maker" -> Factory
        "Type", "Kind", "What it is" -> Category
        "Status", "State", "Result" -> CheckCircle
        "Billing" -> Payments
        "Way" -> SettingsRemote
        "Sent by" -> Hub
        "Temperature" -> Thermostat
        "Humidity" -> WaterDrop
        "Power" -> Bolt
        "Battery" -> BatteryFull
        "Kind of address", "Second address" -> Fingerprint
        "Speaks" -> Bluetooth
        "Connected for", "Takes connections" -> Link
        "Signal then" -> SignalCellularAlt
        "Sample rate", "Steps of volume" -> GraphicEq
        "Resolution" -> AspectRatio
        "Sound" -> GraphicEq
        "Proxy" -> Icons.AutoMirrored.Rounded.AltRoute
        "System estimate", "Link speed", "Fastest possible" -> Speed
        "Signal", "Wi-Fi signal" -> SignalCellularAlt
        "Channel", "Band", "Frequency", "Channel number", "Combined carriers" -> Radio
        "Standard", "Multi-link", "Wi-Fi" -> Wifi
        "Antenna streams" -> SettingsInputAntenna
        "Roaming" -> WifiTethering
        "Good at", "Fastest this cell can do", "Likely with this signal" -> Speed
        "Strength", "Signal in percent", "RSRP", "RSRQ", "SS-RSRP", "SS-RSRQ", "CSI-RSRP", "CSI-RSRQ", "ASU", "Received power" -> SignalCellularAlt
        "SINR (RSSNR)", "SS-SINR", "CSI-SINR", "Noise and interference", "Ec/No", "RSSI", "Channel quality (CQI)", "Bit error class" -> GraphicEq
        "Cell is busy" -> DataUsage
        "To the mast", "Timing advance" -> SocialDistance
        "Operator" -> Business
        "Technology", "Use" -> CellTower
        "Security", "Security patch", "Protected management", "WPS", "Signing" -> Security
        "Encryption", "Cipher", "Private DNS server" -> Lock
        "Key", "Sign-in", "Signature", "Passpoint" -> Key
        "SHA-256", "Serial", "Identifier" -> Fingerprint
        "Provider", "Organisation", "Registrar", "Issued by", "Registrant" -> Business
        "Location", "Country", "Coordinates" -> LocationOn
        "Distance", "Distance to mast" -> SocialDistance
        "Time zone", "Up for", "Lasted", "Time on it" -> Schedule
        "Times connected" -> Numbers
        "Known from" -> Icons.AutoMirrored.Rounded.ManageSearch
        "Best so far" -> Speed
        "MAC of this phone" -> Memory
        "Internet" -> Public
        "Received", "Download", "Mobile received", "Bytes received" -> Icons.AutoMirrored.Rounded.CallReceived
        "Sent", "Upload", "Mobile sent", "Bytes sent" -> Icons.AutoMirrored.Rounded.CallMade
        "Name", "Local name", "AP name", "Computer", "Title", "Issued to", "Host" -> Badge
        "Model", "Device" -> PhoneAndroid
        "Android", "Platform", "App" -> Android
        "Version", "Firmware", "Software", "Updated" -> Update
        "Hardware", "Chipset hints" -> DeveloperBoard
        "Password" -> Key
        "Connected since", "First connected", "That connection began", "First seen", "Created", "Valid from", "Started" -> Event
        "Last connected", "Last seen", "Expires", "Valid until", "Last activity" -> History
        "Found by" -> Icons.AutoMirrored.Rounded.ManageSearch
        "Hop limit", "Time", "Time to live" -> Timer
        "Workgroup" -> AccountTree
        "Contact" -> Person
        "Description", "About", "Meaning", "Details", "Details of it" -> Description
        "Services", "Protocol", "Service" -> Cloud
        "Port", "Source port", "Destination port" -> Numbers
        "Flags" -> Flag
        "Network code", "eNodeB", "gNodeB", "NodeB", "BTS", "Cell ID", "5G cell ID", "Sector", "Physical cell ID" -> CellTower
        "In use" -> VpnKey
        "Packets" -> DataUsage
        "Process" -> Terminal
        "Checked with" -> NetworkCheck
        "Goes to", "Goes from", "Block", "Used for", "Defined in" -> Calculate
        "Active connections", "Open sockets" -> Cable
        "Total connections" -> Functions
        "Blocked" -> Block
        "Harmful" -> GppMaybe
        "Dropped packets" -> FilterAlt
        "DNS server" -> Dns
        "DNS queries" -> Search
        "Heap usage" -> Memory
        "Memory usage" -> Storage
        "Capture file", "File" -> Description
        "Tags" -> Icons.AutoMirrored.Rounded.Label
        else -> null
    }
}
