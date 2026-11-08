package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class AdminAccessTest {
    @Test fun ownerTakesPrecedenceOverAdministrator() {
        val state = AdminAccess.from(true, true)
        assertEquals(AdminAccess.OWNER, state); assertEquals("Dono", state.label); assertFalse(state.canActivate); assertFalse(state.needsNoLockHint)
    }
    @Test fun ownerDoesNotRequireASecondActivationPrompt() {
        assertEquals(AdminAccess.OWNER, AdminAccess.from(true, false)); assertFalse(AdminAccess.from(true, false).canActivate)
    }
    @Test fun administratorHidesButtonAndShowsNoneHint() {
        val state = AdminAccess.from(false, true)
        assertEquals("Administrador", state.label); assertFalse(state.canActivate); assertTrue(state.needsNoLockHint)
    }
    @Test fun inactiveIncludingCancelledConsentKeepsButtonAvailable() {
        val state = AdminAccess.from(false, false)
        assertEquals("Inativo", state.label); assertTrue(state.canActivate); assertFalse(state.needsNoLockHint)
    }
    @Test fun refreshReflectsGrantAndRevocationRatherThanCachedResult() {
        assertTrue(AdminAccess.from(false, false).canActivate)
        assertFalse(AdminAccess.from(false, true).canActivate)
        assertTrue(AdminAccess.from(false, false).canActivate)
    }
}
