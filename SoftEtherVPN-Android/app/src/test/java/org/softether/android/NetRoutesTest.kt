package org.softether.android

import java.math.BigInteger
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The route plumbing of the connect flow is plain prefix math: Net46 holds a
// bit-addressed prefix and netSubtract() turns "route everything except these
// prefixes" into the prefix list a VpnService.Builder can add. No Android type is
// involved, so the arithmetic is testable as is.
class NetRoutesTest {

    private fun bigOf(address: String): BigInteger {
        var bi = BigInteger.ZERO
        for (b in InetAddress.getByName(address).address) {
            bi = bi.shiftLeft(8).or(BigInteger.valueOf((b.toInt() and 0xFF).toLong()))
        }
        return bi
    }

    private fun v4(address: String, plen: Int) = Net46(bigOf(address), plen, 32)

    private fun v6(address: String, plen: Int) = Net46(bigOf(address), plen, 128)

    private fun text(n: Net46): String = (bigToIp(n.addr, n.bits) ?: "?") + "/" + n.plen

    private fun size(n: Net46): BigInteger = BigInteger.ONE.shiftLeft(n.bits - n.plen)

    private fun total(nets: List<Net46>): BigInteger =
        nets.fold(BigInteger.ZERO) { acc, n -> acc.add(size(n)) }

    private fun v4Texts(nets: List<Net46>): List<String> =
        nets.sortedWith(compareBy({ it.plen }, { it.addr })).map { text(it) }

    // ---- netSubtract -----------------------------------------------------------

    @Test
    fun subtractingASlash24FromTheDefaultRouteLeavesTheSiblings() {
        val ignore = v4("10.0.0.0", 24)
        val result = netSubtract(netV4Default, listOf(ignore), 1000)

        // one sibling per bit of divergence between /0 and /24, in that order
        assertEquals(
            listOf(
                "128.0.0.0/1", "64.0.0.0/2", "32.0.0.0/3", "16.0.0.0/4",
                "0.0.0.0/5", "12.0.0.0/6", "8.0.0.0/7", "11.0.0.0/8",
                "10.128.0.0/9", "10.64.0.0/10", "10.32.0.0/11", "10.16.0.0/12",
                "10.8.0.0/13", "10.4.0.0/14", "10.2.0.0/15", "10.1.0.0/16",
                "10.0.128.0/17", "10.0.64.0/18", "10.0.32.0/19", "10.0.16.0/20",
                "10.0.8.0/21", "10.0.4.0/22", "10.0.2.0/23", "10.0.1.0/24",
            ),
            v4Texts(result),
        )

        // everything except the excluded /24 is still covered, exactly once
        assertEquals(BigInteger.ONE.shiftLeft(32).subtract(size(ignore)), total(result))
        assertTrue(result.none { netOverlaps(it, ignore) })
    }

    @Test
    fun theDefaultIpv6RouteMinusAPrefixKeepsTheSameInvariants() {
        val ignore = v6("2001:db8::", 32)
        val result = netSubtract(netV6Default, listOf(ignore), 1000)

        assertEquals("one sibling per bit of divergence", 32, result.size)
        assertEquals(BigInteger.ONE.shiftLeft(128).subtract(size(ignore)), total(result))
        assertTrue(result.none { netOverlaps(it, ignore) })
        assertTrue(result.all { it.bits == 128 })
    }

    @Test
    fun aPrefixThatFullyCoversTheRangeEmptiesIt() {
        assertEquals(emptyList<Net46>(), netSubtract(v4("10.0.0.0", 8), listOf(v4("0.0.0.0", 0)), 64))
        assertEquals(emptyList<Net46>(), netSubtract(v4("10.0.0.0", 8), listOf(v4("10.0.0.0", 8)), 64))
        assertEquals(emptyList<Net46>(), netSubtract(v6("::", 0), listOf(v6("::", 0)), 64))
    }

    @Test
    fun aDisjointPrefixOrAnEmptyIgnoreListChangesNothing() {
        assertEquals(listOf("10.0.0.0/8"), v4Texts(netSubtract(v4("10.0.0.0", 8), emptyList(), 64)))
        assertEquals(
            listOf("10.0.0.0/8"),
            v4Texts(netSubtract(v4("10.0.0.0", 8), listOf(v4("192.168.0.0", 16)), 64)),
        )
    }

    @Test
    fun twoIgnoresInsideOnePrefixStayDisjointAndSized() {
        val base = v4("10.0.0.0", 8)
        val ignores = listOf(v4("10.1.0.0", 16), v4("10.2.0.0", 16))

        val result = netSubtract(base, ignores, 1000)

        assertEquals(
            "the /8 minus two /16s",
            BigInteger.ONE.shiftLeft(24).subtract(BigInteger.ONE.shiftLeft(17)),
            total(result),
        )
        assertTrue(result.all { netContains(base, it) })
        assertTrue(result.none { n -> ignores.any { netOverlaps(n, it) } })
        // disjoint: no address may be routed twice
        for (i in result.indices) {
            for (j in i + 1 until result.size) {
                assertFalse(netOverlaps(result[i], result[j]))
            }
        }
    }

    @Test
    fun theCapBoundsHowFarTheSplitGoes() {
        // the cap is best effort: it stops the growth instead of exploding into 2^32
        val result = netSubtract(netV4Default, listOf(v4("10.0.0.0", 24)), 4)
        assertEquals(5, result.size)
        assertTrue("the split stops as soon as it passes the cap", result.size <= 5)
    }

    // ---- prefixFromMask --------------------------------------------------------

    @Test
    fun prefixFromMaskCountsSetBits() {
        assertEquals(24, prefixFromMask("255.255.255.0"))
        assertEquals(25, prefixFromMask("255.255.255.128"))
        assertEquals(16, prefixFromMask("255.255.0.0"))
        assertEquals(32, prefixFromMask("255.255.255.255"))
        assertEquals(0, prefixFromMask("0.0.0.0"))
        assertEquals("an empty or unparsable mask is /0, never a crash", 0, prefixFromMask(""))
        assertEquals(0, prefixFromMask("not-a-mask"))
        // a non-contiguous mask is counted, not rejected
        assertEquals(16, prefixFromMask("255.0.255.0"))
    }

    // ---- containment / overlap -------------------------------------------------

    @Test
    fun containsRequiresTheSameFamilyAndAWiderOrEqualPrefix() {
        assertTrue(netContains(v4("10.0.0.0", 8), v4("10.1.0.0", 16)))
        assertTrue(netContains(v4("10.0.0.0", 8), v4("10.0.0.0", 8)))
        assertFalse(netContains(v4("10.1.0.0", 16), v4("10.0.0.0", 8)))
        assertFalse(
            "different address families never contain each other",
            netContains(v4("0.0.0.0", 0), v6("::", 0)),
        )
        assertFalse(netContains(v4("10.0.0.0", 9), v4("10.128.0.0", 9)))
    }

    @Test
    fun overlapUsesTheShorterPrefixAndTheSameFamily() {
        assertTrue(netOverlaps(v4("10.0.0.0", 24), v4("10.0.0.128", 25)))
        assertTrue(netOverlaps(v4("0.0.0.0", 0), v4("10.1.2.0", 24)))
        assertFalse(netOverlaps(v4("10.0.0.0", 24), v4("10.0.1.0", 24)))
        assertFalse(netOverlaps(v4("10.0.0.0", 24), v6("::", 0)))
    }

    // ---- formatting ------------------------------------------------------------

    @Test
    fun bigToIpFormatsTheRawIntegersTheEngineHandsOver() {
        assertEquals("10.1.2.3", bigToIp(bigOf("10.1.2.3"), 32))
        assertEquals("0.0.0.0", bigToIp(BigInteger.ZERO, 32))
        assertEquals("255.255.255.255", bigToIp(bigOf("255.255.255.255"), 32))

        val v6Text = bigToIp(bigOf("2001:db8::1"), 128)
        assertNotNull(v6Text)
        assertEquals(InetAddress.getByName("2001:db8::1"), InetAddress.getByName(v6Text))
    }
}
