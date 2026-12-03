package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class AudioLevelTest {
    @Test fun silence() {
        assertEquals(AudioLevel.SILENCE_DBFS, AudioLevel.rmsDbfs(ShortArray(100), 100), 0.0)
        assertEquals(AudioLevel.SILENCE_DBFS, AudioLevel.rmsDbfs(ShortArray(10), 0), 0.0)
        assertEquals(AudioLevel.SILENCE_DBFS, AudioLevel.rmsDbfs(ShortArray(10), -3), 0.0)
    }
    @Test fun fullScaleSquareIsZeroDbfs() {
        assertEquals(0.0, AudioLevel.rmsDbfs(ShortArray(100) { if (it % 2 == 0) Short.MIN_VALUE else Short.MIN_VALUE }, 100), 0.01)
    }
    @Test fun halfScaleIsMinusSix() { assertEquals(-6.02, AudioLevel.rmsDbfs(ShortArray(64) { if (it % 2 == 0) 16384 else -16384 }, 64), 0.01) }
    @Test fun countLimitsSamples() {
        val samples = ShortArray(100); for (i in 0 until 50) samples[i] = 16384
        assertEquals(-6.02, AudioLevel.rmsDbfs(samples, 50), 0.01)
        assertEquals(-6.02, AudioLevel.rmsDbfs(ShortArray(4) { 16384 }, 400), 0.01)
    }
    @Test fun thresholdMapping() {
        assertEquals(-10.0, AudioLevel.thresholdDbfs(0), 0.0)
        assertEquals(-60.0, AudioLevel.thresholdDbfs(100), 0.0)
        assertEquals(-35.0, AudioLevel.thresholdDbfs(AudioLevel.DEFAULT_SENSITIVITY), 0.0)
        assertEquals(-60.0, AudioLevel.thresholdDbfs(1000), 0.0)
        for (s in 0 until 100) assertTrue(AudioLevel.thresholdDbfs(s + 1) < AudioLevel.thresholdDbfs(s))
    }
    @Test fun loudness() {
        assertTrue(AudioLevel.isLoud(-20.0, 50)); assertTrue(AudioLevel.isLoud(-35.0, 50)); assertFalse(AudioLevel.isLoud(-36.0, 50))
        assertFalse(AudioLevel.isLoud(-20.0, 0)); assertTrue(AudioLevel.isLoud(-55.0, 100))
        assertFalse(AudioLevel.isLoud(Double.NaN, 100))
    }
}
