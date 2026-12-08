package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class SoundDebugTest {
    @Test fun wakeDecisionFollowsTheThresholdOfTheGivenSensitivity() {
        // Sensitivity 50 reacts from -35 dBFS.
        assertTrue(SoundDebug.reading(-34.9, 50).wouldWake)
        assertTrue(SoundDebug.reading(-35.0, 50).wouldWake)
        assertFalse(SoundDebug.reading(-35.1, 50).wouldWake)
        assertEquals(-35.0, SoundDebug.reading(-60.0, 50).thresholdDbfs, 1e-9)
    }
    @Test fun sensitivityEndsMatchTheDocumentedRange() {
        assertFalse(SoundDebug.reading(-11.0, 0).wouldWake)   // 0 needs -10 dBFS
        assertTrue(SoundDebug.reading(-10.0, 0).wouldWake)
        assertTrue(SoundDebug.reading(-60.0, 100).wouldWake)  // 100 reacts from -60 dBFS
        assertFalse(SoundDebug.reading(-61.0, 100).wouldWake)
    }
    @Test fun sameLevelFlipsLiveWhenTheSliderMoves() {
        val level = -42.0
        assertFalse(SoundDebug.reading(level, 20).wouldWake)
        assertTrue(SoundDebug.reading(level, 80).wouldWake)
    }
    @Test fun silenceAndNonFiniteNeverWake() {
        assertFalse(SoundDebug.reading(AudioLevel.SILENCE_DBFS, 100).wouldWake)
        assertFalse(SoundDebug.reading(Double.NaN, 100).wouldWake)
        assertFalse(SoundDebug.reading(Double.NEGATIVE_INFINITY, 100).wouldWake)
    }
    @Test fun matchesTheDetectorsOwnDecision() {
        for (sensitivity in listOf(0, 25, 50, 75, 100)) for (level in listOf(-90.0, -60.0, -47.5, -35.0, -20.0, -10.0, 0.0))
            assertEquals("$sensitivity/$level", AudioLevel.isLoud(level, sensitivity), SoundDebug.reading(level, sensitivity).wouldWake)
    }
    @Test fun staleReadings() {
        assertTrue(SoundDebug.isStale(null, 10_000))
        assertFalse(SoundDebug.isStale(9_000, 10_000))
        assertFalse(SoundDebug.isStale(8_500, 10_000))
        assertTrue(SoundDebug.isStale(8_499, 10_000))
    }
    @Test fun planOrdersTheReasons() {
        assertEquals(SoundDebug.State.DISABLED, SoundDebug.plan(false, true, false, false))
        assertEquals(SoundDebug.State.DISABLED, SoundDebug.plan(false, false, true, true))
        assertEquals(SoundDebug.State.NEEDS_PERMISSION, SoundDebug.plan(true, false, false, false))
        assertEquals(SoundDebug.State.MICROPHONE_FAILED, SoundDebug.plan(true, true, false, true))
        assertEquals(SoundDebug.State.WAITING_FOR_SERVICE, SoundDebug.plan(true, true, true, false))
        assertEquals(SoundDebug.State.RUN, SoundDebug.plan(true, true, false, false))
    }
    @Test fun onlyRunHasNoMessage() {
        for (state in SoundDebug.State.values()) assertEquals(state.name, state == SoundDebug.State.RUN, SoundDebug.message(state) == null)
    }
    @Test fun formatShowsLevelThresholdAndDecision() {
        assertEquals("Som agora: -50 dBFS · acorda a partir de -35 dBFS", SoundDebug.format(SoundDebug.reading(-50.0, 50)))
        assertEquals("Som agora: -20 dBFS · acorda a partir de -35 dBFS · ACORDARIA", SoundDebug.format(SoundDebug.reading(-20.0, 50)))
    }
    @Test fun meterIsClamped() {
        assertEquals(0, SoundDebug.meterPercent(AudioLevel.SILENCE_DBFS))
        assertEquals(0, SoundDebug.meterPercent(Double.NaN))
        assertEquals(50, SoundDebug.meterPercent(-40.0))
        assertEquals(100, SoundDebug.meterPercent(0.0))
        assertEquals(100, SoundDebug.meterPercent(6.0))
    }
}
