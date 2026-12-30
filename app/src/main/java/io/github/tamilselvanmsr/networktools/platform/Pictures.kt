package io.github.tamilselvanmsr.networktools.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import io.github.tamilselvanmsr.networktools.MainActivity
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Quick

/** For notifications and widgets, which only take pictures from files. The app's own pages have the same ones. */
val GadgetKind.picture: Int
    get() = when (this) {
        GadgetKind.TV -> R.drawable.ic_kind_tv
        GadgetKind.BOX -> R.drawable.ic_kind_box
        GadgetKind.PROJECTOR -> R.drawable.ic_kind_projector
        GadgetKind.PLAYER -> R.drawable.ic_kind_player
        GadgetKind.SPEAKER -> R.drawable.ic_kind_speaker
        GadgetKind.HEADSET -> R.drawable.ic_kind_headset
        GadgetKind.LIGHT -> R.drawable.ic_kind_light
        GadgetKind.PLUG -> R.drawable.ic_kind_plug
        GadgetKind.FAN -> R.drawable.ic_kind_fan
        GadgetKind.AIR -> R.drawable.ic_kind_air
        GadgetKind.CLIMATE -> R.drawable.ic_kind_climate
        GadgetKind.CAMERA -> R.drawable.ic_kind_camera
        GadgetKind.VACUUM -> R.drawable.ic_kind_vacuum
        GadgetKind.COMPUTER -> R.drawable.ic_kind_computer
        GadgetKind.PHONE -> R.drawable.ic_kind_phone
        GadgetKind.WATCH -> R.drawable.ic_kind_watch
        GadgetKind.INPUT, GadgetKind.KEYBOARD -> R.drawable.ic_kind_keyboard
        GadgetKind.MOUSE -> R.drawable.ic_kind_mouse
        GadgetKind.TRACKPAD -> R.drawable.ic_kind_trackpad
        GadgetKind.GAMEPAD -> R.drawable.ic_kind_gamepad
        GadgetKind.PEN -> R.drawable.ic_kind_pen
        GadgetKind.CAR -> R.drawable.ic_kind_car
        GadgetKind.PRINTER -> R.drawable.ic_kind_printer
        GadgetKind.LOCK -> R.drawable.ic_kind_lock
        GadgetKind.SENSOR -> R.drawable.ic_kind_sensor
        GadgetKind.TRACKER -> R.drawable.ic_kind_tracker
        GadgetKind.HUB -> R.drawable.ic_kind_hub
        GadgetKind.OTHER -> R.drawable.ic_kind_device
    }

val Quick.picture: Int
    get() = when (this) {
        Quick.POWER -> R.drawable.ic_do_power
        Quick.QUIETER -> R.drawable.ic_do_quieter
        Quick.LOUDER -> R.drawable.ic_do_louder
        Quick.MUTE -> R.drawable.ic_do_mute
        Quick.PREVIOUS -> R.drawable.ic_do_previous
        Quick.PLAY -> R.drawable.ic_do_play
        Quick.NEXT -> R.drawable.ic_do_next
        Quick.DIMMER -> R.drawable.ic_do_dimmer
        Quick.BRIGHTER -> R.drawable.ic_do_brighter
        Quick.SLOWER, Quick.COOLER -> R.drawable.ic_do_less
        Quick.FASTER, Quick.WARMER -> R.drawable.ic_do_more
        Quick.UP -> R.drawable.ic_do_up
        Quick.DOWN -> R.drawable.ic_do_down
        Quick.LEFT -> R.drawable.ic_do_left
        Quick.RIGHT -> R.drawable.ic_do_right
        Quick.OK -> R.drawable.ic_do_ok
        Quick.BACK -> R.drawable.ic_do_back
        Quick.HOME -> R.drawable.ic_do_home
        Quick.NIGHT_LIGHT -> R.drawable.ic_scene_bedtime
        Quick.WARM_WHITE -> R.drawable.ic_kind_light
        Quick.DAYLIGHT -> R.drawable.ic_scene_sun
    }

/** Leads from a notification or a widget to a page of the app. */
fun Context.pageOf(tool: String, argument: String = ""): PendingIntent {
    // Android tells two intents apart by their address, and not by what they carry.
    val intent = Intent(this, MainActivity::class.java).setData(Uri.fromParts("page", "$tool $argument", null)).putExtra(MainActivity.PAGE, tool).putExtra(MainActivity.ARGUMENT, argument).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
    return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Android's own page for one Bluetooth device, with its buttons to disconnect and to forget it. Some makers have left the way there out. */
fun bluetoothDevicePage(address: String): Intent = Intent("com.android.settings.BLUETOOTH_DEVICE_DETAIL_SETTINGS").putExtra(":settings:show_fragment_args", Bundle().apply { putString("device_address", address) })

/** Android's own page for Bluetooth, for what it does not let other apps do. */
fun Context.openBluetoothSettings() {
    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }.onFailure { Toast.makeText(this, "Android did not open its Bluetooth settings", Toast.LENGTH_SHORT).show() }
}

/** Leads to where Android connects and disconnects this device. @param hint what to do there, or "" */
fun Context.openBluetoothDevice(address: String, hint: String = "") {
    if (hint.isNotEmpty()) Toast.makeText(applicationContext, hint, Toast.LENGTH_LONG).show()
    runCatching { startActivity(bluetoothDevicePage(address)) }.onFailure { openBluetoothSettings() }
}
