package org.softether.android

// Host-monitoring domain types. They are the contract between the monitoring
// engine, the persistence layer and the UI: fields are plain values, so a
// SharedPreferences round-trip and a Compose recomposition never see engine
// internals.

// How a host is probed: unprivileged ICMP, a TCP connect, or ICMP first with TCP
// as the fallback when the network blocks ICMP.
enum class ProbeMethod { ICMP, TCP, BOTH }

// UNKNOWN   — never probed in this run / freshly added
// CHECKING  — a probe cycle is pending a threshold (neither up nor down yet)
// UP/DOWN   — settled by failThreshold / recoverThreshold hysteresis
// NO_VPN    — the tunnel is down, so no probe was sent; previous stats are kept
// ERROR     — retained for configuration errors (no address, no TCP port)
// ICMP_BLOCKED — ICMP echo is not permitted; "device down" would be a lie
enum class HostStatus { UNKNOWN, CHECKING, UP, DOWN, NO_VPN, ERROR, ICMP_BLOCKED }

data class MonitorHost(
    val id: String,
    val profileId: String,
    val name: String,
    val address4: String = "",
    val address6: String = "",
    val dnsName: String = "",
    val description: String = "",
    val group: String = "",
    val method: ProbeMethod = ProbeMethod.ICMP,
    val tcpPort: Int = 0,
    val intervalSec: Int = 30,
    val timeoutMs: Int = 2000,
    val attempts: Int = 3,
    val enabled: Boolean = true,
    val notifyOnChange: Boolean = false,
)

data class MonitorSettings(
    val defaultIntervalSec: Int = 30,
    val defaultTimeoutMs: Int = 2000,
    val defaultAttempts: Int = 3,
    val concurrency: Int = 4,
    val failThreshold: Int = 2,
    val recoverThreshold: Int = 1,
    val autoStartOnVpn: Boolean = true,
    val autoStopOnVpnLoss: Boolean = true,
    val notify: Boolean = true,
)

data class ProbeResult(
    val ok: Boolean,
    val rttMs: Int,
    val method: ProbeMethod,
    val error: String = "",
)

data class HostRuntime(
    val hostId: String,
    val status: HostStatus,
    val lastRttMs: Int?,
    val minRttMs: Int?,
    val maxRttMs: Int?,
    val avgRttMs: Int?,
    val successCount: Int,
    val failCount: Int,
    val lossPct: Int,
    val lastCheckAt: Long,
    val lastChangeAt: Long,
    val lastError: String,
    val consecutiveFails: Int,
    val consecutiveOks: Int,
)

data class MonitorEvent(
    val at: Long,
    val hostId: String,
    val hostName: String,
    val kind: String,
    val text: String,
)

interface Prober {
    suspend fun probe(host: MonitorHost, timeoutMs: Int): ProbeResult
}
