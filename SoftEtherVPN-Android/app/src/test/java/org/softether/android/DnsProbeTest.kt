package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

// Codec tests: the DNS message format is handled by pure functions in DnsWire,
// so every case here runs without a socket, a server or Android.
class DnsProbeTest {

    private class Buf {
        private val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v and 0xFF) }
        fun u16(v: Int) = apply {
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        fun raw(vararg b: Int) = apply { for (v in b) out.write(v and 0xFF) }
        fun name(n: String) = apply {
            for (l in n.split('.')) {
                out.write(l.length)
                for (ch in l) out.write(ch.code)
            }
            out.write(0)
        }
        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun header(id: Int, flags: Int, qd: Int, an: Int) =
        Buf().u16(id).u16(flags).u16(qd).u16(an).u16(0).u16(0)

    private fun question(name: String, type: Int) =
        Buf().name(name).u16(type).u16(DnsWire.CLASS_IN)

    private fun aAnswer(`val`: String) = Buf().raw(
        0xC0, 0x0C, // compression pointer to the question name at offset 12
        0x00, 0x01, // TYPE A
        0x00, 0x01, // CLASS IN
        0x00, 0x00, 0x00, 0x3C, // TTL 60
        0x00, 0x04, // RDLENGTH
    ).raw(*`val`.split('.').map { it.toInt() }.toIntArray())

    @Test
    fun buildQueryHasHeaderAndEncodedName() {
        val q = DnsWire.buildQuery("example.com", 0xBEEF)

        assertEquals(12 + 13 + 4, q.size)
        assertEquals(0xBE.toInt(), q[0].toInt() and 0xFF)
        assertEquals(0xEF.toInt(), q[1].toInt() and 0xFF)
        assertEquals(0x01, q[2].toInt() and 0xFF) // RD set, QR clear
        assertEquals(0x00, q[3].toInt() and 0xFF)
        // QDCOUNT = 1 (big endian at bytes 4..5)
        assertEquals(0, q[4].toInt())
        assertEquals(1, q[5].toInt())
        assertEquals(0, q[6].toInt()) // ANCOUNT
        assertEquals(0, q[7].toInt())

        assertEquals(7, q[12].toInt()) // label "example"
        assertEquals('e'.code, q[13].toInt())
        assertEquals(3, q[20].toInt() and 0xFF) // label "com"
        assertEquals(0, q[24].toInt()) // root label
        assertEquals(0, q[25].toInt()) // QTYPE A high byte
        assertEquals(1, q[26].toInt()) // QTYPE A low byte
        assertEquals(1, q[28].toInt()) // QCLASS IN low byte
    }

    @Test
    fun buildQueryForAaaaCarriesType28() {
        val q = DnsWire.buildQuery("example.com", 1, DnsWire.TYPE_AAAA)
        val n = q.size
        assertEquals(28, ((q[n - 4].toInt() and 0xFF) shl 8) or (q[n - 3].toInt() and 0xFF))
        assertEquals(1, q[n - 1].toInt() and 0xFF)
    }

    @Test
    fun parseAAnswerWithCompressionPointer() {
        val pkt = header(0x1234, 0x8180, 1, 1).bytes() +
            question("example.com", DnsWire.TYPE_A).bytes() +
            aAnswer("93.184.216.34").bytes()

        val parsed = DnsWire.parseResponse(pkt, DnsWire.TYPE_A)
        assertTrue(parsed is DnsWire.ParseResult.Ok)
        val r = (parsed as DnsWire.ParseResult.Ok).value
        assertEquals(0x1234, r.id)
        assertEquals(0, r.rcode)
        assertFalse(r.truncated)
        assertEquals(1, r.answerCount)
        assertEquals(listOf("93.184.216.34"), r.addresses)
    }

    @Test
    fun parseAaaaAnswerFormatsCompressedAddress() {
        val rd = Buf().u16(0x2001).u16(0x0DB8).u16(0).u16(0).u16(0).u16(0).u16(0).u16(1)
        val pkt = header(7, 0x8180, 1, 1).bytes() +
            question("v6.example", DnsWire.TYPE_AAAA).bytes() +
            Buf().raw(0xC0, 0x0C).u16(DnsWire.TYPE_AAAA).u16(DnsWire.CLASS_IN)
                .u16(0).u16(30).u16(16).bytes() + rd.bytes()

        val r = (DnsWire.parseResponse(pkt, DnsWire.TYPE_AAAA) as DnsWire.ParseResult.Ok).value
        assertEquals(listOf("2001:db8::1"), r.addresses)
    }

    @Test
    fun parseMapsNxdomainRcode() {
        val pkt = header(9, 0x8180 or DnsWire.RCODE_NXDOMAIN, 1, 0).bytes() +
            question("nope.invalid", DnsWire.TYPE_A).bytes()

        val r = (DnsWire.parseResponse(pkt, DnsWire.TYPE_A) as DnsWire.ParseResult.Ok).value
        assertEquals(DnsWire.RCODE_NXDOMAIN, r.rcode)
        assertFalse(r.truncated)
        assertTrue(r.addresses.isEmpty())
        assertTrue(r.rcodeName.startsWith("NXDOMAIN"))
    }

    @Test
    fun parseMapsServfailAndRefused() {
        for (code in listOf(DnsWire.RCODE_SERVFAIL, DnsWire.RCODE_REFUSED, DnsWire.RCODE_FORMERR)) {
            val pkt = header(1, 0x8180 or code, 1, 0).bytes() +
                question("example.com", DnsWire.TYPE_A).bytes()
            val r = (DnsWire.parseResponse(pkt, DnsWire.TYPE_A) as DnsWire.ParseResult.Ok).value
            assertEquals(code, r.rcode)
            assertTrue(r.rcodeName.isNotEmpty())
            assertTrue(r.rcodeName != "NOERROR")
        }
    }

    @Test
    fun truncatedTcBitIsReportedNotParsed() {
        val pkt = header(1, 0x8180 or 0x0200, 1, 0).bytes() +
            question("example.com", DnsWire.TYPE_A).bytes()

        val r = (DnsWire.parseResponse(pkt, DnsWire.TYPE_A) as DnsWire.ParseResult.Ok).value
        assertTrue(r.truncated)
    }

    @Test
    fun shortPacketReturnsErrorResult() {
        val res = DnsWire.parseResponse(byteArrayOf(1, 2, 3, 4, 5), DnsWire.TYPE_A)
        assertTrue(res is DnsWire.ParseResult.Bad)
        assertTrue((res as DnsWire.ParseResult.Bad).error.isNotEmpty())
    }

    @Test
    fun answerOverrunReturnsErrorResult() {
        // header claims one answer, but the packet ends right after the question
        val pkt = header(1, 0x8180, 1, 1).bytes() +
            question("example.com", DnsWire.TYPE_A).bytes()

        val res = DnsWire.parseResponse(pkt, DnsWire.TYPE_A)
        assertTrue(res is DnsWire.ParseResult.Bad)
        assertNotNull((res as DnsWire.ParseResult.Bad).error)
    }

    @Test
    fun rdLengthOverrunReturnsErrorResult() {
        val pkt = header(1, 0x8180, 1, 1).bytes() +
            question("example.com", DnsWire.TYPE_A).bytes() +
            Buf().raw(0xC0, 0x0C).u16(1).u16(1).u16(0).u16(0).u16(60).u16(4)
                .raw(10, 0, 0).bytes() // 4-byte rdata claimed, 3 present

        val res = DnsWire.parseResponse(pkt, DnsWire.TYPE_A)
        assertTrue(res is DnsWire.ParseResult.Bad)
    }

    @Test
    fun queryBitResponseIsRejected() {
        // QR clear: this is a query, not an answer
        val pkt = header(1, 0x0100, 1, 0).bytes() + question("example.com", 1).bytes()
        assertTrue(DnsWire.parseResponse(pkt, 1) is DnsWire.ParseResult.Bad)
    }

    @Test
    fun nameValidationRejectsOddInput() {
        for (bad in listOf("", " ", ".", "a..b", "exa mple.com", "a".repeat(64) + ".com")) {
            var threw = false
            try {
                DnsWire.normalizeName(bad)
            } catch (e: IllegalArgumentException) {
                threw = true
            }
            assertTrue("expected '$bad' to be rejected", threw)
        }
        assertEquals("example.com", DnsWire.normalizeName(" example.com. "))
    }

    @Test
    fun serverMustBeALiteral() {
        for (bad in listOf("", "dns.google", "8.8.8", "256.1.1.1", "::gg")) {
            var threw = false
            try {
                DnsWire.parseServerLiteral(bad)
            } catch (e: Exception) {
                threw = true
            }
            assertTrue("expected '$bad' to be rejected", threw)
        }
        assertEquals("8.8.8.8", DnsWire.parseServerLiteral("8.8.8.8").hostAddress)
        assertEquals("1.1.1.1", DnsWire.parseServerLiteral("1.1.1.1").hostAddress)
        assertTrue(DnsWire.parseServerLiteral("[2606:4700:4700::1111]").hostAddress!!.contains(':'))
    }
}
