package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class SoundReconcileTest {
    @Test fun stopsARunningDetectorOnlyWhenSoundIsOffOrTheTypeIsGone() {
        assertEquals(SoundReconcile.Action.STOP, SoundReconcile.reconcile(false, true, true))
        assertEquals(SoundReconcile.Action.STOP, SoundReconcile.reconcile(true, false, true))
    }
    @Test fun startsWhenWantedAllowedAndNotRunning() =
        assertEquals(SoundReconcile.Action.START, SoundReconcile.reconcile(true, true, false))
    @Test fun doesNothingWhenAlreadyRunningAndWanted() =
        assertEquals(SoundReconcile.Action.NONE, SoundReconcile.reconcile(true, true, true))
    @Test fun doesNothingWhenOffAndNotRunning() {
        assertEquals(SoundReconcile.Action.NONE, SoundReconcile.reconcile(false, true, false))
        assertEquals(SoundReconcile.Action.NONE, SoundReconcile.reconcile(false, false, false))
        assertEquals(SoundReconcile.Action.NONE, SoundReconcile.reconcile(true, false, false))
    }
    @Test fun microphoneTypeIsRequestedOnlyFromVisibleSettingsWhenMissing() {
        assertTrue(SoundReconcile.mayRequestMicType(true, true, false))
        assertFalse(SoundReconcile.mayRequestMicType(true, false, false))
        assertFalse(SoundReconcile.mayRequestMicType(false, true, false))
        assertFalse(SoundReconcile.mayRequestMicType(true, true, true))
    }
}
