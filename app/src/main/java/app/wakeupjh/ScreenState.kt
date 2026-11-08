package app.wakeupjh

/** Visual state, never PowerManager.isInteractive: black does not mean physical sleep. */
class ScreenState(private val idleMillis: Long, private val wakeThreshold: Double, private val keepThreshold: Double) {
    init { require(idleMillis > 0); require(keepThreshold > 0 && keepThreshold <= wakeThreshold && wakeThreshold <= 1) }
    enum class Action { NONE, WAKE, SLEEP }
    var screenOn = false
        private set
    private var lastActive = 0L
    fun motion(score: Double, now: Long): Action {
        if (!score.isFinite() || score < 0 || score > 1) return Action.NONE
        if (score >= if (screenOn) keepThreshold else wakeThreshold) {
            lastActive = now
            if (!screenOn) { screenOn = true; return Action.WAKE }
        }
        return tick(now)
    }
    fun tick(now: Long): Action {
        if (screenOn && now - lastActive >= idleMillis) { screenOn = false; return Action.SLEEP }
        return Action.NONE
    }
    fun command(on: Boolean, now: Long): Action {
        lastActive = now
        screenOn = on
        return if (on) Action.WAKE else Action.SLEEP
    }
}
