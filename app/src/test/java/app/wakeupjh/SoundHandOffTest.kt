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

class SoundReconcileTest {
    @Test fun repeatedStartStopsDetectorWhenSoundSwitchedOff() =
        assertEquals(SoundHandOff.Action.STOP, SoundHandOff.reconcile(false, true, true, false, false))
    @Test fun repeatedStartStopsDetectorWhenMicrophoneNotAllowed() =
        assertEquals(SoundHandOff.Action.STOP, SoundHandOff.reconcile(true, false, true, false, false))
    @Test fun nothingToStopWhenNotRunning() {
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.reconcile(false, true, false, false, false))
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.reconcile(true, false, false, false, false))
    }
    @Test fun repeatedStartStartsWantedDetectorWhenSettingsClosed() =
        assertEquals(SoundHandOff.Action.START, SoundHandOff.reconcile(true, true, false, false, false))
    @Test fun doesNotStartWhileSettingsOpenOrPausedBySettings() {
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.reconcile(true, true, false, true, false))
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.reconcile(true, true, false, false, true))
    }
    @Test fun runningAndWantedIsLeftAlone() =
        assertEquals(SoundHandOff.Action.NONE, SoundHandOff.reconcile(true, true, true, false, false))
}

class MicrophoneGateTest {
    @Test fun startsWhenNoServiceRuns() =
        assertEquals(SoundHandOff.Gate.START, SoundHandOff.gate(false, false, 0))
    @Test fun startsOnceTheServiceConfirmsRelease() =
        assertEquals(SoundHandOff.Gate.START, SoundHandOff.gate(true, true, 10_000))
    @Test fun waitsWhileTheServiceStillHoldsTheMicrophone() {
        assertEquals(SoundHandOff.Gate.WAIT, SoundHandOff.gate(true, false, 0))
        assertEquals(SoundHandOff.Gate.WAIT, SoundHandOff.gate(true, false, SoundHandOff.RELEASE_WAIT_MS - 1))
    }
    @Test fun givesUpAfterTheBound() {
        assertEquals(SoundHandOff.Gate.TIMED_OUT, SoundHandOff.gate(true, false, SoundHandOff.RELEASE_WAIT_MS))
        assertEquals(SoundHandOff.Gate.TIMED_OUT, SoundHandOff.gate(true, false, 60_000))
    }
}
