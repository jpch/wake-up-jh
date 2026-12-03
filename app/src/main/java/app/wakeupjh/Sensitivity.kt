package app.wakeupjh

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One motion sensitivity, 0–100, higher = more sensitive.
 * Wake threshold (fraction of changed grid cells) falls geometrically from 50 % (0) to 1 % (100).
 * Keep-on threshold is a quarter of it, the ratio of the old 12 % / 3 % defaults.
 */
object Sensitivity {
    const val MIN = 0
    const val MAX = 100
    /** Maps to the pre-0.1.7 defaults (wake 12 %, keep 3 %). */
    const val DEFAULT = 36
    private const val LEAST = 0.5
    private const val RANGE = 0.02

    fun wakeThreshold(sensitivity: Int): Double = LEAST * RANGE.pow(sensitivity.coerceIn(MIN, MAX) / 100.0)

    fun keepThreshold(sensitivity: Int): Double = wakeThreshold(sensitivity) / 4

    /** Nearest sensitivity for a legacy wake percentage (1–100). */
    fun fromWakePercent(wakePercent: Int): Int {
        val wake = wakePercent.coerceIn(1, 100) / 100.0
        if (wake >= LEAST) return MIN
        return (ln(wake / LEAST) / ln(RANGE) * 100).roundToInt().coerceIn(MIN, MAX)
    }
}
