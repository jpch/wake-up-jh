package app.wakeupjh

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/** Only explicit settings-button clicks may open these system screens. */
object ManualPermissions {
    fun overlay(activity: Activity) = open(activity, Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
    // App details is intentionally used: exemption dialogs do not cover every manufacturer's battery controls.
    fun battery(activity: Activity) = open(activity, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    fun details(activity: Activity) = open(activity, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    fun writeSettings(activity: Activity) = open(activity, Settings.ACTION_MANAGE_WRITE_SETTINGS)
    private fun open(activity: Activity, action: String) {
        val intent = Intent(action, Uri.fromParts("package", activity.packageName, null))
        val info = activity.packageManager.resolveActivity(intent, PackageManager.MATCH_SYSTEM_ONLY)?.activityInfo
        if (info == null || info.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) {
            unavailable(activity); return
        }
        intent.component = ComponentName(info.packageName, info.name)
        try { activity.startActivity(intent) }
        catch (_: ActivityNotFoundException) { unavailable(activity) }
        catch (_: SecurityException) { unavailable(activity) }
    }
    private fun unavailable(activity: Activity) {
        Toast.makeText(activity, "Abra Definições Android > Apps > Motion Wake e escolha a permissão pretendida.", Toast.LENGTH_LONG).show()
    }
}
