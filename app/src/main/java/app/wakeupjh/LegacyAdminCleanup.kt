package app.wakeupjh

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.Context

object LegacyAdminCleanup {
    @Suppress("DEPRECATION")
    fun run(context: Context, settings: AppSettings): Boolean {
        val manager = context.getSystemService(DevicePolicyManager::class.java)
        val receiver = ComponentName(context, AdminReceiver::class.java)
        val done = LegacyAdminMigration(object : LegacyAdminMigration.Platform {
            override val isOwner get() = manager.isDeviceOwnerApp(context.packageName)
            override val isAdmin get() = manager.isAdminActive(receiver)
            override fun restoreKeyguard() = manager.setKeyguardDisabled(receiver, false)
            override fun clearOwner() = manager.clearDeviceOwnerApp(context.packageName)
            override fun removeAdmin() = manager.removeActiveAdmin(receiver)
        }).run()
        if (done) {
            if (!settings.legacyMigrationComplete) settings.legacyMigrationComplete = true
            // Retain the component identity for in-place upgrades, but remove it from admin choices
            // once Android confirms that it no longer holds any authority.
            if (context.packageManager.getComponentEnabledSetting(receiver) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                context.packageManager.setComponentEnabledSetting(receiver,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
        else RuntimeStatus.message = "Migração pendente: não foi possível retirar a administração antiga. Volte a abrir a app."
        return done
    }
}
