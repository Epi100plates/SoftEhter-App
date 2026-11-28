package org.softether.android

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlin.random.Random

// One result of a DNS look-up. `server` names the resolver that produced it
// (the literal address, or "system" when the platform resolver answered).
data class DnsResult(
    val name: String,
    val server: String,
    val ok: Boolean,
    val addresses: List<String>,
    val elapsedMs: Long,
    val error: String,
)

// Minimal DNS client: a plain UDP socket to an explicit server, so the query
// follows the device routing table exactly like the monitoring probes do — a
// resolver reachable only through the tunnel is the proof that the tunnel works.
// The wire format lives in DnsWire (pure byte handling, unit-tested without a
// socket); every failure of the socket path becomes a DnsResult, never a throw.
object DnsProbe {
    const val PORT = 53

    suspend fun query(
        server: String,
        name: String,
        type: Int = 1,
        timeoutMs: Int = 3000,
    ): DnsResult = withContext(Dispatchers.IO) { queryBlocking(server, name, type, timeoutMs) }

    // A and AAAA of the same name against the same server, in that order.
    suspend fun queryBoth(
        server: String,
        name: String,
        timeoutMs: Int = 3000,
    ): List<DnsResult> = withContext(Dispatchers.IO) {
        coroutineScope {
            val a = async { queryBlocking(server, name, DnsWire.TYPE_A, timeoutMs) }
            val aaaa = async { queryBlocking(server, name, DnsWire.TYPE_AAAA, timeoutMs) }
            listOf(a.await(), aaaa.await())
        }
    }

    // Platform resolver (getaddrinfo through netd): follows the current network,
    // so with the VPN up it asks the resolver the tunnel installed.
    suspend fun querySystem(name: String): DnsResult = querySystem(name, null)

    suspend fun querySystem(name: String, context: Context?): DnsResult =
        withContext(Dispatchers.IO) {
            val started = System.nanoTime()
            fun elapsed() = (System.nanoTime() - started) / 1_000_000L
            val servers = context?.let { systemDnsServers(it) }.orEmpty()
            val where = servers.joinToString(", ").ifEmpty { "system" }

            val norm = try {
                DnsWire.normalizeName(name)
            } catch (e: Exception) {
                return@withContext DnsResult(
                    name, where, false, emptyList(), elapsed(),
                    "invalid name: ${e.message}",
                )
            }

            try {
                val all = InetAddress.getAllByName(norm)
                val addrs = all.mapNotNull { a -> a.hostAddress?.substringBefore('%') }
                    .filter { it.isNotEmpty() }
                val ms = elapsed()
                if (addrs.isEmpty()) {
                    DnsResult(norm, where, false, emptyList(), ms, "no address returned")
                } else {
                    DnsResult(norm, where, true, addrs, ms, "")
                }
            } catch (e: java.net.UnknownHostException) {
                DnsResult(norm, where, false, emptyList(), elapsed(), "name not found (${e.message})")
            } catch (e: Exception) {
                DnsResult(norm, where, false, emptyList(), elapsed(), "system resolver: ${e.message}")
            }
        }

    // Resolvers of the active network (with the VPN up these are the ones the
    // tunnel installed); empty when the platform does not report them.
    fun systemDnsServers(context: Context): List<String> = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork
        val lp = if (cm != null && net != null) cm.getLinkProperties(net) else null
        lp?.dnsServers.orEmpty().mapNotNull { a -> a.hostAddress?.substringBefore('%') }
            .filter { it.isNotEmpty() }
    } catch (e: Exception) {
        emptyList()
    }

    private fun queryBlocking(server: String, name: String, type: Int, timeoutMs: Int): DnsResult {
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000L

        val norm = try {
            DnsWire.normalizeName(name)
        } catch (e: Exception) {
            return DnsResult(name, server, false, emptyList(), elapsed(), "invalid name: ${e.message}")
        }
        val addr = try {
            DnsWire.parseServerLiteral(server)
        } catch (e: Exception) {
            return DnsResult(norm, server, false, emptyList(), elapsed(), "invalid server: ${e.message}")
        }

        val id = Random.nextInt(0, 0x10000)
        val queryBytes = try {
            DnsWire.buildQuery(norm, id, type)
        } catch (e: Exception) {
            return DnsResult(norm, server, false, emptyList(), elapsed(), "query build failed: ${e.message}")
        }

        val ms = timeoutMs.coerceIn(100, 30_000)
        var sock: DatagramSocket? = null
        try {
            sock = DatagramSocket()
            sock.soTimeout = ms
            sock.connect(InetSocketAddress(addr, PORT))
            sock.send(DatagramPacket(queryBytes, queryBytes.size))

            val buf = ByteArray(4096)
            val deadline = started + ms * 1_000_000L
            val packet = DatagramPacket(buf, buf.size)
            var result: DnsResult? = null
            var attempts = 0
            while (attempts < 3) {
                attempts++
                val leftMs = (deadline - System.nanoTime()) / 1_000_000L
                if (leftMs <= 0L) throw SocketTimeoutException("probe timeout")
                sock.soTimeout = leftMs.toInt().coerceAtLeast(1)
                packet.setLength(buf.size)
                sock.receive(packet)

                when (val parsed = DnsWire.parseResponse(buf, type, packet.length)) {
                    is DnsWire.ParseResult.Bad ->
                        result = DnsResult(norm, server, false, emptyList(), elapsed(), parsed.error)
                    is DnsWire.ParseResult.Ok -> {
                        val r = parsed.value
                        // a late or foreign answer (id mismatch) is ignored, not reported
                        if (r.id != id) continue
                        result = when {
                            r.truncated -> DnsResult(
                                norm, server, false, emptyList(), elapsed(),
                                "response truncated (TC set); ${DnsWire.typeName(type)} answer did not fit a UDP datagram",
                            )
                            r.rcode != 0 -> DnsResult(
                                norm, server, false, emptyList(), elapsed(),
                                "${r.rcodeName} from $server",
                            )
                            r.addresses.isEmpty() -> DnsResult(
                                norm, server, false, emptyList(), elapsed(),
                                "no ${DnsWire.typeName(type)} record in the answer (rcode ${r.rcodeName}, ${r.answerCount} records)",
                            )
                            else -> DnsResult(norm, server, true, r.addresses, elapsed(), "")
                        }
                    }
                }
                break
            }
            return result ?: DnsResult(
                norm, server, false, emptyList(), elapsed(), "no matching response (id mismatch)",
            )
        } catch (e: SocketTimeoutException) {
            return DnsResult(norm, server, false, emptyList(), elapsed(), "timeout after $ms ms")
        } catch (e: Exception) {
            return DnsResult(norm, server, false, emptyList(), elapsed(), "${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { sock?.close() }
        }
    }
}

// DNS wire format (RFC 1035) helpers: header + question encoding, header and
// answer-RR parsing, readable RCODE names. Pure byte handling — no sockets, no
// Android API — so the codec can be unit-tested on the JVM.
internal object DnsWire {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val CLASS_IN = 1

    const val RCODE_NOERROR = 0
    const val RCODE_FORMERR = 1
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3
    const val RCODE_NOTIMP = 4
    const val RCODE_REFUSED = 5

    private const val HEADER_LEN = 12

    data class Parsed(
        val id: Int,
        val rcode: Int,
        val truncated: Boolean,
        val answerCount: Int,
        val addresses: List<String>,
    ) {
        val rcodeName: String get() = DnsWire.rcodeName(rcode)
    }

    sealed interface ParseResult {
        data class Ok(val value: Parsed) : ParseResult
        data class Bad(val error: String) : ParseResult
    }

    fun typeName(type: Int): String = when (type) {
        TYPE_A -> "A"
        TYPE_AAAA -> "AAAA"
        else -> "type $type"
    }

    fun rcodeName(rcode: Int): String = when (rcode) {
        RCODE_NOERROR -> "NOERROR"
        RCODE_FORMERR -> "FORMERR (malformed query)"
        RCODE_SERVFAIL -> "SERVFAIL (resolver failure)"
        RCODE_NXDOMAIN -> "NXDOMAIN (name does not exist)"
        RCODE_NOTIMP -> "NOTIMP (not implemented)"
        RCODE_REFUSED -> "REFUSED (query refused)"
        else -> "RCODE$rcode"
    }

    // Query name as labels: no compression, no escape sequences.
    fun normalizeName(raw: String): String {
        val t = raw.trim().removeSuffix(".")
        if (t.isEmpty()) throw IllegalArgumentException("name is empty")
        if (t.length > 253) throw IllegalArgumentException("name longer than 253 characters")
        val labels = t.split('.')
        for (l in labels) {
            if (l.isEmpty()) throw IllegalArgumentException("empty label (double dot)")
            if (l.length > 63) throw IllegalArgumentException("label '$l' longer than 63 characters")
            for (ch in l) {
                val okc = ch.isLetterOrDigit() || ch == '-' || ch == '_'
                if (!okc) throw IllegalArgumentException("character '$ch' not allowed in '$l'")
            }
        }
        return t
    }

    // The server must be a numeric literal: resolving the resolver's own name
    // would go through the system resolver and prove nothing about the tunnel.
    fun parseServerLiteral(raw: String): InetAddress {
        val t = raw.trim().removeSurrounding("[", "]")
        if (t.isEmpty()) throw IllegalArgumentException("server address is empty")
        val v4 = t.split('.')
        val looksV4 = v4.size == 4 && v4.all { p ->
            p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } &&
                p.toInt() in 0..255
        }
        val looksV6 = t.contains(':') && t.all {
            it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '%'
        }
        if (!looksV4 && !looksV6) {
            throw IllegalArgumentException("'$t' is not an IPv4 or IPv6 address")
        }
        // a numeric literal is never looked up in DNS, so this cannot recurse
        return InetAddress.getByName(t)
    }

    fun buildQuery(name: String, id: Int, type: Int = TYPE_A): ByteArray {
        val norm = normalizeName(name)
        val labels = norm.split('.')

        val out = ArrayList<Byte>(HEADER_LEN + norm.length + 6)
        fun u8(v: Int) = out.add((v and 0xFF).toByte())
        fun u16(v: Int) {
            u8(v ushr 8)
            u8(v)
        }

        u16(id and 0xFFFF)    // transaction id
        u16(0x0100)           // flags: query, opcode QUERY, RD=1
        u16(1)                // QDCOUNT
        u16(0)                // ANCOUNT
        u16(0)                // NSCOUNT
        u16(0)                // ARCOUNT
        for (l in labels) {
            u8(l.length)
            for (ch in l) u8(ch.code)
        }
        u8(0)                 // root label
        u16(type)             // QTYPE
        u16(CLASS_IN)         // QCLASS
        return out.toByteArray()
    }

    fun parseResponse(packet: ByteArray, type: Int = TYPE_A, size: Int = packet.size): ParseResult {
        val n = minOf(size, packet.size)
        if (n < HEADER_LEN) {
            return ParseResult.Bad("response shorter than the DNS header ($n bytes)")
        }
        val id = u16(packet, 0)
        val flags = u16(packet, 2)
        val qd = u16(packet, 4)
        val an = u16(packet, 6)
        val rcode = flags and 0x000F
        val truncated = (flags and 0x0200) != 0
        val isResponse = (flags and 0x8000) != 0

        if (!isResponse) {
            return ParseResult.Bad("not a DNS response (QR bit clear)")
        }
        if (truncated) {
            return ParseResult.Ok(Parsed(id, rcode, true, an, emptyList()))
        }

        // the parser walks the packet with a cursor; any overrun becomes Bad
        var pos = HEADER_LEN
        try {
            repeat(qd) {
                pos = skipName(packet, pos, n)
                pos += 4 // QTYPE + QCLASS
                if (pos > n) throw DnsFormatException("question section overruns the packet")
            }

            val addresses = ArrayList<String>()
            repeat(an) {
                pos = skipName(packet, pos, n)
                if (pos + 10 > n) throw DnsFormatException("answer header overruns the packet")
                val rrType = u16(packet, pos)
                val rrClass = u16(packet, pos + 2)
                // TTL at pos+4, RDLENGTH at pos+8
                val rdLen = u16(packet, pos + 8)
                val rdStart = pos + 10
                val rdEnd = rdStart + rdLen
                if (rdEnd > n) throw DnsFormatException("record data overruns the packet")
                if (rrType == type && rrClass == CLASS_IN) {
                    when {
                        type == TYPE_A && rdLen == 4 -> addresses.add(
                            "${byteAt(packet, rdStart)}.${byteAt(packet, rdStart + 1)}." +
                                "${byteAt(packet, rdStart + 2)}.${byteAt(packet, rdStart + 3)}"
                        )
                        type == TYPE_AAAA && rdLen == 16 -> addresses.add(fmtV6(packet, rdStart))
                        else -> Unit // wrong length for the type: skip the record
                    }
                }
                pos = rdEnd
            }
            return ParseResult.Ok(Parsed(id, rcode, false, an, addresses))
        } catch (e: DnsFormatException) {
            return ParseResult.Bad(e.message ?: "malformed response")
        } catch (e: IndexOutOfBoundsException) {
            return ParseResult.Bad("malformed response: ${e.message ?: "data overrun"}")
        }
    }

    // Walks a (possibly compressed) name and returns the offset just past it.
    // Pointer targets are not followed: only the label bytes here matter.
    private fun skipName(packet: ByteArray, start: Int, end: Int): Int {
        var p = start
        while (true) {
            if (p >= end) throw DnsFormatException("name overruns the packet")
            val len = packet[p].toInt() and 0xFF
            when {
                len == 0 -> return p + 1
                len and 0xC0 == 0xC0 -> {
                    if (p + 2 > end) throw DnsFormatException("truncated compression pointer")
                    return p + 2
                }
                len and 0xC0 != 0 ->
                    throw DnsFormatException("unsupported label type 0x${len.toString(16)}")
                else -> {
                    p += 1 + len
                    if (p > end) throw DnsFormatException("label overruns the packet")
                }
            }
        }
    }

    private fun u16(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    private fun byteAt(b: ByteArray, at: Int): Int = b[at].toInt() and 0xFF

    private fun fmtV6(b: ByteArray, at: Int): String {
        val groups = (0 until 8).map { i ->
            ((b[at + i * 2].toInt() and 0xFF) shl 8) or (b[at + i * 2 + 1].toInt() and 0xFF)
        }
        // longest run of zero groups collapses to "::" (one run, leftmost on ties)
        var bestStart = -1
        var bestLen = 0
        var i = 0
        while (i < 8) {
            if (groups[i] == 0) {
                var j = i
                while (j < 8 && groups[j] == 0) j++
                if (j - i > bestLen) {
                    bestLen = j - i
                    bestStart = i
                }
                i = j
            } else {
                i++
            }
        }
        if (bestLen < 2) return groups.joinToString(":") { it.toString(16) }

        val sb = StringBuilder()
        if (bestStart == 0) {
            sb.append("::")
        } else {
            for (k in 0 until bestStart) sb.append(groups[k].toString(16)).append(':')
            sb.append(':')
        }
        for (k in (bestStart + bestLen) until 8) {
            sb.append(groups[k].toString(16))
            if (k != 7) sb.append(':')
        }
        return sb.toString()
    }

    class DnsFormatException(message: String) : Exception(message)
}
