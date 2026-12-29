package io.github.tamilselvanmsr.networktools.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.Passage
import io.github.tamilselvanmsr.networktools.core.lan.PresenceBook
import io.github.tamilselvanmsr.networktools.core.lan.Present
import io.github.tamilselvanmsr.networktools.core.lan.Resident
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Keeps who is on the home network, and tells when somebody connects or loses the connection. The looks themselves are those of [NearbyWatch],
 * so this costs no further traffic. Nothing of it leaves the phone.
 */
class HomeWatch(private val context: Context, private val services: Services) {
    private val store = services.store
    private val wanted = MutableStateFlow(store.flag(ON, false))
    private val loud = MutableStateFlow(store.flag(TELLS, true))
    private val written = MutableStateFlow(PresenceBook.parse(store.text(BOOK, "{}")))

    val book: StateFlow<PresenceBook> = written
    val wants: StateFlow<Boolean> = wanted
    val isOn: Boolean get() = wanted.value

    /** Whether there are notifications at all. Each device can be kept quiet as well. */
    val tells: StateFlow<Boolean> = loud

    /** Begins with the network that the phone is on. It takes looks in the background, so those begin as well. */
    fun begin(home: String, name: String) {
        write { it.at(home, name) }
        wanted.value = true
        store.setFlag(ON, true)
        openChannel()
        if (services.nearby.isOn.value) services.nearby.lookNow() else services.nearby.turn(true)
    }

    /** What is written down stays until somebody clears it. */
    fun end() {
        wanted.value = false
        store.setFlag(ON, false)
    }

    fun tell(on: Boolean) {
        loud.value = on
        store.setFlag(TELLS, on)
    }

    fun edit(key: String, edit: (Resident) -> Resident) = write { it.edited(key, edit) }
    fun forget(key: String) = write { it.without(key) }
    fun clear() = write { it.cleared() }

    /** Forgets everything, the home included. */
    fun reset() {
        end()
        write { PresenceBook() }
    }

    private fun write(edit: (PresenceBook) -> PresenceBook) {
        written.update(edit)
        store.setText(BOOK, written.value.toJson())
    }

    /** @param here who has answered at home, each with the hardware address where it is known @return who has come or left */
    fun look(here: Map<String, String?>, known: DeviceBook, fresh: List<Sighting>): List<Passage> {
        val present = here.map { (ip, mac) ->
            val device = known.find(ip, mac)?.toDevice()
            val sighting = fresh.firstOrNull { it.address == ip }
            val name = device?.name?.takeIf { it != ip } ?: sighting?.title?.takeIf { it != ip } ?: device?.vendor?.let { "$it device" }.orEmpty()
            Present(ip, mac, name, isPhone = device?.kind == DeviceKind.PHONE)
        }
        var news = emptyList<Passage>()
        write { before -> before.look(present, System.currentTimeMillis()).also { news = it.second }.first }
        return news
    }

    private fun openChannel() = context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Who's home", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When a device connects to your home network or loses the connection"
            enableVibration(true)
            vibrationPattern = PATTERN
        },
    )

    /** One loud notification for each device, and a single one when many come or go at once. */
    fun notify(moves: List<Passage>) {
        if (moves.isEmpty() || !loud.value) return
        openChannel()
        val notifications = context.getSystemService(NotificationManager::class.java)
        val name = written.value.homeName
        for ((title, text) in PresenceBook.tell(moves)) {
            val one = moves.singleOrNull { title.startsWith("${it.title} has ") }
            val time = one?.time ?: System.currentTimeMillis()
            val notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_do_home).setContentTitle(title).setContentText("$text ${if (one?.isHere == false) "Last heard at ${clock(time)}" else name}".trim())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text + if (one?.isHere == false) " It was last heard at ${clock(time)}." else "")).setWhen(time).setShowWhen(true).setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_STATUS).setVibrate(PATTERN).setContentIntent(context.pageOf(Tool.PRESENCE.name)).build()
            // The next word about the same device takes the place of this one.
            attempt { notifications.notify(one?.key ?: title, NUMBER, notification) }
        }
    }

    companion object {
        const val CHANNEL = "home"
        private const val NUMBER = 65
        private const val ON = "home.on"
        private const val TELLS = "home.tells"
        private const val BOOK = "home.book"
        private val PATTERN = longArrayOf(0, 250, 150, 250)
    }
}
