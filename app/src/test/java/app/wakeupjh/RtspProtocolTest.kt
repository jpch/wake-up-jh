package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class RtspProtocolTest {
    @Test fun parsesRequest() {
        val r = RtspProtocol.parse("DESCRIBE rtsp://TABLET_IP:8554/motionwake RTSP/1.0\r\nCSeq: 2\r\nAccept: application/sdp")!!
        assertEquals("DESCRIBE", r.method); assertEquals("2", r.cseq); assertEquals("application/sdp", r.header("Accept"))
    }
    @Test fun malformedRequestsRejected() {
        assertNull(RtspProtocol.parse("GET / HTTP/1.1\r\nHost: x"))
        assertNull(RtspProtocol.parse("DESCRIBE rtsp://x RTSP/1.0 extra"))
        assertNull(RtspProtocol.parse("describe rtsp://x RTSP/1.0"))
        assertNull(RtspProtocol.parse("OPTIONS * RTSP/1.0\r\nbroken header"))
        assertNull(RtspProtocol.parse("OPTIONS * RTSP/1.0\r\nCSeq: 1x")!!.cseq)
    }
    @Test fun pathMustBeMotionWake() {
        assertTrue(RtspProtocol.pathAllowed("rtsp://TABLET_IP:8554/motionwake"))
        assertTrue(RtspProtocol.pathAllowed("rtsp://TABLET_IP:8554/motionwake/"))
        assertTrue(RtspProtocol.pathAllowed("RTSP://TABLET_IP:8554/motionwake/trackID=0"))
        assertTrue(RtspProtocol.pathAllowed("/motionwake?x=1"))
        assertFalse(RtspProtocol.pathAllowed("rtsp://TABLET_IP:8554/"))
        assertFalse(RtspProtocol.pathAllowed("rtsp://TABLET_IP:8554"))
        assertFalse(RtspProtocol.pathAllowed("rtsp://TABLET_IP:8554/other"))
        assertFalse(RtspProtocol.pathAllowed("rtsp://TABLET_IP:8554/motionwake/../x"))
        assertFalse(RtspProtocol.pathAllowed("*"))
        assertFalse(RtspProtocol.pathAllowed("http://TABLET_IP/motionwake"))
    }
    @Test fun onlyTcpInterleavedTransport() {
        assertEquals(0, RtspProtocol.interleavedChannel("RTP/AVP/TCP;unicast;interleaved=0-1"))
        assertEquals(2, RtspProtocol.interleavedChannel("RTP/AVP/TCP;unicast;interleaved=2-3"))
        assertEquals(0, RtspProtocol.interleavedChannel("RTP/AVP/TCP;unicast"))
        assertNull(RtspProtocol.interleavedChannel("RTP/AVP;unicast;client_port=5000-5001"))
        assertNull(RtspProtocol.interleavedChannel("RTP/AVP/UDP;unicast;client_port=5000-5001"))
        assertNull(RtspProtocol.interleavedChannel("RTP/AVP/TCP;interleaved=1-2"))
        assertNull(RtspProtocol.interleavedChannel(null))
    }
    @Test fun responseAndSdp() {
        val text = String(RtspProtocol.response(401, "Unauthorized", "3", listOf("WWW-Authenticate: Digest realm=\"MotionWake\", nonce=\"n\"")))
        assertTrue(text.startsWith("RTSP/1.0 401 Unauthorized\r\nCSeq: 3\r\n")); assertTrue(text.endsWith("\r\n\r\n"))
        val sdp = RtspProtocol.sdp(byteArrayOf(0x67, 0x42, 0xc0.toByte(), 0x1f, 1), byteArrayOf(0x68, 1))
        assertTrue(sdp.contains("profile-level-id=42c01f")); assertTrue(sdp.contains("sprop-parameter-sets=Z0LAHwE=,aAE="))
        assertTrue(sdp.contains("a=control:trackID=0"))
    }

    @Test fun controlCharactersAndNonAsciiRejected() {
        for (bad in listOf("OPTIONS rtsp://x/a\rb RTSP/1.0\r\nCSeq: 1", "OPTIONS rtsp://x RTSP/1.0\r\nCSeq: 1\r\nX: a\u0000b", "OPTIONS rtsp://x RTSP/1.0\r\nX: a\rb",
            "OPTIONS rtsp://x RTSP/1.0\r\nX: \u007f", "OPTIONS rtsp://x RTSP/1.0\r\nX: caf\u00e9", "OPTIONS rtsp://x RTSP/1.0\r\nX: \u001b[2J")) assertNull(bad, RtspProtocol.parse(bad))
        assertNotNull(RtspProtocol.parse("OPTIONS rtsp://x RTSP/1.0\r\nCSeq: 1\r\nX: a\tb"))
    }
    @Test fun contentBaseUsesServerValuesOnly() {
        assertEquals("rtsp://TABLET_IP:8554/motionwake/", RtspProtocol.contentBase("TABLET_IP", 8554))
        assertEquals("rtsp://[fe80::1]:8554/motionwake/", RtspProtocol.contentBase("fe80::1%wlan0", 8554))
    }
    @Test fun sameUriNormalisation() {
        assertTrue(RtspProtocol.sameUri("rtsp://H:1/motionwake", "rtsp://h:1/motionwake/"))
        assertTrue(RtspProtocol.sameUri("/motionwake", "/motionwake/")); assertTrue(RtspProtocol.sameUri("rtsp://h/a?x=1", "rtsp://h/a"))
        assertFalse(RtspProtocol.sameUri("rtsp://h/a", "rtsp://h/b")); assertFalse(RtspProtocol.sameUri("rtsp://h/A", "rtsp://h/a"))
        assertFalse(RtspProtocol.sameUri("/motionwake", "rtsp://h/motionwake")); assertFalse(RtspProtocol.sameUri("http://h/a", "http://h/a"))
    }
    @Test fun transportOptionsAreAllScanned() {
        assertEquals(2, RtspProtocol.interleavedChannel("RTP/AVP;unicast;client_port=1-2, RTP/AVP/TCP;unicast;interleaved=2-3"))
        assertEquals(0, RtspProtocol.interleavedChannel("RTP/AVP/TCP;unicast;interleaved=1-2, RTP/AVP/TCP;unicast;interleaved=0-1"))
        assertNull(RtspProtocol.interleavedChannel("RTP/AVP;unicast;client_port=1-2, RTP/AVP/UDP;unicast"))
    }
}
