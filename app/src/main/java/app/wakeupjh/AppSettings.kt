package app.wakeupjh

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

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
    var deviceName: String
        get() = preferences.getString("name", "Tablet")!!
        set(value) { preferences.edit().putString("name", value).apply() }
    var mqttEnabled: Boolean
        get() = preferences.getBoolean("mqtt", false)
        set(value) { preferences.edit().putBoolean("mqtt", value).apply() }
    var host: String
        get() = preferences.getString("host", "")!!
        set(value) { preferences.edit().putString("host", value).apply() }
    var port: Int
        get() = preferences.getInt("port", 8883)
        set(value) { preferences.edit().putInt("port", value).apply() }
    var user: String
        get() = preferences.getString("user", "")!!
        set(value) { preferences.edit().putString("user", value).apply() }
    var password: String
        get() = preferences.getString("password", "")!!
        set(value) { preferences.edit().putString("password", value).apply() }
    var tls: Boolean
        get() = preferences.getBoolean("tls", true)
        set(value) { preferences.edit().putBoolean("tls", value).apply() }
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
    val deviceId: String
        get() {
            val existing = preferences.getString("id", null)
            if (existing != null) return existing
            return UUID.randomUUID().toString().replace("-", "").also { preferences.edit().putString("id", it).commit() }
        }
}
