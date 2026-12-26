package io.github.tamilselvanmsr.networktools.core.net

import java.net.HttpURLConnection
import java.net.URL

/** Large services whose state tells whether trouble is at home or out there. */
enum class WebService(val title: String, val short: String, val url: String) {
    CLOUDFLARE("Cloudflare", "CF", "https://www.cloudflare.com/cdn-cgi/trace"),
    GOOGLE("Google", "GO", "https://www.google.com/generate_204"),
    GITHUB("GitHub", "GH", "https://github.com/robots.txt"),
    DOCKER("Docker Hub", "DH", "https://registry-1.docker.io/v2/"),
    NPM("npm", "NP", "https://registry.npmjs.org/-/ping"),
    MICROSOFT("Microsoft", "MS", "https://www.microsoft.com/favicon.ico"),
    AWS("Amazon Web Services", "AW", "https://checkip.amazonaws.com/"),
}

data class ServiceHealth(val state: State, val millis: Double? = null, val note: String = "") {
    enum class State(val label: String) { CHECKING("Checking"), UP("Works"), SLOW("Slow"), DOWN("Not reachable") }
}

object WebServiceCheck {
    private const val SLOW_MS = 1500.0

    /** Any answer below 500 counts: "401 log in first" still means that the service is there. */
    fun check(url: String, timeoutMs: Int = 6000): ServiceHealth {
        val started = System.nanoTime()
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                val status = connection.responseCode
                val elapsed = (System.nanoTime() - started) / 1e6
                when {
                    status >= 500 -> ServiceHealth(ServiceHealth.State.DOWN, elapsed, "Answered with error $status")
                    elapsed > SLOW_MS -> ServiceHealth(ServiceHealth.State.SLOW, elapsed)
                    else -> ServiceHealth(ServiceHealth.State.UP, elapsed)
                }
            } finally {
                connection.disconnect()
            }
        } catch (error: java.io.IOException) {
            ServiceHealth(
                ServiceHealth.State.DOWN,
                note = when (error) {
                    is java.net.UnknownHostException -> "Its name could not be looked up"
                    is java.net.SocketTimeoutException -> "No answer within ${timeoutMs / 1000} seconds"
                    else -> "The connection failed"
                },
            )
        }
    }
}
