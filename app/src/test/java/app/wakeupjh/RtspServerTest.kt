package app.wakeupjh

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong

/**
 * End-to-end over loopback (the test policy allows it; production does not): auth on every method, path,
 * transport, RTP delivery, and the regression tests for the security review (pre-auth slots and deadline,
 * brute-force brake, uri binding, control characters, timestamps, paused state, listener death).
 */
class RtspServerTest {
    private val user = "viewer"
    private val password = "tK7~vQ2mLp9Zx"
    @Volatile private var keyFrames = 0
    @Volatile private var stopped = 0
    private val opened = ArrayList<Socket>()
    private lateinit var server: RtspServer
    private val loopback = RtspServer.PeerPolicy(allowLoopback = true, localAddressAllowed = { true })
    private val url get() = "rtsp://127.0.0.1:${server.localPort}/motionwake"

    private fun start(limits: RtspServer.Limits = RtspServer.Limits(failureDelayMs = 0), policy: RtspServer.PeerPolicy = loopback, clock: (() -> Long)? = null): RtspServer {
        server = if (clock == null) RtspServer(RtspAuth(user, password), 0, limits, policy, onStopped = { stopped++ }) { keyFrames++ }
        else RtspServer(RtspAuth(user, password), 0, limits, policy, clock, onStopped = { stopped++ }) { keyFrames++ }
        assertTrue(server.start())
        server.setParameterSets(byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xc0.toByte(), 0x1f), byteArrayOf(0, 0, 0, 1, 0x68, 0x01))
        return server
    }
    @After fun tearDown() { opened.forEach { try { it.close() } catch (_: IOException) { } }; if (::server.isInitialized) server.stop() }

    private fun open(): Socket = Socket(InetAddress.getLoopbackAddress(), server.localPort).apply { soTimeout = 5000 }.also { opened += it }
    private fun readResponse(s: Socket): Pair<String, String> {
        val input = DataInputStream(s.getInputStream())
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) break; head.append(b.toChar()) }
        val length = Regex("Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
        val body = ByteArray(length).also { input.readFully(it) }
        return head.toString() to String(body)
    }
    /** True when the server closes the connection (EOF or reset) within the socket timeout. */
    private fun closedByServer(s: Socket): Boolean = try { s.getInputStream().read() == -1 } catch (_: java.net.SocketException) { true }
    private fun request(s: Socket, text: String): Pair<String, String> { s.getOutputStream().write(text.toByteArray(Charsets.ISO_8859_1)); s.getOutputStream().flush(); return readResponse(s) }

    private class Session(val socket: Socket) { var cseq = 0; var nonce = "" }
    private fun session(): Session = Session(open())
    private fun Session.send(method: String, uri: String = url, auth: String? = null, extra: String = ""): Pair<String, String> =
        request(socket, "$method $uri RTSP/1.0\r\nCSeq: ${++cseq}\r\n" + (auth?.let { "Authorization: $it\r\n" } ?: "") + extra + "\r\n")
    private fun nonceOf(head: String) = Regex("nonce=\"([0-9a-f]+)\"").find(head)!!.groupValues[1]
    private fun digest(method: String, nonce: String, pass: String = password, uri: String = url): String {
        val response = RtspAuth.md5Hex("${RtspAuth.md5Hex("$user:MotionWake:$pass")}:$nonce:${RtspAuth.md5Hex("$method:$uri")}")
        return "Digest username=\"$user\", realm=\"MotionWake\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\""
    }
    /** Challenge + authenticated DESCRIBE; the session is authenticated afterwards. */
    private fun Session.login(): Session { nonce = nonceOf(send("DESCRIBE").first); assertTrue(send("DESCRIBE", auth = digest("DESCRIBE", nonce)).first.startsWith("RTSP/1.0 200")); return this }
    private fun Session.play(): Session {
        val trackUri = "$url/trackID=0"
        assertTrue(send("SETUP", trackUri, digest("SETUP", nonce, uri = trackUri), "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n").first.startsWith("RTSP/1.0 200"))
        assertTrue(send("PLAY", auth = digest("PLAY", nonce)).first.startsWith("RTSP/1.0 200"))
        return this
    }
    private fun readInterleaved(s: Socket): ByteArray {
        val data = DataInputStream(s.getInputStream())
        assertEquals('$'.code, data.read()); data.read()
        return ByteArray(data.readUnsignedShort()).also { data.readFully(it) }
    }
    private fun rtpTimestamp(packet: ByteArray) = ((packet[4].toLong() and 255) shl 24) or ((packet[5].toLong() and 255) shl 16) or ((packet[6].toLong() and 255) shl 8) or (packet[7].toLong() and 255)
    private fun waitFor(timeoutMs: Long = 3000, condition: () -> Boolean) { val end = System.currentTimeMillis() + timeoutMs; while (!condition() && System.currentTimeMillis() < end) Thread.sleep(10) }

    // ---- protocol

    @Test fun optionsNeedsNoAuthButNothingElseDoes() {
        start(); val s = session()
        assertTrue(s.send("OPTIONS").first.startsWith("RTSP/1.0 200"))
        val describe = s.send("DESCRIBE").first
        assertTrue(describe.startsWith("RTSP/1.0 401")); assertTrue(describe.contains("WWW-Authenticate: Digest realm=\"MotionWake\""))
        // Skipping DESCRIBE does not help: SETUP and PLAY are authenticated too.
        assertTrue(s.send("SETUP", "$url/trackID=0", extra = "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n").first.startsWith("RTSP/1.0 401"))
        assertTrue(s.send("PLAY").first.startsWith("RTSP/1.0 401"))
        assertTrue(closedByServer(s.socket)) // Third challenge closes the connection.
    }
    @Test fun wrongPasswordAndBasicRefused() {
        start(); val s = session()
        val n = nonceOf(s.send("DESCRIBE").first)
        assertTrue(s.send("DESCRIBE", auth = digest("DESCRIBE", n, pass = "wrong-pass-wrong")).first.startsWith("RTSP/1.0 401"))
        assertTrue(s.send("DESCRIBE", auth = "Basic " + java.util.Base64.getEncoder().encodeToString("viewer:$password".toByteArray())).first.startsWith("RTSP/1.0 401"))
    }
    @Test fun fullSessionDeliversRtp() {
        start(); val s = session()
        val n = nonceOf(s.send("DESCRIBE").first)
        val (head, sdp) = s.send("DESCRIBE", auth = digest("DESCRIBE", n))
        assertTrue(head, head.startsWith("RTSP/1.0 200")); assertTrue(sdp.contains("sprop-parameter-sets=Z0LAHw==,aAE="))
        s.nonce = n
        assertTrue(s.send("PLAY", auth = digest("PLAY", n)).first.startsWith("RTSP/1.0 455")) // PLAY before SETUP
        val trackUri = "$url/trackID=0"
        assertTrue(s.send("SETUP", trackUri, digest("SETUP", n, uri = trackUri), "Transport: RTP/AVP;unicast;client_port=5000-5001\r\n").first.startsWith("RTSP/1.0 461"))
        val setup = s.send("SETUP", trackUri, digest("SETUP", n, uri = trackUri), "Transport: RTP/AVP/UDP;unicast;client_port=1-2, RTP/AVP/TCP;unicast;interleaved=0-1\r\n").first
        assertTrue(setup, setup.contains("Transport: RTP/AVP/TCP;unicast;interleaved=0-1;ssrc="))
        assertTrue(s.send("PLAY", auth = digest("PLAY", n)).first.startsWith("RTSP/1.0 200"))
        waitFor { keyFrames >= 1 && server.clientCount >= 1 }
        assertTrue(keyFrames >= 1)
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x41, 1), 0, keyFrame = false) // Dropped: waits for a key frame.
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x65, 9, 9), 66_666, keyFrame = true)
        assertEquals(listOf(7, 8, 5), (0 until 3).map { readInterleaved(s.socket)[12].toInt() and 0x1f })
        assertEquals(1, server.clientCount)
    }
    @Test fun wrongPathIs404AfterAuth() {
        start(); val s = session()
        val other = "rtsp://127.0.0.1:${server.localPort}/other"
        val n = nonceOf(s.send("DESCRIBE", other).first)
        assertTrue(s.send("DESCRIBE", other, digest("DESCRIBE", n, uri = other)).first.startsWith("RTSP/1.0 404"))
    }
    @Test fun oversizedRequestClosesConnection() {
        start(); val s = open()
        s.getOutputStream().write(("OPTIONS $url RTSP/1.0\r\nX: " + "a".repeat(9000)).toByteArray())
        assertTrue(closedByServer(s))
    }
    @Test fun contentBaseIsBuiltFromServerValuesNotClientText() {
        start(); val s = session()
        val evil = "rtsp://evil.example:1/motionwake"
        val n = nonceOf(s.send("DESCRIBE", evil).first)
        val head = s.send("DESCRIBE", evil, digest("DESCRIBE", n, uri = evil)).first
        assertTrue(head, head.contains("Content-Base: rtsp://127.0.0.1:${server.localPort}/motionwake/\r\n"))
        assertFalse(head.contains("evil"))
    }
    @Test fun describeIs503WhilePaused() {
        start(); val s = session().login()
        server.paused = true
        assertTrue(s.send("DESCRIBE", auth = digest("DESCRIBE", s.nonce)).first.startsWith("RTSP/1.0 503"))
        server.paused = false
        assertTrue(s.send("DESCRIBE", auth = digest("DESCRIBE", s.nonce)).first.startsWith("RTSP/1.0 200"))
    }

    // ---- M-1 / CR-1: pre-auth slots and deadline

    @Test fun silentPeersAreClosedAtTheAbsoluteDeadline() {
        start(RtspServer.Limits(preAuthDeadlineMs = 600, failureDelayMs = 0))
        val s = open(); val begin = System.currentTimeMillis()
        assertTrue(closedByServer(s)); val elapsed = System.currentTimeMillis() - begin
        assertTrue("closed after $elapsed ms", elapsed in 500..2500)
    }
    @Test fun trickledRequestDoesNotResetTheDeadline() { // Slow-loris: bytes keep arriving, the read timeout would keep resetting.
        start(RtspServer.Limits(preAuthDeadlineMs = 700, failureDelayMs = 0))
        val s = open(); val begin = System.currentTimeMillis()
        val out = s.getOutputStream()
        try { for (c in "OPTIONS rtsp://x/motionwake RTSP/1.0\r\nX-Slow: aaaaaaaaaaaaaaaaaaaaaaaaaa") { out.write(c.code); out.flush(); Thread.sleep(100); if (System.currentTimeMillis() - begin > 4000) break } } catch (_: IOException) { }
        assertTrue("held for ${System.currentTimeMillis() - begin} ms", System.currentTimeMillis() - begin < 2500)
    }
    @Test fun authenticatedButNotPlayingIsAlsoClosedAtTheDeadline() {
        start(RtspServer.Limits(preAuthDeadlineMs = 600, failureDelayMs = 0))
        val s = session().login()
        assertTrue(closedByServer(s.socket))
    }
    @Test fun playingViewerIsNotSubjectToTheDeadline() {
        start(RtspServer.Limits(preAuthDeadlineMs = 500, failureDelayMs = 0))
        val s = session().login().play()
        Thread.sleep(1500)
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x65, 9, 9), 66_666, keyFrame = true)
        assertEquals(7, readInterleaved(s.socket)[12].toInt() and 0x1f)
    }
    @Test fun stalledViewerThatNeverReadsIsClosed() {
        start(RtspServer.Limits(failureDelayMs = 0, stalledViewerMs = 250, sendBufferBytes = 4_096))
        val raw = Socket()
        raw.receiveBufferSize = 2_048
        raw.connect(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort), 2_000)
        raw.soTimeout = 5_000
        opened += raw
        val s = Session(raw).login().play()
        val au = byteArrayOf(0, 0, 0, 1, 0x65) + ByteArray(16_384)
        val deadline = System.currentTimeMillis() + 6_000
        var pts = 0L
        while (System.currentTimeMillis() < deadline && server.clientCount > 0) {
            server.sendAccessUnit(au, pts, keyFrame = true)
            pts += 66_666
            Thread.sleep(5)
        }
        assertEquals("viewer that never reads must be dropped", 0, server.clientCount)
    }

    @Test fun unauthenticatedConnectionsAreCappedGloballyAndPerPeer() {
        start(RtspServer.Limits(maxUnauthenticated = 2, maxUnauthenticatedPerPeer = 10, failureDelayMs = 0))
        val a = open(); val b = open()
        Thread.sleep(100)
        val c = open()
        assertTrue("third unauthenticated connection refused", closedByServer(c))
        assertTrue(Session(a).send("OPTIONS").first.startsWith("RTSP/1.0 200")); assertTrue(Session(b).send("OPTIONS").first.startsWith("RTSP/1.0 200"))
        stopServerAndRestartWith(RtspServer.Limits(maxUnauthenticated = 5, maxUnauthenticatedPerPeer = 1, failureDelayMs = 0))
        val first = open(); Thread.sleep(100)
        assertTrue("second unauthenticated connection from the same peer refused", closedByServer(open()))
        assertTrue(Session(first).send("OPTIONS").first.startsWith("RTSP/1.0 200"))
    }
    private fun stopServerAndRestartWith(limits: RtspServer.Limits) { opened.forEach { it.close() }; opened.clear(); server.stop(); start(limits) }

    @Test fun authenticatedViewersAreNotStarvedByUnauthenticatedHolders() {
        start(RtspServer.Limits(maxUnauthenticated = 2, maxUnauthenticatedPerPeer = 10, maxAuthenticated = 2, failureDelayMs = 0))
        val viewer1 = session().login()
        val viewer2 = session().login()
        val holders = listOf(open(), open())
        Thread.sleep(100)
        assertTrue(Session(viewer1.socket).send("OPTIONS").first.startsWith("RTSP/1.0 200")) // Still served.
        assertTrue(viewer2.send("DESCRIBE", auth = digest("DESCRIBE", viewer2.nonce)).first.startsWith("RTSP/1.0 200"))
        assertTrue(closedByServer(open())) // Pre-auth pool is full...
        holders.forEach { it.close() }; Thread.sleep(150)
        val third = session() // ...and the authenticated pool is full: login is refused.
        val n = nonceOf(third.send("DESCRIBE").first)
        assertTrue(third.send("DESCRIBE", auth = digest("DESCRIBE", n)).first.startsWith("RTSP/1.0 503"))
    }
    @Test fun atMostTwoUnauthenticatedOptions() {
        start(); val s = session()
        assertTrue(s.send("OPTIONS").first.startsWith("RTSP/1.0 200")); assertTrue(s.send("OPTIONS").first.startsWith("RTSP/1.0 200"))
        s.socket.getOutputStream().write("OPTIONS $url RTSP/1.0\r\nCSeq: 9\r\n\r\n".toByteArray())
        assertTrue(closedByServer(s.socket))
    }
    @Test fun optionsAreUnlimitedOnceAuthenticated() {
        start(); val s = session().login()
        repeat(6) { assertTrue(s.send("OPTIONS").first.startsWith("RTSP/1.0 200")) }
    }
    @Test fun interleavedFramesRefusedBeforePlay() {
        start(); val s = open()
        s.getOutputStream().write(byteArrayOf('$'.code.toByte(), 0, 0, 4, 1, 2, 3, 4)); s.getOutputStream().flush()
        assertTrue(closedByServer(s))
        val authed = session().login()
        authed.socket.getOutputStream().write(byteArrayOf('$'.code.toByte(), 0, 0, 4, 1, 2, 3, 4))
        assertTrue(closedByServer(authed.socket)) // Authenticated is not enough: only after PLAY.
    }
    @Test fun viewerFramesAreSkippedAfterPlay() { // RTCP receiver reports from the viewer.
        start(); val s = session().login().play()
        s.socket.getOutputStream().write(byteArrayOf('$'.code.toByte(), 1, 0, 4, 1, 2, 3, 4)); s.socket.getOutputStream().flush()
        assertTrue(s.send("GET_PARAMETER", auth = digest("GET_PARAMETER", s.nonce)).first.startsWith("RTSP/1.0 200"))
    }
    @Test fun idleHoldersGetStrikesUntilLockedOut() {
        val now = AtomicLong(1_000_000)
        start(RtspServer.Limits(preAuthDeadlineMs = 200, failureDelayMs = 0), clock = { now.get() })
        repeat(AuthThrottle.PEER_FAILURES) {
            val s = open(); Thread.sleep(60); now.addAndGet(300); assertTrue(closedByServer(s))
        }
        Thread.sleep(50)
        assertTrue("peer locked out after repeatedly idling", closedByServer(open()))
    }

    // ---- M-2: brute force

    @Test fun bruteForceIsBrakedPerPeerAndRecovers() {
        val now = AtomicLong(1_000_000)
        start(clock = { now.get() })
        var answered = 0
        for (attempt in 1..20) {
            val s = open()
            try {
                val head = Session(s).let { sess -> val n = nonceOf(sess.send("DESCRIBE").first); sess.send("DESCRIBE", auth = digest("DESCRIBE", n, pass = "guess-$attempt-xxxxx")).first }
                if (head.startsWith("RTSP/1.0 401")) answered++
            } catch (_: Exception) { }
            s.close(); Thread.sleep(40) // The server must notice the close before the next attempt counts its slots.
        }
        assertEquals("guesses answered before the lockout", AuthThrottle.PEER_FAILURES, answered)
        assertTrue("even the right password is refused while locked", closedByServer(open()))
        now.addAndGet(AuthThrottle.PEER_LOCK_MS + 1)
        session().login() // Locked out peers recover after the backoff.
    }
    @Test fun failedLoginsOnOneConnectionCloseIt() {
        start(); val s = session()
        val n = nonceOf(s.send("DESCRIBE").first)
        repeat(3) { assertTrue(s.send("DESCRIBE", auth = digest("DESCRIBE", n, pass = "guess-$it-xxxxx")).first.startsWith("RTSP/1.0 401")) }
        assertTrue(closedByServer(s.socket))
    }
    @Test fun failedLoginsAreSlowedDown() {
        start(RtspServer.Limits(failureDelayMs = 300)); val s = session()
        val n = nonceOf(s.send("DESCRIBE").first)
        val begin = System.currentTimeMillis()
        s.send("DESCRIBE", auth = digest("DESCRIBE", n, pass = "guess-xxxxxxxx"))
        assertTrue(System.currentTimeMillis() - begin >= 280)
    }

    // ---- uri binding, control characters, parser edges

    @Test fun digestUriMustMatchRequestUri() {
        start(); val s = session()
        val n = nonceOf(s.send("DESCRIBE").first)
        assertTrue(s.send("DESCRIBE", auth = digest("DESCRIBE", n, uri = "/totally/other")).first.startsWith("RTSP/1.0 401"))
        assertTrue(s.send("DESCRIBE", auth = digest("DESCRIBE", n)).first.startsWith("RTSP/1.0 200"))
    }
    @Test fun crossConnectionReplayFails() {
        start()
        val (n, a) = session().let { s -> val n = nonceOf(s.send("DESCRIBE").first); val a = digest("DESCRIBE", n); assertTrue(s.send("DESCRIBE", auth = a).first.startsWith("RTSP/1.0 200")); n to a }
        val second = session(); second.nonce = n
        assertTrue(second.send("DESCRIBE", auth = a).first.startsWith("RTSP/1.0 401"))
    }
    @Test fun controlCharactersAreRejectedNotReflected() {
        start()
        for (payload in listOf(
            "OPTIONS $url?\rX-Injected:1 RTSP/1.0\r\nCSeq: 1\r\n\r\n",
            "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nX: a\u0000b\r\n\r\n",
            "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nX: a\rb\r\n\r\n",
            "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nX: a\u001bb\r\n\r\n",
            "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nX: caf\u00e9\r\n\r\n",
        )) {
            val s = open(); s.getOutputStream().write(payload.toByteArray(Charsets.ISO_8859_1)); s.getOutputStream().flush()
            val head = try { readResponse(s).first } catch (_: Exception) { "" }
            assertTrue(payload, head.isEmpty() || head.startsWith("RTSP/1.0 400"))
            assertFalse(head.contains("X-Injected"))
            assertTrue(closedByServer(s))
        }
        // Authenticated request with a lone CR in the uri (the review's reflected-CR PoC).
        val s = session(); val u = "$url?\rX-Injected:1"
        val n = nonceOf(s.send("DESCRIBE").first)
        val head = try { s.send("DESCRIBE", u, digest("DESCRIBE", n, uri = u)).first } catch (_: Exception) { "" }
        assertFalse(head.contains("X-Injected"))
    }
    @Test fun parserEdgesDoNotCrashTheServer() {
        start()
        for (payload in listOf("OPTIONS $url RTSP/1.0\r\nCSeq: 99999999999\r\n\r\n", "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nContent-Length: -5\r\n\r\n",
            "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nContent-Length: 2147483648\r\n\r\n", "$\u0000\u00ff\u00ff", "GET / HTTP/1.1\r\nHost: x\r\n\r\n",
            "OPTIONS $url RTSP/1.0\r\n" + "A: b\r\n".repeat(2000) + "\r\n")) {
            val s = open(); s.getOutputStream().write(payload.toByteArray(Charsets.ISO_8859_1)); s.getOutputStream().flush()
            try { readResponse(s) } catch (_: Exception) { }
            s.close(); Thread.sleep(40) // Free the pre-auth slot before the next probe.
        }
        assertTrue(server.running)
        assertTrue(Session(open()).send("OPTIONS").first.startsWith("RTSP/1.0 200"))
    }

    // ---- CR-2: timestamps

    @Test fun rtpTimestampsContinueWhenTheEncoderRestarts() {
        start(); val s = session().login().play()
        waitFor { server.clientCount >= 1 }
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x65, 1), 5_000_000, keyFrame = true)
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x65, 2), 0, keyFrame = true) // New encoder: clock back at zero.
        val packets = (0 until 6).map { readInterleaved(s.socket) }
        val first = rtpTimestamp(packets[0]); val second = rtpTimestamp(packets[3])
        assertTrue("$first -> $second", second > first)
        assertEquals(((5_000_000L + 66_666L) * 90 / 1000).toDouble(), second.toDouble(), 2.0) // continues one frame after the last
    }

    // ---- peers, listener state

    @Test fun peersOutsideThePolicyAreClosedBeforeAnyByte() {
        start(policy = RtspServer.PeerPolicy(allowLoopback = false, localAddressAllowed = { true }))
        assertTrue(closedByServer(open())) // Loopback (other apps on the device) is not allowed in production.
        server.stop()
        start(policy = RtspServer.PeerPolicy(allowLoopback = true, localAddressAllowed = { false }))
        assertTrue(closedByServer(open())) // Not reached through a Wi-Fi/Ethernet address.
    }
    @Test fun productionPolicyRefusesLoopbackAndNonLanInterfaces() {
        start(policy = RtspServer.PeerPolicy())
        assertTrue(closedByServer(open()))
        assertFalse(RtspServer.onLanInterface(InetAddress.getLoopbackAddress()))
    }
    @Test fun deadListenerIsReportedNotSilent() {
        start()
        val field = RtspServer::class.java.getDeclaredField("server").apply { isAccessible = true }
        (field.get(server) as ServerSocket).close() // The accept loop loses its socket on its own.
        waitFor { stopped == 1 }
        assertEquals(1, stopped); assertFalse(server.running)
    }
    @Test fun intentionalStopIsNotReportedAsDeath() {
        start(); server.stop(); Thread.sleep(300)
        assertEquals(0, stopped)
    }
    @Test fun startFailsCleanlyWhenThePortIsBusy() {
        ServerSocket(0).use { busy ->
            val other = RtspServer(RtspAuth(user, password), busy.localPort, RtspServer.Limits(), loopback)
            assertFalse(other.start()); assertFalse(other.running); assertEquals(-1, other.localPort)
        }
    }
}
