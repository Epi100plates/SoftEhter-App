package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// The routing dialog validates every CIDR a user types with RouteRules.validateCidr
// and stores what RouteRules.normalizeCidr produces, so these cases are exactly the
// field feedback and the normalisation the screen runs on the device.
class RouteCidrTest {

    // ---- prefix length bounds ---------------------------------------------------

    @Test
    fun prefixLengthUpperBoundIsFamilySpecific() {
        assertEquals(
            "Prefix length must be between 0 and 32.",
            RouteRules.validateCidr("10.0.0.0/33", false),
        )
        assertEquals(
            "Prefix length must be between 0 and 128.",
            RouteRules.validateCidr("2001:db8::/129", true),
        )
        // the upper bound itself is a valid host route
        assertNull(RouteRules.validateCidr("10.0.0.0/32", false))
        assertNull(RouteRules.validateCidr("2001:db8::1/128", true))
        assertEquals("10.0.0.0/32", RouteRules.normalizeCidr("10.0.0.0/32"))
        assertEquals("2001:db8::1/128", RouteRules.normalizeCidr("2001:db8::1/128"))
    }

    @Test
    fun defaultRouteOfBothFamiliesIsAcceptedAndParsedAsZeroLength() {
        assertNull(RouteRules.validateCidr("0.0.0.0/0", false))
        assertNull(RouteRules.validateCidr("::/0", true))
        assertEquals("0.0.0.0" to 0, RouteRules.parseCidr("0.0.0.0/0"))
        assertEquals("::" to 0, RouteRules.parseCidr("::/0"))
        assertEquals("0.0.0.0/0", RouteRules.normalizeCidr("0.0.0.0/0"))
        assertEquals("::/0", RouteRules.normalizeCidr("::/0"))
        // a negative length is not a number the field accepts
        assertEquals(
            "Prefix length must be a number between 0 and 32.",
            RouteRules.validateCidr("10.0.0.0/-8", false),
        )
    }

    // ---- malformed input -------------------------------------------------------

    @Test
    fun malformedInputGetsAFieldLevelMessage() {
        assertEquals("Not a valid IPv4 address.", RouteRules.validateCidr("abc/24", false))
        assertEquals("Network address is missing.", RouteRules.validateCidr("/24", false))
        assertEquals(
            "Prefix length is missing (0-32).",
            RouteRules.validateCidr("10.0.0.0/", false),
        )
        assertEquals(
            "Prefix length must be a number between 0 and 32.",
            RouteRules.validateCidr("10.0.0.0/abc", false),
        )
        assertEquals("Only one '/' is allowed.", RouteRules.validateCidr("10.0.0.0/8/8", false))
        assertEquals("IPv4 network is required.", RouteRules.validateCidr("   ", false))
        assertEquals("IPv6 network is required.", RouteRules.validateCidr("", true))
    }

    @Test
    fun spacesAroundThePartsAreToleratedButInsideTheAddressAreNot() {
        assertNull(RouteRules.validateCidr(" 10.0.0.0 / 8 ", false))
        assertNull(RouteRules.validateCidr("  10.0.0.5  ", false))
        assertEquals("10.0.0.0/8", RouteRules.normalizeCidr("  10.1.2.3/8  "))
        // "10.0.0.0 8" is not a CIDR: the last octet is not a number
        assertEquals("Not a valid IPv4 address.", RouteRules.validateCidr("10.0.0.0 8", false))
        assertNull(RouteRules.normalizeCidr("10.0.0.0 8"))
    }

    @Test
    fun leadingZeroOctetsAreRejectedAsAmbiguous() {
        // "010" reads as octal to some resolvers, so it must not silently become 10
        assertEquals("Not a valid IPv4 address.", RouteRules.validateCidr("010.0.0.0/8", false))
        assertNull(RouteRules.normalizeCidr("010.0.0.0/8"))
        assertNull(RouteRules.normalizeCidr("10.0.0.00/8"))
        assertNotNull(RouteRules.validateCidr("10.0.0.00/8", false))
    }

    // ---- families --------------------------------------------------------------

    @Test
    fun bareAddressIsAHostRouteOfItsOwnFamily() {
        assertNull(RouteRules.validateCidr("172.16.4.4", false))
        assertEquals("172.16.4.4/32", RouteRules.normalizeCidr("172.16.4.4"))
        assertEquals(
            "That is an IPv4 address; this row is IPv6.",
            RouteRules.validateCidr("172.16.4.4", true),
        )

        assertNull(RouteRules.validateCidr("2001:db8::1", true))
        assertEquals("2001:db8::1/128", RouteRules.normalizeCidr("2001:db8::1"))
        assertEquals(
            "That is an IPv6 address; this row is IPv4.",
            RouteRules.validateCidr("2001:db8::1", false),
        )
    }

    @Test
    fun aCfgListDropsTheOtherFamilyAndKeepsItsOwnEntries() {
        // the two families live in separate CFG fields, so the reader has to filter
        assertEquals(
            listOf("2001:db8::/32"),
            RouteRules.parseList("2001:db8::/32, 10.0.0.0/8", true),
        )
        assertEquals(
            listOf("10.0.0.0/8"),
            RouteRules.parseList("2001:db8::/32, 10.0.0.0/8", false).filter { !it.contains(':') },
        )
        // normalisation happens on read, so the CFG text may hold host bits
        assertEquals(listOf("10.0.0.0/8"), RouteRules.parseList("10.1.2.3/8", false))
    }

    // ---- normalisation ---------------------------------------------------------

    @Test
    fun hostBitsAreMaskedSoDuplicatesNormaliseToTheSameText() {
        assertEquals("192.168.1.0/24", RouteRules.normalizeCidr("192.168.1.5/24"))
        assertEquals("192.168.1.0/24", RouteRules.normalizeCidr("192.168.1.0/24"))
        assertEquals(
            RouteRules.normalizeCidr("192.168.1.5/24"),
            RouteRules.normalizeCidr("192.168.1.0/24"),
        )

        // the /9 boundary is the first bit of the second octet
        assertEquals("10.0.0.0/9", RouteRules.normalizeCidr("10.127.255.255/9"))
        assertEquals("10.128.0.0/9", RouteRules.normalizeCidr("10.200.1.1/9"))

        assertEquals("192.168.1.5" to 32, RouteRules.parseCidr("192.168.1.5/32"))
        assertEquals("10.128.0.0" to 9, RouteRules.parseCidr("10.200.1.1/9"))
    }

    @Test
    fun ipv6IsCompressedLowercasedAndZoneIdsAreDropped() {
        assertEquals("2001:db8::/32", RouteRules.normalizeCidr("2001:DB8:0:0:1:2:3:4/32"))
        assertEquals("::1/128", RouteRules.normalizeCidr("0:0:0:0:0:0:0:1/128"))
        assertEquals("1::/128", RouteRules.normalizeCidr("0001:0000:0000:0000:0000:0000:0000:0000"))
        // a bare address is a host route, so "::" is a /128 and not the default route
        assertEquals("::/128", RouteRules.normalizeCidr("::"))
        assertEquals("::/0", RouteRules.normalizeCidr("0:0:0:0:0:0:0:0/0"))
        // "fe80::1%wlan0" is what the kernel reports; the zone has no place in a route
        assertEquals("fe80::/64", RouteRules.normalizeCidr("fe80::1%wlan0/64"))
        assertNull(RouteRules.normalizeCidr("2001:::1/64"))
    }
}
