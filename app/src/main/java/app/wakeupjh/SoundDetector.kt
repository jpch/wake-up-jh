package app.wakeupjh

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Microphone loudness only: PCM is read into one reused in-memory buffer, reduced to a dBFS number
 * and overwritten by the next read. Nothing is recorded to a file, encoded, kept or sent.
 */
class SoundDetector(private val sensitivity: Int, private val onLevel: (Double, Boolean) -> Unit) {
    /** Level only, for the settings debug: the caller applies the live sensitivity itself. */
    constructor(onLevelOnly: (Double) -> Unit) : this(0, { level, _ -> onLevelOnly(level) })

    @Volatile private var running = false
    private var thread: Thread? = null
    /** False once the capture thread has ended (stopped, or the microphone failed), even if [stop] was not called. */
    val isRunning: Boolean get() = running

    /** Caller must hold RECORD_AUDIO. Returns false when Android refuses the microphone. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val record = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, CHUNK * 2 * 4))
        } catch (_: RuntimeException) { return false }
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return false }
        try { record.startRecording() } catch (_: RuntimeException) { record.release(); return false }
        running = true
        thread = Thread({
            val samples = ShortArray(CHUNK)
            try {
                while (running) {
                    val read = record.read(samples, 0, samples.size)
                    if (read < 0) break
                    val level = AudioLevel.rmsDbfs(samples, read)
                    onLevel(level, AudioLevel.isLoud(level, sensitivity))
                }
            } finally {
                samples.fill(0)
                try { record.stop() } catch (_: RuntimeException) { }
                record.release()
                running = false
            }
        }, "sound-level").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    companion object {
        private const val RATE = 16_000
        private const val CHUNK = 1_600 // 100 ms
    }
}
