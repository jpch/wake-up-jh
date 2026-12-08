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
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val settings = AppSettings(context)
        // Legacy admin cleanup runs on every boot/update broadcast, whatever the auto-start switch says (as in v0.1.7).
        val cleanupDone = LegacyAdminCleanup.run(context, settings)
        val idleReady = if (settings.idleScreenOff) Settings.System.canWrite(context) else Settings.canDrawOverlays(context)
        if (!cleanupDone || !idleReady || !BootPolicy.shouldResumeDetection(intent.action, settings.autoStartOnBoot, settings.enabled)) return
        val choice = settings.launchChoice()
        val ready = AppLauncher.status(context, choice.packageName, choice.certPin) == LaunchStatus.READY
        val plan = BootSequence.plan(
            action = intent.action,
            autoStartOnBoot = settings.autoStartOnBoot,
            detectionEnabled = settings.enabled,
            overlayGranted = Settings.canDrawOverlays(context),
            sdkInt = Build.VERSION.SDK_INT,
            soundEnabled = settings.soundEnabled,
            microphoneGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            launchPackageValid = ready,
        )
        if (plan.startBootActivity && startBootActivity(context, plan.launchApp)) return
        // No overlay permission, or Android refused the activity start: previous behaviour.
        if (plan.directServiceStart && startService(context)) return
        if (plan.resumeNotificationOnFailure) postResumeNotification(context)
    }

    /** Sets the one-shot token, then starts [BootStartActivity] (allowed from the background by SYSTEM_ALERT_WINDOW). */
    private fun startBootActivity(context: Context, launchApp: Boolean): Boolean {
        val token = BootStartToken.issue(launchApp)
        return try {
            context.startActivity(Intent(context, BootStartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            true
        } catch (_: RuntimeException) {
            BootStartToken.revoke(token)
            false
        }
    }

    companion object {
        internal fun startService(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, MotionService::class.java)); true
        } catch (_: RuntimeException) { false } // while-in-use/vendor restriction: fall back to the notification

        internal fun postResumeNotification(context: Context) {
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
}
