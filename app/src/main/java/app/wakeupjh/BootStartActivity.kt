package app.wakeupjh

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Invisible, non-exported activity started by [BootReceiver] after a boot or app update. While it is resumed the app
 * is in the foreground, so the camera (and microphone) foreground-service type is allowed (while-in-use rule,
 * Android 14+). Sequence on the main looper: start [MotionService] → wait for its startForeground result (at most
 * [SERVICE_WAIT_MS]) → on a real boot with a valid pinned choice, launch the chosen app → finish. Reads no extras.
 * Never shows over the keyguard (no showWhenLocked / turnScreenOn). The wait is not cancelled in `onPause` (for example
 * when the keyguard or another app covers it), so the bounded deadline still ends the activity.
 */
class BootStartActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var grant: BootStartToken.Grant? = null
    private var started = false
    private var finished = false
    private var deadline = 0L
    /** L4: only one polling chain, even if the activity is paused and resumed. */
    private var polling = false
    private var launchSucceeded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No content view: the window is translucent and nothing is drawn.
    }

    override fun onResume() {
        super.onResume()
        if (!started) {
            started = true
            val granted = BootStartToken.consume(SystemClock.elapsedRealtime()) // refuses tokens older than 30 s
            if (granted == null) { finishSelf(); return }
            grant = granted
            // Late activity (after the fallback, or the service already running): consume the token (one-shot) and, if
            // the service runs, skip our own service start and go straight to launching the chosen app.
            if (BootActivityPlan.step(RuntimeStatus.running) == BootActivityPlan.Step.LAUNCH_ONLY) {
                cancelResumeNotificationIfRunning()
                if (granted.launchApp) launchChosenApp(attempt = 1) else finishLater()
                return
            }
            RuntimeStatus.foregroundStart = ForegroundStart.PENDING
            if (!BootReceiver.startService(this)) { afterService(false); return }
            deadline = SystemClock.elapsedRealtime() + SERVICE_WAIT_MS
        }
        if (grant != null && !finished && !polling) { polling = true; waitForService() }
    }

    private fun waitForService() {
        if (finished) { polling = false; return }
        when (RuntimeStatus.foregroundStart) {
            ForegroundStart.STARTED -> afterService(true)
            ForegroundStart.FAILED -> afterService(false)
            ForegroundStart.PENDING ->
                if (SystemClock.elapsedRealtime() >= deadline) afterService(false)
                else handler.postDelayed({ waitForService() }, POLL_MS)
        }
    }

    private fun cancelResumeNotificationIfRunning() {
        if (RuntimeStatus.running) BootReceiver.cancelResumeNotification(this)
    }

    private fun afterService(ok: Boolean) {
        if (finished) return
        if (ok) cancelResumeNotificationIfRunning()
        else if (!RuntimeStatus.running) BootReceiver.postResumeNotification(this)
        if (grant?.launchApp == true) launchChosenApp(attempt = 1) else finishLater()
    }

    /**
     * Launches the chosen app from this visible activity. A second attempt follows [LAUNCH_RETRY_MS] later, only when
     * the first one reported a failure (Android can also drop a start silently, which cannot be detected). Then the
     * activity stays [FINISH_DELAY_MS] more so the start is not cut short by finishing.
     */
    private fun launchChosenApp(attempt: Int) {
        if (finished) return
        val launched = try { AppLauncher.launch(this, AppSettings(this).launchChoice()) } catch (_: RuntimeException) { false }
        RuntimeStatus.bootLaunch = if (launched) BootLaunchResult.REQUESTED else BootLaunchResult.FAILED
        launchSucceeded = launched
        if (!launched && attempt < LAUNCH_ATTEMPTS) handler.postDelayed({ launchChosenApp(attempt + 1) }, LAUNCH_RETRY_MS)
        else finishLater()
    }

    private fun finishLater() {
        if (finished) return
        handler.postDelayed({ finishSelf() }, FINISH_DELAY_MS)
    }

    private fun finishSelf() {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        finish()
    }

    override fun onDestroy() {
        // Code Low: if the activity is destroyed while the chosen-app launch (or its retry) is still pending, do it now
        // instead of dropping it. Only when this activity consumed a grant that planned the launch, and not already done.
        val pendingLaunch = grant?.launchApp == true && !launchSucceeded && !isChangingConfigurations
        handler.removeCallbacksAndMessages(null)
        if (pendingLaunch) {
            launchSucceeded = true // once
            val launched = try { AppLauncher.launch(this, AppSettings(this).launchChoice()) } catch (_: RuntimeException) { false }
            RuntimeStatus.bootLaunch = if (launched) BootLaunchResult.REQUESTED else BootLaunchResult.FAILED
        }
        finished = true
        super.onDestroy()
    }

    companion object {
        const val SERVICE_WAIT_MS = 3_000L
        const val POLL_MS = 50L
        const val LAUNCH_ATTEMPTS = 2
        const val LAUNCH_RETRY_MS = 1_000L
        const val FINISH_DELAY_MS = 500L
    }
}
