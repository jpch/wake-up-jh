package app.wakeupjh

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisabled(context: Context, intent: Intent) {
        AppSettings(context).enabled = false
        context.stopService(Intent(context, MotionService::class.java))
    }
}
