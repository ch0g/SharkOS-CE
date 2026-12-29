package com.sharkhome.launcher.companion

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CompanionTest {
    @Test fun ranges() {
        assertNull(parseRange(null, 100))
        assertNull(parseRange("bytes=-", 100))
        assertEquals(ByteRange(0, 99), parseRange("bytes=0-", 100))
        assertEquals(ByteRange(10, 19), parseRange("bytes=10-19", 100))
        assertEquals(ByteRange(90, 99), parseRange("bytes=90-500", 100))
        assertEquals(ByteRange(95, 99), parseRange("bytes=-5", 100))
        assertThrows(IllegalArgumentException::class.java) { parseRange("bytes=100-", 100) }
        assertThrows(IllegalArgumentException::class.java) { parseRange("bytes=20-10", 100) }
    }

    @Test fun fileNames() {
        assertEquals("app.apk", safeFileName("app.apk"))
        assertEquals("app.apk", safeFileName("../../system/app.apk"))
        assertEquals("app.apk", safeFileName("..\\x\\app.apk"))
        assertEquals("file", safeFileName(".."))
        assertEquals("file", safeFileName(""))
        assertEquals("a_b.txt", safeFileName("a:b.txt"))
        val long = safeFileName("x".repeat(300) + ".apk")
        assertTrue(long.length <= 120 && long.endsWith(".apk"))
    }

    @Test fun clipPathsOnlyNameRecordings() {
        assertNotNull(clipPath("loop/20261229_101500/front/101500.mp4"))
        assertNull(clipPath("loop/../front/a.mp4"))
        assertNull(clipPath("loop/a/front/../../x.mp4"))
        assertNull(clipPath("other/a/front/a.mp4"))
        assertNull(clipPath("loop/a/attic/a.mp4"))
        assertNull(clipPath("loop/a/front/a.txt"))
    }

    @Test fun codesAndProofs() {
        repeat(50) { val c = CompanionCrypto.newCode(); assertEquals(8, c.length); assertEquals(c, CompanionCrypto.cleanCode(c.lowercase().chunked(4).joinToString(" "))) }
        val p = CompanionCrypto.phoneProof("ABCDEFGH", "cert", "nonce")
        assertEquals(p, CompanionCrypto.phoneProof("ABCDEFGH", "cert", "nonce"))
        assertNotEquals(p, CompanionCrypto.phoneProof("ABCDEFGH", "other cert", "nonce"))
        assertNotEquals(p, CompanionCrypto.phoneProof("ABCDEFGJ", "cert", "nonce"))
        assertNotEquals(p, CompanionCrypto.carProof("ABCDEFGH", "cert", "nonce"))
    }

    @Test fun placesForTheNavigation() {
        assertEquals("geo:0,0?q=1%20Main%20St%2C%20Perth", placeLink("1 Main St, Perth", Double.NaN, Double.NaN))
        assertEquals("geo:-33.856800,151.215300?q=-33.856800,151.215300(Opera%20House)", placeLink("Opera House", -33.8568, 151.2153))
        assertThrows(IllegalArgumentException::class.java) { placeLink(" ", Double.NaN, Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { placeLink("x", 95.0, 0.0) }
    }
}
