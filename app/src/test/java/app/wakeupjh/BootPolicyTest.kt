package app.wakeupjh

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test

class BootPolicyTest {
    private val boot = Intent.ACTION_BOOT_COMPLETED
    private val update = Intent.ACTION_MY_PACKAGE_REPLACED
    private val ha = "io.homeassistant.companion.android"

    @Test fun resumesDetectionOnBootAndUpdateWhenAutoStartAndEnabled() {
        assertTrue(BootPolicy.shouldResumeDetection(boot, true, true))
        assertTrue(BootPolicy.shouldResumeDetection(update, true, true))
    }
    @Test fun autoStartSwitchOffStopsEverything() {
        assertFalse(BootPolicy.shouldResumeDetection(boot, false, true))
        assertFalse(BootPolicy.shouldResumeDetection(update, false, true))
    }
    @Test fun detectionOffMeansNothingStartsAfterBoot() {
        assertFalse(BootPolicy.shouldResumeDetection(boot, true, false))
    }
    @Test fun otherBroadcastsAreIgnored() {
        for (action in listOf(null, "", Intent.ACTION_SCREEN_ON, "android.intent.action.QUICKBOOT_POWERON", "app.wakeupjh.FAKE")) {
            assertFalse(action.toString(), BootPolicy.shouldResumeDetection(action, true, true))
        }
    }
}
