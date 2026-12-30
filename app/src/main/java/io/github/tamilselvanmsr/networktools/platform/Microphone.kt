package io.github.tamilselvanmsr.networktools.platform

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.tamilselvanmsr.networktools.core.control.AndroidTvLine
import io.github.tamilselvanmsr.networktools.core.control.Speech
import java.io.IOException

/**
 * The phone's microphone, for speaking to a TV. It is on from the beginning, so that nothing is lost while the TV gets ready, until it is closed.
 * Nothing of it is kept. The callers see to the permission.
 */
class Microphone(private val isWanted: () -> Boolean, private val onLevel: (Float) -> Unit) : AutoCloseable {
    private val speech = Speech()
    private var isOver = false
    private val record = open()

    /** Whether anything at all was to be heard. */
    val isSilent: Boolean get() = speech.loudest < 0.0005f

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val fresh = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least * 2, WAITING))
        } catch (error: IllegalArgumentException) {
            throw IOException("This phone's microphone does not work in the way that the TV needs", error)
        }
        if (fresh.state != AudioRecord.STATE_INITIALIZED) {
            fresh.release()
            throw IOException("The microphone is not available right now. Another app may be using it.")
        }
        fresh.startRecording()
        return fresh
    }

    /** Waits for the next half second. Null once somebody has finished speaking. */
    fun next(): ByteArray? {
        if (isOver) return null
        val sound = ByteArray(AndroidTvLine.LEAST_SOUND)
        var size = 0
        while (size < sound.size && !isOver) {
            val count = record.read(sound, size, minOf(PIECE, sound.size - size))
            if (count <= 0) throw IOException("The microphone has stopped")
            val piece = sound.copyOfRange(size, size + count)
            size += count
            val level = Speech.level(piece)
            onLevel(level)
            isOver = !isWanted() || !speech.hear(level, count * 1_000L / (2 * RATE))
        }
        return sound.copyOf(size)
    }

    override fun close() {
        runCatching { record.stop() }
        record.release()
    }

    private companion object {
        const val RATE = 8_000

        /** A tenth of a second, in bytes. */
        const val PIECE = 1_600

        /** Android keeps so much for later, in bytes: eight seconds, which is longer than any TV takes to get ready. */
        const val WAITING = 8 * 2 * RATE
    }
}
