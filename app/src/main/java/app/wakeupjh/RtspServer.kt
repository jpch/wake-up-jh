package app.wakeupjh

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Minimal RTSP server for one H.264 track, the only network code in the app.
 * Server side only: it listens and accepts; it never opens outbound connections or UDP sockets.
 * - Peers outside [LanAddress], or reached through a non Wi-Fi/Ethernet interface, are closed before any byte is read.
 * - Digest authentication on every method except OPTIONS (at most 2 before authenticating).
 * - Not yet authenticated connections: at most 2 in total and 1 per peer; each must reach an authenticated PLAY
 *   within [Limits.preAuthDeadlineMs] of being accepted, or it is closed regardless of activity.
 * - Failed logins are throttled per peer and globally ([AuthThrottle]).
 * - Path must be [RtspProtocol.PATH]; RTP only interleaved on the TCP connection; '$' frames are refused before PLAY.
 * - Never logs (no requests, headers, credentials or addresses).
 */
class RtspServer(
    private val auth: RtspAuth,
    private val port: Int = RtspProtocol.PORT,
    private val limits: Limits = Limits(),
    private val policy: PeerPolicy = PeerPolicy(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val onStopped: () -> Unit = {},
    private val onKeyFrameNeeded: () -> Unit = {},
) {
    data class Limits(
        val maxUnauthenticated: Int = 2,
        val maxUnauthenticatedPerPeer: Int = 1,
        val maxAuthenticated: Int = 4,
        val preAuthDeadlineMs: Long = 10_000,
        val maxPreAuthOptions: Int = 2,
        val maxPreAuthChallenges: Int = 3,
        val failureDelayMs: Long = 1_000,
        val stalledViewerMs: Long = 10_000,
        /** When set (tests), shrinks the TCP send buffer so a non-reading viewer fills it quickly. */
        val sendBufferBytes: Int? = null,
    )

    /** Which peers may connect. Production: no loopback, only Wi-Fi/Ethernet local addresses. Tests inject looser ones. */
    class PeerPolicy(
        val allowLoopback: Boolean = false,
        val localAddressAllowed: (InetAddress) -> Boolean = { onLanInterface(it) },
    )

    private val random = SecureRandom()
    private val throttle = AuthThrottle(clock)
    private val timestamps = MonotonicTimestamps(1_000_000L / StreamEncoder.FPS)
    private val clients = CopyOnWriteArrayList<Client>()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var sps: ByteArray? = null
    @Volatile private var pps: ByteArray? = null
    /** While true (settings open: the camera belongs to the calibration preview) DESCRIBE answers 503. */
    @Volatile var paused = false
    @Volatile var running = false
        private set
    val clientCount: Int get() = clients.count { it.playing }
    /** Bound port (useful when constructed with port 0 in tests), or -1. */
    val localPort: Int get() = server?.localPort ?: -1

    fun start(): Boolean {
        if (running) return true
        // Bound on a worker thread: callers run on the main thread, where network calls are not allowed.
        // The socket is handed over once: whoever loses the compare-and-set (starter after the timeout,
        // or the binder arriving late) is responsible for the leftover, so nothing leaks or is used twice.
        val slot = AtomicReference<Any?>()
        val binder = Thread({
            val bound = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port), BACKLOG) }
            } catch (_: IOException) { null } catch (_: SecurityException) { null }
            if (bound == null) slot.compareAndSet(null, FAILED)
            else if (!slot.compareAndSet(null, bound)) closeQuietly(bound)
        }, "rtsp-bind")
        binder.start()
        try { binder.join(BIND_TIMEOUT_MS) } catch (_: InterruptedException) { }
        if (slot.compareAndSet(null, ABANDONED)) return false
        val socket = slot.get() as? ServerSocket ?: return false
        server = socket
        running = true
        Thread({ acceptLoop(socket) }, "rtsp-accept").apply { isDaemon = true; start() }
        Thread({ reaperLoop() }, "rtsp-reaper").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        running = false
        val listener = server
        server = null
        closeQuietly(listener)
        clients.forEach { it.close() }
        clients.clear()
    }

    fun setParameterSets(sps: ByteArray, pps: ByteArray) {
        this.sps = H264Rtp.stripStartCode(sps)
        this.pps = H264Rtp.stripStartCode(pps)
    }

    fun sendAccessUnit(data: ByteArray, presentationUs: Long, keyFrame: Boolean) {
        val timestamp = timestamps.map(presentationUs)
        for (client in clients) if (client.playing) client.offer(data, timestamp, keyFrame)
    }

    private fun acceptLoop(listener: ServerSocket) {
        var errors = 0
        try {
            while (running) {
                val socket = try { listener.accept().also { errors = 0 } } catch (_: IOException) {
                    if (listener.isClosed || ++errors > MAX_ACCEPT_ERRORS) break
                    try { Thread.sleep(100) } catch (_: InterruptedException) { break }
                    continue
                }
                if (!admit(socket)) { closeQuietly(socket); continue }
                val client = Client(socket)
                clients.add(client)
                try { Thread({ client.run() }, "rtsp-client").apply { isDaemon = true; start() } }
                catch (_: Throwable) { client.close() }
            }
        } finally {
            // stop() clears `server` first; anything else means the listener died on its own: say so.
            val intentional = server !== listener
            closeQuietly(listener)
            if (!intentional) {
                running = false
                server = null
                clients.forEach { it.close() }
                clients.clear()
                onStopped()
            }
        }
    }

    /** Decides before any byte is read from or written to the peer. */
    private fun admit(socket: Socket): Boolean {
        val peer = socket.inetAddress ?: return false
        if (!LanAddress.isAllowed(peer.address, policy.allowLoopback)) return false
        if (!policy.localAddressAllowed(socket.localAddress)) return false
        val key = peerKey(peer)
        if (throttle.blocked(key)) return false
        val waiting = clients.filter { !it.isClosed && !it.authenticated }
        return waiting.size < limits.maxUnauthenticated && waiting.count { it.peer == key } < limits.maxUnauthenticatedPerPeer
    }

    /** Closes connections that missed the pre-auth deadline or whose viewer stopped reading. */
    private fun reaperLoop() {
        val period = (limits.preAuthDeadlineMs / 4).coerceIn(10, 250)
        while (running) {
            val now = clock()
            for (client in clients) client.enforce(now)
            try { Thread.sleep(period) } catch (_: InterruptedException) { return }
        }
    }

    private inner class Client(private val socket: Socket) {
        val peer: String = peerKey(socket.inetAddress)
        private val acceptedAt = clock()
        private val nonce = RtspAuth.newNonce(random)
        private val session = RtspAuth.newNonce(random).substring(0, 16)
        private val queue = ArrayBlockingQueue<ByteArray>(QUEUE_FRAMES)
        private val writeLock = Any()
        private lateinit var output: OutputStream
        @Volatile private var packetizer: H264Rtp? = null
        private var failures = 0
        private var preAuthOptions = 0
        private var preAuthChallenges = 0
        @Volatile private var closed = false
        val isClosed: Boolean get() = closed
        @Volatile var authenticated = false
            private set
        @Volatile var playing = false
            private set
        @Volatile private var waitForKeyFrame = true
        /** Set when the per-viewer queue overflows; cleared after a successful socket write. */
        @Volatile private var overflowed = false
        @Volatile private var lastWriteAt = 0L

        fun enforce(now: Long) {
            if (!playing && now - acceptedAt > limits.preAuthDeadlineMs) {
                if (!authenticated) throttle.failure(peer) // Holding a slot without ever logging in is a strike.
                close()
            }
            // A key frame can be queued again after a clear, so stall is measured from the last
            // completed socket write, not from a failed offer.
            if (playing && overflowed && lastWriteAt != 0L && now - lastWriteAt > limits.stalledViewerMs) close()
        }

        fun run() {
            try {
                socket.soTimeout = (limits.preAuthDeadlineMs + 1_000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                socket.tcpNoDelay = true
                socket.keepAlive = true
                limits.sendBufferBytes?.let { try { socket.sendBufferSize = it } catch (_: java.net.SocketException) { } }
                val input = BufferedInputStream(socket.getInputStream())
                output = socket.getOutputStream()
                while (!closed) {
                    val head = readHead(input) ?: break
                    val request = RtspProtocol.parse(head)
                    if (request == null) { write(RtspProtocol.response(400, "Bad Request", null)); break }
                    val length = request.header("content-length")?.toIntOrNull() ?: 0
                    if (length !in 0..RtspProtocol.MAX_BODY_BYTES) { write(RtspProtocol.response(413, "Request Entity Too Large", request.cseq)); break }
                    skip(input, length)
                    if (!handle(request)) break
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
            } catch (_: RuntimeException) {
            } finally { close() }
        }

        /** Returns false to close the connection. */
        private fun handle(request: RtspProtocol.Request): Boolean {
            val cseq = request.cseq ?: run { write(RtspProtocol.response(400, "Bad Request", null)); return false }
            if (request.method == "OPTIONS") {
                if (!authenticated && ++preAuthOptions > limits.maxPreAuthOptions) return false
                write(RtspProtocol.response(200, "OK", cseq, listOf("Public: OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN, GET_PARAMETER")))
                return true
            }
            val header = request.header("authorization")
            if (!auth.verify(request.method, header, nonce, request.uri)) {
                if (header != null) {
                    // Credentials were offered and are wrong: count it against this peer and everyone, and slow it down.
                    failures++
                    throttle.failure(peer)
                    if (limits.failureDelayMs > 0) Thread.sleep(limits.failureDelayMs)
                } else if (!authenticated) preAuthChallenges++
                write(RtspProtocol.response(401, "Unauthorized", cseq, listOf("WWW-Authenticate: ${auth.challenge(nonce)}")))
                return failures < MAX_AUTH_FAILURES && preAuthChallenges < limits.maxPreAuthChallenges && !throttle.blocked(peer)
            }
            if (!authenticated) {
                if (!promote()) { write(RtspProtocol.response(503, "Service Unavailable", cseq)); return false }
                throttle.success(peer)
            }
            if (!RtspProtocol.pathAllowed(request.uri)) { write(RtspProtocol.response(404, "Not Found", cseq)); return true }
            when (request.method) {
                "DESCRIBE" -> {
                    val s = sps; val p = pps
                    if (paused || s == null || p == null) { write(RtspProtocol.response(503, "Service Unavailable", cseq)); return true }
                    val base = RtspProtocol.contentBase(socket.localAddress.hostAddress ?: "0.0.0.0", socket.localPort)
                    write(RtspProtocol.response(200, "OK", cseq, listOf("Content-Base: $base", "Content-Type: application/sdp"), RtspProtocol.sdp(s, p)))
                }
                "SETUP" -> {
                    val channel = RtspProtocol.interleavedChannel(request.header("transport"))
                    if (channel == null) { write(RtspProtocol.response(461, "Unsupported Transport", cseq)); return true }
                    val rtp = H264Rtp(random.nextInt(), random.nextInt(0x10000), channel)
                    packetizer = rtp
                    write(RtspProtocol.response(200, "OK", cseq, listOf(
                        "Transport: RTP/AVP/TCP;unicast;interleaved=$channel-${channel + 1};ssrc=${"%08X".format(rtp.ssrc)}",
                        "Session: $session;timeout=60")))
                }
                "PLAY" -> {
                    if (packetizer == null) { write(RtspProtocol.response(455, "Method Not Valid in This State", cseq)); return true }
                    // The PLAY response is written before any RTP: the writer needs the same lock.
                    val first = synchronized(writeLock) {
                        write(RtspProtocol.response(200, "OK", cseq, listOf("Session: $session", "Range: npt=0.000-")))
                        (!playing).also { playing = true }
                    }
                    if (first) {
                        socket.soTimeout = 0 // Viewers may stay silent; dead peers are found on write.
                        Thread({ writeLoop() }, "rtsp-writer").apply { isDaemon = true; start() }
                        onKeyFrameNeeded()
                    }
                }
                "GET_PARAMETER", "SET_PARAMETER" -> write(RtspProtocol.response(200, "OK", cseq, listOf("Session: $session")))
                "TEARDOWN" -> { write(RtspProtocol.response(200, "OK", cseq, listOf("Session: $session"))); return false }
                else -> write(RtspProtocol.response(501, "Not Implemented", cseq))
            }
            return true
        }

        /** Moves this connection from the small pre-auth pool to the authenticated pool, if there is room. */
        private fun promote(): Boolean = synchronized(this@RtspServer) {
            if (clients.count { !it.isClosed && it.authenticated } >= limits.maxAuthenticated) false else { authenticated = true; true }
        }

        fun offer(data: ByteArray, presentationUs: Long, keyFrame: Boolean) {
            val rtp = packetizer ?: return
            if (waitForKeyFrame && !keyFrame) return
            val packets = synchronized(rtp) { rtp.packetize(data, presentationUs, keyFrame, sps, pps) }
            if (queue.offer(packets)) { waitForKeyFrame = false; return }
            // Slow viewer: drop until the next key frame instead of buffering without limit; give up if it stays stuck.
            queue.clear()
            waitForKeyFrame = true
            overflowed = true
            onKeyFrameNeeded()
        }

        private fun writeLoop() {
            try {
                while (!closed) {
                    val packets = queue.poll(1, TimeUnit.SECONDS) ?: continue
                    write(packets)
                    throttle.refresh(peer) // Keep the viewer trusted for the global lock-out while it is playing.
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
            } finally { close() }
        }

        private fun write(bytes: ByteArray) = synchronized(writeLock) {
            output.write(bytes)
            output.flush()
            lastWriteAt = clock()
            overflowed = false
        }

        /** Reads one request head. Interleaved '$' frames are refused before PLAY; afterwards (RTCP reports) skipped. */
        private fun readHead(input: InputStream): String? {
            val buffer = ByteArrayOutputStream()
            var last = 0 // Last four bytes, to find the blank line that ends the head.
            while (true) {
                val b = input.read()
                if (b < 0) return null
                if (buffer.size() == 0 && b == '$'.code) {
                    if (!playing) return null
                    if (input.read() < 0) return null
                    val high = input.read(); val low = input.read()
                    if (high < 0 || low < 0) return null
                    skip(input, (high shl 8) or low)
                    continue
                }
                if (buffer.size() == 0 && (b == '\r'.code || b == '\n'.code)) continue // Stray line breaks between requests.
                buffer.write(b)
                if (buffer.size() > RtspProtocol.MAX_REQUEST_BYTES) return null
                last = (last shl 8) or b
                if (last == CRLFCRLF || (last and 0xffff) == LFLF) return buffer.toString(Charsets.ISO_8859_1.name()).trimEnd()
            }
        }

        private fun skip(input: InputStream, count: Int) {
            var left = count
            while (left > 0) {
                val n = input.skip(left.toLong()).toInt()
                if (n <= 0) { if (input.read() < 0) throw IOException("eof"); left-- } else left -= n
            }
        }

        fun close() {
            // Free the pre-auth / authenticated slot before the peer sees the socket close,
            // so a reconnect from the same address is not refused for a stale holder.
            synchronized(this) {
                if (closed) return
                closed = true
            }
            playing = false
            queue.clear()
            clients.remove(this)
            closeQuietly(socket)
        }
    }

    companion object {
        private const val BACKLOG = 8
        private const val BIND_TIMEOUT_MS = 2_000L
        private const val QUEUE_FRAMES = 30
        private const val MAX_AUTH_FAILURES = 3
        private const val MAX_ACCEPT_ERRORS = 20
        private const val CRLFCRLF = 0x0d0a0d0a
        private const val LFLF = 0x0a0a
        private val FAILED = Any()
        private val ABANDONED = Any()

        private fun closeQuietly(closeable: java.io.Closeable?) { try { closeable?.close() } catch (_: IOException) { } }

        private fun peerKey(address: InetAddress?): String = address?.hostAddress?.substringBefore('%') ?: "?"

        /** True when [address] is bound to a Wi-Fi, hotspot or Ethernet interface. */
        fun onLanInterface(address: InetAddress): Boolean = try {
            LanAddress.isLanInterfaceName(NetworkInterface.getByInetAddress(address)?.name)
        } catch (_: IOException) { false } catch (_: RuntimeException) { false }

        /** IPv4 LAN addresses of this device's Wi-Fi/Ethernet interfaces, for the URL shown in settings. */
        fun localAddresses(): List<String> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && LanAddress.isLanInterfaceName(it.name) }
                .flatMap { it.inetAddresses.toList() }
                .mapNotNull { address -> address.address.takeIf { it.size == 4 && LanAddress.isAllowed(it) }?.let(LanAddress::format) }
                .distinct()
        } catch (_: IOException) { emptyList() } catch (_: RuntimeException) { emptyList() }
    }
}
