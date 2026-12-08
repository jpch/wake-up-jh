package app.wakeupjh

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

@Suppress("DEPRECATION")
class AppSettings(context: Context) {
    private val ownPackage = context.packageName
    private val preferences = EncryptedSharedPreferences.create(
        context, "settings", MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) { preferences.edit().putBoolean("enabled", value).apply() }
    var autoStartOnBoot: Boolean
        get() = preferences.getBoolean("auto_start_boot", true)
        set(value) { preferences.edit().putBoolean("auto_start_boot", value).apply() }
    var launchAppPackage: String?
        get() = preferences.getString("launch_app", null)
        set(value) {
            val name = value?.trim()?.takeIf { it.isNotEmpty() }
            require(name == null || (LaunchTarget.wellFormed(name) && name != ownPackage)) { "Not a launchable package name" }
            setLaunchChoice(name, null)
        }
    /** SHA-256 pin of the chosen app's signing certificates, stored with [launchAppPackage] in the same encrypted prefs. */
    val launchAppCertPin: String?
        get() = preferences.getString("launch_app_cert", null)

    /** Saves package and pin in one commit, so they never disagree. A package without a pin is never launched. */
    fun setLaunchChoice(packageName: String?, certPin: String?) {
        val name = packageName?.trim()?.takeIf { it.isNotEmpty() }
        require(name == null || (LaunchTarget.wellFormed(name) && name != ownPackage)) { "Not a launchable package name" }
        val editor = preferences.edit()
        if (name == null) editor.remove("launch_app") else editor.putString("launch_app", name)
        val pin = if (name == null) null else CertPin.encode(CertPin.decode(certPin))
        if (pin == null) editor.remove("launch_app_cert") else editor.putString("launch_app_cert", pin)
        editor.apply()
    }
    fun launchChoice() = LaunchChoice(launchAppPackage, launchAppCertPin)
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
        set(value) { require(value == null || StreamCredentials.validPassword(value, streamUser)); putOrRemove("stream_password", value) }
    private fun putOrRemove(key: String, value: String?) {
        val editor = preferences.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }
    /** v0.1.7: fold the old wake/keep percentages into one sensitivity, once. See [LegacyThresholds]. */
    fun migrateLegacyThresholds() {
        val ints = listOf("wake", "keep", "sensitivity").filter { preferences.contains(it) }.associateWith { preferences.getInt(it, 0) }
        val plan = LegacyThresholds.plan(ints)
        if (plan.isEmpty()) return
        val editor = preferences.edit()
        plan.remove.forEach { editor.remove(it) }
        plan.put.forEach { (key, value) -> editor.putInt(key, value) }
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
    }
}

/** Pure decision for the 0.1.7 settings migration, so it can be tested against a plain map. */
object LegacyThresholds {
    class Plan(val remove: Set<String>, val put: Map<String, Int>) { fun isEmpty() = remove.isEmpty() && put.isEmpty() }

    /** [current] holds the integer values of whichever of "wake", "keep" and "sensitivity" are stored. */
    fun plan(current: Map<String, Int>): Plan {
        val remove = setOf("wake", "keep").filter { current.containsKey(it) }.toSet()
        val wake = current["wake"]
        val put = if (wake != null && !current.containsKey("sensitivity")) mapOf("sensitivity" to Sensitivity.fromWakePercent(wake)) else emptyMap()
        return Plan(remove, put)
    }
}
