package app.wakeupjh

/** Service ownership, not foreground Activity or motion, determines both locks. */
class KeepOnPolicy(private val display: Lock, private val cpu: Lock) {
    interface Lock { val held: Boolean; fun acquire(timeout: Long); fun release() }
    private var active = false
    private var lastRenewal: Long? = null
    fun start(now: Long) { active = true; tick(now) }
    fun tick(now: Long) {
        if (!active) return
        if (!display.held || !cpu.held || lastRenewal == null || now - lastRenewal!! >= 300_000L) {
            display.acquire(600_000L)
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
