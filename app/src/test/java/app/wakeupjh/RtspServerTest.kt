package app.wakeupjh

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket

/** End-to-end over loopback (an allowed LAN address): auth on every method, path, transport, RTP delivery. */
class RtspServerTest {
    private val user = "viewer"
    private val password = "s3cret-pass"
    @Volatile private var keyFrames = 0
    private lateinit var server: RtspServer
    private lateinit var socket: Socket
    private lateinit var input: DataInputStream
    private val url get() = "rtsp://127.0.0.1:${server.localPort}/motionwake"

    @Before fun setUp() {
        server = RtspServer(RtspAuth(user, password), port = 0) { keyFrames++ }
        assertTrue(server.start())
        server.setParameterSets(byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xc0.toByte(), 0x1f), byteArrayOf(0, 0, 0, 1, 0x68, 0x01))
        socket = Socket(InetAddress.getLoopbackAddress(), server.localPort).apply { soTimeout = 5000 }
        input = DataInputStream(socket.getInputStream())
    }
    @After fun tearDown() { socket.close(); server.stop() }

    private fun readResponse(): Pair<String, String> {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) break; head.append(b.toChar()) }
        val length = Regex("Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
        val body = ByteArray(length).also { input.readFully(it) }
        return head.toString() to String(body)
    }
    private fun request(text: String): Pair<String, String> {
        socket.getOutputStream().write(text.toByteArray()); socket.getOutputStream().flush()
        return readResponse()
    }
    private var cseq = 0
    private fun send(method: String, uri: String = url, auth: String? = null, extra: String = ""): Pair<String, String> =
        request("$method $uri RTSP/1.0\r\nCSeq: ${++cseq}\r\n" + (auth?.let { "Authorization: $it\r\n" } ?: "") + extra + "\r\n")
    private fun nonce(head: String) = Regex("nonce=\"([0-9a-f]+)\"").find(head)!!.groupValues[1]
    private fun digest(method: String, nonce: String, pass: String = password, uri: String = url): String {
        val response = RtspAuth.md5Hex("${RtspAuth.md5Hex("$user:MotionWake:$pass")}:$nonce:${RtspAuth.md5Hex("$method:$uri")}")
        return "Digest username=\"$user\", realm=\"MotionWake\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\""
    }

    @Test fun optionsNeedsNoAuthButNothingElseDoes() {
        assertTrue(send("OPTIONS").first.startsWith("RTSP/1.0 200"))
        val describe = send("DESCRIBE").first
        assertTrue(describe.startsWith("RTSP/1.0 401")); assertTrue(describe.contains("WWW-Authenticate: Digest realm=\"MotionWake\""))
        // Skipping DESCRIBE does not help: SETUP and PLAY are authenticated too.
        assertTrue(send("SETUP", "$url/trackID=0", extra = "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n").first.startsWith("RTSP/1.0 401"))
        assertTrue(send("PLAY").first.startsWith("RTSP/1.0 401"))
        assertEquals(-1, input.read()) // Third failure closes the connection.
    }
    @Test fun wrongPasswordAndBasicRefused() {
        val n = nonce(send("DESCRIBE").first)
        assertTrue(send("DESCRIBE", auth = digest("DESCRIBE", n, pass = "wrong-pass")).first.startsWith("RTSP/1.0 401"))
        assertTrue(send("DESCRIBE", auth = "Basic dmlld2VyOnMzY3JldC1wYXNz").first.startsWith("RTSP/1.0 401"))
    }
    @Test fun fullSessionDeliversRtp() {
        val n = nonce(send("DESCRIBE").first)
        val (head, sdp) = send("DESCRIBE", auth = digest("DESCRIBE", n))
        assertTrue(head, head.startsWith("RTSP/1.0 200")); assertTrue(sdp.contains("sprop-parameter-sets=Z0LAHw==,aAE="))
        assertTrue(send("PLAY", auth = digest("PLAY", n)).first.startsWith("RTSP/1.0 455")) // PLAY before SETUP
        assertTrue(send("SETUP", "$url/trackID=0", digest("SETUP", n, uri = "$url/trackID=0"), "Transport: RTP/AVP;unicast;client_port=5000-5001\r\n").first.startsWith("RTSP/1.0 461"))
        val setup = send("SETUP", "$url/trackID=0", digest("SETUP", n, uri = "$url/trackID=0"), "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n").first
        assertTrue(setup, setup.contains("Transport: RTP/AVP/TCP;unicast;interleaved=0-1"))
        assertTrue(send("PLAY", auth = digest("PLAY", n)).first.startsWith("RTSP/1.0 200"))
        val deadline = System.currentTimeMillis() + 3000
        while ((keyFrames < 1 || server.clientCount < 1) && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertTrue(keyFrames >= 1)
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x41, 1), 0, keyFrame = false) // Dropped: waits for a key frame.
        server.sendAccessUnit(byteArrayOf(0, 0, 0, 1, 0x65, 9, 9), 66_666, keyFrame = true)
        val types = (0 until 3).map { readInterleaved(input)[12].toInt() and 0x1f }
        assertEquals(listOf(7, 8, 5), types)
        assertEquals(1, server.clientCount)
    }
    @Test fun wrongPathIs404AfterAuth() {
        val other = "rtsp://127.0.0.1:${server.localPort}/other"
        val n = nonce(send("DESCRIBE", other).first)
        assertTrue(send("DESCRIBE", other, digest("DESCRIBE", n, uri = other)).first.startsWith("RTSP/1.0 404"))
    }
    @Test fun oversizedRequestClosesConnection() {
        socket.getOutputStream().write(("OPTIONS $url RTSP/1.0\r\nX: " + "a".repeat(9000)).toByteArray())
        assertEquals(-1, try { input.read() } catch (_: java.net.SocketException) { -1 })
    }

    private fun readInterleaved(stream: InputStream): ByteArray {
        val data = DataInputStream(stream)
        assertEquals('$'.code, data.read()); data.read()
        val length = data.readUnsignedShort()
        return ByteArray(length).also { data.readFully(it) }
    }
}
