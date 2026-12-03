package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class LanAddressTest {
    private fun v4(vararg parts: Int) = ByteArray(4) { parts[it].toByte() }
    private fun v6(text: String): ByteArray = java.net.InetAddress.getByName(text).address.let {
        if (it.size == 16) it else ByteArray(10) + byteArrayOf(-1, -1) + it // Keep mapped form for the test.
    }
    @Test fun privateIpv4Allowed() {
        for (a in listOf(v4(10, 0, 0, 1), v4(10, 255, 255, 255), v4(172, 16, 0, 1), v4(172, 31, 255, 254), v4(192, 168, 255, 254), v4(127, 0, 0, 1), v4(169, 254, 3, 4)))
            assertTrue(a.joinToString(), LanAddress.isAllowed(a))
    }
    @Test fun publicAndSpecialIpv4Refused() {
        for (a in listOf(v4(8, 8, 8, 8), v4(172, 15, 0, 1), v4(172, 32, 0, 1), v4(192, 169, 1, 1), v4(100, 64, 0, 1), v4(0, 0, 0, 0), v4(224, 0, 0, 1), v4(255, 255, 255, 255), v4(11, 0, 0, 1)))
            assertFalse(a.joinToString(), LanAddress.isAllowed(a))
    }
    @Test fun ipv6() {
        assertTrue(LanAddress.isAllowed(v6("::1")))
        assertTrue(LanAddress.isAllowed(v6("fe80::1")))
        assertTrue(LanAddress.isAllowed(v6("febf::1")))
        assertTrue(LanAddress.isAllowed(v6("fd12:3456::1")))
        assertTrue(LanAddress.isAllowed(v6("fc00::1")))
        assertFalse(LanAddress.isAllowed(v6("fec0::1")))
        assertFalse(LanAddress.isAllowed(v6("2001:db8::1")))
        assertFalse(LanAddress.isAllowed(v6("2a00:1450::1")))
        assertFalse(LanAddress.isAllowed(v6("::")))
        assertFalse(LanAddress.isAllowed(v6("ff02::1")))
    }
    @Test fun ipv4MappedFollowsIpv4Rules() {
        assertTrue(LanAddress.isAllowed(ByteArray(10) + byteArrayOf(-1, -1, -64, -88, -1, -2))) // ::ffff:192.168.255.254
        assertFalse(LanAddress.isAllowed(ByteArray(10) + byteArrayOf(-1, -1, 8, 8, 8, 8)))
    }
    @Test fun malformedRefused() {
        assertFalse(LanAddress.isAllowed(null)); assertFalse(LanAddress.isAllowed(ByteArray(0))); assertFalse(LanAddress.isAllowed(ByteArray(5)))
    }
}
