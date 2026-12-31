package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Eject
import androidx.compose.material.icons.rounded.EmojiObjects
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputHdmi
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.control.AcMode
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Paint
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.ui.theme.Tint

/** Three blades that look right while they turn, too. The icon set has none. */
val FanIcon: ImageVector by lazy {
    ImageVector.Builder("Fan", 24.dp, 24.dp, 24f, 24f).apply {
        for (blade in 0..2) group(rotate = blade * 120f, pivotX = 12f, pivotY = 12f) {
            path(fill = SolidColor(Color.Black)) {
                moveTo(11.5f, 9.5f)
                curveTo(9.6f, 8f, 8.7f, 5.2f, 10f, 3.3f)
                curveTo(11.3f, 1.4f, 15f, 1.6f, 16f, 3.8f)
                curveTo(16.9f, 5.9f, 15.4f, 8.3f, 13.4f, 9.8f)
                curveTo(12.8f, 9.5f, 12.2f, 9.4f, 11.5f, 9.5f)
                close()
            }
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(13.6f, 12f)
            arcTo(1.6f, 1.6f, 0f, true, true, 10.4f, 12f)
            arcTo(1.6f, 1.6f, 0f, true, true, 13.6f, 12f)
            close()
        }
    }.build()
}

val GadgetKind.icon: ImageVector
    get() = when (this) {
        GadgetKind.TV -> Icons.Rounded.Tv
        GadgetKind.BOX -> Icons.Rounded.LiveTv
        GadgetKind.SPEAKER -> Icons.Rounded.Speaker
        GadgetKind.HEADSET -> Icons.Rounded.Headphones
        GadgetKind.LIGHT -> Icons.Rounded.EmojiObjects
        GadgetKind.PLUG -> Icons.Rounded.Power
        GadgetKind.FAN -> FanIcon
        GadgetKind.AIR -> Icons.Rounded.AcUnit
        GadgetKind.PROJECTOR -> Icons.Rounded.Slideshow
        GadgetKind.PLAYER -> Icons.Rounded.Album
        GadgetKind.CLIMATE -> Icons.Rounded.Thermostat
        GadgetKind.CAMERA -> Icons.Rounded.Videocam
        GadgetKind.VACUUM -> Icons.Rounded.CleaningServices
        GadgetKind.COMPUTER -> Icons.Rounded.Computer
        GadgetKind.PHONE -> Icons.Rounded.Smartphone
        GadgetKind.WATCH -> Icons.Rounded.Watch
        GadgetKind.INPUT, GadgetKind.KEYBOARD -> Icons.Rounded.Keyboard
        GadgetKind.MOUSE -> Icons.Rounded.Mouse
        GadgetKind.TRACKPAD -> Icons.Rounded.TouchApp
        GadgetKind.GAMEPAD -> Icons.Rounded.SportsEsports
        GadgetKind.PEN -> Icons.Rounded.Draw
        GadgetKind.CAR -> Icons.Rounded.DirectionsCar
        GadgetKind.PRINTER -> Icons.Rounded.Print
        GadgetKind.LOCK -> Icons.Rounded.Lock
        GadgetKind.SENSOR -> Icons.Rounded.Sensors
        GadgetKind.TRACKER -> Icons.Rounded.LocationOn
        GadgetKind.HUB -> Icons.Rounded.Hub
        GadgetKind.OTHER -> Icons.Rounded.DevicesOther
    }

/** Each kind keeps its colour on every page, so that lists are quick to read. */
val GadgetKind.tint: Tint
    get() = when (this) {
        GadgetKind.TV -> Tint.BLUE
        GadgetKind.BOX -> Tint.INDIGO
        GadgetKind.SPEAKER, GadgetKind.HEADSET -> Tint.VIOLET
        GadgetKind.PHONE -> Tint.GREEN
        GadgetKind.WATCH -> Tint.PINK
        GadgetKind.COMPUTER -> Tint.INDIGO
        GadgetKind.INPUT, GadgetKind.KEYBOARD, GadgetKind.MOUSE, GadgetKind.TRACKPAD, GadgetKind.PEN -> Tint.TEAL
        GadgetKind.GAMEPAD -> Tint.PINK
        GadgetKind.CAR -> Tint.ORANGE
        GadgetKind.PRINTER -> Tint.OLIVE
        GadgetKind.LOCK -> Tint.RED
        GadgetKind.SENSOR -> Tint.ORANGE
        GadgetKind.TRACKER -> Tint.LIME
        GadgetKind.LIGHT -> Tint.YELLOW
        GadgetKind.PLUG -> Tint.GREEN
        GadgetKind.FAN -> Tint.TEAL
        GadgetKind.AIR -> Tint.BLUE
        GadgetKind.PROJECTOR, GadgetKind.PLAYER -> Tint.PINK
        GadgetKind.CLIMATE -> Tint.ORANGE
        GadgetKind.HUB -> Tint.LIME
        GadgetKind.CAMERA -> Tint.RED
        GadgetKind.VACUUM -> Tint.OLIVE
        GadgetKind.OTHER -> Tint.SLATE
    }

/** The colour that people know an app by. Others get one from their name, which stays the same. */
fun appColor(name: String): Color = when (name.lowercase().filter { it.isLetterOrDigit() || it == '+' }) {
    "youtube" -> Color(0xFFE62117)
    "youtubemusic" -> Color(0xFFC4001D)
    "netflix" -> Color(0xFFB20710)
    "primevideo", "amazonprimevideo", "prime" -> Color(0xFF0F79AF)
    "disney+", "disneyplus" -> Color(0xFF0E2A7B)
    "jiohotstar", "hotstar", "disney+hotstar" -> Color(0xFF1F2A8A)
    "sonyliv" -> Color(0xFFD98200)
    "zee5" -> Color(0xFF7A2BBF)
    "spotify", "spotifymusicandpodcasts" -> Color(0xFF1AA34A)
    "appletv", "appletv+" -> Color(0xFF3A3A3C)
    "plex" -> Color(0xFFE5A00D)
    "kodi" -> Color(0xFF1787B5)
    "vlc" -> Color(0xFFE67300)
    "stremio" -> Color(0xFF6A4FBF)
    "twitch" -> Color(0xFF8A44F0)
    "hbomax", "max" -> Color(0xFF4B1FA8)
    "hulu" -> Color(0xFF149E62)
    "smarttube" -> Color(0xFFB3362B)
    "jellyfin" -> Color(0xFF8456B8)
    "playstore" -> Color(0xFF0B8060)
    "settings" -> Color(0xFF5B6675)
    else -> Color(0xFF000000.toInt() or Paint.rgb((name.hashCode() and 0xFFFF) % 360f, 0.55f, 0.62f))
}

/** A plain picture for the few apps that everybody would draw the same way. The others go by their first letter. */
fun appPicture(name: String): ImageVector? = when (name.lowercase()) {
    "youtube" -> Icons.Rounded.PlayArrow
    "youtube music", "spotify" -> Icons.Rounded.MusicNote
    "play store" -> Icons.Rounded.Shop
    "settings" -> Icons.Rounded.Settings
    else -> null
}

/** How the phone reaches a device. */
val Way.path: Pair<String, Tint>
    get() = when (this) {
        Way.INFRARED -> "Infrared" to Tint.RED
        Way.BLUETOOTH, Way.KEYBOARD, Way.SOUND -> "Bluetooth" to Tint.INDIGO
        else -> "Wi-Fi" to Tint.TEAL
    }

/** What a way can do, as a picture. A device with several ways shows one for each. */
val Way.icon: ImageVector
    get() = when (this) {
        Way.ANDROID_TV, Way.SAMSUNG, Way.LG, Way.ROKU, Way.FIRE_TV, Way.VIZIO, Way.SONY, Way.PHILIPS, Way.PANASONIC -> Icons.Rounded.SettingsRemote
        Way.CAST -> Icons.Rounded.Cast
        Way.RENDERER -> Icons.AutoMirrored.Rounded.QueueMusic
        Way.KODI -> Icons.Rounded.Movie
        Way.DENON, Way.YAMAHA, Way.ONKYO, Way.SOUNDTOUCH -> Icons.Rounded.Speaker
        Way.WIZ, Way.YEELIGHT, Way.LIFX, Way.MAGIC_HOME, Way.GOVEE, Way.WLED, Way.HUE, Way.NANOLEAF, Way.ELGATO -> Icons.Rounded.EmojiObjects
        Way.KASA, Way.TAPO, Way.TASMOTA, Way.SHELLY -> Icons.Rounded.Power
        Way.BROADLINK -> Icons.Rounded.Hub
        Way.BLUETOOTH -> Icons.Rounded.Bluetooth
        Way.INFRARED -> Icons.Rounded.Sensors
        Way.KEYBOARD -> Icons.Rounded.Keyboard
        Way.SOUND -> Icons.Rounded.Headphones
    }

val Way.tint: Tint
    get() = when (icon) {
        Icons.Rounded.SettingsRemote -> Tint.BLUE
        Icons.Rounded.Cast -> Tint.ORANGE
        Icons.AutoMirrored.Rounded.QueueMusic, Icons.Rounded.Movie -> Tint.PINK
        Icons.Rounded.Speaker, Icons.Rounded.Headphones -> Tint.VIOLET
        Icons.Rounded.EmojiObjects -> Tint.YELLOW
        Icons.Rounded.Power -> Tint.GREEN
        Icons.Rounded.Hub -> Tint.LIME
        Icons.Rounded.Sensors -> Tint.RED
        Icons.Rounded.Keyboard -> Tint.TEAL
        else -> Tint.INDIGO
    }

/** What a way is good for, next to the others of the same device. */
val Way.purpose: String
    get() = when (this) {
        Way.ANDROID_TV -> "All buttons, apps and speech"
        Way.SAMSUNG, Way.LG, Way.ROKU, Way.FIRE_TV, Way.VIZIO, Way.SONY, Way.PHILIPS, Way.PANASONIC -> "The buttons of its remote"
        Way.CAST -> "Volume, and what is cast to it"
        Way.RENDERER -> "Volume, and the music it plays"
        Way.KODI -> "Films and music in Kodi"
        Way.DENON, Way.YAMAHA, Way.ONKYO, Way.SOUNDTOUCH -> "Volume, inputs and playback"
        Way.WIZ, Way.YEELIGHT, Way.LIFX, Way.MAGIC_HOME, Way.GOVEE, Way.WLED, Way.HUE, Way.NANOLEAF, Way.ELGATO -> "Its light"
        Way.KASA, Way.TAPO, Way.TASMOTA, Way.SHELLY -> "On, off and more"
        Way.BROADLINK -> "Sends for other remotes"
        Way.BLUETOOTH -> "Direct, without a network"
        Way.INFRARED -> "Works without a network, but never answers"
        Way.KEYBOARD -> "This phone as its keyboard"
        Way.SOUND -> "Sound from this phone"
    }

/** A small round badge for a way, for places without room for its name. */
@Composable
fun WayBadge(way: Way, modifier: Modifier = Modifier) {
    Box(modifier.size(22.dp).background(way.tint.background, CircleShape), contentAlignment = Alignment.Center) { Icon(way.icon, contentDescription = way.label, tint = way.tint.content, modifier = Modifier.size(13.dp)) }
}

@Composable
fun KindTile(kind: GadgetKind, modifier: Modifier = Modifier, size: Dp = 40.dp, dimmed: Boolean = false) {
    IconTile(kind.icon, modifier, size = size, dimmed = dimmed, tint = kind.tint)
}

val AcMode.icon: ImageVector
    get() = when (this) {
        AcMode.COOL -> Icons.Rounded.AcUnit
        AcMode.HEAT -> Icons.Rounded.LightMode
        AcMode.DRY -> Icons.Rounded.WaterDrop
        AcMode.FAN -> Icons.Rounded.Air
        AcMode.AUTO -> Icons.Rounded.AutoMode
    }

/** The usual picture for a button. Null for those that go by a word. */
@Suppress("DEPRECATION")
val Key.icon: ImageVector?
    get() = when (this) {
        Key.POWER, Key.POWER_ON, Key.POWER_OFF -> Icons.Rounded.PowerSettingsNew
        Key.VOLUME_UP -> Icons.AutoMirrored.Rounded.VolumeUp
        Key.VOLUME_DOWN -> Icons.AutoMirrored.Rounded.VolumeDown
        Key.MUTE -> Icons.AutoMirrored.Rounded.VolumeOff
        Key.BACK -> Icons.AutoMirrored.Rounded.ArrowBack
        Key.HOME -> Icons.Rounded.Home
        Key.UP -> Icons.Rounded.KeyboardArrowUp
        Key.DOWN -> Icons.Rounded.KeyboardArrowDown
        Key.LEFT -> Icons.AutoMirrored.Rounded.KeyboardArrowLeft
        Key.RIGHT -> Icons.AutoMirrored.Rounded.KeyboardArrowRight
        Key.OK -> Icons.Rounded.RadioButtonChecked
        Key.CHANNEL_UP -> Icons.Rounded.KeyboardDoubleArrowUp
        Key.CHANNEL_DOWN -> Icons.Rounded.KeyboardDoubleArrowDown
        Key.MENU -> Icons.Rounded.Menu
        Key.EXIT -> Icons.AutoMirrored.Rounded.ExitToApp
        Key.INFO -> Icons.Rounded.Info
        Key.GUIDE -> Icons.Rounded.ViewList
        Key.SOURCE -> Icons.Rounded.Input
        Key.SETTINGS -> Icons.Rounded.Settings
        Key.SEARCH -> Icons.Rounded.Search
        Key.ASSISTANT -> Icons.Rounded.Mic
        Key.APPS -> Icons.Rounded.Apps
        Key.PLAY, Key.PLAY_PAUSE -> Icons.Rounded.PlayArrow
        Key.PAUSE -> Icons.Rounded.Pause
        Key.STOP -> Icons.Rounded.Stop
        Key.NEXT -> Icons.Rounded.SkipNext
        Key.PREVIOUS -> Icons.Rounded.SkipPrevious
        Key.REWIND -> Icons.Rounded.FastRewind
        Key.FORWARD -> Icons.Rounded.FastForward
        Key.RECORD -> Icons.Rounded.FiberManualRecord
        Key.EJECT -> Icons.Rounded.Eject
        Key.LAST -> Icons.Rounded.Replay
        Key.SUBTITLE -> Icons.Rounded.Subtitles
        Key.AUDIO -> Icons.Rounded.Audiotrack
        Key.PICTURE -> Icons.Rounded.Tune
        Key.ASPECT -> Icons.Rounded.AspectRatio
        Key.LIVE_TV -> Icons.Rounded.LiveTv
        Key.SPEED, Key.FAN_ONLY -> Icons.Rounded.Air
        Key.SWING -> Icons.Rounded.SwapHoriz
        Key.REVERSE -> Icons.Rounded.SwapVert
        Key.TIMER -> Icons.Rounded.Timer
        Key.MODE, Key.AUTO -> Icons.Rounded.AutoMode
        Key.SLEEP, Key.NIGHT -> Icons.Rounded.Bedtime
        Key.BOOST -> Icons.Rounded.KeyboardDoubleArrowUp
        Key.LIGHT -> Icons.Rounded.EmojiObjects
        Key.NATURAL -> Icons.Rounded.Park
        Key.BRIGHTER -> Icons.Rounded.BrightnessHigh
        Key.DIMMER -> Icons.Rounded.BrightnessLow
        Key.COOL -> Icons.Rounded.AcUnit
        Key.HEAT -> Icons.Rounded.LightMode
        Key.DRY -> Icons.Rounded.WaterDrop
        Key.BLUETOOTH -> Icons.Rounded.Bluetooth
        Key.EQUALIZER -> Icons.Rounded.Equalizer
        Key.FREEZE -> Icons.Rounded.AcUnit
        Key.TELETEXT -> Icons.Rounded.Article
        Key.USB -> Icons.Rounded.Usb
        Key.HDMI -> Icons.Rounded.SettingsInputHdmi
        else -> null
    }

/** Buttons that are coloured on the remote control itself. */
val Key.color: Color?
    get() = when (this) {
        Key.RED -> Color(0xFFE5484D)
        Key.GREEN -> Color(0xFF2E9E50)
        Key.YELLOW -> Color(0xFFD19A00)
        Key.BLUE -> Color(0xFF3B82F6)
        Key.NETFLIX -> Color(0xFFD5232D)
        Key.YOUTUBE -> Color(0xFFE5383B)
        Key.PRIME -> Color(0xFF1591C9)
        Key.DISNEY -> Color(0xFF4C66C9)
        Key.POWER, Key.POWER_OFF, Key.RECORD -> Color(0xFFE5484D)
        Key.POWER_ON -> Color(0xFF2E9E50)
        else -> null
    }
