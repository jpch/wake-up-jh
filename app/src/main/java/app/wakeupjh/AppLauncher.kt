package app.wakeupjh

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager

data class LaunchableApp(val packageName: String, val label: String)

/** Pure rules for which package may be launched. */
object LaunchTarget {
    private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private const val MAX_LENGTH = 255

    fun wellFormed(name: String) = name.length <= MAX_LENGTH && PACKAGE_NAME.matches(name)

    /**
     * The package to launch, or null. Rejects null/blank, malformed names, this app itself and anything that is not
     * in [launchable] (the packages that currently have a MAIN/LAUNCHER activity).
     */
    fun validate(candidate: String?, ownPackage: String, launchable: Set<String>): String? {
        val name = candidate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!wellFormed(name) || name == ownPackage) return null
        return name.takeIf { it in launchable }
    }
}

/** Pure start-up decisions, so the receiver stays a thin shell around them. */
object BootPolicy {
    /** Resume detection after a restart or an app update, unless the user turned auto-start off. */
    fun shouldResumeDetection(action: String?, autoStartOnBoot: Boolean, detectionEnabled: Boolean) =
        (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) && autoStartOnBoot && detectionEnabled

    /** Bring the chosen app to the front: only after a real boot (an update must not take over the screen). */
    fun shouldLaunchApp(action: String?, autoStartOnBoot: Boolean, detectionEnabled: Boolean, validPackage: String?) =
        action == Intent.ACTION_BOOT_COMPLETED && shouldResumeDetection(action, autoStartOnBoot, detectionEnabled) && validPackage != null
}

/**
 * Opens one user-chosen app. The only input is the package name from the encrypted settings; the component is
 * resolved by the system from that package's MAIN/LAUNCHER filter. No extras, data or inbound intents are read.
 */
object AppLauncher {
    private const val TAG = "MotionWake"
    private const val OVERLAY_SETTLE_MS = 300L
    private const val OVERLAY_HOLD_MS = 3_000L

    private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    @Suppress("DEPRECATION")
    private fun query(context: Context, intent: Intent) =
        if (Build.VERSION.SDK_INT >= 33) context.packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        else context.packageManager.queryIntentActivities(intent, 0)

    /** Apps with a launcher icon, without this app, sorted by label. Needs the MAIN/LAUNCHER `<queries>` entry. */
    fun launchable(context: Context): List<LaunchableApp> =
        query(context, launcherIntent())
            .filter { it.activityInfo.exported && it.activityInfo.packageName != context.packageName }
            .map { LaunchableApp(it.activityInfo.packageName, it.loadLabel(context.packageManager).toString().ifBlank { it.activityInfo.packageName }) }
            .distinctBy { it.packageName }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))

    /** The stored package if it still resolves to a launcher activity, otherwise null. */
    fun resolve(context: Context, stored: String?): String? {
        val name = stored?.trim()?.takeIf { it.isNotEmpty() && LaunchTarget.wellFormed(it) } ?: return null
        return LaunchTarget.validate(name, context.packageName, componentFor(context, name)?.let { setOf(name) } ?: emptySet())
    }

    /** Label of the chosen app's launcher entry (one package-scoped query, cheap enough for the UI thread). */
    fun label(context: Context, packageName: String): String =
        query(context, launcherIntent().setPackage(packageName)).firstOrNull { it.activityInfo.exported && it.activityInfo.packageName == packageName }
            ?.loadLabel(context.packageManager)?.toString()?.takeIf { it.isNotBlank() } ?: packageName

    private fun componentFor(context: Context, packageName: String): ComponentName? {
        if (packageName == context.packageName) return null
        val info = query(context, launcherIntent().setPackage(packageName))
            .map { it.activityInfo }.firstOrNull { it.exported && it.packageName == packageName } ?: return null
        return ComponentName(info.packageName, info.name)
    }

    /** Starts the app now. Used from the visible settings screen, or as the final step of [launchFromBackground]. */
    fun launch(context: Context, packageName: String?): Boolean {
        val target = resolve(context, packageName) ?: return false
        val component = componentFor(context, target) ?: return false
        val intent = launcherIntent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try { context.startActivity(intent); true }
        catch (_: ActivityNotFoundException) { false }
        catch (_: SecurityException) { false }
        catch (_: RuntimeException) { false }
    }

    /**
     * Android 10+ blocks activity starts from a receiver or service. The user-granted "Mostrar sobre outras apps"
     * permission (already needed for the black screen) is an exemption; a short-lived invisible overlay window is
     * added first so the app also counts as having a visible overlay on releases that require one. Without the
     * permission the plain start is still tried (it may be dropped by Android). Never throws; [onDone] always runs.
     */
    fun launchFromBackground(context: Context, packageName: String?, onDone: () -> Unit = {}) {
        val app = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        var windows: WindowManager? = null
        var cover: View? = null
        if (Build.VERSION.SDK_INT >= 29 && Settings.canDrawOverlays(app)) {
            try {
                val manager = app.getSystemService(WindowManager::class.java)
                val view = View(app).apply { setBackgroundColor(Color.argb(1, 0, 0, 0)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                manager.addView(view, WindowManager.LayoutParams(
                    1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT).apply { title = "Motion Wake — arranque" })
                windows = manager; cover = view
            } catch (_: RuntimeException) { windows = null; cover = null }
        }
        handler.postDelayed({
            val started = launch(app, packageName)
            if (!started) Log.w(TAG, "The chosen app could not be opened after boot.")
            handler.postDelayed({
                try { cover?.let { windows?.removeViewImmediate(it) } } catch (_: RuntimeException) { }
                onDone()
            }, if (started) OVERLAY_HOLD_MS else 0L)
        }, if (cover != null) OVERLAY_SETTLE_MS else 0L)
    }
}
