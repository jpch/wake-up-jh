package app.wakeupjh

import java.util.Base64

/** Pure RTSP text handling for [RtspServer]. No sockets here. */
object RtspProtocol {
    const val PORT = 8554
    const val PATH = "/motionwake"
    const val MAX_REQUEST_BYTES = 8 * 1024
    const val MAX_BODY_BYTES = 4 * 1024

    class Request(val method: String, val uri: String, val headers: Map<String, String>) {
        val cseq: String? get() = headers["cseq"]?.takeIf { it.isNotEmpty() && it.length <= 10 && it.all(Char::isDigit) }
        fun header(name: String): String? = headers[name.lowercase()]
    }

    /** Printable ASCII and tab only: a lone CR, NUL, other control or non-ASCII character makes the request invalid. */
    fun cleanText(text: String): Boolean = text.all { it == '\t' || it in ' '..'~' }

    /** Parses a request head (without the blank line). Returns null when malformed. */
    fun parse(head: String): Request? {
        val lines = head.split("\r\n", "\n")
        if (!lines.all(::cleanText)) return null
        val parts = lines.firstOrNull()?.split(' ') ?: return null
        if (parts.size != 3 || parts[2] != "RTSP/1.0" || parts[0].isEmpty() || !parts[0].all { it in 'A'..'Z' || it == '_' }) return null
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) return null
            val name = line.substring(0, colon).trim().lowercase()
            if (!headers.containsKey(name)) headers[name] = line.substring(colon + 1).trim()
        }
        return Request(parts[0], parts[1], headers)
    }

    /** Path of an absolute rtsp:// URI or of an absolute path; query dropped. */
    fun path(uri: String): String? {
        val path = when {
            uri.startsWith("/") -> uri
            uri.regionMatches(0, "rtsp://", 0, 7, ignoreCase = true) -> {
                val slash = uri.indexOf('/', 7)
                if (slash < 0) "/" else uri.substring(slash)
            }
            else -> return null
        }
        return path.substringBefore('?')
    }

    /** True for the stream itself, its aggregate form and its single track. */
    fun pathAllowed(uri: String): Boolean = when (path(uri)?.trimEnd('/')) {
        PATH, "$PATH/trackID=0" -> true
        else -> false
    }

    /**
     * Request-URI equality for Digest (RFC 2617: the uri parameter must be the Request-URI):
     * scheme and authority compared case-insensitively, path exactly, trailing slashes and query ignored.
     */
    fun sameUri(a: String, b: String): Boolean = normalize(a)?.let { it == normalize(b) } ?: false

    private fun normalize(uri: String): String? {
        val query = uri.substringBefore('?')
        if (query.startsWith("/")) return query.trimEnd('/')
        if (!query.regionMatches(0, "rtsp://", 0, 7, ignoreCase = true)) return null
        val slash = query.indexOf('/', 7)
        val authority = (if (slash < 0) query.substring(7) else query.substring(7, slash)).lowercase()
        val path = if (slash < 0) "" else query.substring(slash).trimEnd('/')
        return "rtsp://$authority$path"
    }

    /** Content-Base from server-side values only; never from client text. */
    fun contentBase(host: String, port: Int): String {
        val clean = host.substringBefore('%')
        return "rtsp://${if (clean.contains(':')) "[$clean]" else clean}:$port$PATH/"
    }

    /**
     * "RTP/AVP/TCP;unicast;interleaved=0-1" → 0. Every comma-separated transport option is scanned and the
     * first TCP-interleaved one wins; null when there is none (UDP is refused).
     */
    fun interleavedChannel(transport: String?): Int? {
        if (transport == null) return null
        for (option in transport.split(',')) {
            val params = option.split(';').map { it.trim() }
            if (!params.first().equals("RTP/AVP/TCP", ignoreCase = true)) continue
            val interleaved = params.firstOrNull { it.startsWith("interleaved=", ignoreCase = true) } ?: return 0
            val channel = interleaved.substringAfter('=').substringBefore('-').toIntOrNull() ?: continue
            if (channel in 0..254 && channel % 2 == 0) return channel
        }
        return null
    }

    fun response(code: Int, reason: String, cseq: String?, extra: List<String> = emptyList(), body: String = ""): ByteArray {
        val sb = StringBuilder("RTSP/1.0 $code $reason\r\n")
        if (cseq != null) sb.append("CSeq: $cseq\r\n")
        sb.append("Server: MotionWake\r\n")
        extra.forEach { sb.append(it).append("\r\n") }
        if (body.isNotEmpty()) sb.append("Content-Length: ${body.toByteArray(Charsets.UTF_8).size}\r\n")
        sb.append("\r\n").append(body)
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun sdp(sps: ByteArray, pps: ByteArray): String {
        val encoder = Base64.getEncoder()
        val profile = if (sps.size >= 4) "%02x%02x%02x".format(sps[1], sps[2], sps[3]) else "42e01f"
        return "v=0\r\n" +
            "o=- 0 0 IN IP4 0.0.0.0\r\n" +
            "s=Motion Wake\r\n" +
            "c=IN IP4 0.0.0.0\r\n" +
            "t=0 0\r\n" +
            "a=control:*\r\n" +
            "m=video 0 RTP/AVP 96\r\n" +
            "a=rtpmap:96 H264/90000\r\n" +
            "a=fmtp:96 packetization-mode=1;profile-level-id=$profile;sprop-parameter-sets=" +
            "${encoder.encodeToString(sps)},${encoder.encodeToString(pps)}\r\n" +
            "a=control:trackID=0\r\n"
    }
}
