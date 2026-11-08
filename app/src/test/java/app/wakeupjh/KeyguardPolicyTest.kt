package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class KeyguardPolicyTest {
    private class Store : KeyguardPolicy.Store { override var keyguardChangedByApp = false }
    private class Platform : KeyguardPolicy.Platform {
        var owner = true
        var secure = false
        var admin = true
        var acceptDisable = true
        var acceptRestore = true
        var secureAfterDisable = false
        var secureOnRead = Int.MAX_VALUE
        var secureReads = 0
        var onSet: ((Boolean) -> Unit)? = null
        val calls = mutableListOf<Boolean>()
        var offCalls = 0
        override val isOwner get() = owner
        override val isSecure get() = secure || ++secureReads >= secureOnRead
        override val isAdminActive get() = admin
        override fun setDisabled(disabled: Boolean): Boolean {
            onSet?.invoke(disabled)
            calls += disabled
            if (disabled && secureAfterDisable) secure = true
            return if (disabled) acceptDisable else acceptRestore
        }
        override fun screenOff() { check(!secure); offCalls++ }
    }
    private val platform = Platform()
    private val store = Store()
    private val policy = KeyguardPolicy(platform, store)

    @Test fun ownerDisablesKeyguardOnEnable() {
        assertEquals(KeyguardPolicy.Mode.OWNER_MANAGED, policy.prepare(true))
        assertEquals(listOf(true), platform.calls); assertTrue(store.keyguardChangedByApp)
    }
    @Test fun recoveryMarkerWrittenBeforeAndroidChange() {
        platform.onSet = { disabled -> if (disabled) assertTrue(store.keyguardChangedByApp) }
        policy.prepare(true)
    }
    @Test fun ownerScreenOffRequiresSuccessfulDisable() {
        assertTrue(policy.screenOff(true)); assertEquals(listOf(true), platform.calls); assertEquals(1, platform.offCalls)
    }
    @Test fun refusedDisableNeverCallsLockNow() {
        platform.acceptDisable = false
        assertFalse(policy.screenOff(true)); assertEquals(0, platform.offCalls); assertFalse(store.keyguardChangedByApp)
    }
    @Test fun existingCredentialNeverCallsLockNowOrDisablesKeyguard() {
        platform.secure = true
        assertFalse(policy.screenOff(true)); assertEquals(0, platform.offCalls); assertTrue(platform.calls.isEmpty())
    }
    @Test fun credentialAddedWhileActiveRestoresOurPolicyAndStopsScreenOff() {
        policy.prepare(true); platform.secure = true
        assertFalse(policy.screenOff(true)); assertEquals(listOf(true, false), platform.calls); assertFalse(store.keyguardChangedByApp)
    }
    @Test fun credentialAppearingDuringDisableIsNotIgnored() {
        platform.secureAfterDisable = true
        assertFalse(policy.screenOff(true)); assertEquals(0, platform.offCalls); assertFalse(store.keyguardChangedByApp)
    }
    @Test fun rechecksCredentialsImmediatelyBeforeScreenOff() {
        platform.secureOnRead = 3
        assertFalse(policy.screenOff(true)); assertEquals(0, platform.offCalls); assertFalse(store.keyguardChangedByApp)
    }
    @Test fun stoppingReenablesOnlyOurAppliedPolicy() {
        policy.prepare(true); assertTrue(policy.restore()); assertEquals(listOf(true, false), platform.calls); assertFalse(store.keyguardChangedByApp)
    }
    @Test fun restoreDoesNothingIfWeDidNotChangeKeyguard() {
        assertTrue(policy.restore()); assertTrue(platform.calls.isEmpty())
    }
    @Test fun repeatedStopIsIdempotent() {
        policy.prepare(true); policy.restore(); policy.restore(); assertEquals(listOf(true, false), platform.calls)
    }
    @Test fun failedRestoreKeepsRecoveryMarker() {
        policy.prepare(true); platform.acceptRestore = false
        assertFalse(policy.restore()); assertTrue(store.keyguardChangedByApp)
    }
    @Test fun lostOwnershipNeverPretendsToRestore() {
        policy.prepare(true); platform.owner = false
        assertFalse(policy.restore()); assertTrue(store.keyguardChangedByApp); assertEquals(listOf(true), platform.calls)
    }
    @Test fun persistedMarkerCanBeRestoredAfterProcessRestart() {
        store.keyguardChangedByApp = true
        assertTrue(KeyguardPolicy(platform, store).restore()); assertEquals(listOf(false), platform.calls)
    }
    @Test fun switchingOptionOffRestoresAndUsesVisibleUiFallback() {
        policy.prepare(true)
        assertEquals(KeyguardPolicy.Mode.DISMISS_FALLBACK, policy.prepare(false))
        assertEquals(listOf(true, false), platform.calls); assertFalse(store.keyguardChangedByApp)
    }
    @Test fun administratorOnlyDoesNotCallOwnerApi() {
        platform.owner = false
        assertEquals(KeyguardPolicy.Mode.DISMISS_FALLBACK, policy.prepare(true))
        assertTrue(platform.calls.isEmpty())
    }
    @Test fun administratorOnlyWithCredentialCannotSleep() {
        platform.owner = false; platform.secure = true
        assertFalse(policy.screenOff(false)); assertEquals(0, platform.offCalls)
    }
    @Test fun revokedAdministratorCannotSleep() {
        platform.admin = false
        assertFalse(policy.screenOff(true)); assertEquals(0, platform.offCalls)
    }
    @Test fun failedRestoreCannotFallThroughToScreenOff() {
        policy.prepare(true); platform.acceptRestore = false
        assertFalse(policy.screenOff(false)); assertEquals(0, platform.offCalls)
    }
}
