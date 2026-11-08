package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ForegroundTaskContractTest {
    private val sources = File("src/main/java/app/wakeupjh").listFiles()!!.filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
    @Test fun noActivityLaunchOrTaskReorderingInApplicationCode() {
        for (call in listOf("startActivity", "startActivities", "startIntentSender", "moveTaskToFront", "moveToFront", "getLaunchIntentForPackage", "FLAG_ACTIVITY_REORDER_TO_FRONT", "FLAG_ACTIVITY_NEW_TASK")) {
            assertFalse("Forbidden foreground-task API: $call", sources.contains(call))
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
}
