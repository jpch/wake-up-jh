package app.wakeupjh

import android.app.Activity
import android.app.KeyguardManager
import java.lang.ref.WeakReference

/** Only an activity already resumed by the user may dismiss a non-secure keyguard. No launches. */
object KeyguardDismissFallback {
    private var visibleActivity = WeakReference<Activity>(null)
    fun attach(activity: Activity) { visibleActivity = WeakReference(activity) }
    fun detach(activity: Activity) { if (visibleActivity.get() === activity) visibleActivity.clear() }
    fun request(): Boolean {
        val activity = visibleActivity.get() ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        val manager = activity.getSystemService(KeyguardManager::class.java)
        if (manager.isKeyguardSecure) return false
        if (!manager.isKeyguardLocked) return true
        manager.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissError() { RuntimeStatus.message = "O Android recusou retirar o keyguard; use Device Owner ou bloqueio Nenhum." }
        })
        return true
    }
}
