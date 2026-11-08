package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ForegroundTaskContractTest {
    private val sources = File("src/main/java/app/wakeupjh").listFiles()!!.filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
    @Test fun noAutomaticActivityLaunchOrTaskReorderingOutsideManualConsent() {
        val automaticSources = File("src/main/java/app/wakeupjh").listFiles()!!.filter { it.extension == "kt" && it.name != "DeviceAdminActivation.kt" }.joinToString("\n") { it.readText() }
        for (call in listOf("startActivity", "startActivities", "startIntentSender", "moveTaskToFront", "moveToFront", "getLaunchIntentForPackage", "FLAG_ACTIVITY_REORDER_TO_FRONT", "FLAG_ACTIVITY_NEW_TASK")) {
            assertFalse("Forbidden foreground-task API: $call", automaticSources.contains(call))
        }
    }
    @Test fun launcherIsTheOnlyActivityNoWakeActivity() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val activities = document.getElementsByTagName("activity")
        assertEquals(1, activities.length)
        assertEquals(".SettingsActivity", activities.item(0).attributes.getNamedItem("android:name").nodeValue)
    }
    @Test fun noStatusBarChangesOrCredentialResetApis() {
        for (call in listOf("setStatusBarDisabled", "resetPassword", "setPassword", "disableKeyguard()")) assertFalse(sources.contains(call))
    }
    @Test fun dismissalIsOnlyViaExistingWeaklyReferencedActivity() {
        val fallback = File("src/main/java/app/wakeupjh/KeyguardDismissFallback.kt").readText()
        assertTrue(fallback.contains("WeakReference<Activity>")); assertTrue(fallback.contains("requestDismissKeyguard")); assertTrue(fallback.contains("isKeyguardSecure"))
    }
    @Test fun adminConsentHasSingleExplicitButtonCaller() {
        val settings = File("src/main/java/app/wakeupjh/SettingsActivity.kt").readText()
        assertTrue(settings.contains("button(\"Ativar administrador do dispositivo\") { DeviceAdminActivation.open(this) }"))
        assertEquals(1, Regex("DeviceAdminActivation\\.open\\(").findAll(sources).count())
    }
    @Test fun consentIntentTargetsOnlyOurAdminAndSystemUi() {
        val manual = File("src/main/java/app/wakeupjh/DeviceAdminActivation.kt").readText()
        for (required in listOf("ACTION_ADD_DEVICE_ADMIN", "EXTRA_DEVICE_ADMIN", "EXTRA_ADD_EXPLANATION", "AdminReceiver::class.java", "MATCH_SYSTEM_ONLY", "ApplicationInfo.FLAG_SYSTEM", "intent.component = ComponentName(info.packageName, info.name)")) assertTrue(required, manual.contains(required))
        assertEquals(1, Regex("startActivity\\(").findAll(manual).count())
        assertTrue(manual.contains("ActivityNotFoundException")); assertTrue(manual.contains("SecurityException"))
    }
    @Test fun uiRefreshesActualAndroidStateOnResume() {
        val settings = File("src/main/java/app/wakeupjh/SettingsActivity.kt").readText()
        val resume = settings.substringAfter("override fun onResume()")
        assertTrue(resume.contains("refreshAdminStatus()"))
        assertTrue(settings.contains("dpm.isAdminActive")); assertTrue(settings.contains("adminButton.visibility")); assertTrue(settings.contains("adminHint.visibility"))
    }
    @Test fun restrictedSettingsOnlyHasManualAppDetailsShortcut() {
        val settings = File("src/main/java/app/wakeupjh/SettingsActivity.kt").readText()
        val manual = File("src/main/java/app/wakeupjh/DeviceAdminActivation.kt").readText()
        assertTrue(settings.contains("button(\"Abrir definições da app\") { DeviceAdminActivation.openAppDetails(this) }"))
        assertEquals(1, Regex("DeviceAdminActivation\\.openAppDetails\\(").findAll(sources).count())
        assertTrue(settings.contains("Build.VERSION.SDK_INT >= 33")); assertTrue(settings.contains("Permitir definições restritas"))
        assertTrue(manual.contains("Settings.ACTION_APPLICATION_DETAILS_SETTINGS"))
        assertTrue(manual.contains("Uri.fromParts(\"package\", activity.packageName, null)"))
    }
}
