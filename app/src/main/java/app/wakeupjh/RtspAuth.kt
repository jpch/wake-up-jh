package app.wakeupjh

import java.security.MessageDigest
import java.security.SecureRandom

/** RTSP credentials rules. URL-safe characters so the go2rtc URL needs no escaping. */
object StreamCredentials {
    private val userPattern = Regex("[A-Za-z0-9._~-]{1,32}")
    private val passwordPattern = Regex("[A-Za-z0-9._~-]{12,64}")
    private val repeats = Regex("(.)\\1{3,}")
    private val common = listOf("password", "passw0rd", "motionwake", "motion", "qwerty", "azerty", "letmein", "welcome", "admin",
        "tablet", "homeassistant", "go2rtc", "rtsp", "123456", "654321", "abcdef", "fedcba")
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    const val GENERATED_LENGTH = 20
    const val MASK = "••••••"

    fun validUser(user: String?) = user != null && userPattern.matches(user)

    /** 12–64 URL-safe characters, not trivial (few distinct characters, runs, common words, the user name). */
    fun validPassword(password: String?, user: String? = null): Boolean {
        if (password == null || !passwordPattern.matches(password)) return false
        val lower = password.lowercase()
        if (lower.toSet().size < 6 || repeats.containsMatchIn(lower)) return false
        if (common.any { lower.contains(it) }) return false
        if (user != null && user.length >= 3 && lower.contains(user.lowercase())) return false
        return !hasSequence(lower, 5)
    }

    /** Ascending or descending run of [length] characters (abcde, 98765). */
    private fun hasSequence(text: String, length: Int): Boolean {
        var run = 1; var direction = 0
        for (i in 1 until text.length) {
            val step = text[i] - text[i - 1]
            if (step == 1 || step == -1) {
                run = if (step == direction) run + 1 else 2
                direction = step
                if (run >= length) return true
            } else { run = 1; direction = 0 }
        }
        return false
    }

    fun valid(user: String?, password: String?) = validUser(user) && validPassword(password, user)

    /** Random password for the "Gerar" button: [GENERATED_LENGTH] characters, about 115 bits. */
    fun generatePassword(random: java.security.SecureRandom): String {
        while (true) {
            val candidate = String(CharArray(GENERATED_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
            if (validPassword(candidate)) return candidate
        }
    }

    fun maskedUrl(user: String?, host: String, port: Int, path: String): String =
        "rtsp://${user ?: "utilizador"}:$MASK@$host:$port$path"
}

/**
 * RTSP Digest authentication (RFC 2617, MD5, no qop: the form go2rtc and ffmpeg send).
 * The password never crosses the network; comparisons are constant-time.
 */
class RtspAuth(private val user: String, private val password: String, val realm: String = "MotionWake") {
    init { require(StreamCredentials.valid(user, password)) { "valid credentials required" } }

    fun challenge(nonce: String) = "Digest realm=\"$realm\", nonce=\"$nonce\""

    /** [requestUri] is the Request-URI of the request line; the Digest uri parameter must designate the same resource. */
    fun verify(method: String, header: String?, nonce: String, requestUri: String): Boolean {
        val value = header?.trim() ?: return false
        if (value.length < 7 || !value.regionMatches(0, "Digest ", 0, 7, ignoreCase = true)) return false
        val p = parseParams(value.substring(7))
        if (p.containsKey("qop")) return false
        val username = p["username"] ?: return false
        val headerRealm = p["realm"] ?: return false
        val headerNonce = p["nonce"] ?: return false
        val uri = p["uri"] ?: return false
        val response = p["response"]?.lowercase() ?: return false
        if (!RtspProtocol.sameUri(uri, requestUri)) return false
        val expected = md5Hex("${md5Hex("$user:$realm:$password")}:$nonce:${md5Hex("$method:$uri")}")
        val okUser = same(username, user)
        val okRealm = same(headerRealm, realm)
        val okNonce = same(headerNonce, nonce)
        val okResponse = same(response, expected)
        return okUser and okRealm and okNonce and okResponse
    }

    companion object {
        private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

        fun md5Hex(text: String): String =
            MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        fun newNonce(random: SecureRandom): String = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** key="value" or key=value pairs, commas allowed inside quotes. */
        fun parseParams(text: String): Map<String, String> {
            val result = HashMap<String, String>()
            var i = 0
            while (i < text.length) {
                while (i < text.length && (text[i] == ' ' || text[i] == ',')) i++
                val eq = text.indexOf('=', i)
                if (eq < 0) break
                val key = text.substring(i, eq).trim().lowercase()
                i = eq + 1
                val value: String
                if (i < text.length && text[i] == '"') {
                    val end = text.indexOf('"', i + 1)
                    if (end < 0) break
                    value = text.substring(i + 1, end)
                    i = end + 1
                } else {
                    val end = text.indexOf(',', i).let { if (it < 0) text.length else it }
                    value = text.substring(i, end).trim()
                    i = end
                }
                if (key.isNotEmpty() && !result.containsKey(key)) result[key] = value
            }
            return result
        }
    }
}
