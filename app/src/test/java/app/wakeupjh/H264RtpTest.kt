package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class H264RtpTest {
    private fun packets(stream: ByteArray): List<ByteArray> {
        val result = ArrayList<ByteArray>(); var i = 0
        while (i < stream.size) {
            assertEquals('$'.code.toByte(), stream[i])
            val length = ((stream[i + 2].toInt() and 255) shl 8) or (stream[i + 3].toInt() and 255)
            result.add(stream.copyOfRange(i + 4, i + 4 + length)); i += 4 + length
        }
        return result
    }
    @Test fun splitsAnnexB() {
        val nals = H264Rtp.splitAnnexB(byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3, 0, 0, 0, 1, 0x65, 4))
        assertEquals(3, nals.size)
        assertArrayEquals(byteArrayOf(0x67, 1, 2), nals[0]); assertArrayEquals(byteArrayOf(0x68, 3), nals[1]); assertArrayEquals(byteArrayOf(0x65, 4), nals[2])
        assertArrayEquals(byteArrayOf(0x65, 9), H264Rtp.splitAnnexB(byteArrayOf(0x65, 9)).single())
        assertArrayEquals(byteArrayOf(0x67, 1), H264Rtp.stripStartCode(byteArrayOf(0, 0, 0, 1, 0x67, 1)))
    }
    @Test fun singleNalPacketHeader() {
        val rtp = H264Rtp(ssrc = 0x01020304, sequence = 0xffff, channel = 0)
        val p = packets(rtp.packetize(byteArrayOf(0, 0, 0, 1, 0x41, 7, 8), 1_000_000, false, null, null))
        assertEquals(1, p.size)
        val pkt = p[0]
        assertEquals(0x80, pkt[0].toInt() and 255)
        assertEquals(0x80 or 96, pkt[1].toInt() and 255) // marker + PT 96
        assertEquals(0xff, pkt[2].toInt() and 255); assertEquals(0xff, pkt[3].toInt() and 255)
        assertEquals(90_000, ((pkt[4].toInt() and 255) shl 24) or ((pkt[5].toInt() and 255) shl 16) or ((pkt[6].toInt() and 255) shl 8) or (pkt[7].toInt() and 255))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), pkt.copyOfRange(8, 12))
        assertArrayEquals(byteArrayOf(0x41, 7, 8), pkt.copyOfRange(12, pkt.size))
        // Sequence wraps.
        val next = packets(rtp.packetize(byteArrayOf(0x41, 9), 1_066_666, false, null, null))[0]
        assertEquals(0, next[2].toInt()); assertEquals(0, next[3].toInt())
    }
    @Test fun fuaFragmentation() {
        val nal = ByteArray(3000) { if (it == 0) 0x65 else (it % 251).toByte() }
        val p = packets(H264Rtp(1, 0, channel = 2, maxPayload = 1000).packetize(byteArrayOf(0, 0, 1) + nal, 0, false, null, null))
        assertEquals(4, p.size)
        val rebuilt = java.io.ByteArrayOutputStream().apply { write(0x65) }
        p.forEachIndexed { i, pkt ->
            assertTrue(pkt.size <= 12 + 1000)
            assertEquals(0x60 or 28, pkt[12].toInt() and 255) // NRI kept, type 28
            val header = pkt[13].toInt() and 255
            assertEquals(5, header and 0x1f)
            assertEquals(i == 0, header and 0x80 != 0); assertEquals(i == p.size - 1, header and 0x40 != 0)
            assertEquals(i == p.size - 1, pkt[1].toInt() and 0x80 != 0)
            rebuilt.write(pkt, 14, pkt.size - 14)
        }
        assertArrayEquals(nal, rebuilt.toByteArray())
    }
    @Test fun keyFrameGetsParameterSets() {
        val sps = byteArrayOf(0x67, 1); val pps = byteArrayOf(0x68, 2)
        val p = packets(H264Rtp(1, 0, 0).packetize(byteArrayOf(0, 0, 0, 1, 0x65, 5), 0, true, sps, pps))
        assertEquals(listOf(0x67, 0x68, 0x65), p.map { it[12].toInt() and 255 })
        assertEquals(listOf(false, false, true), p.map { it[1].toInt() and 0x80 != 0 })
        val withSets = packets(H264Rtp(1, 0, 0).packetize(byteArrayOf(0, 0, 1, 0x67, 1, 0, 0, 1, 0x68, 2, 0, 0, 1, 0x65, 5), 0, true, sps, pps))
        assertEquals(3, withSets.size)
    }
}
