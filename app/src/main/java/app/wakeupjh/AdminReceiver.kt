package app.wakeupjh

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Compatibility component for updates from <=0.1.3. No policies; never used to lock. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        // Even a manual activation through Android settings is immediately relinquished.
        LegacyAdminCleanup.run(context, AppSettings(context))
    }
}
