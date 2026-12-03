package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

class RtspAuthTest {
    private val password = "tK7~vQ2mLp9Zx"
    private val auth = RtspAuth("viewer", password)
    private val nonce = "0123456789abcdef0123456789abcdef"
    private val url = "rtsp://TABLET_IP:8554/motionwake"
    private fun header(user: String = "viewer", pass: String = password, method: String = "DESCRIBE", uri: String = url, n: String = nonce, realm: String = "MotionWake"): String {
        val response = RtspAuth.md5Hex("${RtspAuth.md5Hex("$user:$realm:$pass")}:$n:${RtspAuth.md5Hex("$method:$uri")}")
        return "Digest username=\"$user\", realm=\"$realm\", nonce=\"$n\", uri=\"$uri\", response=\"$response\""
    }
    private fun ok(method: String, h: String?, requestUri: String = url, n: String = nonce) = auth.verify(method, h, n, requestUri)

    @Test fun md5KnownVector() { assertEquals("900150983cd24fb0d6963f7d28e17f72", RtspAuth.md5Hex("abc")) }
    @Test fun validDigestAccepted() { assertTrue(ok("DESCRIBE", header())) }
    @Test fun uppercaseResponseAccepted() { assertTrue(ok("DESCRIBE", header().replace(Regex("response=\"([0-9a-f]+)\"")) { "response=\"${it.groupValues[1].uppercase()}\"" })) }
    @Test fun wrongPasswordUserRealmOrMethodRefused() {
        assertFalse(ok("DESCRIBE", header(pass = "wrong-pass-wrong")))
        assertFalse(ok("DESCRIBE", header(user = "other")))
        assertFalse(ok("DESCRIBE", header(realm = "Other")))
        assertFalse(ok("PLAY", header(method = "DESCRIBE")))
    }
    @Test fun nonceFromAnotherConnectionRefused() { assertFalse(ok("DESCRIBE", header(n = "ffff"))) }
    @Test fun missingOrBasicRefused() {
        assertFalse(ok("DESCRIBE", null)); assertFalse(ok("DESCRIBE", ""))
        assertFalse(ok("DESCRIBE", "Basic " + java.util.Base64.getEncoder().encodeToString("viewer:$password".toByteArray())))
        assertFalse(ok("DESCRIBE", "Digest username=\"viewer\""))
        assertFalse(ok("DESCRIBE", header() + ", qop=auth"))
    }

    // Security review (digest uri not bound to the request): the uri parameter must designate the Request-URI.
    @Test fun digestUriMustMatchRequestUri() {
        assertFalse(ok("DESCRIBE", header(uri = "/totally/other")))
        assertFalse(ok("DESCRIBE", header(uri = "rtsp://TABLET_IP:8554/other"), requestUri = url))
        assertFalse(ok("DESCRIBE", header(), requestUri = "rtsp://TABLET_IP:8554/other"))
        assertFalse(ok("DESCRIBE", header(uri = "$url/trackID=0")))
    }
    @Test fun digestUriNormalisationIsNarrow() {
        assertTrue(ok("DESCRIBE", header(uri = "$url/"), requestUri = url)) // trailing slash
        assertTrue(ok("DESCRIBE", header(uri = "RTSP://tablet_ip:8554/motionwake"), requestUri = url)) // scheme and host case
        assertTrue(ok("SETUP", header(method = "SETUP", uri = "$url/trackID=0"), requestUri = "$url/trackID=0"))
        assertFalse(ok("DESCRIBE", header(uri = "rtsp://TABLET_IP:8554/MotionWake"))) // path is case-sensitive
        assertFalse(ok("DESCRIBE", header(uri = "rtsp://other-host:8554/motionwake")))
    }

    @Test fun challengeHasRealmAndNonce() { assertEquals("Digest realm=\"MotionWake\", nonce=\"$nonce\"", auth.challenge(nonce)) }
    @Test fun noncesAreRandomHex() {
        val random = SecureRandom()
        val a = RtspAuth.newNonce(random); val b = RtspAuth.newNonce(random)
        assertEquals(32, a.length); assertTrue(a.matches(Regex("[0-9a-f]+"))); assertNotEquals(a, b)
    }
    @Test fun paramsParserHandlesQuotesAndCommas() {
        val p = RtspAuth.parseParams("username=\"a,b\", realm=R, nonce=\"n\"")
        assertEquals("a,b", p["username"]); assertEquals("R", p["realm"]); assertEquals("n", p["nonce"])
    }
    @Test fun credentialsRequired() {
        for ((user, pass) in listOf("" to password, "viewer" to "", "viewer" to "short", "a b" to password, "viewer" to "pass:word1xyz9", "viewer" to "pass@word1xyz9")) {
            try { RtspAuth(user, pass); fail("$user/$pass accepted") } catch (_: IllegalArgumentException) { }
        }
        assertTrue(StreamCredentials.valid("ha", password))
        assertFalse(StreamCredentials.valid(null, password)); assertFalse(StreamCredentials.valid("ha", null))
    }

    // Weak passwords (security review M-2).
    @Test fun passwordMinimumIsTwelve() {
        assertFalse(StreamCredentials.validPassword("tK7~vQ2mLp9")) // 11
        assertTrue(StreamCredentials.validPassword("tK7~vQ2mLp9Z")) // 12
        assertFalse(StreamCredentials.validPassword("a".repeat(65) + "K7"))
    }
    @Test fun trivialPasswordsRejected() {
        for (weak in listOf("aaaaaaaaaaaa", "abababababab", "123456789012", "abcdefghijkl", "zyxwvutsrqpo", "Password12345", "MotionWake123", "qwertyuiop12", "x1y2x1y2x1y2", "Kj3Kj3Kj3Kj3Kj3")) {
            assertFalse(weak, StreamCredentials.validPassword(weak))
        }
        assertFalse(StreamCredentials.validPassword("viewer-Zq8mT4xL", "viewer")) // contains the user name
        assertTrue(StreamCredentials.validPassword("viewer-Zq8mT4xL", "other"))
    }
    @Test fun generatedPasswordsAreLongRandomAndValid() {
        val random = SecureRandom()
        val seen = HashSet<String>()
        repeat(200) {
            val p = StreamCredentials.generatePassword(random)
            assertEquals(StreamCredentials.GENERATED_LENGTH, p.length)
            assertTrue(p, StreamCredentials.validPassword(p, "viewer")); assertTrue(p.matches(Regex("[A-Za-z0-9]+")))
            seen += p
        }
        assertEquals(200, seen.size)
        assertTrue(StreamCredentials.GENERATED_LENGTH >= 16)
    }
    @Test fun maskedUrlNeverContainsPassword() {
        val url = StreamCredentials.maskedUrl("viewer", "TABLET_IP", 8554, "/motionwake")
        assertEquals("rtsp://viewer:••••••@TABLET_IP:8554/motionwake", url)
        assertFalse(url.contains(password))
    }
}
