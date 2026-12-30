package io.github.tamilselvanmsr.networktools.core.lan

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/**
 * A device that belongs to the home, as the last looks have found it.
 *
 * @param key its hardware address, or its address on the network where Android keeps the other one to itself
 * @param label what the owner calls it, or "" for its own name
 * @param since when it came or left, in milliseconds since 1970. 0 when nobody has seen that
 * @param seen the last time it answered
 * @param missed how many looks in a row have not heard it
 * @param missingSince when the first of those was
 * @param isUnsure whether nobody was watching when it went silent, so that nobody can say when it left
 * @param tells whether it is worth a notification when it comes and goes
 * @param isPhone whether it looks like one, and so most likely stands for somebody
 * @param patience how long it has to be silent in an instant watch before it counts as gone. It grows for devices that only sleep
 * @param chosen what the owner says about that, or null
 * @param first when it was first seen here, or 0 when that was before the app wrote it down
 * @param kind what it is, as far as the app knows
 */
data class Resident(
    val key: String, val ip: String, val name: String, val label: String = "", val isHere: Boolean = true, val since: Long = 0, val seen: Long = 0, val missed: Int = 0, val missingSince: Long = 0,
    val isUnsure: Boolean = false, val tells: Boolean = true, val isPhone: Boolean = false, val chosen: Boolean? = null, val patience: Long = 0, val first: Long = 0, val kind: DeviceKind = DeviceKind.UNKNOWN,
) {
    /** Whether it stands for somebody. */
    val isPerson: Boolean get() = chosen ?: isPhone
    val title: String get() = label.ifEmpty { name.ifEmpty { ip } }
}

/** A device that came or left. @param isSeen false when it happened while nobody was watching, so that the time is only when it was noticed */
data class Passage(val key: String, val title: String, val time: Long, val isHere: Boolean, val isSeen: Boolean = true)

/** Somebody who answers right now. @param name what it is called, or "" */
data class Present(val ip: String, val mac: String?, val name: String = "", val kind: DeviceKind = DeviceKind.UNKNOWN)

/**
 * A time that a device has spent at home without leaving.
 *
 * @param until null while it is still there
 * @param isSure whether somebody has seen it come. Otherwise it may have been there for longer
 * @param breaks how often it was gone for a moment only
 */
data class Stay(val from: Long, val until: Long?, val isSure: Boolean = true, val breaks: Int = 0) {
    fun length(now: Long): Long = maxOf(0, (until ?: now) - from)
}

/**
 * One day of a device, from midnight to midnight.
 *
 * @param here while it was at home
 * @param unknown while nobody watched, so that nobody can say. Never at the same time as [here]
 */
data class DayLine(val from: Long, val until: Long, val here: List<LongRange>, val unknown: List<LongRange>) {
    val total: Long get() = here.sumOf { it.last - it.first }

    /** Whether nobody has watched at all. */
    val isBlank: Boolean get() = here.isEmpty() && unknown.sumOf { it.last - it.first } >= (until - from) * 9 / 10

    /** The time around [time] in which it was away. */
    fun away(time: Long, now: Long): LongRange {
        val others = here + unknown
        return (others.filter { it.last <= time }.maxOfOrNull { it.last } ?: from)..(others.filter { it.first >= time }.minOfOrNull { it.first } ?: minOf(until, now))
    }
}

/**
 * Who is at home, as far as their devices tell. A phone that sleeps answers nobody for minutes at a time, so a device only counts as gone after
 * several looks have missed it. Whoever answers is there at once.
 *
 * @param home what the home network is known by, or "" while nobody has chosen one
 * @param lookedAt when somebody last looked there
 * @param begun when the history begins
 * @param gaps when nobody has watched, since this phone was elsewhere or switched off
 */
data class PresenceBook(val home: String = "", val homeName: String = "", val residents: List<Resident> = emptyList(), val passages: List<Passage> = emptyList(), val lookedAt: Long = 0, val begun: Long = 0, val gaps: List<LongRange> = emptyList()) {
    fun find(key: String): Resident? = residents.firstOrNull { it.key == key }
    fun edited(key: String, edit: (Resident) -> Resident): PresenceBook = copy(residents = residents.map { if (it.key == key) edit(it) else it })

    /** Forgets a device. It comes back when it answers again. */
    fun without(key: String): PresenceBook = copy(residents = residents.filterNot { it.key == key }, passages = passages.filterNot { it.key == key })
    fun cleared(): PresenceBook = copy(passages = emptyList(), begun = 0, gaps = emptyList())

    /** Begins anew at another place. */
    fun at(home: String, name: String): PresenceBook = if (home == this.home) copy(homeName = name) else PresenceBook(home, name)

    /**
     * What a look at the home network tells.
     *
     * @param isInstant whether somebody looks every few seconds, so that a short silence is enough
     * @return the book after it, and who has just come or left
     */
    fun look(present: List<Present>, now: Long, isInstant: Boolean = false): Pair<PresenceBook, List<Passage>> {
        val isFirst = residents.isEmpty() && lookedAt == 0L
        // While this phone was elsewhere or switched off, nobody has watched, so what has changed since is nothing that has just happened.
        val isBreak = isFirst || now - lookedAt > GAP || now < lookedAt
        // Behind a Wi-Fi extender many devices share one hardware address, which then tells nothing.
        val shared = present.mapNotNull { it.mac }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val left = present.mapTo(ArrayList()) { if (it.mac in shared) it.copy(mac = null) else it }
        val events = ArrayList<Passage>()
        fun take(match: (Present) -> Boolean): Present? = left.firstOrNull(match)?.also { left -= it }
        // Those who are sure go first, so that nobody takes the place of somebody else by an address alone.
        val found = HashMap<String, Present>()
        for (one in residents) take { it.mac == one.key || it.ip == one.key && it.mac == null }?.let { found[one.key] = it }
        for (one in residents) if (one.key !in found) take { it.mac == null && it.ip == one.ip || it.ip == one.key }?.let { found[one.key] = it }
        val known = residents.map { one ->
            val answer = found[one.key]
            when {
                answer != null -> {
                    val fresh = one.copy(key = answer.mac ?: one.key, ip = answer.ip, name = answer.name.ifEmpty { one.name }, seen = now, missed = 0, missingSince = 0, isUnsure = false, kind = if (answer.kind == DeviceKind.UNKNOWN) one.kind else answer.kind, isPhone = if (answer.kind == DeviceKind.UNKNOWN) one.isPhone else answer.kind == DeviceKind.PHONE)
                    // Whoever is back at once has not been away, but asleep. The next time, it gets longer.
                    val isNap = isInstant && !isBreak && one.since > 0 && now - one.since < NAP
                    val patience = if (!isInstant) one.patience else if (isNap) minOf(maxOf(one.patience, SHORT) * 3 / 2, LONG) else one.patience / 2
                    if (one.isHere) fresh else fresh.copy(isHere = true, since = now, patience = patience).also { events += Passage(it.key, it.title, now, isHere = true, isSeen = !isBreak) }
                }
                !one.isHere -> one
                isBreak -> one.copy(missed = 1, missingSince = now, isUnsure = true)
                one.missed + 1 < (if (isInstant) MISSES_INSTANT else MISSES) || now - (if (one.missed == 0) now else one.missingSince) < (if (isInstant) maxOf(one.patience, SHORT) else PATIENCE) -> one.copy(missed = one.missed + 1, missingSince = if (one.missed == 0) now else one.missingSince)
                else -> {
                    // It left when it was last heard, not when that was noticed.
                    events += Passage(one.key, one.title, if (one.isUnsure) now else one.seen, isHere = false, isSeen = !one.isUnsure)
                    one.copy(isHere = false, since = if (one.isUnsure) 0 else one.seen, missed = 0, missingSince = 0, isUnsure = false)
                }
            }
        }
        // An entry that was known by its address alone may turn out to be one that has been there all along.
        val fresh = left.distinctBy { it.mac ?: it.ip }.filter { new -> known.none { it.key == (new.mac ?: new.ip) } }.map { new ->
            Resident(new.mac ?: new.ip, new.ip, new.name, since = if (isBreak) 0 else now, seen = now, isPhone = new.kind == DeviceKind.PHONE, first = now, kind = new.kind).also { if (!isFirst) events += Passage(it.key, it.title, now, isHere = true, isSeen = !isBreak) }
        }
        val all = (known.distinctBy { it.key } + fresh).filter { it.isHere || it.label.isNotEmpty() || it.isPerson || now - it.seen < KEPT }.sortedByDescending { it.seen }.take(MOST_DEVICES)
        val renamed = residents.zip(known).filter { (old, new) -> old.key != new.key }.associate { (old, new) -> old.key to new.key }
        val log = (events + if (renamed.isEmpty()) passages else passages.map { it.copy(key = renamed[it.key] ?: it.key) }).filter { now - it.time < KEPT }.sortedByDescending { it.time }.take(MOST)
        // An older book does not say when it was begun, but its first entry does.
        val start = if (begun > 0) begun else (passages.map { it.time } + residents.map { it.since }.filter { it > 0 }).minOrNull()?.takeIf { passages.isNotEmpty() } ?: now
        val silent = if (isBreak && !isFirst && now > lookedAt && lookedAt > 0) gaps + listOf(lookedAt..now) else gaps
        return copy(residents = all, passages = log, lookedAt = now, begun = start, gaps = silent.filter { now - it.last < KEPT }.takeLast(300)) to events.filter { event -> event.isSeen && all.firstOrNull { it.key == event.key }?.tells != false }
    }

    /** Whether somebody looks right now. Otherwise nobody can say who is there, only who was. */
    fun isWatched(now: Long): Boolean = lookedAt > 0 && now - lookedAt < FRESH

    /** The latest moment that is known: now, or that of the last look. */
    fun known(now: Long): Long = if (isWatched(now)) now else minOf(now, lookedAt)

    /** Since when anything is known about a device. */
    fun knownSince(one: Resident): Long = maxOf(one.first, begun)

    /** All the times that a device has spent at home, the latest first. Breaks of a few minutes do not end one. */
    fun stays(key: String): List<Stay> {
        val one = find(key) ?: return emptyList()
        val own = passages.filter { it.key == key }.sortedBy { it.time }
        val all = ArrayList<Stay>()
        // Whoever leaves first has been there from the beginning.
        var from: Pair<Long, Boolean>? = if (own.firstOrNull()?.isHere == false || own.isEmpty() && one.isHere && one.since == 0L) minOf(knownSince(one), own.firstOrNull()?.time ?: Long.MAX_VALUE) to false else if (own.isEmpty() && one.isHere) one.since to true else null
        fun end(until: Long?) {
            val (begin, isSure) = from ?: return
            from = null
            val last = all.lastOrNull()
            if (last?.until != null && begin - last.until < SHORT_BREAK) all[all.lastIndex] = last.copy(until = until, breaks = last.breaks + 1) else all += Stay(begin, until, isSure)
        }
        for (event in own) if (event.isHere) from = from ?: (event.time to event.isSeen) else end(event.time)
        if (one.isHere) end(null)
        return all.asReversed()
    }

    /** The times within a span when a device was at home. */
    fun spans(key: String, from: Long, until: Long): List<LongRange> = stays(key).asReversed().mapNotNull { stay ->
        val begin = maxOf(stay.from, from)
        val end = minOf(stay.until ?: until, until)
        if (begin < end) begin..end else null
    }

    /** The times within a span about which nothing is known: before the first look, and while nobody has watched. */
    fun unknown(key: String, from: Long, until: Long, now: Long = until): List<LongRange> {
        val one = find(key) ?: return emptyList()
        val start = minOf(knownSince(one), stays(key).lastOrNull()?.from ?: Long.MAX_VALUE)
        return (listOf(Long.MIN_VALUE..start) + gaps + listOf(known(now)..now).filter { it.first < it.last }).mapNotNull { gap ->
            val begin = maxOf(gap.first, from)
            val end = minOf(gap.last, until)
            if (begin < end) begin..end else null
        }
    }

    /** What is known about a device on one day. A time that nobody has watched counts as such, even if the device was there before and after it. */
    fun line(key: String, day: LocalDate, now: Long, zone: ZoneId): DayLine {
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(until, now)
        if (end <= from) return DayLine(from, until, emptyList(), emptyList())
        val unknown = ArrayList<LongRange>()
        for (part in unknown(key, from, end, now).sortedBy { it.first }) if (unknown.isNotEmpty() && part.first <= unknown.last().last) unknown[unknown.lastIndex] = unknown.last().first..maxOf(unknown.last().last, part.last) else unknown += part
        val here = spans(key, from, minOf(end, known(now))).flatMap { span ->
            var rest = listOf(span)
            for (gap in unknown) rest = rest.flatMap { one -> listOf(one.first..minOf(one.last, gap.first), maxOf(one.first, gap.last)..one.last).filter { it.first < it.last } }
            rest
        }
        return DayLine(from, until, here, unknown)
    }

    /** How long a device was at home on each of the last days, today first. */
    fun days(key: String, now: Long, zone: ZoneId, count: Int = 7): List<Pair<LocalDate, Long>> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (0L..<count).map { today.minusDays(it) }.map { day ->
            val begin = day.atStartOfDay(zone).toInstant().toEpochMilli()
            day to spans(key, begin, minOf(now, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())).sumOf { it.last - it.first }
        }
    }

    /** How long a device had been away before it came, or at home before it left, short breaks included. Null when nobody has seen the beginning. */
    fun lasted(passage: Passage): Long? = history().let { log -> if (passage in log) log else passages }.filter { it.key == passage.key && it.time < passage.time }.maxByOrNull { it.time }?.takeIf { it.isHere != passage.isHere }?.let { passage.time - it.time }

    /** Who came and left, the latest first, without those who were back a moment later. */
    fun history(): List<Passage> {
        val short = HashSet<Passage>()
        for (own in passages.groupBy { it.key }.values) own.sortedBy { it.time }.zipWithNext { one, next -> if (!one.isHere && next.isHere && next.time - one.time < SHORT_BREAK) short += listOf(one, next) }
        return passages.filter { it !in short }
    }

    fun toJson(): String = JSONObject().put("home", home).put("homeName", homeName).put("lookedAt", lookedAt).put("begun", begun).put("gaps", JSONArray(gaps.flatMap { listOf(it.first, it.last) }))
        .put("residents", JSONArray(residents.map {
            JSONObject().put("key", it.key).put("ip", it.ip).put("name", it.name).put("label", it.label).put("here", it.isHere).put("since", it.since).put("seen", it.seen).put("missed", it.missed).put("missing", it.missingSince)
                .put("unsure", it.isUnsure).put("tells", it.tells).put("phone", it.isPhone).put("person", it.chosen).put("patience", it.patience).put("first", it.first).put("kind", it.kind.name)
        }))
        .put("passages", JSONArray(passages.map { JSONObject().put("key", it.key).put("title", it.title).put("time", it.time).put("here", it.isHere).put("seen", it.isSeen) })).toString()

    companion object {
        /** How long a device may stay silent, at least, before it counts as gone. In milliseconds. */
        const val PATIENCE = 5 * 60_000L

        /** How many looks in a row have to miss a device. */
        const val MISSES = 3

        /** The same for an instant watch, which looks every two seconds. */
        const val SHORT = 8_000L
        const val MISSES_INSTANT = 4
        private const val LONG = 60_000L

        /** How old the last look may be to stand for the present. */
        private const val FRESH = 40_000L

        /** Whoever comes back within this time has most likely been asleep. */
        private const val NAP = 180_000L

        /** Longer than the longest pause between two looks. */
        const val GAP = 30 * 60_000L
        private const val KEPT = 30 * 86_400_000L
        private const val MOST = 1_500

        /** Whoever is back within this time has not really been away. */
        const val SHORT_BREAK = 5 * 60_000L
        private const val MOST_DEVICES = 300

        /** What a notification says about those who came or left at once: a title and a text for each. A router that restarts takes everybody along, which is one piece of news. */
        fun tell(news: List<Passage>): List<Pair<String, String>> = news.groupBy { it.isHere }.flatMap { (isHere, same) ->
            if (same.size <= FEW) same.map { "${it.title} has ${if (isHere) "connected" else "lost its connection"}" to if (isHere) "It is on your home network now." else "It no longer answers on your home network." }
            else listOf("${same.size} devices " + (if (isHere) "have connected" else "have lost their connection") to same.joinToString { it.title })
        }

        private const val FEW = 3

        fun parse(text: String): PresenceBook = runCatching {
            val json = JSONObject(text)
            fun list(name: String) = json.optJSONArray(name)?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject) }.orEmpty()
            PresenceBook(
                json.optString("home"), json.optString("homeName"),
                list("residents").map {
                    Resident(
                        it.getString("key"), it.optString("ip"), it.optString("name"), it.optString("label"), it.optBoolean("here"), it.optLong("since"), it.optLong("seen"), it.optInt("missed"), it.optLong("missing"),
                        it.optBoolean("unsure"), it.optBoolean("tells", true), it.optBoolean("phone"), if (it.has("person")) it.optBoolean("person") else null, it.optLong("patience"), it.optLong("first"), DeviceKind.entries.firstOrNull { kind -> kind.name == it.optString("kind") } ?: DeviceKind.UNKNOWN,
                    )
                },
                list("passages").map { Passage(it.getString("key"), it.optString("title"), it.optLong("time"), it.optBoolean("here"), it.optBoolean("seen", true)) }, json.optLong("lookedAt"), json.optLong("begun"),
                json.optJSONArray("gaps")?.let { all -> (0..<all.length() / 2).map { all.optLong(2 * it)..all.optLong(2 * it + 1) } }.orEmpty(),
            )
        }.getOrDefault(PresenceBook())
    }
}

/**
 * Tells who is there from what one round of questions brings. Most devices answer a ping. The others only show in the phone's list of neighbours,
 * which goes on naming a device for up to a minute after it has left, so it counts for less.
 */
class Pulse {
    private val talkers = HashSet<String>()
    private var neighbours: Set<String>? = null

    /**
     * @param answered who has answered a ping in this round
     * @param confirmed whom the list of neighbours calls reachable. Null when nobody has looked this time
     * @param heard who has said something without being asked
     */
    fun round(answered: Set<String>, confirmed: Set<String>?, heard: Set<String>): Set<String> {
        talkers += answered
        val before = neighbours
        // Somebody who was doubtful and is reachable again has just answered the phone's network card, although the device itself sleeps.
        val fresh = if (confirmed == null || before == null) emptySet() else confirmed - before
        if (confirmed != null) neighbours = confirmed
        return answered + heard + fresh + neighbours.orEmpty().filter { it !in talkers }
    }

    /** Whether it is this phone that has lost the network. Nobody else can be blamed then. */
    fun isCutOff(router: String?, answered: Set<String>): Boolean = answered.isEmpty() && router != null && router in talkers
}
