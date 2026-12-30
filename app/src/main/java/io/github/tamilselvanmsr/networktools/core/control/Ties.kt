package io.github.tamilselvanmsr.networktools.core.control

import org.json.JSONArray
import org.json.JSONObject

/**
 * Which devices the app connects to by itself when it can, by their ids.
 *
 * @param wanted were connected and are to come back, for instance after the phone was away from the Wi-Fi
 * @param released somebody has disconnected. They stay that way until that person opens their page
 */
data class Ties(val wanted: Set<String> = emptySet(), val released: Set<String> = emptySet()) {
    /** @param isAsked whether a person has connected it. The app itself never overrules a "Disconnect" */
    fun held(id: String, isAsked: Boolean): Ties = if (!isAsked && id in released) this else Ties(wanted + id, released - id)
    fun released(id: String): Ties = Ties(wanted - id, released + id)
    fun mayHold(id: String): Boolean = id !in released

    fun toJson(): String = JSONObject().put("wanted", JSONArray(wanted.toList())).put("released", JSONArray(released.toList())).toString()

    companion object {
        fun parse(text: String): Ties = runCatching {
            val json = JSONObject(text)
            fun list(name: String) = json.optJSONArray(name)?.let { all -> (0..<all.length()).mapTo(LinkedHashSet()) { all.getString(it) } }.orEmpty()
            Ties(list("wanted"), list("released"))
        }.getOrDefault(Ties())

        /**
         * One of the connected devices lends its notification to the service, which Android wants. It stays the same one for as long as it can, since
         * the others would turn up as new each time it changes.
         *
         * @param before which one it was, or null
         */
        fun <T> anchor(before: T?, all: List<T>): T? = before?.takeIf { it in all } ?: all.firstOrNull()
    }
}
