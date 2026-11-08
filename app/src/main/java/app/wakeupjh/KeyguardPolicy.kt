package app.wakeupjh

/** Owns only the keyguard change made by this app; never removes existing credentials. */
class KeyguardPolicy(private val platform: Platform, private val store: Store) {
    interface Platform {
        val isOwner: Boolean
        val isSecure: Boolean
        val isAdminActive: Boolean
        fun setDisabled(disabled: Boolean): Boolean
        fun screenOff()
    }
    interface Store { var keyguardChangedByApp: Boolean }
    enum class Mode { OWNER_MANAGED, DISMISS_FALLBACK, BLOCKED }

    fun prepare(disableKeyguard: Boolean): Mode {
        if (platform.isSecure) { restore(); return Mode.BLOCKED }
        if (platform.isOwner && disableKeyguard) {
            // Write-ahead marker survives a process death between the Android call and persistence.
            store.keyguardChangedByApp = true
            if (!platform.setDisabled(true)) { restore(); return Mode.BLOCKED }
            return if (platform.isSecure) { restore(); Mode.BLOCKED } else Mode.OWNER_MANAGED
        }
        if (!restore()) return Mode.BLOCKED
        return Mode.DISMISS_FALLBACK
    }
    fun screenOff(disableKeyguard: Boolean): Boolean {
        if (!platform.isAdminActive) { restore(); return false }
        if (prepare(disableKeyguard) == Mode.BLOCKED) return false
        if (platform.isSecure) { restore(); return false }
        // With no credential and (in owner mode) the keyguard disabled, lockNow is screen-off only.
        platform.screenOff()
        return true
    }
    fun restore(): Boolean {
        if (!store.keyguardChangedByApp) return true
        if (!platform.isOwner || !platform.setDisabled(false)) return false
        store.keyguardChangedByApp = false
        return true
    }
}
