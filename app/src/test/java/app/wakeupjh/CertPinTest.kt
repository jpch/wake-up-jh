package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class CertPinTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)
    private val pkg = "io.homeassistant.companion.android"

    @Test fun sameSignerMatches() = assertTrue(CertPin.matches(setOf(a), setOf(a)))
    @Test fun differentSignerIsRefused() = assertFalse(CertPin.matches(setOf(a), setOf(b)))
    @Test fun keyRotationKeepsTheOldCertificateInTheLineage() = assertTrue(CertPin.matches(setOf(a), setOf(b, a)))
    @Test fun multipleSignersNeedEveryPinnedCertificate() {
        assertTrue(CertPin.matches(setOf(a, b), setOf(a, b, c)))
        assertFalse(CertPin.matches(setOf(a, b), setOf(a, c)))
    }
    @Test fun missingPinOrUnknownCurrentIsRefused() {
        assertFalse(CertPin.matches(emptySet(), setOf(a)))
        assertFalse(CertPin.matches(setOf(a), emptySet()))
        assertFalse(CertPin.matches(emptySet(), emptySet()))
    }
    @Test fun encodeDecodeRoundTripNormalisesAndDropsGarbage() {
        val encoded = CertPin.encode(listOf(b.uppercase(), a, "not-a-digest", ""))
        assertEquals("$a,$b", encoded)
        assertEquals(setOf(a, b), CertPin.decode(encoded))
        assertNull(CertPin.encode(emptyList()))
        assertTrue(CertPin.decode(null).isEmpty())
        assertTrue(CertPin.decode("zz").isEmpty())
    }
    @Test fun digestIsLowercaseHexSha256() {
        val d = CertPin.digest("abc".toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", d)
    }
    @Test fun statusClassification() {
        assertEquals(LaunchStatus.NONE, CertPin.status(null, a, null, emptySet()))
        assertEquals(LaunchStatus.NONE, CertPin.status("  ", a, null, emptySet()))
        assertEquals(LaunchStatus.UNAVAILABLE, CertPin.status(pkg, a, null, setOf(a)))
        assertEquals(LaunchStatus.UNPINNED, CertPin.status(pkg, null, pkg, setOf(a)))
        assertEquals(LaunchStatus.READY, CertPin.status(pkg, a, pkg, setOf(a)))
        assertEquals(LaunchStatus.READY, CertPin.status(pkg, a, pkg, setOf(b, a))) // rotation
        assertEquals(LaunchStatus.CHANGED, CertPin.status(pkg, a, pkg, setOf(b)))
        assertEquals(LaunchStatus.CHANGED, CertPin.status(pkg, a, pkg, emptySet()))
    }
}
