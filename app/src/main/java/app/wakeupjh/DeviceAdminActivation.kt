package app.wakeupjh

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.widget.Toast
import android.net.Uri
import android.provider.Settings

/** Manual settings-button action only. Never called by motion, boot, MQTT or onResume. */
object DeviceAdminActivation {
    fun open(activity: Activity) {
        val manager = activity.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(activity, AdminReceiver::class.java)
        if (manager.isDeviceOwnerApp(activity.packageName) || manager.isAdminActive(admin)) return
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Esta autorização permite apagar o ecrã após inatividade, mesmo sem o bloquear. A app não apaga dados nem define PIN. Sem modo dono, escolha bloqueio do ecrã Nenhum nas definições Android. Pode aceitar ou cancelar este pedido.")
        openSystemActivity(activity, intent)
    }
    fun openAppDetails(activity: Activity) {
        openSystemActivity(activity, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
    }
    private fun openSystemActivity(activity: Activity, intent: Intent) {
        val resolved = activity.packageManager.resolveActivity(intent, PackageManager.MATCH_SYSTEM_ONLY)
        val info = resolved?.activityInfo
        val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        if (info == null || info.applicationInfo.flags and systemFlags == 0) { unavailable(activity); return }
        intent.component = ComponentName(info.packageName, info.name)
        try { activity.startActivity(intent) }
        catch (_: ActivityNotFoundException) { unavailable(activity) }
        catch (_: SecurityException) { unavailable(activity) }
    }
    private fun unavailable(activity: Activity) {
        Toast.makeText(activity, "Não foi possível abrir a ativação. Abra Definições Android → Segurança → Apps de administração do dispositivo → Wake-up JH.", Toast.LENGTH_LONG).show()
    }
}
