package app.wakeupjh

/**
 * Allow-list of RTSP peers by raw address bytes: RFC 1918, IPv4/IPv6 link-local, IPv6 unique local
 * (fc00::/7) and IPv4-mapped forms of the IPv4 ranges. Everything else is refused.
 * Loopback (other apps on this device) is refused unless [allowLoopback], which only tests set.
 */
object LanAddress {
    fun isAllowed(address: ByteArray?, allowLoopback: Boolean = false): Boolean = when (address?.size) {
        4 -> ipv4(address, allowLoopback)
        16 -> ipv6(address, allowLoopback)
        else -> false
    }

    /** Wi-Fi, hotspot and Ethernet interfaces only: never cellular (rmnet), VPN (tun) or Wi-Fi Direct (p2p). */
    private val lanInterface = Regex("(wlan|swlan|ap|eth)[0-9]+")
    fun isLanInterfaceName(name: String?) = name != null && lanInterface.matches(name)

    private fun u(b: Byte) = b.toInt() and 0xff

    private fun ipv4(a: ByteArray, allowLoopback: Boolean): Boolean {
        val a0 = u(a[0]); val a1 = u(a[1])
        return a0 == 10 || (a0 == 172 && a1 in 16..31) || (a0 == 192 && a1 == 168) ||
            (allowLoopback && a0 == 127) || (a0 == 169 && a1 == 254)
    }

    private fun ipv6(a: ByteArray, allowLoopback: Boolean): Boolean {
        if ((0 until 15).all { a[it] == 0.toByte() } && a[15] == 1.toByte()) return allowLoopback // ::1
        if ((0 until 10).all { a[it] == 0.toByte() } && u(a[10]) == 0xff && u(a[11]) == 0xff) return ipv4(a.copyOfRange(12, 16), allowLoopback)
        val a0 = u(a[0]); val a1 = u(a[1])
        if (a0 == 0xfe && (a1 and 0xc0) == 0x80) return true // fe80::/10
        return (a0 and 0xfe) == 0xfc // fc00::/7
    }

    fun format(address: ByteArray): String? = if (address.size == 4) address.joinToString(".") { u(it).toString() } else null
}
