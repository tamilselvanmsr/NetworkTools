package io.github.tamilselvanmsr.networktools.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Quick
import io.github.tamilselvanmsr.networktools.core.control.Scene
import io.github.tamilselvanmsr.networktools.core.control.SceneLook
import io.github.tamilselvanmsr.networktools.core.control.SceneStep
import io.github.tamilselvanmsr.networktools.core.control.Tile
import io.github.tamilselvanmsr.networktools.core.control.Tiles
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.bitRateText
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.millis
import io.github.tamilselvanmsr.networktools.ui.screens.HomeTab

/** Draws the widgets. The home screen shows them, so they are made of the few parts that it can take. */
class WidgetViews(private val context: Context) {
    private fun layout(id: Int) = RemoteViews(context.packageName, id)

    private fun order(action: String, argument: String, extra: String = ""): PendingIntent {
        // In front, so that a button acts at once and not when the phone finds the time.
        val intent = Intent(context, WidgetOrders::class.java).setAction(action).setData(Uri.fromParts("widget", "$argument $extra", null)).putExtra(WidgetOrders.ARGUMENT, argument).putExtra(WidgetOrders.EXTRA, extra).addFlags(if (action == WidgetOrders.RENEW) 0 else Intent.FLAG_RECEIVER_FOREGROUND)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** To where Android connects and disconnects this device. A widget may open a page, but not one after the other. */
    private fun android(address: String): PendingIntent {
        val own = bluetoothDevicePage(address)
        val intent = if (own.resolveActivity(context.packageManager) != null) own else Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        // Android does not look at the extras when it compares two of these, so the number has to tell them apart.
        return PendingIntent.getActivity(context, address.hashCode(), intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun RemoteViews.shows(id: Int, isShown: Boolean) = setViewVisibility(id, if (isShown) View.VISIBLE else View.GONE)

    private fun RemoteViews.button(id: Int, picture: Int, label: String, action: PendingIntent) {
        shows(id, true)
        setImageViewResource(id, picture)
        setContentDescription(id, label)
        setOnClickPendingIntent(id, action)
    }

    /** The picture of a device, bright while it is on or connected. */
    private fun RemoteViews.face(kind: GadgetKind, isBright: Boolean) {
        setImageViewResource(R.id.icon_on, kind.picture)
        setImageViewResource(R.id.icon_off, kind.picture)
        shows(R.id.icon_on, isBright)
        shows(R.id.icon_off, !isBright)
        setInt(R.id.face, "setBackgroundResource", if (isBright) R.drawable.widget_face_on else R.drawable.widget_face_off)
    }

    fun devices(tiles: List<Tile>, width: Int, height: Int, isBusy: Boolean): RemoteViews = layout(R.layout.widget_devices).apply {
        setTextViewText(R.id.title, if (tiles.isEmpty()) "My devices" else Tiles.headline(tiles))
        setTextViewText(R.id.time, clock(System.currentTimeMillis()))
        setOnClickPendingIntent(R.id.head, context.pageOf(HomeTab.CONTROL.name))
        setOnClickPendingIntent(R.id.refresh, order(WidgetOrders.RENEW, WidgetKind.DEVICES.name))
        shows(R.id.refresh, !isBusy)
        shows(R.id.busy, isBusy)
        shows(R.id.empty, tiles.isEmpty())
        setOnClickPendingIntent(R.id.empty, context.pageOf(HomeTab.CONTROL.name))
        removeAllViews(R.id.rows)
        for (tile in tiles.take(Tiles.lines(height, HEAD, LINE))) addView(R.id.rows, row(tile, Tiles.buttons(width)))
    }

    private fun row(tile: Tile, buttons: Int) = layout(R.layout.widget_device).apply {
        face(tile.kind, tile.isOn)
        setTextViewText(R.id.name, tile.title)
        setTextViewText(R.id.state, tile.text)
        setOnClickPendingIntent(R.id.row, if (tile.id.isNotEmpty()) context.pageOf(Tool.GADGET.name, tile.id) else context.pageOf(Tool.BLUETOOTH.name, tile.address))
        val places = listOf(R.id.button_1, R.id.button_2, R.id.button_3)
        places.forEach { shows(it, false) }
        if (tile.links) button(R.id.button_1, if (tile.isConnected) R.drawable.ic_do_let_go else R.drawable.ic_do_bluetooth, (if (tile.isConnected) "Disconnect " else "Connect ") + tile.title, android(tile.address))
        // With one button only, it is the one that matters most.
        else tile.quick.take(buttons).forEachIndexed { index, quick -> button(places[index], quick.picture, "${quick.label}: ${tile.title}", order(WidgetOrders.PRESS, tile.id, quick.name)) }
    }

    /** A line of buttons. They share the room there is, but none gets higher than a finger needs. @param room for all lines */
    private fun keys(lines: Int, room: Int) = layout(if (room >= lines * FULL) R.layout.widget_keys_fixed else R.layout.widget_keys)

    fun remote(widget: Int, appliance: Appliance?, tile: Tile?, height: Int): RemoteViews = layout(R.layout.widget_remote).apply {
        removeAllViews(R.id.rows)
        shows(R.id.empty, appliance == null)
        shows(R.id.next, appliance != null)
        setOnClickPendingIntent(R.id.next, order(WidgetOrders.NEXT, "$widget"))
        if (appliance == null || tile == null) {
            face(GadgetKind.TV, false)
            setOnClickPendingIntent(R.id.empty, context.pageOf(HomeTab.CONTROL.name))
            setTextViewText(R.id.name, "Remote")
            setTextViewText(R.id.state, "")
            setOnClickPendingIntent(R.id.head, context.pageOf(HomeTab.CONTROL.name))
            return@apply
        }
        face(appliance.kind, tile.isOn)
        setTextViewText(R.id.name, appliance.title)
        setTextViewText(R.id.state, tile.text)
        setOnClickPendingIntent(R.id.head, context.pageOf(Tool.GADGET.name, appliance.id))
        val lines = Tiles.even(Tiles.pad(appliance.best, Tiles.lines(height, HEAD, KEY)))
        for (line in lines) {
            val row = keys(lines.size, height - HEAD)
            for (quick in line) row.addView(R.id.keys, if (quick == null) layout(R.layout.widget_gap) else layout(R.layout.widget_key).apply { button(R.id.key, quick.picture, quick.label, order(WidgetOrders.PRESS, appliance.id, quick.name)) })
            addView(R.id.rows, row)
        }
    }

    fun scenes(all: List<Scene>, progress: Map<String, List<SceneStep>>, active: Set<String>, width: Int, height: Int): RemoteViews = layout(R.layout.widget_scenes).apply {
        setOnClickPendingIntent(R.id.head, context.pageOf(HomeTab.CONTROL.name))
        shows(R.id.empty, all.isEmpty())
        setOnClickPendingIntent(R.id.empty, context.pageOf(Tool.SCENE.name))
        removeAllViews(R.id.rows)
        val columns = if (width < 200) 1 else if (width < 380) 2 else 3
        val lines = all.take(columns * Tiles.lines(height, SCENE_HEAD, SCENE)).chunked(columns)
        for (line in lines) {
            val row = keys(lines.size, height - SCENE_HEAD)
            for (scene in line) row.addView(R.id.keys, layout(R.layout.widget_scene).apply {
                setImageViewResource(R.id.icon, scene.look.picture)
                setTextViewText(R.id.name, scene.name)
                setTextViewText(R.id.state, SceneStep.sum(progress[scene.id].orEmpty()).ifEmpty { if (scene.id in active) "On, touch to undo" else if (scene.wishes.size == 1) "1 device" else "${scene.wishes.size} devices" })
                setInt(R.id.scene, "setBackgroundResource", if (scene.id in active) R.drawable.widget_button_on else R.drawable.widget_button)
                setOnClickPendingIntent(R.id.scene, order(WidgetOrders.SCENE, scene.id))
            })
            repeat(columns - line.size) { row.addView(R.id.keys, layout(R.layout.widget_gap)) }
            addView(R.id.rows, row)
        }
    }

    private val SceneLook.picture: Int
        get() = when (this) {
            SceneLook.HOME -> R.drawable.ic_do_home
            SceneLook.AWAY -> R.drawable.ic_scene_logout
            SceneLook.NIGHT -> R.drawable.ic_scene_bedtime
            SceneLook.MORNING -> R.drawable.ic_scene_sun
            SceneLook.FILM -> R.drawable.ic_scene_film
            SceneLook.MUSIC -> R.drawable.ic_scene_music
            SceneLook.WORK -> R.drawable.ic_scene_work
            SceneLook.MEAL -> R.drawable.ic_scene_meal
            SceneLook.STAR -> R.drawable.ic_scene_star
        }

    fun network(look: NetworkLook?, speed: SpeedRecord?, height: Int, isBusy: Boolean): RemoteViews = layout(R.layout.widget_network).apply {
        val kind = look?.kind ?: LinkKind.NONE
        setImageViewResource(R.id.icon_on, kind.picture)
        setImageViewResource(R.id.icon_off, kind.picture)
        val isOn = look != null && kind != LinkKind.NONE
        shows(R.id.icon_on, isOn)
        shows(R.id.icon_off, !isOn)
        setInt(R.id.face, "setBackgroundResource", if (isOn) R.drawable.widget_face_on else R.drawable.widget_face_off)
        setTextViewText(R.id.name, look?.name?.ifEmpty { null } ?: kind.label)
        setTextViewText(R.id.state, if (look == null) "Touch the arrow to look" else listOf(kind.label.takeIf { it != look.name && isOn }.orEmpty(), look.address, clock(look.time)).filter { it.isNotEmpty() }.joinToString(" · "))
        setOnClickPendingIntent(R.id.head, context.pageOf(HomeTab.OVERVIEW.name))
        setTextViewText(R.id.router, look?.router?.let { "${millis(it)} ms" } ?: "–")
        setTextViewText(R.id.internet, look?.internet?.let { "${millis(it)} ms" } ?: "–")
        setTextViewText(R.id.online, if (look == null || kind == LinkKind.MOBILE || !isOn) "–" else "${look.online}")
        setImageViewResource(R.id.router_dot, dot(look?.router, 30.0, 100.0))
        setImageViewResource(R.id.internet_dot, dot(look?.internet, 80.0, 200.0))
        shows(R.id.speed, height >= TALL)
        setTextViewText(R.id.speed, if (speed == null) "No speed test yet" else "↓ ${bitRateText(speed.downloadBps)}   ↑ ${bitRateText(speed.uploadBps)}   ${ago(speed.time)}")
        setOnClickPendingIntent(R.id.speed, context.pageOf(Tool.SPEED.name))
        shows(R.id.refresh, !isBusy)
        shows(R.id.busy, isBusy)
        setOnClickPendingIntent(R.id.refresh, order(WidgetOrders.RENEW, WidgetKind.NETWORK.name))
        shows(R.id.buttons, height >= MEDIUM)
        val panel = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_WIFI_SETTINGS)
        setOnClickPendingIntent(R.id.button_1, PendingIntent.getActivity(context, 1, panel.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        setOnClickPendingIntent(R.id.button_2, context.pageOf(Tool.LAN.name))
        setOnClickPendingIntent(R.id.button_3, context.pageOf(Tool.SPEED.name))
        setOnClickPendingIntent(R.id.button_4, context.pageOf(HomeTab.CONTROL.name))
    }

    private fun dot(ms: Double?, good: Double, fair: Double): Int = if (ms == null) R.drawable.widget_dot_none else if (ms <= good) R.drawable.widget_dot_good else if (ms <= fair) R.drawable.widget_dot_fair else R.drawable.widget_dot_bad

    private val LinkKind.picture: Int
        get() = when (this) {
            LinkKind.WIFI -> R.drawable.ic_do_wifi
            LinkKind.MOBILE -> R.drawable.ic_do_cell
            LinkKind.ETHERNET -> R.drawable.ic_do_cable
            LinkKind.VPN -> R.drawable.ic_do_vpn
            LinkKind.OTHER -> R.drawable.ic_do_lan
            LinkKind.NONE -> R.drawable.ic_do_offline
        }

    /** The heights of the parts, as the layouts have them. */
    private companion object {
        const val HEAD = 60
        const val LINE = 52
        const val KEY = 48

        /** Of a line that does not grow any more. */
        const val FULL = 54
        const val SCENE_HEAD = 52
        const val SCENE = 54
        const val MEDIUM = 150
        const val TALL = 180
    }
}
