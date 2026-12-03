package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class AuthThrottleTest {
    private var now = 1_000_000L
    private val throttle = AuthThrottle { now }

    @Test fun peerLockedAfterFiveFailuresAndReleasedAfterBackoff() {
        repeat(4) { throttle.failure("10.0.0.5") }
        assertFalse(throttle.blocked("10.0.0.5"))
        throttle.failure("10.0.0.5")
        assertTrue(throttle.blocked("10.0.0.5"))
        assertFalse("other peers unaffected", throttle.blocked("10.0.0.6"))
        now += AuthThrottle.PEER_LOCK_MS - 1; assertTrue(throttle.blocked("10.0.0.5"))
        now += 1; assertFalse(throttle.blocked("10.0.0.5"))
    }
    @Test fun backoffDoublesAndIsCapped() {
        var expected = AuthThrottle.PEER_LOCK_MS
        repeat(8) { level ->
            repeat(AuthThrottle.PEER_FAILURES) { throttle.failure("p") }
            val locked = minOf(expected, AuthThrottle.PEER_LOCK_MAX_MS)
            now += locked - 1; assertTrue("level $level", throttle.blocked("p"))
            now += 1; assertFalse("level $level", throttle.blocked("p"))
            expected *= 2
        }
    }
    @Test fun successClearsPeer() {
        repeat(4) { throttle.failure("p") }
        throttle.success("p")
        repeat(4) { throttle.failure("p") }
        assertFalse(throttle.blocked("p"))
    }
    @Test fun globalLockoutSparesRecentlyAuthenticatedPeers() {
        throttle.success("viewer")
        for (i in 0 until AuthThrottle.GLOBAL_FAILURES) throttle.failure("attacker-$i") // one failure each: no peer lock
        assertTrue(throttle.blocked("newcomer"))
        assertTrue(throttle.blocked("attacker-1"))
        assertFalse("known viewer keeps working", throttle.blocked("viewer"))
        now += AuthThrottle.GLOBAL_LOCK_MS
        assertFalse(throttle.blocked("newcomer"))
    }
    @Test fun slowFailuresDoNotTriggerGlobalLockout() {
        repeat(AuthThrottle.GLOBAL_FAILURES * 3) { i -> throttle.failure("peer-$i"); now += AuthThrottle.GLOBAL_WINDOW_MS / (AuthThrottle.GLOBAL_FAILURES - 1) + 1 }
        assertFalse(throttle.blocked("someone"))
    }
    @Test fun memoryIsBounded() {
        repeat(AuthThrottle.MAX_PEERS * 5) { throttle.failure("p$it") }
        repeat(AuthThrottle.MAX_TRUSTED * 5) { throttle.success("t$it") }
        val peers = AuthThrottle::class.java.getDeclaredField("peers").apply { isAccessible = true }.get(throttle) as Map<*, *>
        val trusted = AuthThrottle::class.java.getDeclaredField("trusted").apply { isAccessible = true }.get(throttle) as Map<*, *>
        assertTrue(peers.size <= AuthThrottle.MAX_PEERS); assertTrue(trusted.size <= AuthThrottle.MAX_TRUSTED)
    }
}

class MonotonicTimestampsTest {
    @Test fun passesThroughIncreasingValues() {
        val m = MonotonicTimestamps(66_666)
        assertEquals(0, m.map(0)); assertEquals(66_000, m.map(66_000)); assertEquals(66_000, m.map(66_000)) // equal is kept
    }
    // Security review CR-2: a new encoder restarts its clock at zero.
    @Test fun newEncoderContinuesAfterLastTimestampPlusOneFrame() {
        val m = MonotonicTimestamps(66_666)
        m.map(5_000_000)
        assertEquals(5_066_666, m.map(0))
        assertEquals(5_066_666 + 66_000, m.map(66_000))
        assertTrue(m.map(10) >= 5_066_666 + 66_000) // another restart continues again
    }
    @Test fun neverGoesBackwardsOverManyRestarts() {
        val m = MonotonicTimestamps(66_666); var last = Long.MIN_VALUE
        for (restart in 0 until 5) for (i in 0 until 30) { val t = m.map(i * 66_666L); assertTrue(t >= last); last = t }
    }
}
