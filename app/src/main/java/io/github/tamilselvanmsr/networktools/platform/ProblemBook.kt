package io.github.tamilselvanmsr.networktools.platform

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.tamilselvanmsr.networktools.BuildConfig
import io.github.tamilselvanmsr.networktools.core.Problems
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

enum class ProblemKind(val title: String) {
    CRASH("The app stopped"),
    SURVIVED("Something went wrong, and the app went on"),
    FROZEN("The app did not respond"),
    ENDED("Android ended the app"),
}

/** @param brief one line that says what it was @param text everything that helps to find the cause @param isOld whether an earlier version of the app had it */
data class Problem(val time: Long, val kind: ProblemKind, val brief: String, val text: String, val isOld: Boolean = false)

/**
 * Writes down what goes wrong, so that nobody has to guess afterwards. All of it stays on the phone until the person shares it.
 *
 * A connection that breaks on a thread of its own ends only what it was needed for. Everything else that nobody has expected still ends
 * the app, as Android wants it, but not without a report.
 */
class ProblemBook(private val context: Context) {
    private val folder = File(context.filesDir, "problems")
    private val writer = Executors.newSingleThreadExecutor { work -> Thread(work, "problems").apply { isDaemon = true } }
    private val written = HashMap<String, Long>()

    /** The page in front, which often is half of the answer. */
    @Volatile
    var page = ""

    fun watch() {
        Problems.onProblem = { problem ->
            Log.w(TAG, "The app goes on after a problem", problem)
            val thread = Thread.currentThread().name
            writer.execute { runCatching { write(ProblemKind.SURVIVED, problem, thread) } }
        }
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, problem ->
            val isMain = thread === Looper.getMainLooper().thread
            if (!isMain && problem is Exception) {
                Problems.note(problem)
            } else {
                runCatching { write(ProblemKind.CRASH, problem, thread.name) }
                before?.uncaughtException(thread, problem)
            }
        }
    }

    private fun write(kind: ProblemKind, problem: Throwable, thread: String) {
        val trace = StringWriter().also { problem.printStackTrace(PrintWriter(it)) }.toString()
        val now = System.currentTimeMillis()
        synchronized(written) {
            // Work that is tried again every few seconds fails the same way every few seconds.
            val mark = problem.javaClass.name + problem.stackTrace.take(6).joinToString()
            if (kind == ProblemKind.SURVIVED && now - (written[mark] ?: 0) < 60 * 60 * 1000L) return
            if (written.size > 200) written.clear()
            written[mark] = now
        }
        folder.mkdirs()
        folder.listFiles()?.sortedByDescending { it.name }?.drop(MOST - 1)?.forEach { it.delete() }
        val brief = generateSequence(problem) { it.cause?.takeIf { cause -> cause !== it } }.take(5).last().let { "${it.javaClass.simpleName}: ${it.message.orEmpty().lineSequence().first()}".trim(' ', ':').take(200) }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(now))
        File(folder, "$now-${kind.name}.txt").writeText("$brief\n\nNetwork Tools ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.FLAVOR})\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n$stamp\nThread: $thread\nPage: ${page.ifEmpty { "none" }}\n\n${trace.take(60_000)}")
    }

    /** What the app has written down, and what Android knows about its last ends. The latest first. */
    fun list(): List<Problem> {
        val own = folder.listFiles().orEmpty().mapNotNull { file ->
            val time = file.name.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
            val kind = ProblemKind.entries.firstOrNull { it.name == file.name.substringAfter('-').substringBefore('.') } ?: return@mapNotNull null
            val text = runCatching { file.readText() }.getOrNull() ?: return@mapNotNull null
            Problem(time, kind, text.substringBefore('\n'), text.substringAfter("\n\n", text))
        }
        val system = if (Build.VERSION.SDK_INT >= 30) runCatching { ends() }.getOrDefault(emptyList()).filter { end -> end.kind != ProblemKind.CRASH || own.none { it.kind == ProblemKind.CRASH && abs(it.time - end.time) < 20_000 } } else emptyList()
        return (own + system).sortedByDescending { it.time }
    }

    /** Android keeps the reasons for the last few ends of every app, among them those that the app itself could not see coming. */
    @RequiresApi(30)
    private fun ends(): List<Problem> = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 20).mapNotNull { end ->
        val (kind, brief) = when (end.reason) {
            ApplicationExitInfo.REASON_CRASH -> ProblemKind.CRASH to "An unexpected error"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> ProblemKind.CRASH to "An error in native code"
            ApplicationExitInfo.REASON_ANR -> ProblemKind.FROZEN to "It was busy for too long"
            ApplicationExitInfo.REASON_LOW_MEMORY -> ProblemKind.ENDED to "The phone was short of memory"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> ProblemKind.ENDED to "It used too much power or memory"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> ProblemKind.CRASH to "It could not start"
            else -> return@mapNotNull null
        }
        if (end.timestamp <= clearedAt) return@mapNotNull null
        val isOld = end.timestamp < installedAt
        val trace = if (end.reason == ApplicationExitInfo.REASON_ANR) runCatching { end.traceInputStream?.bufferedReader()?.use { reader -> reader.lineSequence().take(400).joinToString("\n") } }.getOrNull().orEmpty() else ""
        // Before the app had these reports, only Android knew about a crash, and it does not tell the reason.
        val origin = if (isOld) "An earlier version of the app had this, before the present one was installed." + (if (kind == ProblemKind.CRASH) " Android does not say why. If it happens again, the app itself writes down the reason." else "") else ""
        Problem(end.timestamp, kind, brief, listOf(origin, "Network Tools ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) is installed now".takeIf { isOld }.orEmpty(), "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}", "Android says: ${end.description ?: "nothing more"}", if (end.pss > 0) "Memory in use: ${end.pss / 1024} MB" else "", trace).filter { it.isNotEmpty() }.joinToString("\n"), isOld)
    }

    /** When the present version of the app was installed. */
    private val installedAt: Long by lazy { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0) }
    private val mark = File(context.filesDir, "problems-cleared")
    private val clearedAt: Long get() = runCatching { mark.readText().toLong() }.getOrDefault(0)

    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
        // Android's own list cannot be emptied.
        runCatching { mark.writeText("${System.currentTimeMillis()}") }
    }

    private companion object {
        const val TAG = "NetworkTools"
        const val MOST = 40
    }
}
