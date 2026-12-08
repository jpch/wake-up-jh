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

enum class LaunchStatus { NONE, READY, UNPINNED, CHANGED, UNAVAILABLE }

/**
 * Signing-certificate pin for the chosen app (package squatting: another app installed under the same name).
 * Stored value: the SHA-256 digests (lowercase hex) of the certificates that sign the installed APK at pick time.
 */
object CertPin {
    private val HEX = Regex("^[0-9a-f]{64}$")

    fun digest(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun encode(digests: Collection<String>): String? {
        val clean = digests.map { it.lowercase() }.filter { HEX.matches(it) }.toSortedSet()
        return if (clean.isEmpty()) null else clean.joinToString(",")
    }

    fun decode(stored: String?): Set<String> =
        stored?.split(',')?.map { it.trim().lowercase() }?.filter { HEX.matches(it) }?.toSet() ?: emptySet()

    /**
     * Accepts when every pinned certificate is still one of the package's signers or in its rotation lineage
     * ([currentAndLineage]). A rotated key keeps the previous certificate in the lineage, so legitimate key rotation
     * passes; a different signer does not. No pin (package chosen before pinning existed) is refused: re-select it.
     */
    fun matches(stored: Set<String>, currentAndLineage: Set<String>): Boolean =
        stored.isNotEmpty() && currentAndLineage.isNotEmpty() && currentAndLineage.containsAll(stored)

    fun status(storedPackage: String?, storedPin: String?, resolvedPackage: String?, currentAndLineage: Set<String>): LaunchStatus = when {
        storedPackage.isNullOrBlank() -> LaunchStatus.NONE
        resolvedPackage == null -> LaunchStatus.UNAVAILABLE
        else -> {
            val pin = decode(storedPin)
            when {
                pin.isEmpty() -> LaunchStatus.UNPINNED
                matches(pin, currentAndLineage) -> LaunchStatus.READY
                else -> LaunchStatus.CHANGED
            }
        }
    }
}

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
    private const val OVERLAY_HOLD_MS = 1_000L
    private const val RETRY_MS = 4_000L
    private const val ATTEMPTS = 2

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

    /** One package-scoped query for the chosen app's exported launcher activity, and its label. */
    class Lookup(val component: ComponentName, val label: String)

    fun lookup(context: Context, packageName: String): Lookup? {
        if (packageName == context.packageName) return null
        val info = query(context, launcherIntent().setPackage(packageName)).firstOrNull { it.activityInfo.exported && it.activityInfo.packageName == packageName } ?: return null
        val label = info.loadLabel(context.packageManager)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
        return Lookup(ComponentName(info.activityInfo.packageName, info.activityInfo.name), label)
    }

    /** The stored package if it still resolves to a launcher activity, otherwise null. Validates with that real lookup result. */
    fun resolve(context: Context, stored: String?): String? {
        val name = stored?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return LaunchTarget.validate(name, context.packageName, if (lookup(context, name) != null) setOf(name) else emptySet())
    }

    /** SHA-256 of the certificates that sign [packageName] now plus its rotation lineage (API 28+); the signature on 26-27. */
    @Suppress("DEPRECATION")
    fun signingDigests(context: Context, packageName: String): Set<String> = try {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            when {
                info == null -> emptyArray()
                info.hasMultipleSigners() -> info.apkContentsSigners
                else -> info.signingCertificateHistory ?: info.apkContentsSigners
            }
        } else pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        signatures.orEmpty().map { CertPin.digest(it.toByteArray()) }.toSet()
    } catch (_: Exception) { emptySet() }

    /** Status of the stored choice: resolvable, and signed by the certificates pinned when it was picked. */
    fun status(context: Context, storedPackage: String?, storedPin: String?): LaunchStatus {
        if (storedPackage.isNullOrBlank()) return LaunchStatus.NONE
        val resolved = resolve(context, storedPackage) ?: return LaunchStatus.UNAVAILABLE
        return CertPin.status(storedPackage, storedPin, resolved, signingDigests(context, resolved))
    }

    /** Starts the chosen app now if it is READY (resolvable and pinned signer matches). Used from the visible settings screen. */
    fun launch(context: Context, choice: LaunchChoice): Boolean {
        val component = verifiedComponent(context, choice) ?: return false
        return start(context, component)
    }

    /** Starts [component] (an exported launcher activity of the chosen app). No extras or data. */
    fun start(context: Context, component: ComponentName): Boolean {
        if (component.packageName == context.packageName) return false
        val intent = launcherIntent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try { context.startActivity(intent); true }
        catch (_: ActivityNotFoundException) { false }
        catch (_: SecurityException) { false }
        catch (_: RuntimeException) { false }
    }
    /**
     * Boot launch with one retry. The first attempt runs after the overlay settles; if it fails, a second one follows
     * [RETRY_MS] later. Android can also drop a start silently, which cannot be detected, so a second attempt is made
     * only when the first one reported a failure. Total time stays well inside the ~10 s a `goAsync` receiver may stay
     * alive. Never throws; [onResult] (whether an attempt reported success) and [onDone] always run, and the overlay is
     * always removed.
     */
    fun launchFromBackground(context: Context, target: LaunchChoice, onResult: (Boolean) -> Unit = {}, onDone: () -> Unit = {}) {
        val app = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        var windows: WindowManager? = null
        var cover: View? = null
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        val anyStarted = java.util.concurrent.atomic.AtomicBoolean(false)
        fun cleanup() {
            try { cover?.let { windows?.removeViewImmediate(it) } } catch (_: RuntimeException) { }
            cover = null
            if (finished.compareAndSet(false, true)) { try { onDone() } catch (_: RuntimeException) { } }
        }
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
        fun attempt(number: Int) {
            var started = false
            try {
                val component = verifiedComponent(app, target)
                started = component != null && start(app, component)
            } catch (_: RuntimeException) {
                started = false
            } finally {
                if (started) anyStarted.set(true)
                if (!started && number < ATTEMPTS) {
                    handler.postDelayed({ attempt(number + 1) }, RETRY_MS)
                } else {
                    val ok = anyStarted.get()
                    if (!ok) Log.w(TAG, "The chosen app could not be opened after boot.")
                    try { onResult(ok) } catch (_: RuntimeException) { }
                    handler.postDelayed({ cleanup() }, OVERLAY_HOLD_MS)
                }
            }
        }
        handler.postDelayed({ attempt(1) }, if (cover != null) OVERLAY_SETTLE_MS else 0L)
    }

    /** The component to start, only if the stored package resolves and its signer still matches the pin. One lookup. */
    private fun verifiedComponent(context: Context, target: LaunchChoice): ComponentName? {
        val name = target.packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val found = lookup(context, name) ?: return null
        if (LaunchTarget.validate(name, context.packageName, setOf(found.component.packageName)) == null) return null
        val pin = CertPin.decode(target.certPin)
        return found.component.takeIf { CertPin.matches(pin, signingDigests(context, name)) }
    }
}

/** The stored choice: package name and the certificate pin taken when it was picked. */
data class LaunchChoice(val packageName: String?, val certPin: String?)
