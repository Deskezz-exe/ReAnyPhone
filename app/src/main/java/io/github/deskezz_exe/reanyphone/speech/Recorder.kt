package io.github.deskezz_exe.reanyphone.speech

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Records the microphone as 16 kHz mono 16-bit PCM, what the speech models take. */
class Recording @RequiresPermission(Manifest.permission.RECORD_AUDIO) constructor(
    scope: CoroutineScope,
    /** Gets how loud the last moment was, from 0 to 1. */
    onLevel: (Float) -> Unit,
) {
    private val pcm = ByteArrayOutputStream()
    private val record: AudioRecord
    private val job: kotlinx.coroutines.Job

    init {
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimum, RATE / 5 * 2),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("The microphone is not available")
        }
        record.startRecording()
        // The microphone is released however the recording ends, also when the screen goes away.
        job = scope.launch(Dispatchers.IO) {
            try {
                read(onLevel)
            } finally {
                release()
            }
        }
    }

    private fun CoroutineScope.read(onLevel: (Float) -> Unit) {
        val buffer = ByteArray(RATE / 10 * 2)
        while (isActive) {
            val read = record.read(buffer, 0, buffer.size)
            if (read <= 0) continue
            synchronized(pcm) { pcm.write(buffer, 0, read) }
            var peak = 0
            for (i in 0 until read - 1 step 2) {
                val sample = (buffer[i].toInt() and 0xff) or (buffer[i + 1].toInt() shl 8)
                peak = maxOf(peak, abs(sample.toShort().toInt()))
            }
            onLevel(peak / 32768f)
        }
    }

    /** Seconds recorded so far. */
    val seconds: Int get() = synchronized(pcm) { pcm.size() } / (RATE * 2)

    /** Stops and returns the recording as a WAV file. */
    suspend fun finish(): ByteArray {
        job.cancelAndJoin()
        return wav(synchronized(pcm) { pcm.toByteArray() })
    }

    private fun release() {
        try {
            record.stop()
        } catch (_: IllegalStateException) {
            // Already stopped.
        }
        record.release()
    }

    companion object {
        const val RATE = 16_000

        fun wav(pcm: ByteArray): ByteArray {
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(36 + pcm.size)
                put("WAVE".toByteArray())
                put("fmt ".toByteArray())
                putInt(16)
                putShort(1)
                putShort(1)
                putInt(RATE)
                putInt(RATE * 2)
                putShort(2)
                putShort(16)
                put("data".toByteArray())
                putInt(pcm.size)
            }
            return header.array() + pcm
        }
    }
}
