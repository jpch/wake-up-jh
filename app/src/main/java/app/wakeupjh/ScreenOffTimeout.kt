package app.wakeupjh

import android.content.Context
import android.provider.Settings

/**
 * Temporarily shortens the system screen-off timeout so the display can actually turn off
 * without device admin or accessibility. Always restores the saved original.
 * Does not change brightness or keyguard.
 */
class ScreenOffTimeout(
    private val canWrite: () -> Boolean,
    private val getTimeout: () -> Int,
    private val setTimeout: (Int) -> Boolean,
    private val loadSaved: () -> Int?,
    private val saveSaved: (Int?) -> Unit,
    private val shortMs: Int = 1_000,
) {
    fun restoreIfNeeded(): Boolean {
        val saved = loadSaved() ?: return true
        if (!canWrite()) return false
        if (!setTimeout(saved)) return false
        saveSaved(null)
        return true
    }

    fun shorten(): Boolean {
        if (!canWrite()) return false
        if (loadSaved() == null) {
            val current = try { getTimeout() } catch (_: Exception) { return false }
            saveSaved(current)
        }
        return setTimeout(shortMs)
    }

    companion object {
        fun from(context: Context, settings: AppSettings) = ScreenOffTimeout(
            canWrite = { Settings.System.canWrite(context) },
            getTimeout = { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) },
            setTimeout = { value ->
                try { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, value) }
                catch (_: SecurityException) { false }
            },
            loadSaved = { settings.savedSystemScreenOffTimeout },
            saveSaved = { settings.savedSystemScreenOffTimeout = it },
        )
    }
}
