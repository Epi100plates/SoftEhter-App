package org.softether.android

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The engine keeps client-certificate material as DER inside the CFG, while the UI
// only handles PEM. PemCodec is the pure conversion between the two, so the
// wrapping, the armor tolerance and the PKCS#8 unwrapping are testable off-device.
class PemCodecTest {

    private fun der(size: Int, seed: Int = 1): ByteArray = ByteArray(size) { (it * seed + 3).toByte() }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    // ---- armor ----------------------------------------------------------------

    @Test
    fun derToPemWrapsAtSixtyFourColumns() {
        val pem = PemCodec.derToPem(der(100), "CERTIFICATE")
        // 100 bytes -> 136 base64 characters -> 64 + 64 + 8
        val lines = pem.trimEnd('\n').split('\n')

        assertEquals("-----BEGIN CERTIFICATE-----", lines.first())
        assertEquals("-----END CERTIFICATE-----", lines.last())
        assertEquals(5, lines.size)
        assertEquals(64, lines[1].length)
        assertEquals(64, lines[2].length)
        assertEquals(8, lines[3].length)
        assertTrue("every PEM block ends with a newline", pem.endsWith("\n"))
    }

    @Test
    fun pemToDerIgnoresArmorIndentationAndWindowsLineEndings() {
        val body = b64(der(70, seed = 5))
        val pem = "-----BEGIN CERTIFICATE-----\r\n  " + body.substring(0, 40) +
            "  \r\n" + body.substring(40) + "\r\n-----END CERTIFICATE-----\r\n"

        assertArrayEquals(der(70, seed = 5), PemCodec.pemToDer(pem))
    }

    @Test
    fun pemToDerRejectsBrokenBase64AndAnEmptyBody() {
        assertNull(PemCodec.pemToDer("-----BEGIN CERTIFICATE-----\n****\n-----END CERTIFICATE-----"))
        assertNull("armor without a body is not a certificate", PemCodec.pemToDer("-----BEGIN CERTIFICATE-----\n-----END CERTIFICATE-----\n"))
        assertNull(PemCodec.pemToDer(""))
    }

    @Test
    fun derAndPemRoundTrip() {
        val bytes = der(140, seed = 7)
        assertArrayEquals(bytes, PemCodec.pemToDer(PemCodec.derToPem(bytes, "PRIVATE KEY")))
    }

    // ---- CFG values ------------------------------------------------------------

    @Test
    fun theCfgValueIsTheBase64OfTheDerWithoutArmor() {
        val bytes = der(60, seed = 3)
        assertEquals(b64(bytes), PemCodec.cfgValue(PemCodec.derToPem(bytes, "CERTIFICATE")))
        assertNull(PemCodec.cfgValue("not a pem ****"))
    }

    @Test
    fun pemFromCfgRejectsEmptyAndBrokenValues() {
        assertNull("an empty byte item is no certificate", PemCodec.pemFromCfg("", "CERTIFICATE"))
        assertNull(PemCodec.pemFromCfg("***", "CERTIFICATE"))

        val pem = PemCodec.pemFromCfg(b64(der(90, seed = 11)), "PRIVATE KEY")
        assertTrue(pem!!.startsWith("-----BEGIN PRIVATE KEY-----"))
        assertArrayEquals(der(90, seed = 11), PemCodec.pemToDer(pem))
    }

    // ---- PKCS#8 unwrapping -----------------------------------------------------

    @Test
    fun thePkcs8WrapperIsStrippedFromASyntheticKey() {
        // SEQUENCE { INTEGER 0, SEQUENCE {}, OCTET STRING AA BB }
        val pkcs8 = byteArrayOf(
            0x30, 0x0B,
            0x02, 0x01, 0x00,
            0x30, 0x02, 0x05, 0x00,
            0x04, 0x02, 0xAA.toByte(), 0xBB.toByte(),
        )

        assertArrayEquals(
            byteArrayOf(0xAA.toByte(), 0xBB.toByte()),
            PemCodec.pkcs8ToTraditional(pkcs8),
        )
    }

    @Test
    fun theLongFormLengthOfAGeneratedKeyIsUnderstood() {
        val key = der(128, seed = 2)
        val inner = byteArrayOf(0x02, 0x01, 0x00, 0x30, 0x00, 0x04, 0x81.toByte(), 128.toByte()) + key
        val pkcs8 = byteArrayOf(0x30, 0x81.toByte(), 136.toByte()) + inner

        assertArrayEquals(key, PemCodec.pkcs8ToTraditional(pkcs8))
    }

    @Test
    fun garbageAndTruncatedInputIsReturnedUnchanged() {
        assertArrayEquals(ByteArray(0), PemCodec.pkcs8ToTraditional(ByteArray(0)))

        // a long-form length that runs past the buffer
        val truncated = byteArrayOf(0x30, 0x82.toByte(), 0x01)
        assertArrayEquals(truncated, PemCodec.pkcs8ToTraditional(truncated))

        // SEQUENCE { SET {} }: not a PrivateKeyInfo, so it must not be cut up
        val notPkcs8 = byteArrayOf(0x30, 0x03, 0x31, 0x01, 0x00)
        assertArrayEquals(notPkcs8, PemCodec.pkcs8ToTraditional(notPkcs8))

        // an OCTET STRING instead of the SEQUENCE a certificate starts with
        val notDer = byteArrayOf(0x04, 0x02, 0x01, 0x02)
        assertArrayEquals(notDer, PemCodec.pkcs8ToTraditional(notDer))
    }
}
