package io.github.tamilselvanmsr.networktools.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Where work in the background reports what it did not expect. A network that goes away in the middle of something is no reason for the
 * whole app to end, but nobody should have to guess what happened either.
 */
object Problems {
    /** Set by the app as it starts. */
    @Volatile
    var onProblem: (Throwable) -> Unit = {}

    fun note(problem: Throwable) {
        runCatching { onProblem(problem) }
    }

    /** For work that nobody waits for. */
    val handler = CoroutineExceptionHandler { _, problem -> note(problem) }
}

/** Runs [block] and goes on without a result if it fails. Being cancelled is not a failure. */
inline fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (problem: Exception) {
    Problems.note(problem)
    null
}

/**
 * Keys for the entries of a list, in the form that Compose wants them. Compose ends the app when two entries have the same key, and what
 * comes from the network cannot be trusted to be unique. A second entry with the same key gets a number behind it.
 */
fun <T> uniqueKeys(items: List<T>, key: (T) -> Any): (Int, T) -> Any {
    val taken = HashMap<Any, Int>(items.size * 2)
    val keys = items.map { item ->
        val wanted = key(item)
        val before = taken[wanted] ?: 0
        taken[wanted] = before + 1
        if (before == 0) wanted else "$wanted #${before + 1}"
    }
    return { index, item -> keys.getOrNull(index) ?: key(item) }
}
