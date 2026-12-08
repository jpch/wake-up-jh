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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
            launchPackageValid = ready,
        )
        if (plan.startBootActivity) {
            val token = issueAndStartBootActivity(context, plan.launchApp)
            if (token != null) {
                // startActivity can return normally even when Android silently drops a background activity start.
                // Check later, inside the ~10 s a goAsync receiver may stay alive.
                val app = context.applicationContext
                val pending = goAsync()
                Handler(Looper.getMainLooper()).postDelayed({
                    try { checkBootActivity(app, token) } catch (_: RuntimeException) { }
                    finally { try { pending.finish() } catch (_: RuntimeException) { } }
                }, FALLBACK_CHECK_MS)
                return
            }
        }
        // No overlay permission, or Android refused the activity start: previous behaviour.
        if (plan.directServiceStart && startService(context)) return
        if (plan.resumeNotificationOnFailure) postResumeNotification(context)
    }

    /** Sets the one-shot token, then starts [BootStartActivity] (allowed from the background by SYSTEM_ALERT_WINDOW). */
    private fun issueAndStartBootActivity(context: Context, launchApp: Boolean): BootStartToken.Grant? {
        val token = BootStartToken.issue(launchApp, SystemClock.elapsedRealtime())
        return try {
            context.startActivity(Intent(context, BootStartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            token
        } catch (_: RuntimeException) {
            BootStartToken.revoke(token)
            null
        }
    }

    private fun checkBootActivity(context: Context, token: BootStartToken.Grant) {
        val consumed = BootStartToken.wasConsumed(token)
        when (BootFallback.decide(consumed, RuntimeStatus.running, Build.VERSION.SDK_INT)) {
            BootFallback.Action.NONE -> Unit
            // The token stays valid here until its 30 s expiry, so a late BootStartActivity still runs.
            BootFallback.Action.DIRECT_START -> {
                if (!startService(context)) postResumeNotification(context)
            }
            BootFallback.Action.NOTIFY -> postResumeNotification(context)
        }
    }

    companion object {
        const val RESUME_NOTIFICATION_ID = 2
        /** Delayed check for a silently dropped boot activity; with the checks it stays inside the ~10 s goAsync budget. */
        const val FALLBACK_CHECK_MS = 4_500L

        internal fun startService(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, MotionService::class.java)); true
        } catch (_: RuntimeException) { false } // while-in-use/vendor restriction: fall back to the notification

        internal fun cancelResumeNotification(context: Context) {
            try { context.getSystemService(NotificationManager::class.java).cancel(RESUME_NOTIFICATION_ID) } catch (_: RuntimeException) { }
        }

        internal fun postResumeNotification(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("restart", "Retomar deteção", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 1, Intent(context, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                manager.notify(RESUME_NOTIFICATION_ID, NotificationCompat.Builder(context, "restart").setSmallIcon(R.drawable.ic_motion)
                    .setContentTitle("Motion Wake: retomar deteção").setContentText("Toque para abrir e iniciar a câmara após o arranque.")
                    .setContentIntent(open).setAutoCancel(true).build())
            }
        }
    }
}
