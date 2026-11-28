package org.softether.android

import java.security.KeyPairGenerator
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CFG mapping of the profile model, verified on the JVM.
 *
 * `toCfg()` ends in `SeNative.nativeCfgCompose`, and the native library does not exist in a
 * unit test, so the tests drive `composeTriples()` / `fromTriples()` — the same functions
 * `toCfg()` and `fromCfg()` use — with the hasher/encryptor/decryptor injected. Paths and
 * types are the ones the engine reads: ClientAuth (Client.c:9222-9294) and ClientOption
 * (Client.c:9877-9882).
 */
class SeConfigAuthTest {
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

    private fun hashNever() : (String, String) -> String =
        { _, _ -> throw AssertionError("the password hasher must not run for this form") }

    private fun encryptNever(): (String) -> String =
        { _ -> throw AssertionError("the password encryptor must not run for this form") }

    // ---- authentication form ---------------------------------------------------------

    @Test
    fun anonymousProfileWritesAnonymousAuth() {
        val c = SeConfig(pass = "", authType = AUTH_ANONYMOUS)

        val t = c.composeTriples(hashNever(), encryptNever())

        assertEquals("0", value(t, ca + "AuthType"))
        assertEquals("0", value(t, ca + "HashedPassword"))
        assertEquals("0", value(t, ca + "EncryptedPassword"))
        assertNull(value(t, ca + "ClientCert"))
    }

    @Test
    fun hashedProfileHashesPasswordAndNeverEncrypts() {
        val c = SeConfig(user = "alice", pass = "pa55", authType = AUTH_ANONYMOUS)

        val t = c.composeTriples({ u, p -> "HASHED[$u|$p]" }, encryptNever())

        assertEquals("1", value(t, ca + "AuthType"))
        assertEquals("HASHED[alice|pa55]", value(t, ca + "HashedPassword"))
        assertEquals("byte", type(t, ca + "HashedPassword"))
        assertNull(value(t, ca + "EncryptedPassword"))
    }

    @Test
    fun plainPasswordProfileStoresEncryptedValue() {
        val c = SeConfig(user = "alice", pass = "pa55", authType = AUTH_PLAIN)

        val t = c.composeTriples(hashNever(), { p -> "ENC[$p]" })

        assertEquals("2", value(t, ca + "AuthType"))
        assertEquals("ENC[pa55]", value(t, ca + "EncryptedPassword"))
        assertNull(value(t, ca + "HashedPassword"))
    }

    @Test
    fun certificateProfileWritesCertAndKeyInsteadOfAPassword() {
        val keyPem = keyPem()
        val c = SeConfig(authType = AUTH_CERT, clientCertPem = certPem(), clientKeyPem = keyPem)

        val t = c.composeTriples(hashNever(), encryptNever())

        assertEquals("3", value(t, ca + "AuthType"))
        assertEquals("byte", type(t, ca + "ClientCert"))
        assertEquals(certBase64(), value(t, ca + "ClientCert"))
        assertEquals("byte", type(t, ca + "ClientKey"))
        assertEquals(PemCodec.cfgKeyValue(keyPem), value(t, ca + "ClientKey"))
        assertNull(value(t, ca + "HashedPassword"))
        assertNull(value(t, ca + "EncryptedPassword"))
    }

    @Test
    fun hashedProfileKeepsStoredHashWhenNoPasswordIsTyped() {
        val input = triples(
            Triple(ca + "AuthType", "uint", "1"),
            Triple(ca + "Username", "string", "alice"),
            Triple(ca + "HashedPassword", "byte", "U1RPUkVELUhBU0g="),
        )

        val out = SeConfig.fromTriples(input).composeTriples(hashNever(), encryptNever())

        assertEquals("1", value(out, ca + "AuthType"))
        assertEquals("U1RPUkVELUhBU0g=", value(out, ca + "HashedPassword"))
    }

    @Test
    fun encryptedProfileRoundTripsThroughDecryptAndEncrypt() {
        val input = triples(
            Triple(ca + "AuthType", "uint", "2"),
            Triple(ca + "EncryptedPassword", "byte", "T0xELUVOQw=="),
        )

        val c = SeConfig.fromTriples(input, decryptPassword = { "pa55" })
        assertEquals("pa55", c.pass)
        assertEquals(AUTH_PLAIN, c.authType)

        val out = c.composeTriples(hashNever(), { p -> "ENC[$p]" })
        assertEquals("2", value(out, ca + "AuthType"))
        assertEquals("ENC[pa55]", value(out, ca + "EncryptedPassword"))
    }

    @Test
    fun certificateMaterialSurvivesFromCfgToCfg() {
        val keyPem = keyPem()
        val input = triples(
            Triple(ca + "AuthType", "uint", "3"),
            Triple(ca + "ClientCert", "byte", certBase64()),
            Triple(ca + "ClientKey", "byte", PemCodec.cfgKeyValue(keyPem)!!),
        )

        val c = SeConfig.fromTriples(input)

        assertEquals(AUTH_CERT, c.authType)
        assertTrue(c.clientCertPem.startsWith("-----BEGIN CERTIFICATE-----"))
        assertTrue(c.clientKeyPem.startsWith("-----BEGIN PRIVATE KEY-----"))

        val out = c.composeTriples(hashNever(), encryptNever())
        assertEquals("3", value(out, ca + "AuthType"))
        assertEquals(certBase64(), value(out, ca + "ClientCert"))
        assertEquals(PemCodec.cfgKeyValue(keyPem), value(out, ca + "ClientKey"))
    }

    @Test
    fun droppingTheCertificateFallsBackToPasswordAuth() {
        val input = triples(
            Triple(ca + "AuthType", "uint", "3"),
            Triple(ca + "ClientCert", "byte", certBase64()),
            Triple(ca + "ClientKey", "byte", PemCodec.cfgKeyValue(keyPem())!!),
        )

        val stripped = SeConfig.fromTriples(input)
            .copy(authType = AUTH_ANONYMOUS, clientCertPem = "", clientKeyPem = "")
        val out = stripped.composeTriples(hashNever(), encryptNever())

        assertNull(value(out, ca + "ClientCert"))
        assertNull(value(out, ca + "ClientKey"))
        assertEquals("0", value(out, ca + "AuthType"))
    }

    @Test
    fun certificateAuthWithoutMaterialDoesNotLeaveADanglingCertType() {
        val input = triples(Triple(ca + "AuthType", "uint", "3"))

        val out = SeConfig.fromTriples(input).composeTriples(hashNever(), encryptNever())

        assertEquals("0", value(out, ca + "AuthType"))
        assertNull(value(out, ca + "ClientCert"))
    }

    // ---- proxy -----------------------------------------------------------------------

    @Test
    fun proxyTypeNoneWritesDirectAndClearsHost() {
        val t = SeConfig(proxyHost = "").composeTriples(hashNever(), encryptNever())

        assertEquals("0", value(t, co + "ProxyType"))
        assertEquals("", value(t, co + "ProxyName"))
    }

    @Test
    fun proxyTypeHttpIsPreserved() {
        val c = SeConfig(proxyType = PROXY_HTTP, proxyHost = "proxy.example.com", proxyPort = 3128)

        val t = c.composeTriples(hashNever(), encryptNever())

        assertEquals("1", value(t, co + "ProxyType"))
        assertEquals("proxy.example.com", value(t, co + "ProxyName"))
        assertEquals("3128", value(t, co + "ProxyPort"))
    }

    @Test
    fun proxyTypeSocks5IsPreserved() {
        val c = SeConfig(proxyType = PROXY_SOCKS5, proxyHost = "proxy.example.com", proxyPort = 1080)

        val t = c.composeTriples(hashNever(), encryptNever())

        assertEquals("3", value(t, co + "ProxyType"))
    }

    @Test
    fun proxyTypeRoundTripsThroughTheModel() {
        val input = triples(
            Triple(co + "Hostname", "string", "vpn.example.com"),
            Triple(co + "ProxyType", "uint", PROXY_HTTP.toString()),
            Triple(co + "ProxyName", "string", "proxy.example.com"),
            Triple(co + "ProxyPort", "uint", "3128"),
        )

        val c = SeConfig.fromTriples(input)
        assertEquals("vpn.example.com", c.host)
        assertEquals(PROXY_HTTP, c.proxyType)
        assertEquals("proxy.example.com", c.proxyHost)
        assertEquals(3128, c.proxyPort)

        val out = c.composeTriples(hashNever(), encryptNever())
        assertEquals("1", value(out, co + "ProxyType"))
        assertEquals("proxy.example.com", value(out, co + "ProxyName"))
    }

    @Test
    fun proxyHostWithoutTypeKeepsTheHistoricalSocks5Default() {
        val t = SeConfig(proxyType = PROXY_DIRECT, proxyHost = "proxy.example.com")
            .composeTriples(hashNever(), encryptNever())

        assertEquals("3", value(t, co + "ProxyType"))
    }

    // ---- unknown keys ----------------------------------------------------------------

    @Test
    fun unknownCfgKeysAreKeptByAnEdit() {
        val input = triples(
            Triple(co + "Hostname", "string", "vpn.example.com"),
            Triple(co + "PortUDP", "uint", "5555"),
            Triple(co + "CustomHttpHeader", "string", "X-Test: 1"),
            Triple(acc + "VendorExtension/FutureKey", "string", "keep-me"),
            Triple(ca + "AuthType", "uint", "1"),
            Triple(ca + "Username", "string", "alice"),
            Triple(ao + "UseIPv4", "bool", "true"),
        )

        val out = SeConfig.fromTriples(input).composeTriples(hashNever(), encryptNever())

        assertEquals("5555", value(out, co + "PortUDP"))
        assertEquals("X-Test: 1", value(out, co + "CustomHttpHeader"))
        assertEquals("keep-me", value(out, acc + "VendorExtension/FutureKey"))
        assertEquals("string", type(out, acc + "VendorExtension/FutureKey"))
        assertEquals("alice", value(out, ca + "Username"))
    }

    // ---- fixtures --------------------------------------------------------------------

    // DER-shaped bytes: PemCodec and the CFG only carry them, nothing parses X.509 here
    private fun certDer(): ByteArray = ByteArray(140) { (it * 7 + 3).toByte() }

    private fun certBase64(): String = Base64.getEncoder().encodeToString(certDer())

    private fun certPem(): String = PemCodec.derToPem(certDer(), "CERTIFICATE")

    // a real PKCS#8 key, so the wrapper stripping is exercised on genuine ASN.1
    private fun keyPem(): String {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(1024)
        return PemCodec.derToPem(gen.generateKeyPair().private.encoded, "PRIVATE KEY")
    }

    @Test
    fun pkcs8WrapperIsStrippedForTheCfgKeyItem() {
        val keyPem = keyPem()
        val pkcs8 = PemCodec.pemToDer(keyPem)!!
        val traditional = PemCodec.pkcs8ToTraditional(pkcs8)

        assertNotNull(traditional)
        assertTrue(traditional.size < pkcs8.size)
        assertEquals(0x30, traditional[0].toInt() and 0xFF)
        // already traditional: a second pass must be a no-op, or the round-trip would drift
        assertTrue(traditional.contentEquals(PemCodec.pkcs8ToTraditional(traditional)))
    }
}
