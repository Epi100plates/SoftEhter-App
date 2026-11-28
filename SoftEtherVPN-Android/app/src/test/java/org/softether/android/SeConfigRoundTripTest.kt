package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// An account CFG is edited as a flat list of (path, type, value) triples: the
// native parser flattens the tree, the model touches only the paths it owns, and
// the composer rebuilds the file. `nativeCfgParse`/`nativeCfgCompose` need the
// JNI library, so these tests drive the same `composeTriples`/`fromTriples` pair
// the load and save paths use, on the triples such a file flattens to.
class SeConfigRoundTripTest {

    private val acc = "AccountDatabase/Account0/"
    private val co = acc + "ClientOption/"
    private val ca = acc + "ClientAuth/"
    private val ao = acc + "AndroidOptions/"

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

    private fun type(t: List<String>, path: String): String? {
        var i = 0
        while (i + 2 < t.size) {
            if (t[i] == path) return t[i + 1]
            i += 3
        }
        return null
    }

    private fun compose(
        cfg: SeConfig,
        hash: (String, String) -> String = { _, _ -> throw AssertionError("no hash expected") },
        encrypt: (String) -> String = { _ -> throw AssertionError("no encrypt expected") },
    ): List<String> = cfg.composeTriples(hash, encrypt)

    // Paths the model owns; everything else has to come back untouched, in order.
    private val owned = setOf(
        co + "Hostname", co + "Port", co + "HubName", co + "UseEncrypt", co + "UseCompress",
        co + "HalfConnection", co + "ProxyType", co + "ProxyName", co + "ProxyPort",
        ca + "Username", ca + "AuthType", ca + "HashedPassword", ca + "EncryptedPassword",
        ca + "ClientCert", ca + "ClientKey",
        acc + "CheckServerCert",
        ao + "RoutesMode",
    )

    private fun isOwned(path: String): Boolean = path in owned || path.startsWith(ao)

    private fun triplesOf(t: List<String>): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>(t.size / 3)
        var i = 0
        while (i + 2 < t.size) {
            out.add(Triple(t[i], t[i + 1], t[i + 2]))
            i += 3
        }
        return out
    }

    private fun unowned(t: List<String>) = triplesOf(t).filter { !isOwned(it.first) }

    // A profile as `vpnclient` exports it: the account root, the connection
    // options the app never edits, the auth section and the Android-only folder.
    private fun accountCfg(): Array<String> = triples(
        Triple(co + "Hostname", "string", "vpn.example.com/tcp"),
        Triple(co + "Port", "uint", "443"),
        Triple(co + "HubName", "string", "VPN"),
        Triple(co + "UseEncrypt", "bool", "true"),
        Triple(co + "UseCompress", "bool", "false"),
        Triple(co + "HalfConnection", "bool", "false"),
        Triple(co + "MaxConnection", "uint", "3"),
        Triple(co + "DeviceName", "string", "android-phone"),
        Triple(co + "CustomHttpHeader", "string", "X-Profile: lab"),
        Triple(co + "ProxyType", "uint", "0"),
        Triple(co + "ProxyName", "string", ""),
        Triple(co + "ProxyPort", "uint", "0"),
        Triple(ca + "AuthType", "uint", "1"),
        Triple(ca + "Username", "string", "alice"),
        Triple(ca + "HashedPassword", "byte", "U1RPUkVELUhBU0g="),
        Triple(acc + "ServerCert", "byte", "Q0VSVERBVEE="),
        Triple(acc + "CaList", "string", "hub-ca"),
        Triple(acc + "CheckServerCert", "bool", "true"),
        Triple(ao + "UseIPv4", "bool", "true"),
        Triple(ao + "UseIPv6", "bool", "true"),
        Triple(ao + "Dns1", "string", "1.1.1.1"),
        Triple(ao + "StaticDns6", "string", "2606:4700:4700::1111"),
        Triple(ao + "RoutesMode", "string", "manual"),
        Triple(ao + "ManualRoutes4", "string", "10.0.0.0/8"),
        Triple(ao + "ManualRoutes6", "string", "2001:db8::/32"),
        Triple(ao + "AppMode", "string", "allow"),
        Triple(ao + "AppList", "string", "com.example.one"),
    )

    // ---- unknown keys ---------------------------------------------------------

    @Test
    fun unknownKeysAndUnrelatedSectionsSurviveAnEdit() {
        val input = accountCfg()
        val cfg = SeConfig.fromTriples(input)
        val out = compose(cfg)

        // every key the model does not own is still there, with its type and value,
        // in its original order
        assertEquals(unowned(input.toList()), unowned(out))

        assertEquals("3", value(out, co + "MaxConnection"))
        assertEquals("uint", type(out, co + "MaxConnection"))
        assertEquals("android-phone", value(out, co + "DeviceName"))
        assertEquals("X-Profile: lab", value(out, co + "CustomHttpHeader"))
        assertEquals("Q0VSVERBVEE=", value(out, acc + "ServerCert"))
        assertEquals("hub-ca", value(out, acc + "CaList"))

        // and so does the credential the model only passes through
        assertEquals("1", value(out, ca + "AuthType"))
        assertEquals("U1RPUkVELUhBU0g=", value(out, ca + "HashedPassword"))
        assertEquals("alice", value(out, ca + "Username"))
    }

    @Test
    fun editingAProfileLeavesTheForeignKeysAlone() {
        val input = accountCfg()
        val cfg = SeConfig.fromTriples(input)

        val edited = cfg.copy(
            host = "vpn2.example.com",
            port = 8443,
            user = "bob",
            pass = "newpass",
            dns1 = "9.9.9.9",
            appMode = "off",
            macAddress = "",
        )
        val out = compose(edited, hash = { u, p -> "H[$u|$p]" })

        assertEquals(unowned(input.toList()), unowned(out))

        assertEquals("vpn2.example.com/tcp", value(out, co + "Hostname"))
        assertEquals("8443", value(out, co + "Port"))
        assertEquals("bob", value(out, ca + "Username"))
        assertEquals("1", value(out, ca + "AuthType"))
        assertEquals("H[bob|newpass]", value(out, ca + "HashedPassword"))
        assertEquals("9.9.9.9", value(out, ao + "Dns1"))
        assertNull("per-app keys are removed when the mode is off", value(out, ao + "AppMode"))
        assertNull(value(out, ao + "AppList"))
        assertNull("an empty MAC is not written", value(out, ao + "MacAddress"))
        assertNull("the legacy routes key never comes back", value(out, ao + "RoutesMode"))
    }

    @Test
    fun composingDoesNotMutateTheTriplesItWasGiven() {
        val input = accountCfg()
        val before = input.toList()
        val cfg = SeConfig.fromTriples(input)
        compose(cfg.copy(host = "other.example.com"))
        assertEquals("the parsed triples are the profile's saved state", before, input.toList())
        assertEquals(before, cfg.triples!!.toList())
    }

    @Test
    fun halfConnectionDefaultIsWrittenOnlyWhenTheProfileHasNone() {
        val fresh = compose(SeConfig(host = "vpn.example.com"))
        assertEquals("true", value(fresh, co + "HalfConnection"))

        val parsed = SeConfig.fromTriples(
            triples(Triple(co + "Hostname", "string", "vpn.example.com"), Triple(co + "HalfConnection", "bool", "false")),
        )
        assertEquals("false", value(compose(parsed), co + "HalfConnection"))
    }

    // ---- field mapping -------------------------------------------------------

    private fun fullProfile() = SeConfig(
        host = "vpn.example.com",
        port = 443,
        hub = "MYHUB",
        user = "alice",
        pass = "",
        authType = AUTH_ANONYMOUS,
        proxyType = PROXY_HTTP,
        proxyHost = "proxy.example.com",
        proxyPort = 3128,
        encrypt = false,
        compress = true,
        dhcp = false,
        useIpv4 = true,
        useIpv6 = true,
        ra6 = false,
        staticIp = "10.9.0.2",
        staticMask = "255.255.255.0",
        staticGw = "10.9.0.1",
        dns1 = "1.1.1.1",
        dns2 = "9.9.9.9",
        staticIpv6 = "2001:db8::2",
        staticMask6 = "64",
        staticGw6 = "2001:db8::1",
        dns6 = "2001:db8::53",
        routesAuto4 = false,
        manualRoutes4 = "10.1.0.0/16",
        ignoreRoutes4 = "192.168.0.0/24",
        routesAuto6 = true,
        manualRoutes6 = "2001:db8:100::/48",
        ignoreRoutes6 = "fd00::/8",
        checkServerCert = true,
        appMode = "block",
        appList = "com.example.one,com.example.two",
        macAddress = "AA:BB:CC:DD:EE:01",
        randomMacPerConnect = true,
    )

    @Test
    fun everyModelledFieldSurvivesAParseSaveParseCycle() {
        val cfg = fullProfile()
        val reopened = SeConfig.fromTriples(compose(cfg).toTypedArray())

        // triples is the raw source text, which the save replaced with its own copy
        assertEquals(cfg.copy(triples = null), reopened.copy(triples = null))
        assertEquals(RouteMode.SPLIT, RouteRules.modeOf(reopened))
        assertEquals(listOf("10.1.0.0/16"), RouteRules.rowsOf(reopened, false).filter { it.active }.map { it.cidr })
        assertEquals(
            listOf("192.168.0.0/24"),
            RouteRules.rowsOf(reopened, false).filter { !it.active }.map { it.cidr },
        )
    }

    @Test
    fun androidOptionsAndProxyKeysMatchTheDocumentedContract() {
        val out = compose(fullProfile())

        val expected = listOf(
            ao + "UseIPv4" to "true",
            ao + "UseIPv6" to "true",
            ao + "IPv4Mode" to "static",
            ao + "IPv6Mode" to "static",
            ao + "StaticIp" to "10.9.0.2",
            ao + "StaticMask" to "255.255.255.0",
            ao + "StaticGw" to "10.9.0.1",
            ao + "Dns1" to "1.1.1.1",
            ao + "Dns2" to "9.9.9.9",
            ao + "StaticIPv6" to "2001:db8::2",
            ao + "StaticMask6" to "64",
            ao + "StaticGw6" to "2001:db8::1",
            ao + "StaticDns6" to "2001:db8::53",
            ao + "RoutesMode4" to "manual",
            ao + "ManualRoutes4" to "10.1.0.0/16",
            ao + "IgnoreRoutes4" to "192.168.0.0/24",
            ao + "RoutesMode6" to "auto",
            ao + "ManualRoutes6" to "2001:db8:100::/48",
            ao + "IgnoreRoutes6" to "fd00::/8",
            ao + "MacAddress" to "AA:BB:CC:DD:EE:01",
            ao + "RandomMacPerConnect" to "true",
            ao + "AppMode" to "block",
            ao + "AppList" to "com.example.one,com.example.two",
            co + "ProxyType" to "1",
            co + "ProxyName" to "proxy.example.com",
            co + "ProxyPort" to "3128",
        )
        for ((path, v) in expected) assertEquals(path, v, value(out, path))
        assertEquals("string", type(out, ao + "ManualRoutes4"))
        assertEquals("uint", type(out, co + "ProxyPort"))
        assertNull(value(out, ao + "RoutesMode"))
    }

    @Test
    fun anEmptyMaskInTheCfgFallsBackToTheDefaultNotToAZeroPrefix() {
        val input = triples(
            Triple(ao + "IPv4Mode", "string", "static"),
            Triple(ao + "StaticMask", "string", ""),
            Triple(ao + "StaticMask6", "string", ""),
        )
        val cfg = SeConfig.fromTriples(input)
        assertEquals("255.255.255.0", cfg.staticMask)
        assertEquals("64", cfg.staticMask6)

        val out = compose(cfg)
        assertEquals("255.255.255.0", value(out, ao + "StaticMask"))
        assertEquals("64", value(out, ao + "StaticMask6"))
    }

    @Test
    fun unsupportedAuthFormsAreRewrittenAsAnonymousOnSave() {
        // AuthType 4/5 (secure device, OpenSSL engine) have no provider on Android;
        // saving one must leave a usable form instead of credentials the engine cannot
        // satisfy.
        val cfg = SeConfig.fromTriples(triples(Triple(ca + "AuthType", "uint", "4")))
        assertEquals(4, cfg.authType)

        val out = compose(cfg)
        assertEquals("0", value(out, ca + "AuthType"))
        assertEquals("0", value(out, ca + "HashedPassword"))
        assertEquals("0", value(out, ca + "EncryptedPassword"))
        assertNull(value(out, ca + "ClientCert"))
    }

    @Test
    fun aProxyTypeTheModelHasNoConstantForIsKeptVerbatim() {
        // SOCKS4 (2) comes from a desktop profile; the app never offers it but the
        // client does understand it, so it must not be rewritten to direct
        val cfg = SeConfig.fromTriples(
            triples(
                Triple(co + "ProxyType", "uint", "2"),
                Triple(co + "ProxyName", "string", "proxy.example.com"),
                Triple(co + "ProxyPort", "uint", "1080"),
            ),
        )
        assertEquals(2, cfg.proxyType)
        assertEquals("proxy.example.com", cfg.proxyHost)

        val out = compose(cfg)
        assertEquals("2", value(out, co + "ProxyType"))
        assertEquals("proxy.example.com", value(out, co + "ProxyName"))
        assertEquals("1080", value(out, co + "ProxyPort"))
    }

    @Test
    fun anUnknownPerAppModeIsTreatedAsOffAndItsKeysAreDropped() {
        val input = triples(
            Triple(ao + "AppMode", "string", "alloww"),
            Triple(ao + "AppList", "string", "com.example.one"),
        )
        val cfg = SeConfig.fromTriples(input)
        assertEquals("off", cfg.appMode)

        val out = compose(cfg)
        assertNull(value(out, ao + "AppMode"))
        assertNull(value(out, ao + "AppList"))
    }
}
