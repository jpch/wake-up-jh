package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class KeepOnPolicyTest {
    private class Lock : KeepOnPolicy.Lock {
        override var held = false
        var acquisitions = 0
        var releases = 0
        override fun acquire(timeout: Long) { assertEquals(600_000L, timeout); acquisitions++; held = true }
        override fun release() { releases++; held = false }
    }
    @Test fun startsBothLocksAndRenewsWithoutMotionOrActivity() {
        val display = Lock(); val cpu = Lock(); val policy = KeepOnPolicy(display, cpu)
        policy.start(0)
        for (t in 1000L..3_600_000L step 1000) policy.tick(t)
        assertTrue(display.held); assertTrue(cpu.held)
        assertEquals(13, display.acquisitions); assertEquals(13, cpu.acquisitions)
    }
    @Test fun blackOrVisibleNeverReleasesDisplay() {
        val display = Lock(); val cpu = Lock(); val policy = KeepOnPolicy(display, cpu)
        val screen = ScreenState(30_000, 0.12, 0.03)
        policy.start(0); screen.command(true, 0); screen.tick(30_000); policy.tick(30_000)
        assertFalse(screen.screenOn); assertTrue(display.held)
        screen.command(true, 40_000); policy.tick(40_000); assertTrue(display.held)
        assertEquals(0, display.releases)
    }
    @Test fun stopReleasesBothAndDoesNotReacquire() {
        val display = Lock(); val cpu = Lock(); val policy = KeepOnPolicy(display, cpu)
        policy.start(0); policy.stop(); policy.tick(900_000); policy.stop()
        assertFalse(display.held); assertFalse(cpu.held)
        assertEquals(1, display.acquisitions); assertEquals(1, display.releases); assertEquals(1, cpu.releases)
    }
    @Test fun expiredLockReacquiredOnNextTick() {
        val display = Lock(); val cpu = Lock(); val policy = KeepOnPolicy(display, cpu)
        policy.start(0); display.held = false; policy.tick(1000)
        assertTrue(display.held); assertEquals(2, display.acquisitions)
    }
    @Test fun restartAcquiresAgain() {
        val display = Lock(); val cpu = Lock(); val policy = KeepOnPolicy(display, cpu)
        policy.start(0); policy.stop(); policy.start(100)
        assertEquals(2, display.acquisitions)
    }

    @Test fun idleScreenOffReleasesDisplayAndKeepsCpu() {
        val display = Lock(); val cpu = Lock(); val policy = KeepOnPolicy(display, cpu)
        policy.start(0)
        policy.holdDisplay = false
        policy.tick(1_000)
        assertFalse(display.held); assertTrue(cpu.held)
        assertEquals(1, display.releases)
        policy.tick(300_000)
        assertFalse(display.held); assertTrue(cpu.held)
        assertEquals(1, display.acquisitions)
        policy.holdDisplay = true
        policy.tick(301_000)
        assertTrue(display.held)
        assertEquals(2, display.acquisitions)
    }
}
