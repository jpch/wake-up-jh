package app.wakeupjh

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Opaque touch sink. No focus, keyboard, accessibility hooks, screenshots or forwarded input.
 * Fades in (black + brightness down) and out, then stays PixelFormat.OPAQUE while fully black.
 */
class BlackOverlay(private val context: Context, private val wake: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var animator: ValueAnimator? = null
    private var fadingOut = false
    private var touching = false
    private var hidePending = false
    private var startBrightness = 1.0f
    val visible get() = view != null

    /**
     * keepScreenOn = false is used in screen-off mode: the opaque cover hides apps that hold the screen on.
     * onShown runs once the fade-in completes and the window is opaque, unless hidden in between.
     */
    @Suppress("DEPRECATION")
    fun show(keepScreenOn: Boolean = true, onShown: () -> Unit = {}) {
        hidePending = false
        val existing = view
        if (existing != null) {
            if (fadingOut) fade(existing, toBlack = true, onShown) else onShown()
            return
        }
        startBrightness = systemBrightness()
        val black = View(context).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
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
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                (if (keepScreenOn) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0),
            PixelFormat.TRANSLUCENT // Only while fading; switched to PixelFormat.OPAQUE once fully black.
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            screenBrightness = startBrightness // Per-window only: removal restores native/automatic brightness.
            buttonBrightness = 0.0f
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Motion Wake — ecrã preto"
        }
        windows.addView(black, layout)
        view = black
        params = layout
        fade(black, toBlack = true, onShown)
    }

    fun hide() {
        if (touching) { hidePending = true; return }
        val current = view ?: return
        if (fadingOut) return
        fade(current, toBlack = false) { close() }
    }

    private fun fade(target: View, toBlack: Boolean, done: () -> Unit) {
        animator?.cancel()
        fadingOut = !toBlack
        val layout = params ?: return
        if (!toBlack && layout.format != PixelFormat.TRANSLUCENT) {
            layout.format = PixelFormat.TRANSLUCENT
            update(target, layout)
        }
        val from = target.alpha
        val to = if (toBlack) 1f else 0f
        var cancelled = false
        animator = ValueAnimator.ofFloat(from, to).apply {
            duration = ((if (toBlack) FADE_IN_MS else FADE_OUT_MS) * kotlin.math.abs(to - from)).toLong().coerceAtLeast(1)
            addUpdateListener {
                val value = it.animatedValue as Float
                target.alpha = value
                layout.screenBrightness = startBrightness * (1f - value)
                update(target, layout)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || view !== target) return
                    animator = null
                    if (toBlack) {
                        layout.screenBrightness = 0.0f
                        layout.format = PixelFormat.OPAQUE // Opaque cover so a covered app stops holding the screen on.
                        update(target, layout)
                    } else fadingOut = false
                    done()
                }
            })
            start()
        }
    }

    private fun update(target: View, layout: WindowManager.LayoutParams) {
        if (target.isAttachedToWindow) try { windows.updateViewLayout(target, layout) } catch (_: IllegalArgumentException) { /* detached */ }
    }

    private fun systemBrightness(): Float = try {
        (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f).coerceIn(0.05f, 1f)
    } catch (_: Settings.SettingNotFoundException) { 0.5f }

    /** Immediate removal, no fade: stop, lock or permission loss. */
    fun close() {
        animator?.cancel()
        animator = null
        fadingOut = false
        val old = view
        view = null
        params = null
        touching = false
        hidePending = false
        // Android may already have removed our window after permission revocation.
        if (old != null && old.isAttachedToWindow) {
            try { windows.removeViewImmediate(old) } catch (_: IllegalArgumentException) { /* already detached */ }
        }
    }

    companion object {
        const val FADE_IN_MS = 1500L
        const val FADE_OUT_MS = 500L
    }
}
