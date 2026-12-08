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
            soundEnabled = settings.soundEnabled,
            microphoneGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            launchPackageValid = ready,
        )
        if (!plan.needsAsync) {
            if (!(plan.startService && startService(context))) postResumeNotification(context)
            return
        }
        val pending = goAsync()
        BootSequenceRunner(context.applicationContext, plan, choice) { pending.finish() }.run()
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

/**
 * Runs the asynchronous part of one boot sequence on the main looper, with one overlay window for the whole sequence:
 * overlay (first) → start the service → wait until it reports startForeground, or [SERVICE_WAIT_MS] → launch the
 * chosen app (if planned, same overlay) → remove the overlay. The overlay is always removed and [onDone] always runs,
 * in `finally`. Worst case about 1 + 3 + 4 + 1 s, inside the ~10 s a `goAsync` receiver may stay alive.
 */
internal class BootSequenceRunner(
    private val context: Context,
    private val plan: BootSequence.Plan,
    private val choice: LaunchChoice,
    private val onDone: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: BootOverlay? = null
    private var finished = false

    fun run() {
        try {
            if (plan.overlayFirst) overlay = BootOverlay.show(context)
            if (!plan.startService) postResumeIfPlanned()
            if (plan.startService) afterOverlayVisible(SystemClock.elapsedRealtime()) { startServiceStep() }
            else launchOrFinish()
        } catch (_: RuntimeException) { finish() }
    }

    /**
     * Continues once the overlay reports itself visible; if no overlay could be added (or it never reports visible)
     * after [OVERLAY_VISIBLE_WAIT_MS], continues without it (and then behaves like the path without overlay).
     */
    private fun afterOverlayVisible(since: Long, next: () -> Unit) {
        val cover = overlay
        if (cover != null && cover.isVisible) { next(); return }
        if (SystemClock.elapsedRealtime() - since < OVERLAY_VISIBLE_WAIT_MS) {
            handler.postDelayed({ afterOverlayVisible(since, next) }, POLL_MS)
            return
        }
        if (!plan.overlayFirst || Build.VERSION.SDK_INT < 35) next()
        else { postResumeIfPlanned(); launchOrFinish() }
    }

    private fun startServiceStep() {
        try {
            RuntimeStatus.foregroundStart = ForegroundStart.PENDING
            if (!BootReceiver.startService(context)) {
                postResumeIfPlanned()
                launchOrFinish()
                return
            }
            waitForService(SystemClock.elapsedRealtime())
        } catch (_: RuntimeException) { finish() }
    }

    private fun waitForService(since: Long) {
        try {
            when (RuntimeStatus.foregroundStart) {
                ForegroundStart.STARTED -> launchOrFinish()
                ForegroundStart.FAILED -> { postResumeIfPlanned(); launchOrFinish() }
                ForegroundStart.PENDING ->
                    if (SystemClock.elapsedRealtime() - since >= SERVICE_WAIT_MS) { postResumeIfPlanned(); launchOrFinish() }
                    else handler.postDelayed({ waitForService(since) }, POLL_MS)
            }
        } catch (_: RuntimeException) { finish() }
    }

    private fun postResumeIfPlanned() {
        if (plan.resumeNotificationOnFailure) BootReceiver.postResumeNotification(context)
    }

    private fun launchOrFinish() {
        if (!plan.launchApp) { finish(); return }
        try {
            // The launcher removes the overlay when it is done (it takes ownership of it here).
            val shared = overlay
            overlay = null
            AppLauncher.launchFromBackground(context, choice, overlay = shared, onResult = { ok ->
                RuntimeStatus.bootLaunch = if (ok) BootLaunchResult.REQUESTED else BootLaunchResult.FAILED
            }) { done() }
        } catch (_: RuntimeException) { finish() }
    }

    /** Removes the overlay and ends the broadcast. Idempotent. */
    private fun finish() {
        try { overlay?.remove() } catch (_: RuntimeException) { }
        overlay = null
        done()
    }

    private fun done() {
        if (finished) return
        finished = true
        try { onDone() } catch (_: RuntimeException) { }
    }

    companion object {
        const val OVERLAY_VISIBLE_WAIT_MS = 1_000L
        const val OVERLAY_SETTLE_MS = 300L
        const val SERVICE_WAIT_MS = 3_000L
        const val POLL_MS = 50L
    }
}
