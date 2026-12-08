package app.wakeupjh

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test

class BootSequenceTest {
    private val boot = Intent.ACTION_BOOT_COMPLETED
    private val update = Intent.ACTION_MY_PACKAGE_REPLACED

    private fun plan(
        action: String? = boot, auto: Boolean = true, enabled: Boolean = true, overlay: Boolean = true,
        sdk: Int = 35, launch: Boolean = false,
    ) = BootSequence.plan(action, auto, enabled, overlay, sdk, launch)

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
        val p = plan(action = update, launch = true)
        assertTrue(p.startBootActivity)
        assertFalse(p.launchApp)
    }
}

class BootStartTokenTest {
    @Test fun tokenIsConsumedOnce() {
        BootStartToken.consume(0)
        BootStartToken.issue(launchApp = true, now = 1_000)
        val first = BootStartToken.consume(1_500)
        assertNotNull(first)
        assertTrue(first!!.launchApp)
        assertTrue(BootStartToken.wasConsumed(first))
        assertNull(BootStartToken.consume(1_600))
    }

    @Test fun tokensOlderThan30SecondsAreRefused() {
        val g = BootStartToken.issue(launchApp = false, now = 10_000)
        assertNull(BootStartToken.consume(10_000 + BootStartToken.MAX_AGE_MS + 1))
        assertFalse(BootStartToken.wasConsumed(g))
        val fresh = BootStartToken.issue(launchApp = false, now = 100_000)
        assertNotNull(BootStartToken.consume(100_000 + BootStartToken.MAX_AGE_MS))
        assertTrue(BootStartToken.wasConsumed(fresh))
    }

    @Test fun issueReusesAPendingValidTokenAndMergesTheLaunchFlag() {
        BootStartToken.consume(0)
        val first = BootStartToken.issue(launchApp = false, now = 1_000)   // e.g. MY_PACKAGE_REPLACED
        val second = BootStartToken.issue(launchApp = true, now = 2_000)   // overlapping BOOT_COMPLETED
        assertSame(first, second)
        assertEquals(1_000L, second.issuedAt)                              // expiry counted from the first issue
        val consumed = BootStartToken.consume(2_500)
        assertSame(first, consumed)
        assertTrue(consumed!!.launchApp)
    }

    @Test fun issueReplacesAnExpiredPendingToken() {
        BootStartToken.consume(0)
        val old = BootStartToken.issue(false, 0)
        val fresh = BootStartToken.issue(false, BootStartToken.MAX_AGE_MS + 1)
        assertNotSame(old, fresh)
    }

    @Test fun fallbackDoesNotRevokeTheTokenSoALateActivityStillRuns() {
        BootStartToken.consume(0)
        val token = BootStartToken.issue(launchApp = true, now = 0)
        // Fallback at 4.5 s: token unconsumed, service not running -> fallback acts, token untouched.
        assertEquals(BootFallback.Action.NOTIFY, BootFallback.decide(BootStartToken.wasConsumed(token), false, 36))
        val late = BootStartToken.consume(10_000)
        assertSame(token, late)
        assertNull(BootStartToken.consume(10_100)) // still one-shot
    }

    @Test fun revokeOnlyClearsItsOwnGrant() {
        BootStartToken.consume(0)
        val old = BootStartToken.issue(false, 0)
        BootStartToken.consume(0)
        val newer = BootStartToken.issue(true, 0)
        BootStartToken.revoke(old)
        assertSame(newer, BootStartToken.consume(0))
        val g = BootStartToken.issue(false, 0)
        BootStartToken.revoke(g)
        assertNull(BootStartToken.consume(0))
    }

}

class BootFallbackTest {
    @Test fun nothingToDoWhenTheActivityRanOrTheServiceRuns() {
        assertEquals(BootFallback.Action.NONE, BootFallback.decide(tokenConsumed = true, serviceRunning = false, sdkInt = 36))
        assertEquals(BootFallback.Action.NONE, BootFallback.decide(tokenConsumed = false, serviceRunning = true, sdkInt = 36))
    }

    @Test fun droppedActivityFallsBackToDirectStartOnApi26To34() {
        for (sdk in listOf(26, 30, 34)) {
            assertEquals("sdk $sdk", BootFallback.Action.DIRECT_START, BootFallback.decide(false, false, sdk))
        }
    }

    @Test fun droppedActivityShowsTheResumeNotificationOnAndroid15Plus() {
        for (sdk in listOf(35, 36, 37)) {
            assertEquals("sdk $sdk", BootFallback.Action.NOTIFY, BootFallback.decide(false, false, sdk))
        }
    }
}

class SoundWatchdogTest {
    @Test fun failuresDoubleTheDelayFrom5To60Seconds() {
        val w = SoundWatchdog()
        assertEquals(5_000L, w.currentDelayMs)
        val after = mutableListOf<Long>()
        repeat(6) { w.onFailure(0); after += w.currentDelayMs }
        assertEquals(listOf(10_000L, 20_000L, 40_000L, 60_000L, 60_000L, 60_000L), after)
    }

    @Test fun retryWindowsAre5Then10Then20() {
        val w = SoundWatchdog()
        assertTrue(w.shouldRetry(0))
        w.onFailure(0)            // next retry at 5 s
        assertFalse(w.shouldRetry(4_999))
        assertTrue(w.shouldRetry(5_000))
        w.onFailure(5_000)        // next retry at 15 s (10 s later)
        assertFalse(w.shouldRetry(14_999))
        assertTrue(w.shouldRetry(15_000))
        w.onFailure(15_000)       // next retry at 35 s (20 s later)
        assertFalse(w.shouldRetry(34_999))
        assertTrue(w.shouldRetry(35_000))
    }

    @Test fun successResetsTheBackOff() {
        val w = SoundWatchdog()
        repeat(5) { w.onFailure(0) }
        assertEquals(60_000L, w.currentDelayMs)
        w.onSuccess()
        assertEquals(SoundWatchdog.FIRST_MS, w.currentDelayMs)
        assertTrue(w.shouldRetry(0))
    }
}

class BootActivityPlanTest {
    @Test fun serviceAlreadyRunningMeansLaunchOnly() {
        assertEquals(BootActivityPlan.Step.LAUNCH_ONLY, BootActivityPlan.step(serviceRunning = true))
    }

    @Test fun serviceNotRunningMeansStartTheServiceThenLaunch() {
        assertEquals(BootActivityPlan.Step.START_SERVICE_THEN_LAUNCH, BootActivityPlan.step(serviceRunning = false))
    }
}
