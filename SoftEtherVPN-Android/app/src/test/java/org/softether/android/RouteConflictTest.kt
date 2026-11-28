package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// RouteRules.conflicts is the check the routing screen shows next to its rows.
// Only routed rows take part: a bypassed prefix is an exclusion, so overlapping it
// is the whole point of listing it.
class RouteConflictTest {

    private fun routed(cidr: String, v6: Boolean = false) = RouteRow(id = cidr, cidr = cidr, v6 = v6)

    private fun bypassed(cidr: String, v6: Boolean = false) =
        RouteRow(id = "x-$cidr", cidr = cidr, active = false, v6 = v6)

    private fun pairs(issues: List<RouteIssue>): List<Pair<String, String>> =
        issues.map { it.cidr to it.message }

    // ---- duplicates ------------------------------------------------------------

    @Test
    fun hostBitsMakeTwoRowsTheSameRoute() {
        // 192.168.1.5/24 and 192.168.1.0/24 are one prefix once masked
        val issues = RouteRules.conflicts(
            listOf(routed("192.168.1.5/24"), routed("192.168.1.0/24")),
            null,
            null,
        )
        assertEquals(1, issues.size)
        assertEquals(RouteSeverity.ERROR, issues[0].severity)
        assertEquals("192.168.1.0/24", issues[0].cidr)
        assertEquals("Duplicate route (listed 2 times).", issues[0].message)
    }

    @Test
    fun duplicatesAreReportedOnceWithTheirCount() {
        val issues = RouteRules.conflicts(
            listOf(routed("10.0.0.0/8"), routed("10.1.2.3/8"), routed("10.255.0.0/8")),
            null,
            null,
        )
        assertEquals(1, issues.size)
        assertEquals("Duplicate route (listed 3 times).", issues[0].message)
    }

    // ---- containment -----------------------------------------------------------

    @Test
    fun aNestedPrefixIsFlaggedAgainstEveryWiderRow() {
        val issues = RouteRules.conflicts(
            listOf(routed("10.0.0.0/8"), routed("10.1.0.0/16"), routed("10.1.2.0/24")),
            null,
            null,
        )
        assertEquals(
            listOf(
                "10.1.0.0/16" to "Already covered by 10.0.0.0/8.",
                "10.1.2.0/24" to "Already covered by 10.0.0.0/8.",
                "10.1.2.0/24" to "Already covered by 10.1.0.0/16.",
            ),
            pairs(issues),
        )
        assertTrue(issues.all { it.severity == RouteSeverity.WARNING })
    }

    @Test
    fun theDefaultRouteCarriesEveryOtherRow() {
        val issues = RouteRules.conflicts(
            listOf(routed("0.0.0.0/0"), routed("10.0.0.0/8"), routed("192.168.0.0/16")),
            null,
            null,
        )
        assertEquals(
            listOf(
                "10.0.0.0/8" to "Already covered by 0.0.0.0/0.",
                "192.168.0.0/16" to "Already covered by 0.0.0.0/0.",
                "0.0.0.0/0" to "Default route: all traffic goes through the tunnel (full tunnel).",
            ),
            pairs(issues),
        )

        // the two families are separate routing tables: ::/0 does not cover 10.0.0.0/8
        val mixed = RouteRules.conflicts(
            listOf(routed("0.0.0.0/0"), routed("::/0", v6 = true)),
            null,
            null,
        )
        assertEquals(2, mixed.size)
        assertTrue(mixed.all { it.message.startsWith("Default route") })
    }

    @Test
    fun errorsAreSortedBeforeWarnings() {
        val issues = RouteRules.conflicts(
            listOf(routed("10.0.0.0/8"), routed("10.1.2.3/8"), routed("10.1.0.0/16")),
            null,
            null,
        )
        assertEquals(2, issues.size)
        assertEquals(RouteSeverity.ERROR, issues[0].severity)
        assertEquals("Duplicate route (listed 2 times).", issues[0].message)
        assertEquals(RouteSeverity.WARNING, issues[1].severity)
    }

    // ---- the VPN's own subnet --------------------------------------------------

    @Test
    fun theVpnSubnetIsMatchedOrCoveredButNotContained() {
        // same prefix the hub handed out
        val same = RouteRules.conflicts(listOf(routed("10.0.0.0/24")), "10.0.0.5/24", null)
        assertEquals(
            listOf("10.0.0.0/24" to "Same as the VPN's own subnet (10.0.0.0/24); the interface already carries it."),
            pairs(same),
        )

        // wider than the VPN subnet: it would swallow the hub itself
        val covers = RouteRules.conflicts(listOf(routed("10.0.0.0/8")), "10.0.0.5/24", null)
        assertEquals(1, covers.size)
        assertEquals(
            "Covers the VPN's own subnet (10.0.0.0/24); hub-side hosts may become unreachable.",
            covers[0].message,
        )

        // a host route inside the VPN subnet is already carried by it, not a conflict
        assertEquals(
            emptyList<RouteIssue>(),
            RouteRules.conflicts(listOf(routed("10.0.0.9/32")), "10.0.0.5/24", null),
        )
    }

    @Test
    fun theVpnSubnetCheckWorksForIpv6AndIgnoresTheOtherFamily() {
        // a bare IPv6 lease address describes the /64 the router advertises
        val same = RouteRules.conflicts(
            listOf(routed("2001:db8::/64", v6 = true)),
            null,
            "2001:db8::5",
        )
        assertEquals(1, same.size)
        assertEquals(RouteSeverity.WARNING, same[0].severity)
        assertTrue(same[0].message.contains("Same as the VPN's own subnet (2001:db8::/64)"))

        // an IPv6 lease never says anything about an IPv4 row
        assertEquals(
            emptyList<RouteIssue>(),
            RouteRules.conflicts(listOf(routed("10.0.0.0/8")), null, "2001:db8::5"),
        )
    }

    // ---- bypassed rows and trivial lists --------------------------------------

    @Test
    fun aBypassedPrefixNeverCreatesAConflict() {
        // the routed default route overlaps the bypassed /8 on purpose: the bypass is
        // an exclusion, so it neither duplicates nor contains anything
        val issues = RouteRules.conflicts(
            listOf(routed("0.0.0.0/0"), bypassed("10.0.0.0/8")),
            "10.0.0.5",
            null,
        )
        assertEquals(
            listOf(
                "0.0.0.0/0" to "Default route: all traffic goes through the tunnel (full tunnel).",
                "0.0.0.0/0" to "Covers the VPN's own subnet (10.0.0.0/24); hub-side hosts may become unreachable.",
            ),
            pairs(issues),
        )

        // a bypassed default route next to a routed /8 is not a full tunnel
        assertEquals(
            emptyList<RouteIssue>(),
            RouteRules.conflicts(listOf(bypassed("0.0.0.0/0"), routed("10.0.0.0/8")), "172.16.0.5", null),
        )
    }

    @Test
    fun emptyListsAndLoneRowsHaveNoConflicts() {
        assertEquals(emptyList<RouteIssue>(), RouteRules.conflicts(emptyList(), "10.0.0.5", "2001:db8::5"))
        assertEquals(
            emptyList<RouteIssue>(),
            RouteRules.conflicts(listOf(routed("192.168.0.0/16")), "10.0.0.5", null),
        )
        assertEquals(
            emptyList<RouteIssue>(),
            RouteRules.conflicts(listOf(routed("10.0.0.0/8")), "172.16.0.5", null),
        )
    }

    @Test
    fun unparsableRowsTakeNoPartInTheChecks() {
        val issues = RouteRules.conflicts(
            listOf(routed("bogus"), routed("10.0.0.0/33"), routed("0.0.0.0/0")),
            null,
            null,
        )
        assertEquals(1, issues.size)
        assertEquals("0.0.0.0/0", issues[0].cidr)
    }
}
