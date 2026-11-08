package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test
import app.wakeupjh.ScreenState.Action.*

class ScreenStateTest {
    private fun machine() = ScreenState(30_000, 0.12, 0.03)
    @Test fun weakMotionDoesNotWake() { val s = machine(); assertEquals(NONE, s.motion(0.05, 0)); assertFalse(s.screenOn) }
    @Test fun wakeAtThreshold() { val s = machine(); assertEquals(WAKE, s.motion(0.12, 0)); assertTrue(s.screenOn) }
    @Test fun sleepsAtExactIdleDeadline() {
        val s = machine(); s.motion(0.2, 1000); assertEquals(NONE, s.tick(30_999)); assertEquals(SLEEP, s.tick(31_000)); assertEquals(NONE, s.tick(32_000))
    }
    @Test fun weakerMotionRenewsWhileAwake() {
        val s = machine(); s.motion(0.2, 0); assertEquals(NONE, s.motion(0.03, 29_000)); assertEquals(NONE, s.tick(30_000)); assertEquals(SLEEP, s.tick(59_000))
    }
    @Test fun noiseDoesNotRenew() { val s = machine(); s.motion(0.2, 0); s.motion(0.029, 29_000); assertEquals(SLEEP, s.tick(30_000)) }
    @Test fun persistentMovementKeepsScreenOn() {
        val s = machine(); s.motion(1.0, 0); for (t in 1000L..120_000L step 1000) assertEquals(NONE, s.motion(0.04, t)); assertTrue(s.screenOn)
    }
    @Test fun initiallyVisibleStartsIdleTimer() { val s = machine(); s.command(true, 20_000); assertEquals(SLEEP, s.tick(50_000)) }
    @Test fun samplingVisualStateDoesNotRenew() { val s = machine(); s.command(true, 0); s.tick(29_000); assertEquals(SLEEP, s.tick(30_000)) }
    @Test fun blackReturnsToWakeThreshold() { val s = machine(); s.motion(1.0, 0); s.command(false, 1000); assertEquals(NONE, s.motion(0.04, 2000)) }
    @Test fun remoteOnAlsoHasIdleDeadline() { val s = machine(); assertEquals(WAKE, s.command(true, 500)); assertEquals(SLEEP, s.tick(30_500)) }
    @Test fun remoteOffRearmsMotionImmediately() { val s = machine(); s.command(true, 0); assertEquals(SLEEP, s.command(false, 200)); assertEquals(WAKE, s.motion(0.2, 1000)) }
    @Test fun absentFramesStillAllowTimeout() { val s = machine(); s.motion(1.0, 0); assertEquals(SLEEP, s.tick(60_000)) }
    @Test fun invalidMotionIgnored() { val s = machine(); assertEquals(NONE, s.motion(Double.NaN, 0)); assertEquals(NONE, s.motion(2.0, 0)); assertEquals(NONE, s.motion(-1.0, 0)) }
    @Test fun configurableTimeout() { val s = ScreenState(5000, 0.2, 0.1); s.command(true, 0); assertEquals(SLEEP, s.tick(5000)) }
    @Test(expected = IllegalArgumentException::class) fun invalidThresholdOrderRejected() { ScreenState(30_000, 0.03, 0.12) }
    @Test(expected = IllegalArgumentException::class) fun invalidTimeoutRejected() { ScreenState(0, 0.2, 0.1) }
    @Test fun touchRestoresVisibilityWithNewDeadline() {
        val s = machine(); s.command(false, 0)
        assertEquals(WAKE, s.command(true, 2000))
        assertEquals(NONE, s.tick(31_999)); assertEquals(SLEEP, s.tick(32_000))
    }
    @Test fun physicalDisplayRemainingOnDoesNotUndoBlack() {
        val s = machine(); s.command(true, 0); s.tick(30_000)
        for (t in 31_000L..120_000L step 1000) assertEquals(NONE, s.tick(t))
        assertFalse(s.screenOn)
    }
}
