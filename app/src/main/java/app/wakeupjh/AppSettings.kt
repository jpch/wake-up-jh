package app.wakeupjh

import android.content.Context
import android.app.admin.DevicePolicyManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

@Suppress("DEPRECATION")
class AppSettings(context: Context) : KeyguardPolicy.Store {
    private val appContext = context.applicationContext
    private val preferences = EncryptedSharedPreferences.create(
        context, "settings", MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) { preferences.edit().putBoolean("enabled", value).apply() }
    var disableKeyguard: Boolean
        get() = preferences.getBoolean("disable_keyguard", appContext.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(appContext.packageName))
        set(value) { preferences.edit().putBoolean("disable_keyguard", value).apply() }
    override var keyguardChangedByApp: Boolean
        get() = preferences.getBoolean("keyguard_changed_by_app", false)
        set(value) { check(preferences.edit().putBoolean("keyguard_changed_by_app", value).commit()) { "Não foi possível guardar o estado do keyguard." } }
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
    val deviceId: String
        get() {
            val existing = preferences.getString("id", null)
            if (existing != null) return existing
            return UUID.randomUUID().toString().replace("-", "").also { preferences.edit().putString("id", it).commit() }
        }
}
