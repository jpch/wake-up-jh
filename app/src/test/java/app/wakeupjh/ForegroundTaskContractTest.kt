package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ForegroundTaskContractTest {
    private val directory = File("src/main/java/app/wakeupjh")
    private val sources = directory.listFiles()!!.filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
    private fun source(name: String) = File(directory, "$name.kt").readText()
    @Test fun noAutomaticActivityLaunchOrTaskReordering() {
        val automatic = directory.listFiles()!!.filter { it.extension == "kt" && it.name != "ManualPermissions.kt" }.joinToString("\n") { it.readText() }
        for (call in listOf("startActivity", "startActivities", "startIntentSender", "moveTaskToFront", "moveToFront", "getLaunchIntentForPackage", "FLAG_ACTIVITY_REORDER_TO_FRONT", "FLAG_ACTIVITY_NEW_TASK")) assertFalse(call, automatic.contains(call))
    }
    @Test fun launcherIsTheOnlyActivityNoWakeActivity() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val activities = document.getElementsByTagName("activity")
        assertEquals(1, activities.length)
        assertEquals(".SettingsActivity", activities.item(0).attributes.getNamedItem("android:name").nodeValue)
    }
    @Test fun noLockOrCredentialBypassApis() {
        for (call in listOf("lockNow", "setStatusBarDisabled", "resetPassword", "setPassword", "requestDismissKeyguard", "ACTION_ADD_DEVICE_ADMIN")) assertFalse(call, sources.contains(call))
        assertEquals(1, Regex("setKeyguardDisabled").findAll(sources).count())
        assertTrue(source("LegacyAdminCleanup").contains("setKeyguardDisabled(receiver, false)"))
        // v0.1.5 screen-off option, only when the keyguard is not secure and not locked. Still no admin or dismiss.
        assertTrue(source("MotionService").contains("PowerManager.ACQUIRE_CAUSES_WAKEUP"))
        assertEquals(1, Regex("ACQUIRE_CAUSES_WAKEUP").findAll(sources).count())
        assertTrue(source("ScreenOffTimeout").contains("Settings.System.putInt"))
        assertFalse("putInt outside ScreenOffTimeout", source("MotionService").contains("Settings.System.put"))
        assertTrue(source("MotionService").contains("if (keyguard.isKeyguardLocked || (!settings.idleScreenOff && !power.isInteractive)) return@post"))
        assertTrue(source("MotionService").contains("private fun mayTurnDisplayOff() = !keyguard.isKeyguardSecure && !keyguard.isKeyguardLocked"))
        assertTrue(source("SettingsActivity").contains("if (keyguard.isKeyguardSecure)"))
    }
    @Test fun legacyReceiverHasNoForceLockPolicy() {
        val xml = File("src/main/res/xml/device_admin.xml").readText()
        assertFalse(xml.contains("force-lock")); assertTrue(xml.contains("<uses-policies />"))
        assertTrue(source("AdminReceiver").contains("LegacyAdminCleanup.run"))
        val cleanup = source("LegacyAdminCleanup")
        assertTrue(cleanup.substringAfter("if (done)").contains("PackageManager.COMPONENT_ENABLED_STATE_DISABLED"))
        assertTrue(cleanup.contains("PackageManager.DONT_KILL_APP"))
    }
    @Test fun manualPermissionIntentsAreSystemOnlyAndExplicit() {
        val manual = source("ManualPermissions")
        for (required in listOf("ACTION_MANAGE_OVERLAY_PERMISSION", "ACTION_APPLICATION_DETAILS_SETTINGS", "ACTION_MANAGE_WRITE_SETTINGS", "MATCH_SYSTEM_ONLY", "ApplicationInfo.FLAG_SYSTEM", "intent.component = ComponentName(info.packageName, info.name)", "Uri.fromParts(\"package\", activity.packageName, null)")) assertTrue(required, manual.contains(required))
        assertEquals(1, Regex("startActivity\\(").findAll(manual).count())
        assertTrue(manual.contains("ActivityNotFoundException")); assertTrue(manual.contains("SecurityException"))
    }
    @Test fun permissionUiRefreshesAndHintsAreManual() {
        val settings = source("SettingsActivity")
        assertTrue(settings.substringAfter("override fun onResume()").contains("refreshPermissionStatus()"))
        assertTrue(settings.contains("Settings.canDrawOverlays(this)"))
        assertTrue(settings.contains("Build.VERSION.SDK_INT >= 33")); assertTrue(settings.contains("Permitir definições restritas"))
        assertTrue(settings.contains("ManualPermissions.battery(this)"))
    }
    @Test fun overlayIsOpaqueAndNotTouchThroughOrFocusable() {
        val overlay = source("BlackOverlay")
        for (required in listOf("TYPE_APPLICATION_OVERLAY", "Color.BLACK", "PixelFormat.OPAQUE", "FLAG_NOT_FOCUSABLE", "FLAG_LAYOUT_IN_SCREEN", "FLAG_LAYOUT_NO_LIMITS", "LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS", "FLAG_KEEP_SCREEN_ON", "screenBrightness = 0.0f", "layout.format = PixelFormat.OPAQUE", "FADE_IN_MS", "FADE_OUT_MS")) assertTrue(required, overlay.contains(required))
        assertFalse(overlay.contains("FLAG_NOT_TOUCHABLE")); assertFalse(overlay.contains("dispatchTouchEvent"))
        assertTrue(overlay.contains("MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL"))
        assertTrue(overlay.contains("if (touching) { hidePending = true; return }"))
        assertTrue(overlay.contains("removeViewImmediate"))
    }
    @Test fun keepOnBelongsToServiceNotForegroundAppOrMotion() {
        val service = source("MotionService")
        assertTrue(service.contains("PowerManager.SCREEN_BRIGHT_WAKE_LOCK"))
        assertTrue(service.contains("PowerManager.PARTIAL_WAKE_LOCK"))
        assertTrue(service.contains("keepOn.start(")); assertTrue(service.contains("keepOn.tick(now)")); assertTrue(service.contains("keepOn.stop()"))
        assertFalse(service.contains("syncInteractive"))
        assertFalse(service.substringAfter("private fun action(").substringBefore("override fun onDestroy()").contains("Lock"))
        assertTrue(service.contains("keepOn.holdDisplay"))
        assertTrue(service.contains("applyDisplayLock()"))
    }
    @Test fun revokedOverlayPermissionStopsServiceAndSecureLockIsRespected() {
        val service = source("MotionService")
        assertTrue(service.contains("if (!idleReady())"))
        assertTrue(service.contains("if (settings.idleScreenOff) Settings.System.canWrite(this) else Settings.canDrawOverlays(this)"))
        assertTrue(service.contains("keyguard.isKeyguardLocked"))
        assertTrue(service.contains("overlay.close()"))
        assertTrue(service.contains("screenOffTimeout.restoreIfNeeded()"))
    }
    @Test fun noNetworkOrDataSending() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (permission in listOf("android.permission.INTERNET", "ACCESS_LOCAL_NETWORK", "ACCESS_NETWORK_STATE")) assertFalse(permission, manifest.contains(permission))
        assertFalse(File("build.gradle.kts").readText().contains("paho"))
        for (api in listOf("Mqtt", "java.net.", "Socket", "HttpURLConnection", "okhttp")) assertFalse(api, sources.contains(api))
    }
    @Test fun screenOffModeCoversAppsWithoutKeepingScreenOn() {
        val overlay = source("BlackOverlay")
        assertTrue(overlay.contains("(if (keepScreenOn) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0)"))
        assertTrue(source("MotionService").contains("overlay.show(keepScreenOn = false) { if (!state.screenOn && mayTurnDisplayOff()) shortenTimeout() }"))
    }
    @Test fun cameraRetryAndStaleFrameResetArePresent() {
        val service = source("MotionService")
        assertTrue(service.contains("openCamera() }, 3000)"))
        assertTrue(service.contains("now - lastFrameAt > 5000"))
        assertTrue(service.contains("cameraReady = cameraState.type"))
    }
}
