package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class SensitivityTest {
    @Test fun endpoints() {
        assertEquals(0.5, Sensitivity.wakeThreshold(0), 1e-9)
        assertEquals(0.01, Sensitivity.wakeThreshold(100), 1e-9)
    }
    @Test fun higherIsMoreSensitive() {
        for (s in 0 until 100) assertTrue("s=$s", Sensitivity.wakeThreshold(s + 1) < Sensitivity.wakeThreshold(s))
    }
    @Test fun keepIsAQuarterOfWakeAndValidForScreenState() {
        for (s in 0..100) {
            val wake = Sensitivity.wakeThreshold(s); val keep = Sensitivity.keepThreshold(s)
            assertEquals(wake / 4, keep, 1e-12)
            ScreenState(30_000, wake, keep) // Must satisfy 0 < keep <= wake <= 1.
        }
    }
    @Test fun outOfRangeIsClamped() {
        assertEquals(Sensitivity.wakeThreshold(0), Sensitivity.wakeThreshold(-5), 0.0)
        assertEquals(Sensitivity.wakeThreshold(100), Sensitivity.wakeThreshold(500), 0.0)
    }
    @Test fun defaultMatchesOldDefaults() {
        assertEquals(Sensitivity.DEFAULT, Sensitivity.fromWakePercent(12))
        assertEquals(0.12, Sensitivity.wakeThreshold(Sensitivity.DEFAULT), 0.005)
        assertEquals(0.03, Sensitivity.keepThreshold(Sensitivity.DEFAULT), 0.002)
    }
    @Test fun legacyPercentRoundTrips() {
        for (percent in 1..50) assertEquals("percent=$percent", percent / 100.0, Sensitivity.wakeThreshold(Sensitivity.fromWakePercent(percent)), percent / 100.0 * 0.03)
        assertEquals(0, Sensitivity.fromWakePercent(80))
        assertEquals(100, Sensitivity.fromWakePercent(1))
        assertEquals(100, Sensitivity.fromWakePercent(0))
    }
}
