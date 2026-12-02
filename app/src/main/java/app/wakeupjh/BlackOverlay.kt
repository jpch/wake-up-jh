package app.wakeupjh

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** Opaque touch sink. No focus, keyboard, accessibility hooks, screenshots or forwarded input. */
class BlackOverlay(private val context: Context, private val wake: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var touching = false
    private var hidePending = false
    val visible get() = view != null
    @Suppress("DEPRECATION")
    /** keepScreenOn = false is used in screen-off mode: the opaque cover hides apps that hold the screen on. */
    fun show(keepScreenOn: Boolean = true) {
        hidePending = false
        if (view != null) return
        val black = View(context).apply {
            setBackgroundColor(Color.BLACK)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> touching = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touching = false
                        wake() // Removing only at stream end prevents a wake touch reaching the underlying task.
                        if (hidePending) hide()
                    }
                }
                true
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                (if (keepScreenOn) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0),
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            screenBrightness = 0.0f // Per-window only: removal restores native/automatic brightness.
            buttonBrightness = 0.0f
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Motion Wake — ecrã preto"
        }
        windows.addView(black, params)
        view = black
    }
    fun hide() {
        if (touching) { hidePending = true; return }
        close()
    }
    fun close() {
        val old = view
        view = null
        touching = false
        hidePending = false
        // Android may already have removed our window after permission revocation.
        if (old != null && old.isAttachedToWindow) {
            try { windows.removeViewImmediate(old) } catch (_: IllegalArgumentException) { /* already detached */ }
        }
    }
}
