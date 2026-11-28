package org.softether.android

import java.util.Base64

/**
 * PEM/DER conversions shared by the profile model and the certificate store.
 *
 * The engine keeps client-certificate material as DER inside the CFG: `ClientAuth/
 * ClientCert` and `ClientAuth/ClientKey` are `byte` items, i.e. Base64 of DER
 * (Mayaqua/Cfg.c:747 + app/src/main/cpp/se_cfg.c:105,333). PEM is the only form the UI
 * handles, so the conversion lives here — pure JVM, no native calls.
 */
internal object PemCodec {
    private const val LINE = 64

    /** DER bytes of an armored PEM block (header/footer and line breaks dropped). */
    fun pemToDer(pem: String): ByteArray? {
        val body = StringBuilder()
        for (line in pem.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("-----")) continue
            body.append(t)
        }
        if (body.isEmpty()) return null
        return try {
            Base64.getDecoder().decode(body.toString())
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** Armored PEM for DER bytes, wrapped the way OpenSSL and Java parsers expect. */
    fun derToPem(der: ByteArray, label: String): String {
        val b64 = Base64.getEncoder().encodeToString(der)
        val sb = StringBuilder()
        sb.append("-----BEGIN ").append(label).append("-----\n")
        var i = 0
        while (i < b64.length) {
            sb.append(b64, i, minOf(i + LINE, b64.length)).append('\n')
            i += LINE
        }
        sb.append("-----END ").append(label).append("-----\n")
        return sb.toString()
    }

    /** Value for a CFG `byte` item: Base64 of the DER, without wrapping. */
    fun cfgValue(pem: String): String? = pemToDer(pem)?.let { Base64.getEncoder().encodeToString(it) }

    /**
     * Value for `ClientAuth/ClientKey`: the engine stores what `i2d_PrivateKey` writes
     * (PKCS#1 for RSA, SEC1 for EC — see Mayaqua/Encrypt.c:3141-3148) and reads it back
     * with `d2i_PrivateKey` (Encrypt.c:3416). Java only hands out PKCS#8, whose payload is
     * exactly that traditional encoding, so the wrapper is stripped here.
     */
    fun cfgKeyValue(pem: String): String? {
        val der = pemToDer(pem) ?: return null
        return Base64.getEncoder().encodeToString(pkcs8ToTraditional(der))
    }

    /** PEM (PKCS#8 label) for a CFG `byte` value. */
    fun pemFromCfg(value: String, label: String): String? {
        val der = try {
            Base64.getDecoder().decode(value.trim())
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (der.isEmpty()) return null
        return derToPem(der, label)
    }

    /**
     * Strips the PKCS#8 `PrivateKeyInfo` wrapper: SEQUENCE { INTEGER version, SEQUENCE
     * algorithm, OCTET STRING key }. Anything that does not match that shape (already a
     * traditional PKCS#1/SEC1 key, a certificate, garbage) is returned unchanged.
     */
    fun pkcs8ToTraditional(der: ByteArray): ByteArray {
        val outer = tlv(der, 0) ?: return der
        if (outer.tag != 0x30 || outer.end != der.size) return der
        val version = tlv(der, outer.contentStart) ?: return der
        if (version.tag != 0x02) return der
        val algorithm = tlv(der, version.end) ?: return der
        if (algorithm.tag != 0x30) return der
        val key = tlv(der, algorithm.end) ?: return der
        if (key.tag != 0x04 || key.contentStart == key.end) return der
        return der.copyOfRange(key.contentStart, key.end)
    }

    private class Tlv(val tag: Int, val contentStart: Int, val end: Int)

    private fun tlv(b: ByteArray, off: Int): Tlv? {
        if (off + 2 > b.size) return null
        val tag = b[off].toInt() and 0xFF
        var p = off + 1
        var len = b[p++].toInt() and 0xFF
        if (len and 0x80 != 0) {
            val n = len and 0x7F
            if (n == 0 || n > 4 || p + n > b.size) return null
            len = 0
            repeat(n) { len = (len shl 8) or (b[p++].toInt() and 0xFF) }
        }
        if (len < 0 || p + len > b.size) return null
        return Tlv(tag, p, p + len)
    }
}
