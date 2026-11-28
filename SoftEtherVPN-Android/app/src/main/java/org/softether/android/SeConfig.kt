package org.softether.android

// Triple list plumbing: a parsed CFG is a flat list of (path, type, value)
// thrice entries; find the first entry whose path matches, with an optional
// type-string match.
private fun tripleFind(t: List<String>, path: String, type: String?): Int {
    var i = 0
    while (i + 2 < t.size) {
        if (t[i] == path && (type == null || t[i + 1] == type)) return i
        i += 3
    }
    return -1
}

private fun tripleGet(t: List<String>, path: String, type: String?): String? {
    val i = tripleFind(t, path, type)
    return if (i >= 0) t[i + 2] else null
}

private fun tripleSet(t: MutableList<String>, path: String, type: String, value: String) {
    val i = tripleFind(t, path, null)
    if (i >= 0) {
        t[i + 2] = value
        return
    }
    t.addAll(listOf(path, type, value))
}

// removes every entry with this path (duplicate paths possible in desktop CFG)
private fun tripleRemove(t: MutableList<String>, path: String) {
    var i = 0
    while (i < t.size) {
        if (t[i] == path) {
            repeat(3) { t.removeAt(i) }
        } else {
            i += 3
        }
    }
}

// The inner MAC of the virtual NIC belongs to the profile: the hub's DHCP lease and
// the MAC-derived IPv6 link-local address stay put only while it does.
private fun normalizeMac(s: String?): String {
    val hex = (s ?: "").uppercase().filter { it.isDigit() || it in 'A'..'F' }
    return if (hex.length == 12) hex.chunked(2).joinToString(":") else ""
}

// SoftEther's own generated-MAC shape (Cedar/Virtual.c GenMacAddress): 5E plus five
// bytes, which is already unicast + locally administered.
fun newInnerMac(): String =
    "5E:" + (0 until 5).joinToString(":") { "%02X".format(kotlin.random.Random.nextInt(256)) }

// ClientAuth/AuthType forms the engine can read (Cedar.h:375-380, unchanged since v1):
// 0 anonymous, 1 hashed password, 2 plain password (obfuscated with a fixed key),
// 3 client certificate. 4/5 (secure device, OpenSSL engine) have no provider on Android.
internal const val AUTH_ANONYMOUS = 0
internal const val AUTH_HASHED = 1
internal const val AUTH_PLAIN = 2
internal const val AUTH_CERT = 3

// ClientOption/ProxyType values (Cedar.h:285-288): 0 direct, 1 HTTP, 2 SOCKS4, 3 SOCKS5.
internal const val PROXY_DIRECT = 0
internal const val PROXY_HTTP = 1
internal const val PROXY_SOCKS5 = 3

data class SeConfig(
    var host: String = "",
    var port: Int = 5555,
    var hub: String = "SERVERVPN",
    var user: String = "",
    var pass: String? = null,
    // ClientAuth/AuthType of the profile as stored in the CFG; drives the auth form the
    // next save writes (see applyAuth)
    var authType: Int = AUTH_ANONYMOUS,
    // ClientAuth/ClientCert + ClientAuth/ClientKey (PEM), used when authType == 3
    var clientCertPem: String = "",
    var clientKeyPem: String = "",
    // ClientOption/ProxyType: 0 direct, 1 HTTP, 3 SOCKS5
    var proxyType: Int = PROXY_DIRECT,
    var encrypt: Boolean = true,
    var compress: Boolean = false,
    var dhcp: Boolean = true,
    var useIpv4: Boolean = true,
    var useIpv6: Boolean = false,
    var ra6: Boolean = true,
    var staticIp: String = "",
    var staticMask: String = "255.255.255.0",
    var staticGw: String = "",
    var dns1: String = "",
    var dns2: String = "",
    var staticIpv6: String = "",
    var staticMask6: String = "64",
    var staticGw6: String = "",
    var dns6: String = "",
    var routesAuto4: Boolean = true,
    var manualRoutes4: String = "",
    var ignoreRoutes4: String = "",
    var routesAuto6: Boolean = true,
    var manualRoutes6: String = "",
    var ignoreRoutes6: String = "",
    var checkServerCert: Boolean = false,
    var proxyHost: String = "",
    var proxyPort: Int = 0,
    var triples: Array<String>? = null,
    var appMode: String = "off",
    var appList: String = "",
    var macAddress: String = "",
    var randomMacPerConnect: Boolean = false,
) {
    // SoftEther new-format ("declare root") account path prefix
    private val acc get() = "AccountDatabase/Account0"
    private val co get() = "$acc/ClientOption/"
    private val ca get() = "$acc/ClientAuth/"
    private val ao get() = "$acc/AndroidOptions/"

    // The CFG text ("declare root") is the only configuration format: compose it
    // from the parsed profile triples, or from scratch when the config was never
    // parsed from CFG.
    fun toCfg(): String {
        val nt = composeTriples()
        // one diagnostics line per auth form; the hashed/encrypted value it writes goes
        // nowhere except into the CFG itself
        AuthLog.note(tripleGet(nt, ca + "AuthType", "uint")?.toIntOrNull() ?: authType, pass != null)
        return try {
            SeNative.nativeCfgCompose(nt.toTypedArray())
        } catch (e: Exception) {
            SeNative.lastError = "CFG save failed: ${e.message}"
            ""
        }
    }

    // The triple list toCfg() hands to the native composer. Kept native-free (and with
    // injectable hasher/encryptor, invoked only for the selected auth form) so the
    // compose logic is verifiable on the JVM.
    internal fun composeTriples(
        hashPassword: (String, String) -> String = { u, p -> SeNative.nativeHashPassword(u, p) },
        encryptPassword: (String) -> String = { p -> SeNative.nativeEncryptPassword(p) },
    ): List<String> {
        val nt = (triples ?: emptyArray<String>()).toMutableList()

        fun get(path: String, type: String? = null): String? = tripleGet(nt, path, type)

        fun set(path: String, type: String, value: String) = tripleSet(nt, path, type, value)

        // keep any "/hint" suffix appended to the hostname by the desktop client
        val oldHost = get(co + "Hostname")
        val hostVal = if (oldHost != null && oldHost.contains('/')) {
            host + "/" + oldHost.substringAfterLast('/')
        } else {
            host
        }

        set(co + "Hostname", "string", hostVal)
        set(co + "Port", "uint", port.toString())
        set(co + "HubName", "string", hub)
        set(ca + "Username", "string", user)
        set(co + "UseEncrypt", "bool", encrypt.toString())
        set(co + "UseCompress", "bool", compress.toString())
        // desktop default when a profile omits it (the UI has no toggle yet)
        if (get(co + "HalfConnection") == null) set(co + "HalfConnection", "bool", "true")

        applyAuth(nt, hashPassword, encryptPassword)
        applyProxy(nt)

        fun remove(path: String) = tripleRemove(nt, path)

        // Android-only options live in their own folder, never inside the
        // native ClientOption
        set(ao + "UseIPv4", "bool", useIpv4.toString())
        set(ao + "UseIPv6", "bool", useIpv6.toString())
        set(ao + "IPv4Mode", "string", if (dhcp) "dhcp" else "static")
        set(ao + "IPv6Mode", "string", if (ra6) "ra" else "static")
        set(ao + "StaticIp", "string", staticIp)
        set(ao + "StaticMask", "string", staticMask)
        set(ao + "StaticGw", "string", staticGw)
        set(ao + "Dns1", "string", dns1)
        set(ao + "Dns2", "string", dns2)
        set(ao + "StaticIPv6", "string", staticIpv6)
        set(ao + "StaticMask6", "string", staticMask6)
        set(ao + "StaticGw6", "string", staticGw6)
        set(ao + "StaticDns6", "string", dns6)
        set(ao + "RoutesMode4", "string", if (routesAuto4) "auto" else "manual")
        set(ao + "RoutesMode6", "string", if (routesAuto6) "auto" else "manual")
        set(ao + "ManualRoutes4", "string", manualRoutes4)
        set(ao + "IgnoreRoutes4", "string", ignoreRoutes4)
        set(ao + "ManualRoutes6", "string", manualRoutes6)
        set(ao + "IgnoreRoutes6", "string", ignoreRoutes6)
        remove(ao + "RoutesMode")
        if (macAddress.isNotEmpty()) {
            set(ao + "MacAddress", "string", macAddress)
        } else {
            remove(ao + "MacAddress")
        }
        set(ao + "RandomMacPerConnect", "bool", randomMacPerConnect.toString())
        if (appMode != "off") {
            set(ao + "AppMode", "string", appMode)
            set(ao + "AppList", "string", appList)
        } else {
            remove(ao + "AppMode")
            remove(ao + "AppList")
        }

        // Native account-root key (server certificate verification)
        set("$acc/CheckServerCert", "bool", checkServerCert.toString())

        return nt
    }

    // ClientAuth: exactly the keys CiLoadClientAuth/CiWriteClientAuth use
    // (Client.c:9222-9294 and 9797-9854): AuthType, Username, HashedPassword,
    // EncryptedPassword, ClientCert, ClientKey.
    internal fun applyAuth(
        t: MutableList<String>,
        hashPassword: (String, String) -> String,
        encryptPassword: (String) -> String,
    ) {
        val at = tripleGet(t, ca + "AuthType", "uint")?.toIntOrNull() ?: authType
        // unparsable PEM is the same as no certificate: never write half a cert pair
        val certVal = clientCertPem.takeIf { it.isNotEmpty() }?.let { PemCodec.cfgValue(it) }
        val keyVal = clientKeyPem.takeIf { it.isNotEmpty() }?.let { PemCodec.cfgKeyValue(it) }

        if (authType == AUTH_CERT && certVal != null && keyVal != null) {
            tripleSet(t, ca + "AuthType", "uint", AUTH_CERT.toString())
            tripleSet(t, ca + "ClientCert", "byte", certVal)
            tripleSet(t, ca + "ClientKey", "byte", keyVal)
            // a certificate replaces password authentication: no stale password secret
            // may stay behind in a profile that authenticates with a key
            tripleRemove(t, ca + "HashedPassword")
            tripleRemove(t, ca + "EncryptedPassword")
            return
        }

        // not a certificate profile: a dangling ClientCert/ClientKey pair would make the
        // engine try certificate authentication with material this profile no longer has
        tripleRemove(t, ca + "ClientCert")
        tripleRemove(t, ca + "ClientKey")

        val p = pass
        when {
            // nothing typed: keep the auth form the profile already carries — unless that
            // form was a certificate we just dropped, which leaves no credential at all
            p == null -> if (at == AUTH_CERT) {
                tripleSet(t, ca + "AuthType", "uint", AUTH_ANONYMOUS.toString())
                tripleSet(t, ca + "HashedPassword", "byte", "0")
                tripleSet(t, ca + "EncryptedPassword", "byte", "0")
            }
            // empty password = anonymous login
            p.isEmpty() -> {
                tripleSet(t, ca + "AuthType", "uint", AUTH_ANONYMOUS.toString())
                tripleSet(t, ca + "HashedPassword", "byte", "0")
                tripleSet(t, ca + "EncryptedPassword", "byte", "0")
            }
            authType == AUTH_PLAIN || at == AUTH_PLAIN -> {
                tripleSet(t, ca + "AuthType", "uint", AUTH_PLAIN.toString())
                tripleSet(t, ca + "EncryptedPassword", "byte", encryptPassword(p))
            }
            else -> {
                tripleSet(t, ca + "AuthType", "uint", AUTH_HASHED.toString())
                tripleSet(t, ca + "HashedPassword", "byte", hashPassword(user, p))
            }
        }
    }

    // ClientOption/ProxyType: the profile's own type is preserved (Client.c:9880 writes it
    // back verbatim). Only a host with no type at all keeps the historical SOCKS5 default,
    // so profiles saved by earlier builds still work.
    internal fun applyProxy(t: MutableList<String>) {
        val pt = when {
            proxyType != PROXY_DIRECT -> proxyType
            proxyHost.isNotEmpty() -> PROXY_SOCKS5
            else -> PROXY_DIRECT
        }
        tripleSet(t, co + "ProxyType", "uint", pt.toString())
        tripleSet(t, co + "ProxyName", "string", proxyHost)
        tripleSet(t, co + "ProxyPort", "uint", proxyPort.toString())
    }

    companion object {
        // Any profile text is SoftEther account CFG; anything that does not
        // parse as such is invalid input (defaults, with the error surfaced).
        fun fromCfg(text: String): SeConfig {
            if (text.isBlank()) {
                return SeConfig()
            }

            val t = try {
                SeNative.nativeCfgParse(text)
            } catch (e: Exception) {
                SeNative.lastError = "CFG parse failed: ${e.message}"
                null
            }

            return if (t != null && t.size % 3 == 0 && t.isNotEmpty()) {
                fromTriples(t)
            } else {
                SeNative.lastError = "Not a SoftEther account CFG."
                SeConfig()
            }
        }

        // Triples are what nativeCfgParse produces; the decryptor is injectable so the
        // mapping stays verifiable off-device (nativeDecryptPassword needs the native lib).
        internal fun fromTriples(
            t: Array<String>,
            decryptPassword: ((String) -> String)? = null,
        ): SeConfig {
            val c = SeConfig(triples = t)

            fun get(path: String, type: String? = null): String? =
                tripleGet(t.asList(), path, type)

            val co = "AccountDatabase/Account0/ClientOption/"
            val ca = "AccountDatabase/Account0/ClientAuth/"
            val ao = "AccountDatabase/Account0/AndroidOptions/"
            val acc = "AccountDatabase/Account0/"

            c.host = get(co + "Hostname")?.substringBefore('/') ?: ""
            c.port = get(co + "Port", "uint")?.toIntOrNull() ?: 5555
            c.hub = get(co + "HubName")?.takeIf { it.isNotEmpty() } ?: "SERVERVPN"
            c.user = get(ca + "Username") ?: ""
            c.encrypt = get(co + "UseEncrypt", "bool")?.toBooleanStrictOrNull() ?: true
            c.compress = get(co + "UseCompress", "bool")?.toBooleanStrictOrNull() ?: false

            val at = get(ca + "AuthType", "uint")?.toIntOrNull() ?: AUTH_ANONYMOUS
            c.authType = at
            c.pass = when (at) {
                AUTH_HASHED -> null // hashed password stays as stored
                AUTH_PLAIN -> get(ca + "EncryptedPassword", "byte")?.let {
                    try {
                        (decryptPassword ?: { v -> SeNative.nativeDecryptPassword(v) })(it)
                    } catch (e: Exception) {
                        ""
                    }
                }
                else -> ""
            }
            c.clientCertPem = get(ca + "ClientCert", "byte")
                ?.let { PemCodec.pemFromCfg(it, "CERTIFICATE") } ?: ""
            c.clientKeyPem = get(ca + "ClientKey", "byte")
                ?.let { PemCodec.pemFromCfg(it, "PRIVATE KEY") } ?: ""

            c.dhcp = get(ao + "IPv4Mode") != "static"
            c.useIpv4 = get(ao + "UseIPv4", "bool")?.toBooleanStrictOrNull() ?: true
            c.useIpv6 = get(ao + "UseIPv6", "bool")?.toBooleanStrictOrNull() ?: false
            c.ra6 = (get(ao + "IPv6Mode") ?: "ra") != "static"
            c.staticIp = get(ao + "StaticIp") ?: ""
            c.staticMask = get(ao + "StaticMask")?.takeIf { it.isNotEmpty() } ?: "255.255.255.0"
            c.staticGw = get(ao + "StaticGw") ?: ""
            c.dns1 = get(ao + "Dns1") ?: ""
            c.dns2 = get(ao + "Dns2") ?: ""
            c.staticIpv6 = get(ao + "StaticIPv6") ?: ""
            c.staticMask6 = get(ao + "StaticMask6")?.takeIf { it.isNotEmpty() } ?: "64"
            c.staticGw6 = get(ao + "StaticGw6") ?: ""
            c.dns6 = get(ao + "StaticDns6") ?: ""
            val rmLegacy = get(ao + "RoutesMode")
            c.routesAuto4 = (get(ao + "RoutesMode4") ?: rmLegacy ?: "auto") != "manual"
            c.routesAuto6 = (get(ao + "RoutesMode6") ?: rmLegacy ?: "auto") != "manual"
            c.manualRoutes4 = get(ao + "ManualRoutes4") ?: ""
            c.ignoreRoutes4 = get(ao + "IgnoreRoutes4") ?: ""
            c.manualRoutes6 = get(ao + "ManualRoutes6") ?: ""
            c.ignoreRoutes6 = get(ao + "IgnoreRoutes6") ?: ""
            c.appMode = get(ao + "AppMode")?.takeIf { it == "allow" || it == "block" } ?: "off"
            c.appList = get(ao + "AppList") ?: ""
            c.macAddress = normalizeMac(get(ao + "MacAddress"))
            c.randomMacPerConnect =
                get(ao + "RandomMacPerConnect", "bool")?.toBooleanStrictOrNull() ?: false
            c.checkServerCert = get(acc + "CheckServerCert", "bool")?.toBooleanStrictOrNull() ?: false

            val pt = get(co + "ProxyType", "uint")?.toIntOrNull() ?: PROXY_DIRECT
            c.proxyType = pt
            c.proxyHost = if (pt != PROXY_DIRECT) get(co + "ProxyName") ?: "" else ""
            c.proxyPort = get(co + "ProxyPort", "uint")?.toIntOrNull() ?: 0

            return c
        }
    }
}

// One diagnostics line per auth form change, never the secret: the hashed/encrypted
// password (or key material) must not reach LogRing, logcat or an exported log.
private object AuthLog {
    private var last = -1

    fun note(authType: Int, hasPassword: Boolean) {
        val key = authType * 2 + if (hasPassword) 1 else 0
        if (key == last) return
        last = key
        val name = when (authType) {
            AUTH_ANONYMOUS -> "anonymous"
            AUTH_HASHED -> "hashed password"
            AUTH_PLAIN -> "obfuscated password"
            AUTH_CERT -> "client certificate"
            else -> "type $authType (unsupported on Android)"
        }
        LogRing.i("profile", "auth type: $name")
    }
}
