package org.softether.android

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

// Shared vocabulary for probe failures. A Prober turns NativePing.NO_PERMISSION
// into exactly ProbeErrors.icmpBlocked inside ProbeResult.error, so the engine can
// classify the result as ICMP_BLOCKED instead of reporting a healthy host as down.
internal object ProbeErrors {
    val icmpBlocked: String = NativePing.describe(NativePing.NO_PERMISSION)

    fun isIcmpBlocked(result: ProbeResult): Boolean =
        !result.ok && result.error.contains(icmpBlocked, ignoreCase = true)
}

// Real prober: unprivileged ICMP echo (NativePing over se_ping.c) and/or a TCP
// connect, measured with System.nanoTime(). Neither the ICMP socket nor the TCP
// socket is protected with VpnService.protect(): the probe has to follow the
// device's routing table, so a host behind the tunnel is reachable only through
// the tunnel — that is what makes a monitoring result mean anything.
class DefaultProber : Prober {

    override suspend fun probe(host: MonitorHost, timeoutMs: Int): ProbeResult =
        withContext(Dispatchers.IO) {
            try {
                probeBlocking(host, timeoutMs)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // A prober must never throw into the scheduler loop.
                ProbeResult(false, -1, host.method, "probe failed: ${t.javaClass.simpleName}")
            }
        }

    private fun probeBlocking(host: MonitorHost, timeoutMs: Int): ProbeResult {
        val timeout = if (timeoutMs > 0) timeoutMs else 2000
        val (targets, resolveError) = targets(host)
        if (targets.isEmpty()) {
            return ProbeResult(
                false, -1, host.method,
                resolveError.ifEmpty { "no address: set an IPv4, DNS name or IPv6 address" },
            )
        }

        var icmpError = ""
        var icmpBlocked = false
        if (host.method != ProbeMethod.TCP) {
            for (t in targets) {
                val code = if (t.v6) NativePing.ping6(t.literal, timeout) else NativePing.ping4(t.literal, timeout)
                if (code >= 0) return ProbeResult(true, code, ProbeMethod.ICMP)
                if (code == NativePing.NO_PERMISSION) icmpBlocked = true
                val detail = NativePing.lastError()
                val one = "${t.literal}: ${NativePing.describe(code)}" + if (detail.isEmpty()) "" else " ($detail)"
                icmpError = if (icmpError.isEmpty()) one else "$icmpError; $one"
            }
        }
        if (host.method == ProbeMethod.ICMP) {
            return ProbeResult(false, -1, ProbeMethod.ICMP, icmpError.ifEmpty { "no reply" })
        }

        // TCP (fallback for BOTH, or the only method)
        val port = host.tcpPort
        var tcpError = ""
        if (port !in 1..65535) {
            tcpError = "no TCP port configured"
        } else {
            for (t in targets) {
                val rtt = runCatching { tcpConnect(t.address, port, timeout) }.getOrNull()
                if (rtt != null) return ProbeResult(true, rtt, ProbeMethod.TCP)
                tcpError = if (tcpError.isEmpty()) "${t.literal}:$port: connect failed"
                else "$tcpError; ${t.literal}:$port: connect failed"
            }
        }
        return ProbeResult(false, -1, host.method, joined(icmpError, tcpError, icmpBlocked))
    }

    private fun joined(icmp: String, tcp: String, blocked: Boolean): String {
        val parts = listOfNotNull(
            icmp.ifEmpty { null },
            tcp.ifEmpty { null },
        )
        val base = parts.joinToString(" | ").ifEmpty { "no reply" }
        // The blocked marker must survive the join, so the engine can map it.
        return if (blocked && !base.contains(ProbeErrors.icmpBlocked, ignoreCase = true))
            "${ProbeErrors.icmpBlocked} ($base)"
        else base
    }

    // milliseconds for a completed TCP handshake; throws when the connect fails
    private fun tcpConnect(address: InetAddress, port: Int, timeoutMs: Int): Int {
        val socket = Socket()
        return try {
            val t0 = System.nanoTime()
            socket.connect(InetSocketAddress(address, port), timeoutMs.coerceAtLeast(1))
            ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(0)
        } finally {
            runCatching { socket.close() }
        }
    }

    private data class Target(val address: InetAddress, val literal: String, val v6: Boolean)

    // Resolution order: address4, then dnsName (every answer, logged), then
    // address6. Literal addresses are used as typed so a typo is reported as an
    // invalid address instead of being silently resolved elsewhere.
    private fun targets(host: MonitorHost): Pair<List<Target>, String> {
        val out = mutableListOf<Target>()
        val notes = mutableListOf<String>()

        val a4 = host.address4.trim()
        if (a4.isNotEmpty()) {
            val ia = runCatching { InetAddress.getByName(a4) }.getOrNull()
            if (ia != null) out += Target(ia, ia.hostAddress ?: a4, ia is Inet6Address)
            else notes += "invalid IPv4 address \"$a4\""
        }

        val dns = host.dnsName.trim()
        if (dns.isNotEmpty()) {
            val all = runCatching { InetAddress.getAllByName(dns) }.getOrNull()
            if (all != null) {
                for (ia in all.sortedBy { it is Inet6Address }) {
                    val lit = ia.hostAddress ?: dns
                    LogRing.i("monitor", "resolved $dns -> $lit")
                    out += Target(ia, lit, ia is Inet6Address)
                }
            } else {
                notes += "cannot resolve \"$dns\""
            }
        }

        val a6 = host.address6.trim()
        if (a6.isNotEmpty()) {
            val ia = runCatching { InetAddress.getByName(a6) }.getOrNull()
            if (ia != null) out += Target(ia, ia.hostAddress ?: a6, ia is Inet6Address)
            else notes += "invalid IPv6 address \"$a6\""
        }

        return out to notes.joinToString("; ")
    }
}
