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
    var wakePercent: Int
        get() = preferences.getInt("wake", 12)
        set(value) { preferences.edit().putInt("wake", value).apply() }
    var keepPercent: Int
        get() = preferences.getInt("keep", 3)
        set(value) { preferences.edit().putInt("keep", value).apply() }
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
}
