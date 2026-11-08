package app.wakeupjh

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisabled(context: Context, intent: Intent) {
        val settings = AppSettings(context)
        settings.enabled = false
        DeviceKeyguard(context, settings).restore()
        context.stopService(Intent(context, MotionService::class.java))
    }
}
