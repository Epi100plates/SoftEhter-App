package org.softether.android

import java.util.Locale

// Connection state as the user sees it. Derived from the engine fields only, so
// the mapping is pure and testable: the same inputs always produce the same
// phase, independent of how the UI polls them.
enum class VpnPhase { NoProfile, Disconnected, Connecting, Reconnecting, Connected, Error }

data class VpnRuntime(
    val handle: Long,
    val negotiating: String,
    val retryInSec: Long,
    val lastError: String,
    val activeProfileId: String,
    val currentProfileId: String,
    val ip4: String,
    val ip6: String,
)

fun phaseOf(rt: VpnRuntime): VpnPhase = when {
    // A live handle is a session whose interface was built; the engine publishes
    // the handle only after VpnService.Builder.establish() succeeded.
    rt.handle != 0L -> VpnPhase.Connected
    rt.activeProfileId.isEmpty() && rt.currentProfileId.isEmpty() -> VpnPhase.NoProfile
    rt.negotiating.isNotEmpty() && rt.retryInSec > 0L -> VpnPhase.Reconnecting
    rt.negotiating.isNotEmpty() -> VpnPhase.Connecting
    rt.retryInSec > 0L -> VpnPhase.Reconnecting
    rt.lastError.isNotEmpty() -> VpnPhase.Error
    else -> VpnPhase.Disconnected
}

fun vpnPhaseLabel(phase: VpnPhase): String = when (phase) {
    VpnPhase.NoProfile -> "No profile"
    VpnPhase.Disconnected -> "Disconnected"
    VpnPhase.Connecting -> "Connecting"
    VpnPhase.Reconnecting -> "Reconnecting"
    VpnPhase.Connected -> "Connected"
    VpnPhase.Error -> "Connection error"
}

// ---- display formatting -----------------------------------------------------

private const val KB = 1024.0
private const val MB = KB * 1024.0
private const val GB = MB * 1024.0

// Binary units, international spelling: 1.4 MB, 12.3 kB. Values below 1 kB keep
// the byte count so an idle tunnel does not look like a rounding error.
fun formatBytes(bytes: Long): String {
    val v = bytes.coerceAtLeast(0L)
    return when {
        v < 1024L -> "$v B"
        v < 1024L * 1024 -> String.format(Locale.US, "%.1f kB", v / KB)
        v < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", v / MB)
        else -> String.format(Locale.US, "%.2f GB", v / GB)
    }
}

fun formatRate(bytesPerSec: Long): String = formatBytes(bytesPerSec) + "/s"

// h:mm:ss for a connected tunnel; mm:ss below an hour.
fun formatDuration(ms: Long): String {
    val total = (ms.coerceAtLeast(0L)) / 1000L
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

fun formatBytesCompact(bytes: Long): String = formatBytes(bytes)

// "12 s ago", "3 min ago" — the list and the detail screen share one wording.
fun agoText(at: Number?, now: Long): String {
    val t = at?.toLong() ?: 0L
    if (t <= 0L) return "never"
    val d = (now - t) / 1000L
    return when {
        d < 1L -> "just now"
        d < 60L -> "$d s ago"
        d < 3600L -> (d / 60L).toString() + " min ago"
        d < 86400L -> (d / 3600L).toString() + " h ago"
        else -> (d / 86400L).toString() + " d ago"
    }
}

fun statusLabel(s: HostStatus): String = when (s) {
    HostStatus.UNKNOWN -> "Unknown"
    HostStatus.CHECKING -> "Checking"
    HostStatus.UP -> "Up"
    HostStatus.DOWN -> "Down"
    HostStatus.NO_VPN -> "No VPN"
    HostStatus.ERROR -> "Error"
    HostStatus.ICMP_BLOCKED -> "ICMP blocked"
}

fun fmtRtt(ms: Number?): String =
    if (ms == null || ms.toLong() <= 0L) "—" else ms.toLong().toString() + " ms"

fun fmtLoss(pct: Number?): String {
    if (pct == null) return "—"
    val v = pct.toDouble()
    if (v <= 0.0) return "0 %"
    return if (v < 10.0) String.format(Locale.US, "%.1f %%", v)
    else String.format(Locale.US, "%.0f %%", v)
}
