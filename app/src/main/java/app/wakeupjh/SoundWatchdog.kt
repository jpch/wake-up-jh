package app.wakeupjh

/**
 * Pure back-off for restarting a sound detector whose capture thread died while sound detection is on and the
 * microphone foreground-service type is held. When the failure is first noticed, the next 1 s tick retries right
 * away; after a failed attempt the following waits are 5 s, 10 s, 20 s, 40 s and 60 s (then 60 s). A successful start
 * resets it.
 */
class SoundWatchdog {
    private var nextRetryAt = Long.MIN_VALUE
    private var delayMs = FIRST_MS

    /** True when a restart attempt is due now. */
    fun shouldRetry(now: Long): Boolean = nextRetryAt == Long.MIN_VALUE || now >= nextRetryAt

    /** Records a failed attempt: schedules the next one with the current delay, then doubles it (capped). */
    fun onFailure(now: Long) {
        nextRetryAt = now + delayMs
        delayMs = (delayMs * 2).coerceAtMost(MAX_MS)
    }

    /** Records a running detector: back to the first delay, no pending wait. */
    fun onSuccess() {
        nextRetryAt = Long.MIN_VALUE
        delayMs = FIRST_MS
    }

    val currentDelayMs: Long get() = delayMs

    companion object {
        const val FIRST_MS = 5_000L
        const val MAX_MS = 60_000L
    }
}
