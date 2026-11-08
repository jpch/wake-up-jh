package app.wakeupjh

/** Android state is queried afresh after returning from its consent screen. */
enum class AdminAccess(val label: String, val canActivate: Boolean, val needsNoLockHint: Boolean) {
    OWNER("Dono", false, false), ADMIN("Administrador", false, true), INACTIVE("Inativo", true, false);
    companion object {
        fun from(isOwner: Boolean, isAdminActive: Boolean): AdminAccess = when {
            isOwner -> OWNER
            isAdminActive -> ADMIN
            else -> INACTIVE
        }
    }
}
