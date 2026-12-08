package app.wakeupjh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        // Never open a camera on boot when the OS forbids it. Ask for a user-visible start.
        val settings = AppSettings(context)
        if (!settings.autoStartOnBoot) return // cheap early exit; BootPolicy below is the tested rule
        val idleReady = if (settings.idleScreenOff) android.provider.Settings.System.canWrite(context) else android.provider.Settings.canDrawOverlays(context)
        if (!LegacyAdminCleanup.run(context, settings) || !idleReady || !BootPolicy.shouldResumeDetection(intent.action, settings.autoStartOnBoot, settings.enabled)) return
        resumeDetection(context)
        // Optional: bring the chosen app (e.g. Home Assistant) to the front after a real boot. See docs/PLAN-0.1.8.md.
        val target = AppLauncher.resolve(context, settings.launchAppPackage)
        if (BootPolicy.shouldLaunchApp(intent.action, settings.autoStartOnBoot, settings.enabled, target)) {
            val pending = goAsync()
            try { AppLauncher.launchFromBackground(context, target) { pending.finish() } }
            catch (_: RuntimeException) { pending.finish() }
        }
    }

    private fun resumeDetection(context: Context) {
        if (Build.VERSION.SDK_INT < 35 && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            try { ContextCompat.startForegroundService(context, Intent(context, MotionService::class.java)); return }
            catch (_: RuntimeException) { /* while-in-use/vendor restriction: fall through to notification */ }
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("restart", "Retomar deteção", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            manager.notify(2, NotificationCompat.Builder(context, "restart").setSmallIcon(R.drawable.ic_motion)
                .setContentTitle("Motion Wake: retomar deteção").setContentText("Toque para abrir e iniciar a câmara após o arranque.")
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }
}
