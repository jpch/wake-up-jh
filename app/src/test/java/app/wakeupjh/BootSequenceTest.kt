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

    @Test fun overlayGrantedStartsTheBootActivityOnEveryApi() {
        for (sdk in listOf(26, 33, 34, 35, 36, 37)) {
            val p = plan(sdk = sdk, overlay = true)
            assertTrue("sdk $sdk", p.startBootActivity)
            assertFalse("sdk $sdk", p.directServiceStart)
        }
    }

    @Test fun withoutOverlayAndroid15PlusKeepsTheResumeNotificationOnly() {
        val p = plan(overlay = false, sdk = 35)
        assertFalse(p.startBootActivity)
        assertFalse(p.directServiceStart)
        assertTrue(p.resumeNotificationOnFailure)
    }

    @Test fun withoutOverlayApi26To34StillTriesTheDirectStart() {
        val p = plan(overlay = false, sdk = 34)
        assertFalse(p.startBootActivity)
        assertTrue(p.directServiceStart)
    }

    @Test fun microphoneTypeOnlyWhenSoundIsOnAndGrantedAndTheServiceStarts() {
        assertTrue(plan(sound = true, mic = true).microphoneType)
        assertFalse(plan(sound = true, mic = false).microphoneType)
        assertFalse(plan(sound = false, mic = true).microphoneType)
        assertFalse(plan(overlay = false, sdk = 36, sound = true, mic = true).microphoneType)
        assertTrue(plan(overlay = false, sdk = 34, sound = true, mic = true).microphoneType)
    }

    @Test fun chosenAppIsLaunchedOnlyAfterARealBootFromTheBootActivity() {
        assertTrue(plan(launch = true).launchApp)
        assertFalse(plan(action = update, launch = true).launchApp)
        assertFalse(plan(launch = false).launchApp)
        assertFalse(plan(overlay = false, sdk = 30, launch = true).launchApp)
    }

    @Test fun autoStartOffOrDetectionOffDoesNothing() {
        for (p in listOf(plan(auto = false, launch = true), plan(enabled = false, launch = true))) {
            assertFalse(p.startBootActivity)
            assertFalse(p.directServiceStart)
            assertFalse(p.launchApp)
            assertFalse(p.resumeNotificationOnFailure)
        }
    }

    @Test fun updateBroadcastStartsTheBootActivityButNeverLaunches() {
        val p = plan(action = update, launch = true, sound = true, mic = true)
        assertTrue(p.startBootActivity)
        assertTrue(p.microphoneType)
        assertFalse(p.launchApp)
    }
}

class BootStartTokenTest {
    @Test fun tokenIsConsumedOnce() {
        BootStartToken.consume()
        BootStartToken.issue(launchApp = true)
        val first = BootStartToken.consume()
        assertNotNull(first)
        assertTrue(first!!.launchApp)
        assertNull(BootStartToken.consume())
    }

    @Test fun revokeOnlyClearsItsOwnGrant() {
        val old = BootStartToken.issue(false)
        val newer = BootStartToken.issue(true)
        BootStartToken.revoke(old)
        assertSame(newer, BootStartToken.consume())
        val g = BootStartToken.issue(false)
        BootStartToken.revoke(g)
        assertNull(BootStartToken.consume())
    }
}
