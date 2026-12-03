package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

class RtspAuthTest {
    private val auth = RtspAuth("viewer", "s3cret-pass")
    private val nonce = "0123456789abcdef0123456789abcdef"
    private fun header(user: String = "viewer", password: String = "s3cret-pass", method: String = "DESCRIBE", uri: String = "rtsp://TABLET_IP:8554/motionwake", n: String = nonce, realm: String = "MotionWake"): String {
        val response = RtspAuth.md5Hex("${RtspAuth.md5Hex("$user:$realm:$password")}:$n:${RtspAuth.md5Hex("$method:$uri")}")
        return "Digest username=\"$user\", realm=\"$realm\", nonce=\"$n\", uri=\"$uri\", response=\"$response\""
    }
    @Test fun md5KnownVector() { assertEquals("900150983cd24fb0d6963f7d28e17f72", RtspAuth.md5Hex("abc")) }
    @Test fun validDigestAccepted() { assertTrue(auth.verify("DESCRIBE", header(), nonce)) }
    @Test fun uppercaseResponseAccepted() { assertTrue(auth.verify("DESCRIBE", header().replace(Regex("response=\"([0-9a-f]+)\"")) { "response=\"${it.groupValues[1].uppercase()}\"" }, nonce)) }
    @Test fun wrongPasswordUserRealmOrMethodRefused() {
        assertFalse(auth.verify("DESCRIBE", header(password = "wrong-pass"), nonce))
        assertFalse(auth.verify("DESCRIBE", header(user = "other"), nonce))
        assertFalse(auth.verify("DESCRIBE", header(realm = "Other"), nonce))
        assertFalse(auth.verify("PLAY", header(method = "DESCRIBE"), nonce))
    }
    @Test fun nonceFromAnotherConnectionRefused() { assertFalse(auth.verify("DESCRIBE", header(n = "ffff"), nonce)) }
    @Test fun missingOrBasicRefused() {
        assertFalse(auth.verify("DESCRIBE", null, nonce))
        assertFalse(auth.verify("DESCRIBE", "", nonce))
        assertFalse(auth.verify("DESCRIBE", "Basic dmlld2VyOnMzY3JldC1wYXNz", nonce))
        assertFalse(auth.verify("DESCRIBE", "Digest username=\"viewer\"", nonce))
        assertFalse(auth.verify("DESCRIBE", header() + ", qop=auth", nonce))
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
        for ((user, password) in listOf("" to "s3cret-pass", "viewer" to "", "viewer" to "short", "a b" to "s3cret-pass", "viewer" to "pass:word1", "viewer" to "pass@word1")) {
            try { RtspAuth(user, password); fail("$user/$password accepted") } catch (_: IllegalArgumentException) { }
        }
        assertTrue(StreamCredentials.valid("ha", "abcd1234"))
        assertFalse(StreamCredentials.valid(null, "abcd1234")); assertFalse(StreamCredentials.valid("ha", null))
    }
    @Test fun maskedUrlNeverContainsPassword() {
        val url = StreamCredentials.maskedUrl("viewer", "TABLET_IP", 8554, "/motionwake")
        assertEquals("rtsp://viewer:••••••@TABLET_IP:8554/motionwake", url)
        assertFalse(url.contains("s3cret"))
    }
}
