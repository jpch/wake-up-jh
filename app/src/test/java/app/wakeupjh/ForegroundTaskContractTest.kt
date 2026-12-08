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
        // v0.1.8: the only automatic launch is AppLauncher (the user-chosen app after boot); ManualPermissions opens system screens on click.
        val automatic = directory.listFiles()!!.filter { it.extension == "kt" && it.name !in setOf("ManualPermissions.kt", "AppLauncher.kt") }.joinToString("\n") { it.readText() }
        for (call in listOf("startActivity", "startActivities", "startIntentSender", "moveTaskToFront", "moveToFront", "getLaunchIntentForPackage", "FLAG_ACTIVITY_REORDER_TO_FRONT", "FLAG_ACTIVITY_NEW_TASK")) assertFalse(call, automatic.contains(call))
    }
    /** v0.1.8: launching another app is confined to one audited path that never reads inbound intents or extras. */
    @Test fun otherAppLaunchIsConfinedAndInputFree() {
        val launcher = source("AppLauncher")
        assertEquals(1, Regex("startActivity\\(").findAll(launcher).count())
        for (required in listOf("Intent.ACTION_MAIN", "Intent.CATEGORY_LAUNCHER", "setComponent(component)", "Intent.FLAG_ACTIVITY_NEW_TASK", "packageName == context.packageName", "name == ownPackage")) assertTrue(required, launcher.contains(required))
        for (forbidden in listOf("getStringExtra", "getParcelableExtra", "getExtras", "getIntent", "putExtra", "Intent.parseUri", "Uri.parse", "setData", "setAction(", "QUERY_ALL_PACKAGES", "ACTION_VIEW")) assertFalse(forbidden, launcher.contains(forbidden))
        val overlay = source("BootOverlay")
        assertTrue(overlay.contains("FLAG_NOT_TOUCHABLE")); assertTrue(overlay.contains("FLAG_NOT_FOCUSABLE")); assertTrue(overlay.contains("Settings.canDrawOverlays(app)"))
        // Only the boot receiver launches in the background; settings uses the direct call from a click on a visible screen.
        val callers = directory.listFiles()!!.filter { it.extension == "kt" && it.name != "AppLauncher.kt" && Regex("AppLauncher\\.launch").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("BootReceiver.kt", "SettingsActivity.kt"), callers)
        assertTrue(source("BootReceiver").contains("AppLauncher.launchFromBackground"))
        assertTrue(source("BootReceiver").contains("BootSequence.plan("))
        assertTrue(source("AppLauncher").substringAfter("object BootSequence").contains("BootPolicy.shouldResumeDetection("))
        assertFalse(source("MotionService").contains("AppLauncher"))
        assertEquals(1, Regex("AppLauncher\\.launch\\(").findAll(source("SettingsActivity")).count())
        assertTrue(source("SettingsActivity").substringAfter("private fun testLaunch()").contains("AppLauncher.launch(this, settings.launchChoice())"))
    }
    @Test fun packageVisibilityIsLauncherIntentOnlyAndAutoStartIsExposed() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("QUERY_ALL_PACKAGES"))
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        assertTrue(queries.contains("android.intent.action.MAIN") && queries.contains("android.intent.category.LAUNCHER"))
        assertFalse(queries.contains("<package "))
        assertEquals(1, Regex("android.permission.SYSTEM_ALERT_WINDOW").findAll(manifest).count())
        assertTrue(source("SettingsActivity").contains("Arrancar automaticamente com o tablet"))
        assertTrue(source("SettingsActivity").contains("settings.autoStartOnBoot = it"))
        assertTrue(source("BootReceiver").contains("settings.autoStartOnBoot"))
    }
    /** v0.1.8 redesign: the settings sound debug mirrors the service detector and never opens the microphone itself. */
    @Test fun soundDebugMirrorsTheServiceAndNeverOpensTheMicrophone() {
        val settings = source("SettingsActivity")
        assertFalse(settings.contains("SoundDetector(")); assertFalse(settings.contains("AudioRecord"))
        assertTrue(settings.contains("RuntimeStatus.soundDbfs")); assertTrue(settings.contains("RuntimeStatus.soundLevelAt"))
        assertFalse(settings.contains("Log."))
        assertFalse(source("SoundDebug").contains("Log."))
        assertFalse(File("src/main/AndroidManifest.xml").readText().contains("MicrophoneManager"))
    }
    @Test fun launcherIsTheOnlyActivityNoWakeActivity() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val activities = document.getElementsByTagName("activity")
        assertEquals(1, activities.length)
        assertEquals(".SettingsActivity", activities.item(0).attributes.getNamedItem("android:name").nodeValue)
    }
    @Test fun noLockOrCredentialBypassApis() {
        for (call in listOf("lockNow", "setStatusBarDisabled", "resetPassword", "setPassword", "requestDismissKeyguard", "ACTION_ADD_DEVICE_ADMIN", "AccessibilityService", "BIND_ACCESSIBILITY_SERVICE", "dismissKeyguard", "disableKeyguard")) assertFalse(call, sources.contains(call))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE")); assertFalse(manifest.contains("DISABLE_KEYGUARD"))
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
    /** v0.1.7: network only for the opt-in RTSP server, confined to RtspServer.kt and server-side only. */
    @Test fun networkIsInboundRtspServerOnly() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("android.permission.INTERNET").findAll(manifest).count())
        assertTrue(manifest.contains("android.permission.ACCESS_LOCAL_NETWORK")) // Android 17: needed to accept LAN viewers.
        for (permission in listOf("ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_NETWORK_STATE")) assertFalse(permission, manifest.contains(permission))
        assertTrue(manifest.contains("android:usesCleartextTraffic=\"false\""))
        val gradle = File("build.gradle.kts").readText()
        for (library in listOf("paho", "okhttp", "retrofit", "firebase", "analytics", "crashlytics", "sentry", "ktor-")) assertFalse(library, gradle.contains(library))
        assertTrue(gradle.contains("exclude(group = \"io.ktor\")"))
        val others = directory.listFiles()!!.filter { it.extension == "kt" && it.name != "RtspServer.kt" }.joinToString("\n") { it.readText() }
        for (api in listOf("Mqtt", "java.net.", "Socket", "HttpURLConnection", "okhttp", "URL(", "WebView", "DatagramSocket")) assertFalse(api, others.contains(api))
        val server = source("RtspServer")
        for (api in listOf("Socket(", "connect(", "DatagramSocket", "URL(", "HttpURLConnection", "okhttp", "Mqtt", "Log.", "println")) {
            assertFalse(api, server.replace("ServerSocket(", "").contains(api))
        }
        assertTrue(server.contains("ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port), BACKLOG) }"))
        // The peer allow-list runs before any byte is read.
        val accept = server.substringAfter("private fun acceptLoop(").substringBefore("private inner class Client")
        assertTrue(accept.contains("if (!admit(socket)) { closeQuietly(socket); continue }"))
        assertFalse(accept.contains("getInputStream"))
        val admit = server.substringAfter("private fun admit(").substringBefore("private fun reaperLoop")
        assertTrue(admit.contains("LanAddress.isAllowed(peer.address, policy.allowLoopback)"))
        assertTrue(admit.contains("policy.localAddressAllowed(socket.localAddress)")); assertTrue(admit.contains("throttle.blocked(key)"))
        assertFalse(admit.contains("getInputStream")); assertFalse(admit.contains("getOutputStream"))
        // Production policy: no loopback, Wi-Fi/Ethernet interfaces only; pre-auth deadline enforced regardless of activity.
        assertTrue(server.contains("val allowLoopback: Boolean = false"))
        assertTrue(server.contains("if (!playing && now - acceptedAt > limits.preAuthDeadlineMs) {"))
        assertTrue(server.contains("if (!playing) return null")) // '$' frames refused before PLAY
        // Every method but OPTIONS is authenticated; UDP transport is refused.
        val handle = server.substringAfter("private fun handle(").substringBefore("fun offer(")
        assertTrue(handle.indexOf("auth.verify(") < handle.indexOf("when (request.method)"))
        assertTrue(handle.contains("461, \"Unsupported Transport\""))
        // Stream off by default and refused without credentials.
        val appSettings = source("AppSettings")
        assertTrue(appSettings.contains("preferences.getBoolean(\"stream\", false)"))
        assertTrue(source("MotionService").contains("if (!StreamCredentials.valid(user, password))"))
        assertTrue(source("MotionService").contains("Manifest.permission.ACCESS_LOCAL_NETWORK"))
        assertTrue(source("RtspAuth").contains("init { require(StreamCredentials.valid(user, password))"))
        assertTrue(appSettings.contains("StreamCredentials.validPassword(value, streamUser)"))
    }
    @Test fun audioIsNeverRecordedStoredOrSent() {
        assertTrue(source("AppSettings").contains("preferences.getBoolean(\"sound\", false)"))
        val audioUsers = directory.listFiles()!!.filter { it.extension == "kt" && it.readText().contains("AudioRecord") }.map { it.name }
        assertEquals(listOf("SoundDetector.kt"), audioUsers)
        val sound = source("SoundDetector")
        for (api in listOf("MediaRecorder()", "setOutputFile", "FileOutputStream", "openFileOutput", "File(", "OutputStream", "MediaCodec", "MediaMuxer", "Encoder", "RtspServer", "Log.")) assertFalse(api, sound.contains(api))
        for (api in listOf("MediaRecorder()", "setOutputFile", "MediaMuxer", "AudioEncoder", "MicrophoneSource")) assertFalse(api, sources.contains(api))
        assertTrue(sound.contains("AudioLevel.rmsDbfs(samples, read)"))
    }
    @Test fun previewOnlyInsideSettingsNeverOverlay() {
        assertFalse(source("BlackOverlay").contains("PreviewView"))
        val previewUsers = directory.listFiles()!!.filter { it.extension == "kt" && it.readText().contains("PreviewView") }.map { it.name }
        assertEquals(listOf("SettingsActivity.kt"), previewUsers)
        val settings = source("SettingsActivity")
        assertTrue(settings.contains("window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)"))
        assertTrue(settings.contains("dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)"))
        assertTrue(settings.contains("filterTouchesWhenObscured = true"))
        assertTrue(settings.contains("RuntimeStatus.settingsOpen = true")); assertTrue(settings.contains("RuntimeStatus.settingsOpen = false"))
        assertTrue(source("MotionService").contains("if (RuntimeStatus.settingsOpen) return@post"))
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

/** Security review L-2: legacy admin cleanup runs before any auto-start early return, as in v0.1.7. */
class BootCleanupOrderContractTest {
    @Test fun cleanupRunsBeforeTheAutoStartDecision() {
        val boot = java.io.File("src/main/java/app/wakeupjh/BootReceiver.kt").readText()
        val body = boot.substringAfter("override fun onReceive(")
        val cleanup = body.indexOf("LegacyAdminCleanup.run(context, settings)")
        val autoStart = body.indexOf("autoStartOnBoot")
        assertTrue(cleanup >= 0 && autoStart >= 0)
        assertTrue("cleanup must precede the first autoStartOnBoot read", cleanup < autoStart)
        assertFalse(Regex("if \\(!settings\\.autoStartOnBoot\\) return").containsMatchIn(body))
    }
    @Test fun dialogsIgnoreTouchesWhenObscured() {
        val show = java.io.File("src/main/java/app/wakeupjh/SettingsActivity.kt").readText().substringAfter("private fun show(dialog: AlertDialog)").substringBefore("}\n")
        assertTrue(show.contains("dialog.window?.decorView?.filterTouchesWhenObscured = true"))
    }
}

/** Redesign: while sound detection is on the service never releases its microphone; settings never pauses it. */
class SoundOwnershipContractTest {
    private fun source(name: String) = java.io.File("src/main/java/app/wakeupjh/$name.kt").readText()
    @Test fun repeatedStartReconcilesTheSoundDetector() {
        val service = source("MotionService")
        val branch = service.substringAfter("if (started) {").substringBefore("val wantMic")
        assertTrue(branch.contains("reconcileSound(addMicType = false)"))
    }
    @Test fun serviceHasNoSettingsDrivenPause() {
        val all = java.io.File("src/main/java/app/wakeupjh").listFiles()!!.filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        for (gone in listOf("SoundHandOff", "soundPausedBySettings", "serviceMicReleased", "settingsOpenListener", "deferStart", "releaseTimedOut", "syncSoundWithSettings")) assertFalse(gone, all.contains(gone))
    }
    @Test fun soundChangesAreAppliedLiveWithoutRestartingTheService() {
        val settings = source("SettingsActivity")
        val toggle = settings.substringAfter("switchRow(\"Ativar deteção por som\"")
        assertTrue(toggle.substringBefore("row(\"Sensibilidade do som\"").contains("notifySoundSettings(visible = true)"))
        assertFalse(toggle.substringBefore("row(\"Sensibilidade do som\"").contains("applyChanges"))
        assertTrue(source("MotionService").contains("RuntimeStatus.soundSettingsListener = { visible ->"))
    }
    @Test fun pendingRestartHappensInOnPauseNotOnStop() {
        val settings = source("SettingsActivity")
        assertTrue(settings.substringAfter("override fun onPause()").substringBefore("override fun onStop()").contains("restartService()"))
        assertFalse(settings.substringAfter("override fun onStop()").substringBefore("override fun onDestroy()").contains("restartService()"))
    }
    @Test fun launchAppPackageHasNoSetter() {
        val settings = source("AppSettings")
        assertTrue(settings.contains("val launchAppPackage: String?"))
        assertFalse(settings.contains("var launchAppPackage"))
    }

    @Test fun bootPathShowsTheOverlayBeforeStartingTheServiceAndRemovesItInFinally() {
        val boot = java.io.File("src/main/java/app/wakeupjh/BootReceiver.kt").readText()
        val runner = boot.substringAfter("internal class BootSequenceRunner(")
        val run = runner.substringAfter("fun run() {").substringBefore("private fun afterOverlayVisible")
        assertTrue(run.indexOf("overlay = BootOverlay.show(context)") in 0 until run.indexOf("startServiceStep()"))
        val wait = runner.substringAfter("private fun afterOverlayVisible").substringBefore("private fun startServiceStep()")
        assertTrue(wait.contains("cover.isVisible"))
        val step = runner.substringAfter("private fun startServiceStep()").substringBefore("private fun waitForService")
        assertTrue(step.contains("BootReceiver.startService(context)"))
        val launch = runner.substringAfter("private fun launchOrFinish()").substringBefore("private fun finish()")
        assertTrue(launch.contains("overlay = shared"))
        val finish = runner.substringAfter("private fun finish() {").substringBefore("private fun done()")
        assertTrue(finish.contains("overlay?.remove()"))
        // One overlay per sequence: the launcher reuses the receiver's overlay instead of adding another.
        val launcher = java.io.File("src/main/java/app/wakeupjh/AppLauncher.kt").readText()
        assertTrue(launcher.contains("val cover = overlay ?: BootOverlay.show(app)"))
        assertFalse(launcher.contains("addView("))
    }

    @Test fun bootOverlayIsSmallNearlyTransparentNotTouchableAndNotFocusable() {
        val overlay = java.io.File("src/main/java/app/wakeupjh/BootOverlay.kt").readText()
        assertTrue(overlay.contains("FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE"))
        assertTrue(overlay.contains("TYPE_APPLICATION_OVERLAY"))
        assertTrue(BootOverlay.ALPHA in 1..51) // well under the 0.8 maximum obscuring opacity for touches
        assertTrue(BootOverlay.SIZE_DP in 1..48)
    }
}
