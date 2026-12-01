package app.wakeupjh

/** Service ownership, not foreground Activity or motion, determines both locks. */
class KeepOnPolicy(private val display: Lock, private val cpu: Lock) {
    interface Lock { val held: Boolean; fun acquire(timeout: Long); fun release() }
    private var active = false
    private var lastRenewal: Long? = null
    /** False only in ecrã-desligado idle: release the display lock so the screen can actually turn off. */
    var holdDisplay = true
    fun start(now: Long) { active = true; tick(now) }
    fun tick(now: Long) {
        if (!active) return
        if (!holdDisplay) {
            if (display.held) display.release()
        }
        val renew = lastRenewal == null || now - lastRenewal!! >= 300_000L
        if (holdDisplay && (!display.held || renew)) display.acquire(600_000L)
        if (!cpu.held || renew) {
            cpu.acquire(600_000L)
            lastRenewal = now
        }
    }
    fun stop() {
        active = false
        if (display.held) display.release()
        if (cpu.held) cpu.release()
        lastRenewal = null
    }
}
