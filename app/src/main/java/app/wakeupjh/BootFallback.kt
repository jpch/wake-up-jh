package app.wakeupjh

/**
 * Pure decision for the delayed check in [BootReceiver] after it asked Android to start [BootStartActivity].
 * Android can drop a background activity start without an error, so a normal return from the activity start is not proof.
 */
object BootFallback {
    enum class Action {
        /** The boot activity ran, or the service is running: nothing to do. */
        NONE,
        /** API 26–34: try starting the service directly from the receiver. */
        DIRECT_START,
        /** Post the "retomar deteção" notification. */
        NOTIFY,
    }

    fun decide(tokenConsumed: Boolean, serviceRunning: Boolean, sdkInt: Int): Action = when {
        tokenConsumed || serviceRunning -> Action.NONE
        sdkInt < 35 -> Action.DIRECT_START
        else -> Action.NOTIFY
    }
}
