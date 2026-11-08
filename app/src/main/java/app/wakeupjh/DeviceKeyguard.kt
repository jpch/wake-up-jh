package app.wakeupjh

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context

class DeviceKeyguard(private val context: Context, private val settings: AppSettings) {
    private val manager = context.getSystemService(KeyguardManager::class.java)
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, AdminReceiver::class.java)
    private val policy = KeyguardPolicy(object : KeyguardPolicy.Platform {
        override val isOwner get() = dpm.isDeviceOwnerApp(context.packageName)
        override val isSecure get() = manager.isKeyguardSecure
        override val isAdminActive get() = dpm.isAdminActive(admin)
        override fun setDisabled(disabled: Boolean): Boolean = try { dpm.setKeyguardDisabled(admin, disabled) } catch (_: SecurityException) { false }
        override fun screenOff() { dpm.lockNow() }
    }, settings)
    fun prepare(): KeyguardPolicy.Mode = policy.prepare(settings.disableKeyguard)
    fun screenOff(): Boolean = try { policy.screenOff(settings.disableKeyguard) } catch (_: SecurityException) { false }
    fun restore(): Boolean = policy.restore()
    fun dismissIfNeeded() {
        if (!settings.enabled || manager.isKeyguardSecure || !manager.isKeyguardLocked) return
        if (!KeyguardDismissFallback.request()) {
            RuntimeStatus.message = "Sem modo dono, escolha bloqueio Nenhum no Android. A app não abre atividades para retirar o keyguard."
        }
    }
}
