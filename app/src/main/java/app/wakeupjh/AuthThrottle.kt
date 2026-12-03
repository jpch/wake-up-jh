package app.wakeupjh

/**
 * Failed-login brake for the RTSP server, memory bounded.
 * - Per peer: 5 failures lock the peer out for 30 s, doubling on each further 5 failures up to 15 min.
 * - Global: [GLOBAL_FAILURES] failures within a minute lock out everyone except peers that logged in
 *   successfully in the last 10 minutes, for 60 s.
 * A success clears the peer's failures. An authenticated session should call [refresh] so the
 * trusted timestamp does not expire while the viewer is still playing. The per-peer lockout
 * [Peer.level] halves after each [DECAY_MS] without failures. Tables never exceed [MAX_PEERS] / [MAX_TRUSTED] entries.
 */
class AuthThrottle(private val clock: () -> Long) {
    private class Peer(var failures: Int = 0, var level: Int = 0, var lockedUntil: Long = 0, var lastFailure: Long = 0)
    private val peers = object : LinkedHashMap<String, Peer>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Peer>) = size > MAX_PEERS
    }
    private val trusted = object : LinkedHashMap<String, Long>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) = size > MAX_TRUSTED
    }
    private val recent = ArrayDeque<Long>()
    private var globalLockedUntil = 0L

    @Synchronized fun blocked(peer: String): Boolean {
        val now = clock()
        peers[peer]?.let { decay(it, now) }
        if ((peers[peer]?.lockedUntil ?: 0L) > now) return true
        if (globalLockedUntil > now) {
            val since = trusted[peer]
            return since == null || now - since > TRUST_MS
        }
        return false
    }

    @Synchronized fun failure(peer: String) {
        val now = clock()
        val entry = peers.getOrPut(peer) { Peer() }
        decay(entry, now)
        entry.lastFailure = now
        if (++entry.failures >= PEER_FAILURES) {
            entry.failures = 0
            entry.level++
            entry.lockedUntil = now + minOf(PEER_LOCK_MS shl minOf(entry.level - 1, 10), PEER_LOCK_MAX_MS)
        }
        recent.addLast(now)
        while (recent.size > GLOBAL_FAILURES) recent.removeFirst()
        if (recent.size == GLOBAL_FAILURES && now - recent.first() <= GLOBAL_WINDOW_MS) {
            globalLockedUntil = now + GLOBAL_LOCK_MS
            recent.clear()
        }
    }

    @Synchronized fun success(peer: String) {
        peers.remove(peer)
        trusted[peer] = clock()
    }

    /** Keeps a successfully authenticated peer trusted for a further [TRUST_MS]. */
    @Synchronized fun refresh(peer: String) {
        trusted[peer] = clock()
    }

    /** Halves [Peer.level] once per [DECAY_MS] without failures, and drops the partial failure count. */
    private fun decay(entry: Peer, now: Long) {
        if (entry.level == 0 && entry.failures == 0) return
        if (entry.lockedUntil > now) return // Still locked; the quiet period starts when the lock expires.
        val origin = maxOf(entry.lastFailure, entry.lockedUntil)
        val quiet = now - origin
        if (quiet < DECAY_MS) return
        val steps = (quiet / DECAY_MS).toInt().coerceAtMost(10)
        entry.level = entry.level shr steps
        entry.failures = 0
        entry.lastFailure += steps * DECAY_MS
    }

    companion object {
        const val MAX_PEERS = 128
        const val MAX_TRUSTED = 16
        const val PEER_FAILURES = 5
        const val PEER_LOCK_MS = 30_000L
        const val PEER_LOCK_MAX_MS = 15 * 60_000L
        const val GLOBAL_FAILURES = 20
        const val GLOBAL_WINDOW_MS = 60_000L
        const val GLOBAL_LOCK_MS = 60_000L
        const val TRUST_MS = 10 * 60_000L
        const val DECAY_MS = 15 * 60_000L
    }
}

/**
 * RTP timestamps that never go backwards. A new encoder restarts its presentation clock at zero;
 * the offset is raised so the stream continues one frame after the last timestamp sent.
 */
class MonotonicTimestamps(private val frameUs: Long) {
    private var offset = 0L
    private var last = Long.MIN_VALUE
    @Synchronized fun map(rawUs: Long): Long {
        var mapped = rawUs + offset
        if (last != Long.MIN_VALUE && mapped < last) {
            offset += last + frameUs - mapped
            mapped = rawUs + offset
        }
        last = mapped
        return mapped
    }
}
