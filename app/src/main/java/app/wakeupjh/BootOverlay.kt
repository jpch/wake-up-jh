package app.wakeupjh

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * One short-lived TYPE_APPLICATION_OVERLAY window for the boot sequence: it lets the app count as "having a visible
 * overlay" (the Android 15+ SYSTEM_ALERT_WINDOW exemption for background foreground-service and activity starts).
 *
 * Window properties: 24x24 dp, black at alpha 24/255 (about 9 %), top-start corner, not touchable, not focusable,
 * hidden from accessibility. The same properties are used for the boot launch of the chosen app. The size and alpha
 * were raised from the earlier 1x1 px / alpha 1/255 window so that the surface is less likely to be treated as
 * invisible; whether either counts as "visible" for the exemption is not verified on a device. Alpha stays far below
 * the 0.8 maximum obscuring opacity for touches, and FLAG_NOT_TOUCHABLE lets every touch through anyway.
 */
class BootOverlay private constructor(private val windows: WindowManager, private val view: View) {
    var removed = false
        private set

    /** The window is attached and the view reports itself visible (the check the Android 15 docs suggest). */
    val isVisible: Boolean get() = !removed && view.isAttachedToWindow && view.windowVisibility == View.VISIBLE

    /** Removes the window. Safe to call more than once. */
    fun remove() {
        if (removed) return
        removed = true
        try { windows.removeViewImmediate(view) } catch (_: RuntimeException) { }
    }

    companion object {
        const val SIZE_DP = 24
        const val ALPHA = 24

        /** Adds the overlay if "Mostrar sobre outras apps" is granted (before API 29 it is not required). Null otherwise. */
        fun show(context: Context): BootOverlay? {
            val app = context.applicationContext
            if (Build.VERSION.SDK_INT >= 29 && !Settings.canDrawOverlays(app)) return null
            return try {
                val manager = app.getSystemService(WindowManager::class.java)
                val view = View(app).apply {
                    setBackgroundColor(Color.argb(ALPHA, 0, 0, 0))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                val size = (SIZE_DP * app.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                manager.addView(view, WindowManager.LayoutParams(
                    size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    title = "Motion Wake — arranque"
                })
                BootOverlay(manager, view)
            } catch (_: RuntimeException) { null }
        }
    }
}
