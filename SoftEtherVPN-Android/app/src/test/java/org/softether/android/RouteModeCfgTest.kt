package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// A routing mode is not stored as a mode: it is the combination of the route
// fields (RoutesMode4/6, ManualRoutes4/6, IgnoreRoutes4/6) the screen writes into
// the profile. These tests go through the CFG triples the native composer gets,
// so they cover the keys the engine and the next launch actually read.
class RouteModeCfgTest {

    private val ao = "AccountDatabase/Account0/AndroidOptions/"

    private fun triples(vararg items: Triple<String, String, String>): Array<String> =
        items.flatMap { listOf(it.first, it.second, it.third) }.toTypedArray()

    private fun value(t: List<String>, path: String): String? {
        var i = 0
        while (i + 2 < t.size) {
            if (t[i] == path) return t[i + 2]
            i += 3
        }
        return null
    }

    // The route fields are never a password form, so neither injected secret
    // function may be reached here.
    private fun compose(cfg: SeConfig): List<String> = cfg.composeTriples(
        { _, _ -> throw AssertionError("a route edit must not hash a password") },
        { _ -> throw AssertionError("a route edit must not encrypt a password") },
    )

    private fun routeSet(cfg: SeConfig, v6: Boolean = false): List<String> =
        RouteRules.rowsOf(cfg, v6).map { it.cidr }

    // ---- automatic ------------------------------------------------------------

    @Test
    fun automaticModeClearsEveryRouteFieldAndWritesBothAutoKeys() {
        val base = SeConfig(
            routesAuto4 = false,
            routesAuto6 = false,
            manualRoutes4 = "10.0.0.0/8",
            ignoreRoutes4 = "192.168.0.0/16",
            manualRoutes6 = "2001:db8::/32",
            ignoreRoutes6 = "fd00::/8",
        )

        val auto = RouteRules.applyMode(base, RouteMode.AUTO)
        assertEquals(RouteMode.AUTO, RouteRules.modeOf(auto))
        assertEquals(emptyList<String>(), routeSet(auto))
        assertEquals(emptyList<String>(), routeSet(auto, v6 = true))

        val written = compose(auto)
        assertEquals("auto", value(written, ao + "RoutesMode4"))
        assertEquals("auto", value(written, ao + "RoutesMode6"))
        assertEquals("", value(written, ao + "ManualRoutes4"))
        assertEquals("", value(written, ao + "IgnoreRoutes4"))
        assertEquals("", value(written, ao + "ManualRoutes6"))
        assertEquals("", value(written, ao + "IgnoreRoutes6"))

        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.AUTO, RouteRules.modeOf(reopened))
        assertEquals(emptyList<String>(), routeSet(reopened))
    }

    // ---- full tunnel ----------------------------------------------------------

    @Test
    fun fullTunnelWritesTheExplicitDefaultRouteItReopensWith() {
        val base = SeConfig(
            routesAuto4 = false,
            manualRoutes4 = "10.0.0.0/8",
            ignoreRoutes4 = "192.168.0.0/16",
        )

        val full = RouteRules.applyMode(base, RouteMode.FULL_TUNNEL)
        assertEquals(RouteMode.FULL_TUNNEL, RouteRules.modeOf(full))
        assertEquals("0.0.0.0/0", full.manualRoutes4)
        assertEquals("", full.ignoreRoutes4)
        // IPv6 automatic routes stay on, so the RA default route is still installed
        assertTrue(full.routesAuto6)
        assertEquals("", full.manualRoutes6)

        val written = compose(full)
        assertEquals("manual", value(written, ao + "RoutesMode4"))
        assertEquals("auto", value(written, ao + "RoutesMode6"))
        assertEquals("0.0.0.0/0", value(written, ao + "ManualRoutes4"))

        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.FULL_TUNNEL, RouteRules.modeOf(reopened))
        assertEquals(listOf("0.0.0.0/0"), routeSet(reopened))
    }

    @Test
    fun fullTunnelAddsTheIpv6DefaultRouteWhenRaRoutesAreOff() {
        val base = SeConfig(
            useIpv6 = true,
            routesAuto4 = false,
            routesAuto6 = false,
            manualRoutes6 = "2001:db8:100::/48",
        )

        val full = RouteRules.applyMode(base, RouteMode.FULL_TUNNEL)
        assertEquals(RouteMode.FULL_TUNNEL, RouteRules.modeOf(full))
        assertEquals("::/0,2001:db8:100::/48", full.manualRoutes6)

        val written = compose(full)
        assertEquals("manual", value(written, ao + "RoutesMode6"))
        assertEquals("::/0,2001:db8:100::/48", value(written, ao + "ManualRoutes6"))

        // the CFG text is the user's list; the rows are the normalised view of it
        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.FULL_TUNNEL, RouteRules.modeOf(reopened))
        assertEquals("::/0,2001:db8:100::/48", reopened.manualRoutes6)
        assertEquals(listOf("::/0", "2001:db8:100::/48"), routeSet(reopened, v6 = true))
    }

    @Test
    fun fullTunnelIsIdempotent() {
        val once = RouteRules.applyMode(
            SeConfig(routesAuto4 = false, manualRoutes4 = "10.0.0.0/8"),
            RouteMode.FULL_TUNNEL,
        )
        val twice = RouteRules.applyMode(once, RouteMode.FULL_TUNNEL)
        assertEquals(once, twice)
        assertEquals("0.0.0.0/0", twice.manualRoutes4)
    }

    // ---- split / manual -------------------------------------------------------

    @Test
    fun splitTunnelKeepsTheRowsAndWritesManualKeys() {
        val base = SeConfig(
            routesAuto4 = false,
            routesAuto6 = false,
            manualRoutes4 = "10.0.0.0/8",
            ignoreRoutes4 = "192.168.0.0/16",
            manualRoutes6 = "2001:db8::/32",
        )

        val split = RouteRules.applyMode(base, RouteMode.SPLIT)
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(split))
        assertEquals("", split.ignoreRoutes4)
        assertFalse(split.routesAuto4)
        assertFalse(split.routesAuto6)

        val written = compose(split)
        assertEquals("manual", value(written, ao + "RoutesMode4"))
        assertEquals("manual", value(written, ao + "RoutesMode6"))
        assertEquals("10.0.0.0/8", value(written, ao + "ManualRoutes4"))
        assertEquals("", value(written, ao + "IgnoreRoutes4"))

        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(reopened))
        assertEquals(listOf("10.0.0.0/8"), routeSet(reopened))
        assertEquals(listOf("2001:db8::/32"), routeSet(reopened, v6 = true))
    }

    @Test
    fun manualModeWithNothingListedStaysManualAfterAReload() {
        val manual = RouteRules.applyMode(
            SeConfig(routesAuto4 = false, routesAuto6 = false),
            RouteMode.MANUAL,
        )
        assertEquals(RouteMode.MANUAL, RouteRules.modeOf(manual))

        val written = compose(manual)
        assertEquals("manual", value(written, ao + "RoutesMode4"))
        assertEquals("manual", value(written, ao + "RoutesMode6"))
        assertEquals("", value(written, ao + "ManualRoutes4"))

        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.MANUAL, RouteRules.modeOf(reopened))
        assertEquals(emptyList<String>(), routeSet(reopened))
    }

    // ---- mixed ----------------------------------------------------------------

    @Test
    fun mixedModeKeepsAutomaticRoutesOnAndAddsTheUserRows() {
        val base = SeConfig(
            routesAuto4 = false,
            routesAuto6 = false,
            manualRoutes4 = "10.0.0.0/8",
            ignoreRoutes4 = "192.168.0.0/16",
        )

        val mixed = RouteRules.applyMode(base, RouteMode.MIXED)
        assertEquals(RouteMode.MIXED, RouteRules.modeOf(mixed))
        assertTrue(mixed.routesAuto4)
        assertTrue(mixed.routesAuto6)

        val written = compose(mixed)
        assertEquals("auto", value(written, ao + "RoutesMode4"))
        assertEquals("auto", value(written, ao + "RoutesMode6"))
        assertEquals("10.0.0.0/8", value(written, ao + "ManualRoutes4"))
        assertEquals("192.168.0.0/16", value(written, ao + "IgnoreRoutes4"))

        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.MIXED, RouteRules.modeOf(reopened))
        // rowsOf() lists the routed rows first, then the bypassed ones
        assertEquals(listOf("10.0.0.0/8", "192.168.0.0/16"), routeSet(reopened))
    }

    // ---- migration and raw text ----------------------------------------------

    @Test
    fun theLegacySingleRoutesModeKeyIsMigratedOnSave() {
        val input = triples(
            Triple(ao + "RoutesMode", "string", "manual"),
            Triple(ao + "ManualRoutes4", "string", "10.0.0.0/8"),
            Triple(ao + "ManualRoutes6", "string", "2001:db8::/32"),
        )

        val parsed = SeConfig.fromTriples(input)
        assertEquals("the legacy key drives both families", false, parsed.routesAuto4)
        assertEquals(false, parsed.routesAuto6)
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(parsed))

        val written = compose(parsed)
        assertNull("the legacy key is dropped once it has been split", value(written, ao + "RoutesMode"))
        assertEquals("manual", value(written, ao + "RoutesMode4"))
        assertEquals("manual", value(written, ao + "RoutesMode6"))

        // saving a second time keeps the migrated fields and never revives the key
        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(reopened))
        val writtenAgain = compose(reopened)
        assertNull(value(writtenAgain, ao + "RoutesMode"))
        assertEquals("manual", value(writtenAgain, ao + "RoutesMode4"))
        assertEquals("manual", value(writtenAgain, ao + "RoutesMode6"))
    }

    @Test
    fun theCfgKeepsTheTypedTextWhileTheRowsAreNormalised() {
        val cfg = SeConfig(
            routesAuto4 = false,
            routesAuto6 = false,
            manualRoutes4 = " 10.0.0.5/8 ,192.168.1.1/24 ",
        )

        val written = compose(cfg)
        assertEquals(" 10.0.0.5/8 ,192.168.1.1/24 ", value(written, ao + "ManualRoutes4"))

        val reopened = SeConfig.fromTriples(written.toTypedArray())
        assertEquals(" 10.0.0.5/8 ,192.168.1.1/24 ", reopened.manualRoutes4)
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(reopened))
        assertEquals(listOf("10.0.0.0/8", "192.168.1.0/24"), routeSet(reopened))
    }
}
