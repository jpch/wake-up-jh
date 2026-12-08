package app.wakeupjh

/**
 * One-shot, in-memory permission for [BootStartActivity] to run. Only [BootReceiver] issues it, in the same process;
 * the activity consumes it once in `onResume`. A re-launch (recents, task restore, anything else) finds no token and
 * just finishes. Nothing is put in an intent, stored or logged.
 *
 * The delayed boot fallback never revokes the token: it stays valid until [MAX_AGE_MS], so a late activity still runs.
 */
object BootStartToken {
    /** Tokens older than this are refused (L-8). */
    const val MAX_AGE_MS = 30_000L

    class Grant internal constructor(launchApp: Boolean, val issuedAt: Long) {
        /** Merged across overlapping boot/update broadcasts (L-12): true if any of them planned the app launch. */
        @Volatile var launchApp: Boolean = launchApp
            internal set
    }

    private var pending: Grant? = null
    private var lastConsumed: Grant? = null

    /**
     * L-12: if a pending token is still valid, reuse it (overlapping `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` share
     * one sequence) and merge [launchApp]. Otherwise create a new one.
     */
    @Synchronized fun issue(launchApp: Boolean, now: Long): Grant {
        val existing = pending
        if (existing != null && !expired(existing, now)) {
            if (launchApp) existing.launchApp = true
            return existing
        }
        return Grant(launchApp, now).also { pending = it }
    }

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

    /** Clears [grant] if it is still pending (only when the activity start itself threw). */
    @Synchronized fun revoke(grant: Grant) { if (pending === grant) pending = null }
}

/** Pure decision for what [BootStartActivity] does once it has consumed a valid token. */
object BootActivityPlan {
    enum class Step {
        /** Start the service and wait for its startForeground result. */
        START_SERVICE_THEN_LAUNCH,
        /** The service is already running (for example started by the fallback): only launch the chosen app. */
        LAUNCH_ONLY,
    }

    fun step(serviceRunning: Boolean): Step =
        if (serviceRunning) Step.LAUNCH_ONLY else Step.START_SERVICE_THEN_LAUNCH
}
