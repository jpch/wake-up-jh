package app.wakeupjh

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

@Suppress("DEPRECATION")
class AppSettings(context: Context) {
    private val preferences = EncryptedSharedPreferences.create(
        context, "settings", MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) { preferences.edit().putBoolean("enabled", value).apply() }
    var legacyMigrationComplete: Boolean
        get() = preferences.getBoolean("legacy_migration_014", false)
        set(value) { check(preferences.edit().putBoolean("legacy_migration_014", value)
            .remove("disable_keyguard").remove("keyguard_changed_by_app").commit()) }
    var idleSeconds: Int
        get() = preferences.getInt("idle", 30)
        set(value) { require(value in 5..3600); preferences.edit().putInt("idle", value).apply() }
    /** 0–100, higher = more sensitive. Replaces the pre-0.1.7 wake/keep percentages (see [migrateLegacyThresholds]). */
    var sensitivity: Int
        get() = preferences.getInt("sensitivity", Sensitivity.DEFAULT).coerceIn(Sensitivity.MIN, Sensitivity.MAX)
        set(value) { require(value in Sensitivity.MIN..Sensitivity.MAX); preferences.edit().putInt("sensitivity", value).apply() }
    /** "front" (default) or "back". */
    var camera: String
        get() = if (preferences.getString("camera", CAMERA_FRONT) == CAMERA_BACK) CAMERA_BACK else CAMERA_FRONT
        set(value) { require(value == CAMERA_FRONT || value == CAMERA_BACK); preferences.edit().putString("camera", value).apply() }
    var soundEnabled: Boolean
        get() = preferences.getBoolean("sound", false)
        set(value) { preferences.edit().putBoolean("sound", value).apply() }
    var soundSensitivity: Int
        get() = preferences.getInt("sound_sensitivity", AudioLevel.DEFAULT_SENSITIVITY).coerceIn(0, 100)
        set(value) { require(value in 0..100); preferences.edit().putInt("sound_sensitivity", value).apply() }
    var streamEnabled: Boolean
        get() = preferences.getBoolean("stream", false)
        set(value) { preferences.edit().putBoolean("stream", value).apply() }
    var streamUser: String?
        get() = preferences.getString("stream_user", null)
        set(value) { require(value == null || StreamCredentials.validUser(value)); putOrRemove("stream_user", value) }
    var streamPassword: String?
        get() = preferences.getString("stream_password", null)
        set(value) { require(value == null || StreamCredentials.validPassword(value)); putOrRemove("stream_password", value) }
    private fun putOrRemove(key: String, value: String?) {
        val editor = preferences.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }
    /** v0.1.7: fold the old wake/keep percentages into one sensitivity, once. */
    fun migrateLegacyThresholds() {
        if (!preferences.contains("wake") && !preferences.contains("keep")) return
        val wake = if (preferences.contains("wake")) preferences.getInt("wake", 12) else null
        val target = migratedSensitivity(wake, preferences.contains("sensitivity"))
        val editor = preferences.edit().remove("wake").remove("keep")
        if (target != null) editor.putInt("sensitivity", target)
        editor.commit()
    }
    var idleScreenOff: Boolean
        get() = preferences.getBoolean("idle_screen_off", false)
        set(value) { preferences.edit().putBoolean("idle_screen_off", value).apply() }
    var savedSystemScreenOffTimeout: Int?
        get() = if (preferences.contains("sys_screen_off_timeout")) preferences.getInt("sys_screen_off_timeout", 0) else null
        set(value) {
            val editor = preferences.edit()
            if (value == null) editor.remove("sys_screen_off_timeout") else editor.putInt("sys_screen_off_timeout", value)
            editor.apply()
        }
    /** v0.1.6 removed the broker bridge. Delete any stored broker host, credentials, device name and id. */
    fun purgeRemovedBrokerSettings() {
        val stale = listOf("mqtt", "host", "port", "user", "password", "tls", "name", "id")
        if (stale.none { preferences.contains(it) }) return
        val editor = preferences.edit()
        stale.forEach { editor.remove(it) }
        editor.commit()
    }

    companion object {
        const val CAMERA_FRONT = "front"
        const val CAMERA_BACK = "back"
        /** Sensitivity to store for a legacy wake value, or null when nothing should change. */
        fun migratedSensitivity(legacyWakePercent: Int?, hasSensitivity: Boolean): Int? =
            if (legacyWakePercent == null || hasSensitivity) null else Sensitivity.fromWakePercent(legacyWakePercent)
    }
}
