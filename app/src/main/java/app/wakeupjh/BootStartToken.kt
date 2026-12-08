package app.wakeupjh

/**
 * One-shot, in-memory permission for [BootStartActivity] to run. Only [BootReceiver] issues it, in the same process;
 * the activity consumes it once in `onResume`. A re-launch (recents, task restore, anything else) finds no token and
 * just finishes. Nothing is put in an intent, stored or logged.
 */
object BootStartToken {
    data class Grant(val launchApp: Boolean)

    private var pending: Grant? = null

    @Synchronized fun issue(launchApp: Boolean): Grant = Grant(launchApp).also { pending = it }

    /** Returns the pending grant and clears it, so a second call returns null. */
    @Synchronized fun consume(): Grant? = pending.also { pending = null }

    /** Clears [grant] if it is still pending (the activity start failed). */
    @Synchronized fun revoke(grant: Grant) { if (pending === grant) pending = null }
}
