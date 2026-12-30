package io.github.tamilselvanmsr.networktools.platform

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.tamilselvanmsr.networktools.core.control.AndroidTvLine
import io.github.tamilselvanmsr.networktools.core.control.Speech
import java.io.IOException

/**
 * The phone's microphone, for speaking to a TV. It is only on from the first question for sound until it is closed, and nothing of it is kept. The
 * callers see to the permission.
 */
class Microphone(private val isWanted: () -> Boolean, private val onLevel: (Float) -> Unit) : AutoCloseable {
    private var record: AudioRecord? = null
    private val speech = Speech()
    private var isOver = false

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val fresh = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least * 2, 2 * AndroidTvLine.LEAST_SOUND))
        } catch (error: IllegalArgumentException) {
            throw IOException("This phone's microphone does not work in the way that the TV needs", error)
        }
        if (fresh.state != AudioRecord.STATE_INITIALIZED) {
            fresh.release()
            throw IOException("The microphone is not available right now. Another app may be using it.")
        }
        record = fresh
        fresh.startRecording()
        return fresh
    }

    /** Waits for the next half second. Null once somebody has finished speaking. */
    fun next(): ByteArray? {
        if (isOver) return null
        val record = record ?: open()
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
        record?.let { old ->
            runCatching { old.stop() }
            old.release()
        }
        record = null
    }

    private companion object {
        const val RATE = 8_000

        /** A tenth of a second, in bytes. */
        const val PIECE = 1_600
    }
}
