package app.wakeupjh

/**
 * RFC 6184 packetisation (single NAL unit and FU-A) of one H.264 access unit, framed for
 * RTP over the RTSP TCP connection (RFC 2326 §10.12: '$', channel, 16-bit length).
 */
class H264Rtp(private val ssrc: Int, private var sequence: Int, private val channel: Int, private val maxPayload: Int = 1400) {
    init { require(maxPayload > 2) }

    fun packetize(accessUnit: ByteArray, presentationUs: Long, keyFrame: Boolean, sps: ByteArray?, pps: ByteArray?): ByteArray {
        val nals = splitAnnexB(accessUnit).toMutableList()
        if (keyFrame && sps != null && pps != null) {
            val types = nals.map { it[0].toInt() and 0x1f }
            if (8 !in types) nals.add(0, pps)
            if (7 !in types) nals.add(0, sps)
        }
        val timestamp = (presentationUs * 90 / 1000).toInt()
        val out = java.io.ByteArrayOutputStream(accessUnit.size + nals.size * 32 + 64)
        nals.forEachIndexed { index, nal ->
            val last = index == nals.size - 1
            if (nal.size <= maxPayload) {
                packet(out, timestamp, last, nal, 0, nal.size, null)
            } else {
                val indicator = (nal[0].toInt() and 0xe0) or 28
                val type = nal[0].toInt() and 0x1f
                var offset = 1
                while (offset < nal.size) {
                    val length = minOf(maxPayload - 2, nal.size - offset)
                    val start = offset == 1
                    val end = offset + length == nal.size
                    val header = type or (if (start) 0x80 else 0) or (if (end) 0x40 else 0)
                    packet(out, timestamp, last && end, nal, offset, length, byteArrayOf(indicator.toByte(), header.toByte()))
                    offset += length
                }
            }
        }
        return out.toByteArray()
    }

    private fun packet(out: java.io.ByteArrayOutputStream, timestamp: Int, marker: Boolean, data: ByteArray, offset: Int, length: Int, prefix: ByteArray?) {
        val rtpLength = 12 + (prefix?.size ?: 0) + length
        out.write('$'.code); out.write(channel); out.write(rtpLength ushr 8); out.write(rtpLength and 0xff)
        out.write(0x80)
        out.write((if (marker) 0x80 else 0) or PAYLOAD_TYPE)
        out.write((sequence ushr 8) and 0xff); out.write(sequence and 0xff)
        sequence = (sequence + 1) and 0xffff
        writeInt(out, timestamp)
        writeInt(out, ssrc)
        if (prefix != null) out.write(prefix)
        out.write(data, offset, length)
    }

    private fun writeInt(out: java.io.ByteArrayOutputStream, value: Int) {
        out.write(value ushr 24); out.write((value ushr 16) and 0xff); out.write((value ushr 8) and 0xff); out.write(value and 0xff)
    }

    companion object {
        const val PAYLOAD_TYPE = 96

        /** NAL units without start codes. Data without any start code is one NAL unit. */
        fun splitAnnexB(data: ByteArray): List<ByteArray> {
            val starts = ArrayList<Pair<Int, Int>>() // (start code index, payload index)
            var i = 0
            while (i + 2 < data.size) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte()) {
                    val codeStart = if (i > 0 && data[i - 1] == 0.toByte()) i - 1 else i
                    starts.add(codeStart to i + 3)
                    i += 3
                } else i++
            }
            if (starts.isEmpty()) return if (data.isEmpty()) emptyList() else listOf(data)
            val result = ArrayList<ByteArray>()
            for ((index, start) in starts.withIndex()) {
                val end = if (index + 1 < starts.size) starts[index + 1].first else data.size
                if (end > start.second) result.add(data.copyOfRange(start.second, end))
            }
            return result
        }

        fun stripStartCode(data: ByteArray): ByteArray = splitAnnexB(data).firstOrNull() ?: data
    }
}
