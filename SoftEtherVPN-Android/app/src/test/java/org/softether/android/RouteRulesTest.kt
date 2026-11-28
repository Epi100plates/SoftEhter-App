package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// RouteRules is pure Kotlin on purpose, so these tests exercise exactly the
// logic the routing screen runs on the device.
class RouteRulesTest {
    // ---- CIDR validation ----

    @Test
    fun validIpv4CidrsPass() {
        assertNull(RouteRules.validateCidr("10.0.0.0/8", false))
        assertNull(RouteRules.validateCidr("192.168.1.5/32", false))
        assertNull(RouteRules.validateCidr("0.0.0.0/0", false))
        // a bare address is a host route, same as the engine's parseNetList
        assertNull(RouteRules.validateCidr("172.16.4.4", false))
    }

    @Test
    fun invalidIpv4CidrsFail() {
        assertNotNull(RouteRules.validateCidr("10.0.0.0/33", false))
        assertNotNull(RouteRules.validateCidr("10.0.0.256/24", false))
        assertNotNull(RouteRules.validateCidr("10.0.0/24", false))
        assertNotNull(RouteRules.validateCidr("10.0.0.0/abc", false))
        assertNotNull(RouteRules.validateCidr("10.0.0.0/", false))
        assertNotNull(RouteRules.validateCidr("10.0.0.0/8/8", false))
        assertNotNull(RouteRules.validateCidr("", false))
    }

    @Test
    fun validIpv6CidrsPass() {
        assertNull(RouteRules.validateCidr("2001:db8::/32", true))
        assertNull(RouteRules.validateCidr("::/0", true))
        assertNull(RouteRules.validateCidr("fe80::1/128", true))
        assertNull(RouteRules.validateCidr("::ffff:192.0.2.1/128", true))
        assertNull(RouteRules.validateCidr("2001:0db8:0000:0000:0000:0000:0000:0001/128", true))
    }

    @Test
    fun invalidIpv6CidrsFail() {
        assertNotNull(RouteRules.validateCidr("2001:db8::/129", true))
        assertNotNull(RouteRules.validateCidr("2001:::1/64", true))
        assertNotNull(RouteRules.validateCidr("2001:db8::gggg/32", true))
        assertNotNull(RouteRules.validateCidr("1:2:3:4:5:6:7:8:9/64", true))
        assertNotNull(RouteRules.validateCidr("2001:db8::/", true))
    }

    @Test
    fun familyMismatchIsReportedAsSuch() {
        val v4InV6 = RouteRules.validateCidr("10.0.0.0/8", true)
        assertNotNull(v4InV6)
        assertTrue(v4InV6!!.contains("IPv4"))

        val v6InV4 = RouteRules.validateCidr("2001:db8::/32", false)
        assertNotNull(v6InV4)
        assertTrue(v6InV4!!.contains("IPv6"))
    }

    // ---- normalisation ----

    @Test
    fun normalisationMasksHostBitsAndCompressesIpv6() {
        assertEquals("10.0.0.0/8", RouteRules.normalizeCidr("10.1.2.3/8"))
        assertEquals("192.168.1.0/24", RouteRules.normalizeCidr("192.168.1.99/24"))
        assertEquals("10.0.0.5/32", RouteRules.normalizeCidr("10.0.0.5"))
        assertEquals("2001:db8::/32", RouteRules.normalizeCidr("2001:DB8:0:0:1:2:3:4/32"))
        assertEquals("2001:db8::1/128", RouteRules.normalizeCidr("2001:0db8:0000:0000:0000:0000:0000:0001/128"))
        assertEquals("::/0", RouteRules.normalizeCidr("0:0:0:0:0:0:0:0/0"))
        assertNull(RouteRules.normalizeCidr("nonsense"))
        assertNull(RouteRules.normalizeCidr("10.0.0.0/40"))
    }

    @Test
    fun parseCidrReturnsNetworkAddressAndPrefix() {
        assertEquals("10.0.0.0" to 8, RouteRules.parseCidr("10.1.2.3/8"))
        assertEquals("::" to 0, RouteRules.parseCidr("::/0"))
        assertEquals("10.0.0.5" to 32, RouteRules.parseCidr("10.0.0.5"))
        assertNull(RouteRules.parseCidr("10.0.0.0/33"))
    }

    // ---- CFG lists ----

    @Test
    fun parseListNormalisesAndFilters() {
        assertEquals(
            listOf("10.0.0.0/8", "192.168.1.0/24"),
            RouteRules.parseList(" 10.0.0.5/8, ,192.168.1.1/24; 2001:db8::1/32\n", false),
        )
        assertEquals(
            listOf("2001:db8::/32"),
            RouteRules.parseList("10.0.0.0/8, 2001:db8::1/32", true),
        )
        assertEquals(emptyList<String>(), RouteRules.parseList("   ", false))
        // entries the engine would drop are dropped here too
        assertEquals(emptyList<String>(), RouteRules.parseList("10.0.0.0/33,bogus", false))
    }

    @Test
    fun joinListKeepsOnlyRoutedRows() {
        val rows = listOf(
            RouteRow("a", "10.1.0.0/16"),
            RouteRow("b", "192.168.0.0/16", active = false),
            RouteRow("c", "172.16.9.9/12"),
        )
        assertEquals("10.1.0.0/16,172.16.0.0/12", RouteRules.joinList(rows))
    }

    // ---- conflicts ----

    @Test
    fun duplicateRouteIsAnError() {
        val rows = listOf(
            RouteRow("a", "10.0.0.0/8"),
            RouteRow("b", "10.1.2.3/8"),
        )
        val issues = RouteRules.conflicts(rows, null, null)
        assertEquals(1, issues.size)
        assertEquals(RouteSeverity.ERROR, issues[0].severity)
        assertEquals("10.0.0.0/8", issues[0].cidr)
        assertTrue(issues[0].message.contains("Duplicate"))

        assertEquals(emptyList<RouteIssue>(), RouteRules.conflicts(listOf(rows[0]), null, null))
    }

    @Test
    fun containedRouteIsAWarning() {
        val issues = RouteRules.conflicts(
            listOf(RouteRow("a", "10.0.0.0/8"), RouteRow("b", "10.1.0.0/16")),
            null,
            null,
        )
        assertEquals(1, issues.size)
        assertEquals(RouteSeverity.WARNING, issues[0].severity)
        assertEquals("10.1.0.0/16", issues[0].cidr)
        assertTrue(issues[0].message.contains("10.0.0.0/8"))
    }

    @Test
    fun defaultRouteWarnsAboutFullTunnel() {
        val v4 = RouteRules.conflicts(listOf(RouteRow("a", "0.0.0.0/0")), null, null)
        assertEquals(1, v4.size)
        assertEquals(RouteSeverity.WARNING, v4[0].severity)
        assertTrue(v4[0].message.contains("full tunnel"))

        val v6 = RouteRules.conflicts(listOf(RouteRow("a", "::/0", v6 = true)), null, null)
        assertEquals(1, v6.size)
        assertEquals(RouteSeverity.WARNING, v6[0].severity)
    }

    @Test
    fun vpnSubnetConflictIsAWarning() {
        // same as the lease the hub handed out (bare address -> the /24 around it)
        val same = RouteRules.conflicts(listOf(RouteRow("a", "10.0.0.0/24")), "10.0.0.5", null)
        assertEquals(1, same.size)
        assertEquals(RouteSeverity.WARNING, same[0].severity)
        assertTrue(same[0].message.contains("Same as the VPN's own subnet"))

        // wider than the VPN subnet: it would swallow the hub
        val covers = RouteRules.conflicts(listOf(RouteRow("a", "10.0.0.0/8")), "10.0.0.5/24", null)
        assertEquals(1, covers.size)
        assertTrue(covers[0].message.contains("Covers the VPN's own subnet"))

        // an unrelated LAN prefix is not a conflict
        assertEquals(
            emptyList<RouteIssue>(),
            RouteRules.conflicts(listOf(RouteRow("a", "192.168.0.0/16")), "10.0.0.5", null),
        )
    }

    @Test
    fun bypassedRowsTakeNoPartInChecks() {
        val rows = listOf(
            RouteRow("a", "0.0.0.0/0"),
            RouteRow("b", "0.0.0.0/0", active = false),
        )
        // only the routed default route is flagged; the bypassed duplicate is not
        val issues = RouteRules.conflicts(rows, null, null)
        assertEquals(1, issues.size)
        assertEquals(RouteSeverity.WARNING, issues[0].severity)
    }

    // ---- mode mapping ----

    @Test
    fun modeOfMapsTheRouteFields() {
        assertEquals(RouteMode.AUTO, RouteRules.modeOf(SeConfig()))
        assertEquals(
            RouteMode.MIXED,
            RouteRules.modeOf(SeConfig(manualRoutes4 = "10.0.0.0/8")),
        )
        assertEquals(
            RouteMode.MIXED,
            RouteRules.modeOf(SeConfig(ignoreRoutes4 = "192.168.0.0/16")),
        )
        assertEquals(
            RouteMode.SPLIT,
            RouteRules.modeOf(
                SeConfig(routesAuto4 = false, routesAuto6 = false, manualRoutes4 = "10.0.0.0/8"),
            ),
        )
        assertEquals(
            RouteMode.MANUAL,
            RouteRules.modeOf(SeConfig(routesAuto4 = false, routesAuto6 = false)),
        )
        assertEquals(
            RouteMode.FULL_TUNNEL,
            RouteRules.modeOf(SeConfig(routesAuto4 = false, manualRoutes4 = "0.0.0.0/0")),
        )
        assertEquals(
            RouteMode.FULL_TUNNEL,
            RouteRules.modeOf(SeConfig(routesAuto6 = false, manualRoutes6 = "::/0")),
        )
    }

    @Test
    fun applyModeProducesItsOwnModeOnReopen() {
        val base = SeConfig(
            useIpv6 = true,
            manualRoutes4 = "10.0.0.0/8",
            manualRoutes6 = "2001:db8::/32",
            ignoreRoutes4 = "192.168.0.0/16",
        )

        val auto = RouteRules.applyMode(base, RouteMode.AUTO)
        assertEquals(RouteMode.AUTO, RouteRules.modeOf(auto))
        assertEquals("", auto.manualRoutes4)
        assertEquals("", auto.ignoreRoutes4)
        assertEquals("", auto.manualRoutes6)

        val full = RouteRules.applyMode(base, RouteMode.FULL_TUNNEL)
        assertEquals(RouteMode.FULL_TUNNEL, RouteRules.modeOf(full))
        assertEquals("0.0.0.0/0", full.manualRoutes4)
        assertEquals("", full.ignoreRoutes4)
        assertFalse(full.routesAuto4)

        // with IPv6 automatic routes off, full tunnel has to add ::/0 itself
        val full6 = RouteRules.applyMode(base.copy(routesAuto6 = false), RouteMode.FULL_TUNNEL)
        assertEquals(RouteMode.FULL_TUNNEL, RouteRules.modeOf(full6))
        assertEquals("::/0,2001:db8::/32", full6.manualRoutes6)

        val split = RouteRules.applyMode(base, RouteMode.SPLIT)
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(split))
        assertFalse(split.routesAuto4)
        assertFalse(split.routesAuto6)
        assertEquals("10.0.0.0/8", split.manualRoutes4)
        assertEquals("", split.ignoreRoutes4)

        val manual = RouteRules.applyMode(
            base.copy(manualRoutes4 = "", manualRoutes6 = ""),
            RouteMode.MANUAL,
        )
        assertEquals(RouteMode.MANUAL, RouteRules.modeOf(manual))

        val mixed = RouteRules.applyMode(base, RouteMode.MIXED)
        assertEquals(RouteMode.MIXED, RouteRules.modeOf(mixed))
        assertTrue(mixed.routesAuto4)
        assertEquals("10.0.0.0/8", mixed.manualRoutes4)
        assertEquals("192.168.0.0/16", mixed.ignoreRoutes4)
    }

    @Test
    fun manualModeWithRowsReadsBackAsSplit() {
        // MANUAL and SPLIT write the same fields; only the presence of rows tells
        // them apart, so a profile with rows always reopens as SPLIT.
        val applied = RouteRules.applyMode(
            SeConfig(manualRoutes4 = "10.0.0.0/8"),
            RouteMode.MANUAL,
        )
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(applied))
        assertEquals("10.0.0.0/8", applied.manualRoutes4)
    }

    // ---- rows <-> CFG ----

    @Test
    fun rowsRoundTripThroughTheCfgFields() {
        val cfg = SeConfig(
            manualRoutes4 = "10.1.0.0/16",
            ignoreRoutes4 = "192.168.0.0/24",
            manualRoutes6 = "2001:db8::/32",
        )
        val rows = RouteRules.rowsOf(cfg, false)
        assertEquals(2, rows.size)
        assertEquals("10.1.0.0/16", rows[0].cidr)
        assertTrue(rows[0].active)
        assertFalse(rows[0].v6)
        assertEquals("192.168.0.0/24", rows[1].cidr)
        assertFalse(rows[1].active)
        assertEquals(rows.size, rows.map { it.id }.toSet().size)

        val back = RouteRules.withRows(cfg, false, rows)
        assertEquals("10.1.0.0/16", back.manualRoutes4)
        assertEquals("192.168.0.0/24", back.ignoreRoutes4)
        // the other family is untouched
        assertEquals("2001:db8::/32", back.manualRoutes6)

        val toggled = rows.map { it.copy(active = !it.active) }
        val swapped = RouteRules.withRows(cfg, false, toggled)
        assertEquals("192.168.0.0/24", swapped.manualRoutes4)
        assertEquals("10.1.0.0/16", swapped.ignoreRoutes4)
    }

    @Test
    fun withRowsOnlyTouchesItsOwnFamily() {
        val cfg = SeConfig(manualRoutes4 = "10.0.0.0/8", manualRoutes6 = "2001:db8::/32")
        val cleared = RouteRules.withRows(cfg, false, emptyList())
        assertEquals("", cleared.manualRoutes4)
        assertEquals("2001:db8::/32", cleared.manualRoutes6)

        val rows6 = RouteRules.rowsOf(cfg, true) + RouteRow("n", "fd00::/8", v6 = true)
        val added = RouteRules.withRows(cfg, true, rows6)
        assertEquals("2001:db8::/32,fd00::/8", added.manualRoutes6)
        assertEquals("10.0.0.0/8", added.manualRoutes4)
    }

    // ---- applied markers ----

    @Test
    fun appliedNeedsAMatchingSnapshot() {
        val cfg = SeConfig(manualRoutes4 = "10.1.0.0/16", manualRoutes6 = "2001:db8::/32")
        val rows = RouteRules.rowsOf(cfg, false) + RouteRules.rowsOf(cfg, true)
        val snap = AppliedRoutes.Snapshot(
            profileId = "p1",
            addresses = listOf("10.9.0.2/24"),
            dns = emptyList(),
            routedV4 = listOf("0.0.0.0/1", "128.0.0.0/1"),
            routedV6 = listOf("2001:db8:0:0:0:0:0:0/32"),
            manualV4 = listOf("10.1.0.0/16"),
            // the engine formats IPv6 without compression, the row is compressed
            manualV6 = listOf("2001:db8:0:0:0:0:0:0/32"),
            ignoredV4 = emptyList(),
            ignoredV6 = emptyList(),
            autoV4 = true,
            autoV6 = true,
            atElapsedMs = 0L,
            reused = false,
        )

        val applied = RouteApplied.status(rows, cfg, snap)
        assertEquals(true, applied[rows[0].id]) // 10.1.0.0/16 is in manualV4
        assertEquals(true, applied[rows[1].id]) // 2001:db8::/32 matches routedV6

        // edited after the interface was built -> nothing is applied
        val changed = RouteApplied.status(rows, cfg.copy(manualRoutes4 = "10.2.0.0/16"), snap)
        assertEquals(false, changed[rows[0].id])

        // no snapshot at all -> nothing is applied
        val absent = RouteApplied.status(rows, cfg, null)
        assertEquals(false, absent[rows[0].id])
        assertEquals(false, absent[rows[1].id])
    }
}

