package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class SoundHandOffTest {
    @Test fun settingsOpenPausesARunningDetector() =
        assertEquals(SoundHandOff.Action.PAUSE, SoundHandOff.next(true, true, true, false, true))
    @Test fun settingsOpenWithNothingRunningDoesNothing() =
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.next(true, true, false, true, true))
    @Test fun settingsClosedResumesWhatSettingsPaused() =
        assertEquals(SoundHandOff.Action.RESUME, SoundHandOff.next(false, true, false, true, true))
    @Test fun noResumeWhenMicrophoneNotAllowed() =
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.next(false, true, false, true, false))
    @Test fun noResumeWhenItWasNotPausedBySettings() =
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.next(false, true, false, false, true))
    @Test fun soundDisabledNeverActs() {
        for (open in listOf(true, false)) for (running in listOf(true, false)) for (paused in listOf(true, false))
            assertEquals(SoundHandOff.Action.NONE, SoundHandOff.next(open, false, running, paused, true))
    }
    @Test fun startIsDeferredOnlyWhileSettingsIsOpenAndSoundIsOn() {
        assertTrue(SoundHandOff.deferStart(true, true))
        assertFalse(SoundHandOff.deferStart(false, true))
        assertFalse(SoundHandOff.deferStart(true, false))
    }
}
