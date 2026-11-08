package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class LegacyAdminMigrationTest {
    private class Platform(var owner: Boolean = false, var admin: Boolean = false) : LegacyAdminMigration.Platform {
        val events = mutableListOf<String>()
        var restored = true
        var fail = false
        var asynchronous = false
        override val isOwner get() = owner
        override val isAdmin get() = admin
        override fun restoreKeyguard(): Boolean { events += "restore"; if (fail) throw SecurityException(); return restored }
        override fun clearOwner() { events += "clear"; owner = false }
        override fun removeAdmin() { events += "remove"; if (!asynchronous) admin = false }
    }
    @Test fun freshInstallNeedsNoAuthority() {
        val p = Platform(); assertTrue(LegacyAdminMigration(p).run()); assertTrue(p.events.isEmpty())
    }
    @Test fun ownerRestoresBeforeRelinquishingAndRemovesRemainingAdmin() {
        val p = Platform(true, true); assertTrue(LegacyAdminMigration(p).run())
        assertEquals(listOf("restore", "clear", "remove"), p.events)
    }
    @Test fun adminOnlyIsRemovedWithoutKeyguardChanges() {
        val p = Platform(admin = true); assertTrue(LegacyAdminMigration(p).run()); assertEquals(listOf("remove"), p.events)
    }
    @Test fun failedRestorePreservesOwnerAndAllowsRetry() {
        val p = Platform(true, true); p.restored = false
        assertFalse(LegacyAdminMigration(p).run()); assertTrue(p.owner); assertEquals(listOf("restore"), p.events)
        p.restored = true; assertTrue(LegacyAdminMigration(p).run())
    }
    @Test fun permissionExceptionDoesNotClearOwner() {
        val p = Platform(true, true); p.fail = true
        assertFalse(LegacyAdminMigration(p).run()); assertTrue(p.owner); assertEquals(listOf("restore"), p.events)
    }
    @Test fun asyncRemovalIsRetriedAndOnlyThenMarkedComplete() {
        val p = Platform(admin = true); p.asynchronous = true
        assertFalse(LegacyAdminMigration(p).run()); p.admin = false
        assertTrue(LegacyAdminMigration(p).run())
    }
    @Test fun cleanupIsIdempotent() {
        val p = Platform(true, true); val migration = LegacyAdminMigration(p)
        assertTrue(migration.run()); val original = p.events.toList()
        assertTrue(migration.run()); assertEquals(original, p.events)
    }
}
