package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class LanAddressTest {
    private fun v4(vararg parts: Int) = ByteArray(4) { parts[it].toByte() }
    private fun v6(text: String): ByteArray = java.net.InetAddress.getByName(text).address.let {
        if (it.size == 16) it else ByteArray(10) + byteArrayOf(-1, -1) + it // Keep mapped form for the test.
    }
    @Test fun privateIpv4Allowed() {
        for (a in listOf(v4(10, 0, 0, 1), v4(10, 255, 255, 255), v4(172, 16, 0, 1), v4(172, 31, 255, 254), v4(192, 168, 255, 254), v4(169, 254, 3, 4)))
            assertTrue(a.joinToString(), LanAddress.isAllowed(a))
    }
    // L-4: other apps on the device must not reach the stream in production builds; tests opt in.
    @Test fun loopbackOnlyWhenExplicitlyAllowed() {
        assertFalse(LanAddress.isAllowed(v4(127, 0, 0, 1))); assertTrue(LanAddress.isAllowed(v4(127, 0, 0, 1), allowLoopback = true))
        assertFalse(LanAddress.isAllowed(v6("::1"))); assertTrue(LanAddress.isAllowed(v6("::1"), allowLoopback = true))
        assertFalse(LanAddress.isAllowed(ByteArray(10) + byteArrayOf(-1, -1, 127, 0, 0, 1))); assertTrue(LanAddress.isAllowed(ByteArray(10) + byteArrayOf(-1, -1, 127, 0, 0, 1), true))
        assertFalse(LanAddress.isAllowed(v4(8, 8, 8, 8), allowLoopback = true))
    }
    // L-3: only Wi-Fi / hotspot / Ethernet interfaces.
    @Test fun lanInterfaceNames() {
        for (n in listOf("wlan0", "wlan1", "swlan0", "ap0", "eth0")) assertTrue(n, LanAddress.isLanInterfaceName(n))
        for (n in listOf("rmnet_data0", "tun0", "p2p0", "lo", "dummy0", "wlan", "wlan0:1", "xwlan0", "", null)) assertFalse(n.toString(), LanAddress.isLanInterfaceName(n))
    }
    @Test fun publicAndSpecialIpv4Refused() {
        for (a in listOf(v4(8, 8, 8, 8), v4(172, 15, 0, 1), v4(172, 32, 0, 1), v4(192, 169, 1, 1), v4(100, 64, 0, 1), v4(0, 0, 0, 0), v4(224, 0, 0, 1), v4(255, 255, 255, 255), v4(11, 0, 0, 1)))
            assertFalse(a.joinToString(), LanAddress.isAllowed(a))
    }
    @Test fun ipv6() {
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

    // Port of the security review's address-edge PoC: only genuine private/link-local/ULA addresses pass.
    @Test fun reviewEdgeCases() {
        fun b(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }
        val refused = mapOf(
            "CGNAT" to b(100, 64, 0, 1), "any" to b(0, 0, 0, 0), "public" to b(8, 8, 8, 8), "172.32" to b(172, 32, 0, 1), "192.169" to b(192, 169, 0, 1), "broadcast" to b(255, 255, 255, 255),
            "mapped public" to (ByteArray(10) + b(0xff, 0xff, 8, 8, 8, 8)), "NAT64 of 10.0.0.1" to (b(0, 0x64, 0xff, 0x9b) + ByteArray(8) + b(10, 0, 0, 1)),
            "compat ::10.0.0.1" to (ByteArray(12) + b(10, 0, 0, 1)), "documentation" to (b(0x20, 0x01, 0x0d, 0xb8) + ByteArray(11) + b(1)), "unspecified" to ByteArray(16),
            "site-local" to (b(0xfe, 0xc0) + ByteArray(13) + b(1)), "6to4 of 10.0.0.1" to (b(0x20, 0x02, 10, 0, 0, 1) + ByteArray(10)),
            "wrong length" to ByteArray(5),
        )
        refused.forEach { (name, a) -> assertFalse(name, LanAddress.isAllowed(a)); assertFalse("$name (loopback allowed)", LanAddress.isAllowed(a, allowLoopback = true)) }
        assertFalse(LanAddress.isAllowed(null))
        assertTrue(LanAddress.isAllowed(b(0xfd) + ByteArray(14) + b(1))); assertTrue(LanAddress.isAllowed(b(0xfe, 0x80) + ByteArray(13) + b(1)))
        assertTrue(LanAddress.isAllowed(ByteArray(10) + b(0xff, 0xff, 192, 168, 1, 1)))
    }
}
