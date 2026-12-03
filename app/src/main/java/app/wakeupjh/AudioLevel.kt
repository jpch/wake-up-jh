package app.wakeupjh

import kotlin.math.log10
import kotlin.math.sqrt

/** Loudness only. Samples are never kept, written or sent; only the resulting number is used. */
object AudioLevel {
    const val SILENCE_DBFS = -120.0
    const val DEFAULT_SENSITIVITY = 50

    fun rmsDbfs(samples: ShortArray, count: Int): Double {
        val n = count.coerceAtMost(samples.size)
        if (n <= 0) return SILENCE_DBFS
        var sum = 0.0
        for (i in 0 until n) { val v = samples[i].toDouble(); sum += v * v }
        val rms = sqrt(sum / n) / 32768.0
        return if (rms <= 0.0) SILENCE_DBFS else (20 * log10(rms)).coerceAtLeast(SILENCE_DBFS)
    }

    /** Sensitivity 0 needs -10 dBFS (very loud); 100 reacts from -60 dBFS (quiet room noise). */
    fun thresholdDbfs(sensitivity: Int): Double = -10.0 - 0.5 * sensitivity.coerceIn(0, 100)

    fun isLoud(dbfs: Double, sensitivity: Int): Boolean = dbfs.isFinite() && dbfs >= thresholdDbfs(sensitivity)
}
