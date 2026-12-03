package app.wakeupjh

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Minimal RTSP server for one H.264 track, the only network code in the app.
 * Server side only: it listens and accepts; it never opens outbound connections or UDP sockets.
 * - Peers outside [LanAddress] are closed before any byte is read.
 * - Digest authentication on every method except OPTIONS; 3 failures close the connection.
 * - Path must be [RtspProtocol.PATH]; RTP only interleaved on the TCP connection.
 * - Never logs (no requests, headers, credentials or addresses).
 */
class RtspServer(
    private val auth: RtspAuth,
    private val port: Int = RtspProtocol.PORT,
    private val onKeyFrameNeeded: () -> Unit = {},
) {
    private val random = SecureRandom()
    private val clients = CopyOnWriteArrayList<Client>()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var sps: ByteArray? = null
    @Volatile private var pps: ByteArray? = null
    @Volatile var running = false
        private set
    val clientCount: Int get() = clients.count { it.playing }
    /** Bound port (useful when constructed with port 0 in tests), or -1. */
    val localPort: Int get() = server?.localPort ?: -1

    fun start(): Boolean {
        if (running) return true
        // Bound on a worker thread: callers run on the main thread, where network calls are not allowed.
        val created = AtomicReference<ServerSocket?>()
        val abandoned = AtomicBoolean(false)
        val binder = Thread({
            val bound = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port), BACKLOG) }
            } catch (_: IOException) { null } catch (_: SecurityException) { null }
            created.set(bound)
            if (abandoned.get()) closeQuietly(bound)
        }, "rtsp-bind")
        binder.start()
        try { binder.join(BIND_TIMEOUT_MS) } catch (_: InterruptedException) { }
        abandoned.set(true)
        val socket = created.get() ?: return false
        if (socket.isClosed) return false
        server = socket
        running = true
        Thread({ acceptLoop(socket) }, "rtsp-accept").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        running = false
        closeQuietly(server)
        server = null
        clients.forEach { it.close() }
        clients.clear()
    }

    fun setParameterSets(sps: ByteArray, pps: ByteArray) {
        this.sps = H264Rtp.stripStartCode(sps)
        this.pps = H264Rtp.stripStartCode(pps)
    }

    fun sendAccessUnit(data: ByteArray, presentationUs: Long, keyFrame: Boolean) {
        for (client in clients) if (client.playing) client.offer(data, presentationUs, keyFrame)
    }

    private fun acceptLoop(listener: ServerSocket) {
        while (running) {
            val socket = try { listener.accept() } catch (_: IOException) { break }
            // Address check first: nothing is read from or written to a refused peer.
            if (!LanAddress.isAllowed(socket.inetAddress?.address) || clients.size >= MAX_CLIENTS) {
                closeQuietly(socket); continue
            }
            val client = Client(socket)
            clients.add(client)
            Thread({ client.run() }, "rtsp-client").apply { isDaemon = true; start() }
        }
    }

    private inner class Client(private val socket: Socket) {
        private val nonce = RtspAuth.newNonce(random)
        private val session = RtspAuth.newNonce(random).substring(0, 16)
        private val queue = ArrayBlockingQueue<ByteArray>(QUEUE_FRAMES)
        private val writeLock = Any()
        private lateinit var output: OutputStream
        @Volatile private var packetizer: H264Rtp? = null
        private var failures = 0
        @Volatile private var closed = false
        @Volatile var playing = false
            private set
        @Volatile private var waitForKeyFrame = true

        fun run() {
            try {
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                socket.tcpNoDelay = true
                socket.keepAlive = true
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
                write(RtspProtocol.response(200, "OK", cseq, listOf("Public: OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN, GET_PARAMETER")))
                return true
            }
            if (!auth.verify(request.method, request.header("authorization"), nonce)) {
                failures++
                write(RtspProtocol.response(401, "Unauthorized", cseq, listOf("WWW-Authenticate: ${auth.challenge(nonce)}")))
                if (failures >= MAX_AUTH_FAILURES) { Thread.sleep(1000); return false }
                return true
            }
            if (!RtspProtocol.pathAllowed(request.uri)) { write(RtspProtocol.response(404, "Not Found", cseq)); return true }
            when (request.method) {
                "DESCRIBE" -> {
                    val s = sps; val p = pps
                    if (s == null || p == null) { write(RtspProtocol.response(503, "Service Unavailable", cseq)); return true }
                    val base = request.uri.trimEnd('/') + "/"
                    write(RtspProtocol.response(200, "OK", cseq, listOf("Content-Base: $base", "Content-Type: application/sdp"), RtspProtocol.sdp(s, p)))
                }
                "SETUP" -> {
                    val channel = RtspProtocol.interleavedChannel(request.header("transport"))
                    if (channel == null) { write(RtspProtocol.response(461, "Unsupported Transport", cseq)); return true }
                    packetizer = H264Rtp(random.nextInt(), random.nextInt(0x10000), channel)
                    write(RtspProtocol.response(200, "OK", cseq, listOf(
                        "Transport: RTP/AVP/TCP;unicast;interleaved=$channel-${channel + 1}", "Session: $session;timeout=60")))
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

        fun offer(data: ByteArray, presentationUs: Long, keyFrame: Boolean) {
            val rtp = packetizer ?: return
            if (waitForKeyFrame && !keyFrame) return
            val packets = synchronized(rtp) { rtp.packetize(data, presentationUs, keyFrame, sps, pps) }
            if (queue.offer(packets)) { waitForKeyFrame = false; return }
            // Slow viewer: drop until the next key frame instead of buffering without limit.
            queue.clear()
            waitForKeyFrame = true
            onKeyFrameNeeded()
        }

        private fun writeLoop() {
            try {
                while (!closed) {
                    val packets = queue.poll(1, TimeUnit.SECONDS) ?: continue
                    write(packets)
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
            } finally { close() }
        }

        private fun write(bytes: ByteArray) = synchronized(writeLock) { output.write(bytes); output.flush() }

        /** Reads one request head; skips interleaved frames sent by the viewer (RTCP reports). */
        private fun readHead(input: InputStream): String? {
            val buffer = ByteArrayOutputStream()
            var last = 0 // Last four bytes, to find the blank line that ends the head.
            while (true) {
                val b = input.read()
                if (b < 0) return null
                if (buffer.size() == 0 && b == '$'.code) {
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
                if (last == CRLFCRLF || (last and 0xffff) == LFLF) return buffer.toString(Charsets.UTF_8.name()).trimEnd()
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
            if (closed) return
            closed = true
            playing = false
            queue.clear()
            closeQuietly(socket)
            clients.remove(this)
        }
    }

    companion object {
        const val MAX_CLIENTS = 4
        private const val BACKLOG = 8
        private const val BIND_TIMEOUT_MS = 2_000L
        private const val QUEUE_FRAMES = 30
        private const val HANDSHAKE_TIMEOUT_MS = 15_000
        private const val MAX_AUTH_FAILURES = 3
        private const val CRLFCRLF = 0x0d0a0d0a
        private const val LFLF = 0x0a0a

        private fun closeQuietly(closeable: java.io.Closeable?) { try { closeable?.close() } catch (_: IOException) { } }

        /** IPv4 LAN addresses of this device, for the URL shown in settings. */
        fun localAddresses(): List<String> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .mapNotNull { address -> address.address.takeIf { it.size == 4 && LanAddress.isAllowed(it) }?.let(LanAddress::format) }
                .distinct()
        } catch (_: IOException) { emptyList() } catch (_: RuntimeException) { emptyList() }
    }
}
