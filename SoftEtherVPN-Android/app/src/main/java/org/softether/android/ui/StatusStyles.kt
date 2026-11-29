package org.softether.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import org.softether.android.HostStatus
import org.softether.android.VpnPhase
import org.softether.android.ui.theme.LocalAppColors

// Colour is a secondary carrier of state: every use below is paired with a text
// label on screen. These helpers keep the mapping identical everywhere.

@Composable
fun phaseColor(phase: VpnPhase): Color {
    val c = LocalAppColors.current
    return when (phase) {
        VpnPhase.Connected -> c.success
        VpnPhase.Connecting, VpnPhase.Reconnecting -> c.warning
        VpnPhase.Error -> c.danger
        VpnPhase.Disconnected, VpnPhase.NoProfile -> c.inkMuted
    }
}

@Composable
fun phaseBackground(phase: VpnPhase): Color {
    val c = LocalAppColors.current
    return when (phase) {
        VpnPhase.Connected -> c.successSubtle
        VpnPhase.Connecting, VpnPhase.Reconnecting -> c.warningSubtle
        VpnPhase.Error -> c.dangerSubtle
        VpnPhase.Disconnected, VpnPhase.NoProfile -> c.surfaceAlt
    }
}

@Composable
fun hostStatusColor(status: HostStatus): Color {
    val c = LocalAppColors.current
    return when (status) {
        HostStatus.UP -> c.success
        HostStatus.DOWN -> c.danger
        HostStatus.CHECKING, HostStatus.ICMP_BLOCKED -> c.warning
        else -> c.inkMuted
    }
}

@Composable
fun hostStatusBackground(status: HostStatus): Color {
    val c = LocalAppColors.current
    return when (status) {
        HostStatus.UP -> c.successSubtle
        HostStatus.DOWN -> c.dangerSubtle
        HostStatus.CHECKING, HostStatus.ICMP_BLOCKED -> c.warningSubtle
        else -> c.surfaceAlt
    }
}
