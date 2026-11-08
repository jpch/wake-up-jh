package app.wakeupjh

/** Only removes legacy authority. Never grants it or disables the keyguard. */
class LegacyAdminMigration(private val platform: Platform) {
    interface Platform {
        val isOwner: Boolean
        val isAdmin: Boolean
        fun restoreKeyguard(): Boolean
        fun clearOwner()
        fun removeAdmin()
    }
    fun run(): Boolean = try {
        if (platform.isOwner) {
            // Do not relinquish the only authority able to restore our old keyguard policy first.
            if (!platform.restoreKeyguard()) false else {
                platform.clearOwner()
                if (!platform.isOwner && platform.isAdmin) platform.removeAdmin()
                !platform.isOwner && !platform.isAdmin
            }
        } else {
            if (platform.isAdmin) platform.removeAdmin()
            !platform.isAdmin
        }
    } catch (_: RuntimeException) { false } // Preserve retry state, including asynchronous admin removal.
}
