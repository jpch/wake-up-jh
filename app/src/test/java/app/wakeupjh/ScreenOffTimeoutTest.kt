package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class ScreenOffTimeoutTest {
    private class Fake {
        var canWrite = true
        var timeout = 30_000
        var saved: Int? = null
        val writes = mutableListOf<Int>()
        fun policy() = ScreenOffTimeout(
            canWrite = { canWrite },
            getTimeout = { timeout },
            setTimeout = { value -> writes.add(value); timeout = value; true },
            loadSaved = { saved },
            saveSaved = { saved = it },
        )
    }

    @Test fun shortenSavesOriginalOnceAndSetsOneSecond() {
        val fake = Fake()
        val policy = fake.policy()
        assertTrue(policy.shorten())
        assertEquals(30_000, fake.saved)
        assertEquals(listOf(1_000), fake.writes)
        assertTrue(policy.shorten())
        assertEquals(30_000, fake.saved)
        assertEquals(listOf(1_000, 1_000), fake.writes)
    }

    @Test fun restorePutsOriginalBackAndClearsSaved() {
        val fake = Fake()
        val policy = fake.policy()
        policy.shorten()
        assertTrue(policy.restoreIfNeeded())
        assertEquals(30_000, fake.timeout)
        assertNull(fake.saved)
        assertTrue(policy.restoreIfNeeded())
        assertEquals(listOf(1_000, 30_000), fake.writes)
    }

    @Test fun restoreAfterCrashUsesPersistedOriginal() {
        val fake = Fake().apply { saved = 15_000; timeout = 1_000 }
        assertTrue(fake.policy().restoreIfNeeded())
        assertEquals(15_000, fake.timeout)
        assertNull(fake.saved)
    }

    @Test fun doesNothingWithoutWritePermission() {
        val fake = Fake().apply { canWrite = false }
        assertFalse(fake.policy().shorten())
        assertNull(fake.saved)
        assertTrue(fake.writes.isEmpty())
        fake.saved = 30_000
        assertFalse(fake.policy().restoreIfNeeded())
        assertEquals(30_000, fake.saved)
        assertEquals(30_000, fake.timeout)
    }
}
