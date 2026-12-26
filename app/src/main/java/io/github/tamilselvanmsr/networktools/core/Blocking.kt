package io.github.tamilselvanmsr.networktools.core

import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Runs blocking socket code that stops as soon as the coroutine is cancelled, by closing what it is blocked on. */
suspend fun <T> runClosing(resource: AutoCloseable, block: () -> T): T = coroutineScope {
    val watcher = launch(Dispatchers.IO) {
        try {
            awaitCancellation()
        } finally {
            resource.closeQuietly()
        }
    }
    try {
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (error: Exception) {
                // Closing the socket surfaces as an I/O error; report the cancellation instead.
                ensureActive()
                throw error
            }
        }
    } finally {
        watcher.cancel()
    }
}
