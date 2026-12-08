package app.wakeupjh

/**
 * One-shot, in-memory permission for [BootStartActivity] to run. Only [BootReceiver] issues it, in the same process;
 * the activity consumes it once in `onResume`. A re-launch (recents, task restore, anything else) finds no token and
 * just finishes. Nothing is put in an intent, stored or logged.
 */
object BootStartToken {
    /** Tokens older than this are refused (L-8). */
    const val MAX_AGE_MS = 30_000L

    data class Grant(val launchApp: Boolean, val issuedAt: Long)

    private var pending: Grant? = null
    private var lastConsumed: Grant? = null

    @Synchronized fun issue(launchApp: Boolean, now: Long): Grant = Grant(launchApp, now).also { pending = it }

    /**
     * Returns the pending grant and clears it, so a second call returns null. A grant older than [MAX_AGE_MS] is
     * discarded and null is returned.
     */
    @Synchronized fun consume(now: Long): Grant? {
        val grant = pending ?: return null
        pending = null
        if (expired(grant, now)) return null
        lastConsumed = grant
        return grant
    }

    /** True when [grant] was consumed by the activity (and had not expired). */
    @Synchronized fun wasConsumed(grant: Grant): Boolean = lastConsumed === grant

    fun expired(grant: Grant, now: Long) = now - grant.issuedAt > MAX_AGE_MS

    /** Clears [grant] if it is still pending (the activity start failed, or the delayed boot check gave up on it). */
    @Synchronized fun revoke(grant: Grant) { if (pending === grant) pending = null }
}
