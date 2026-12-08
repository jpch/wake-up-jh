package app.wakeupjh

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test

class BootSequenceTest {
    private val boot = Intent.ACTION_BOOT_COMPLETED
    private val update = Intent.ACTION_MY_PACKAGE_REPLACED

    private fun plan(
        action: String? = boot, auto: Boolean = true, enabled: Boolean = true, overlay: Boolean = true,
        sdk: Int = 35, sound: Boolean = false, mic: Boolean = false, launch: Boolean = false,
    ) = BootSequence.plan(action, auto, enabled, overlay, sdk, sound, mic, launch)

    @Test fun overlayGrantedShowsOverlayFirstAndStartsTheServiceOnEveryApi() {
        for (sdk in listOf(26, 33, 34, 35, 36, 37)) {
            val p = plan(sdk = sdk, overlay = true)
            assertTrue("sdk $sdk", p.overlayFirst)
            assertTrue("sdk $sdk", p.startService)
            assertTrue(p.needsAsync)
        }
    }

    @Test fun withoutOverlayAndroid15PlusKeepsTheResumeNotificationOnly() {
        val p = plan(overlay = false, sdk = 35)
        assertFalse(p.overlayFirst)
        assertFalse(p.startService)
        assertTrue(p.resumeNotificationOnFailure)
        assertFalse(p.needsAsync)
    }

    @Test fun withoutOverlayApi26To34StillTriesTheDirectStart() {
        val p = plan(overlay = false, sdk = 34)
        assertFalse(p.overlayFirst)
        assertTrue(p.startService)
    }

    @Test fun microphoneTypeOnlyWhenSoundIsOnAndGrantedAndTheServiceStarts() {
        assertTrue(plan(sound = true, mic = true).microphoneType)
        assertFalse(plan(sound = true, mic = false).microphoneType)
        assertFalse(plan(sound = false, mic = true).microphoneType)
        assertFalse(plan(overlay = false, sdk = 36, sound = true, mic = true).microphoneType)
    }

    @Test fun chosenAppIsLaunchedOnlyAfterARealBoot() {
        assertTrue(plan(launch = true).launchApp)
        assertFalse(plan(action = update, launch = true).launchApp)
        assertFalse(plan(launch = false).launchApp)
    }

    @Test fun autoStartOffOrDetectionOffDoesNothing() {
        for (p in listOf(plan(auto = false, launch = true), plan(enabled = false, launch = true))) {
            assertFalse(p.overlayFirst)
            assertFalse(p.startService)
            assertFalse(p.launchApp)
            assertFalse(p.resumeNotificationOnFailure)
            assertFalse(p.needsAsync)
        }
    }

    @Test fun updateBroadcastResumesTheServiceWithTheOverlayButNeverLaunches() {
        val p = plan(action = update, launch = true, sound = true, mic = true)
        assertTrue(p.overlayFirst)
        assertTrue(p.startService)
        assertTrue(p.microphoneType)
        assertFalse(p.launchApp)
    }
}
