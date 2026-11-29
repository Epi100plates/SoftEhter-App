package org.softether.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.softether.android.AppViewModel
import org.softether.android.ProfileStore
import org.softether.android.R
import org.softether.android.SeConfig
import org.softether.android.VpnPhase
import org.softether.android.formatBytes
import org.softether.android.formatDuration
import org.softether.android.formatRate
import org.softether.android.vpnPhaseLabel
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.InfoRow
import org.softether.android.ui.components.Metric
import org.softether.android.ui.components.NoticeBanner
import org.softether.android.ui.components.NoticeTone
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.StatusDot
import org.softether.android.ui.components.TopBarAction
import org.softether.android.ui.phaseColor
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// The home screen answers three questions before anything else: is the tunnel
// up, which profile is it using, and what is the one action available now.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(
    vm: AppViewModel,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
    onManageProfiles: () -> Unit,
) {
    val c = LocalAppColors.current
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerSummaries by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // The sheet names the server and hub of every profile, not just the current
    // one: two profiles can differ only by hub. Decryption + CFG parse is IO work.
    LaunchedEffect(pickerOpen, vm.entries.map { it.id }) {
        if (pickerOpen) {
            pickerSummaries = withContext(Dispatchers.IO) {
                vm.entries.associate { e -> e.id to endpointOf(vm.profileText(e.id)) }
            }
        }
    }

    val phase = vm.phase
    val activeLabel = vm.activeProfileLabel
    val currentLabel = vm.currentProfileLabel()
    val connectedOther = vm.activeProfileId.isNotEmpty() && vm.activeProfileId != vm.curId

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = "Connection",
            actions = {
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_diagnostics),
                    description = "Open diagnostics",
                    onClick = onOpenDiagnostics,
                )
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_settings),
                    description = "Open settings",
                    onClick = onOpenSettings,
                )
            },
        )

        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = AppSpace.contentMax)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpace.screenH),
        ) {
            Spacer(Modifier.height(AppSpace.xxl))

            // ---- profile selector ------------------------------------------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button) { pickerOpen = true }
                    .padding(vertical = AppSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("PROFILE", style = AppType.overline, color = c.inkMuted)
                    Spacer(Modifier.height(AppSpace.xxs))
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val cfg = vm.cfg
                    if (cfg.host.isNotEmpty()) {
                        Text(
                            text = "${cfg.host}:${cfg.port} · ${cfg.hub.ifEmpty { "no hub" }}",
                            style = AppType.monoSmall,
                            color = c.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            "No server configured — open the profile to set one",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted,
                        )
                    }
                }
                Spacer(Modifier.width(AppSpace.s))
                Icon(
                    painter = painterResource(R.drawable.ic_ui_chevron_right),
                    contentDescription = null,
                    tint = c.inkMuted,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.height(AppSpace.xxxl))

            // ---- status -----------------------------------------------------
            Text("STATUS", style = AppType.overline, color = c.inkMuted)
            Spacer(Modifier.height(AppSpace.s))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(phaseColor(phase), size = 10.dp)
                Spacer(Modifier.width(AppSpace.m))
                Text(
                    text = vpnPhaseLabel(phase),
                    style = MaterialTheme.typography.headlineLarge,
                    color = c.ink,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(AppSpace.xs))
            Text(
                text = statusDetail(vm),
                style = MaterialTheme.typography.bodyMedium,
                color = c.inkSecondary,
            )

            if (phase == VpnPhase.Reconnecting && vm.retryInSec > 0L) {
                Spacer(Modifier.height(AppSpace.s))
                Text(
                    text = "Next attempt in ${vm.retryInSec}s",
                    style = AppType.mono,
                    color = c.warning,
                )
            }

            if (phase == VpnPhase.Error && vm.lastError.isNotEmpty()) {
                Spacer(Modifier.height(AppSpace.m))
                NoticeBanner(
                    tone = NoticeTone.Danger,
                    title = "Last error",
                    body = vm.lastError,
                )
            }

            if (connectedOther) {
                Spacer(Modifier.height(AppSpace.m))
                NoticeBanner(
                    tone = NoticeTone.Info,
                    title = "Another profile is connected",
                    body = "$activeLabel is carrying the tunnel. Connecting starts $currentLabel instead.",
                )
            }

            Spacer(Modifier.height(AppSpace.xl))

            val buttonLabel = when (phase) {
                VpnPhase.Connected -> "Disconnect"
                VpnPhase.Connecting, VpnPhase.Reconnecting -> "Cancel"
                else -> if (connectedOther) "Connect $currentLabel" else "Connect"
            }
            val buttonEnabled = when (phase) {
                VpnPhase.Connecting, VpnPhase.Reconnecting -> true
                VpnPhase.Connected -> true
                else -> vm.cfg.host.isNotEmpty()
            }
            val primaryAction = {
                when (phase) {
                    VpnPhase.Connected -> onDisconnect()
                    VpnPhase.Connecting, VpnPhase.Reconnecting -> onDisconnect()
                    else -> onConnect()
                }
            }
            AppButton(
                text = buttonLabel,
                onClick = primaryAction,
                enabled = buttonEnabled,
                modifier = Modifier.fillMaxWidth(),
                variant = if (phase == VpnPhase.Connected ||
                    phase == VpnPhase.Connecting || phase == VpnPhase.Reconnecting
                ) ButtonVariant.Secondary else ButtonVariant.Primary,
            )
            if (!buttonEnabled) {
                Spacer(Modifier.height(AppSpace.s))
                Text(
                    "Set a server in the profile before connecting.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.warning,
                )
            }

            Spacer(Modifier.height(AppSpace.xxxl))

            // ---- tunnel parameters -----------------------------------------
            SectionHeader("Tunnel")
            Spacer(Modifier.height(AppSpace.s))
            InfoRow("IPv4 address", vm.tunnelIp4.ifEmpty { "—" })
            if (vm.cfg.useIpv6 || vm.tunnelIp6.isNotEmpty()) {
                InfoRow(
                    "IPv6 address",
                    vm.tunnelIp6.ifEmpty {
                        if (phase == VpnPhase.Connected) "waiting for advertisement" else "—"
                    },
                )
            }
            val dns = if (vm.tunnelDns.isNotEmpty()) {
                vm.tunnelDns.joinToString(", ")
            } else {
                listOf(vm.cfg.dns1, vm.cfg.dns2, vm.cfg.dns6).filter { it.isNotEmpty() }
                    .joinToString(", ").ifEmpty { "—" }
            }
            InfoRow("DNS", dns)
            InfoRow(
                "Connected for",
                if (phase == VpnPhase.Connected) formatDuration(vm.connectedForMs) else "—",
            )

            Spacer(Modifier.height(AppSpace.xxl))

            // ---- traffic ----------------------------------------------------
            SectionHeader("Traffic")
            Spacer(Modifier.height(AppSpace.m))
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.l)) {
                Metric(
                    label = "Sent",
                    value = vm.traffic?.txBytes?.let { formatBytes(it) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                Metric(
                    label = "Received",
                    value = vm.traffic?.rxBytes?.let { formatBytes(it) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(AppSpace.m))
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.l)) {
                RateCell(
                    up = true,
                    value = if (phase == VpnPhase.Connected) formatRate(vm.txRate) else "—",
                    modifier = Modifier.weight(1f),
                )
                RateCell(
                    up = false,
                    value = if (phase == VpnPhase.Connected) formatRate(vm.rxRate) else "—",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(AppSpace.s))
            Text(
                text = when {
                    vm.traffic == null -> "Transfer counters appear while the tunnel is up."
                    vm.trafficSource == "app" ->
                        "Counted from this app's network counters since the session was detected."
                    vm.trafficSource.isNotEmpty() ->
                        "Counted on ${vm.trafficSource} since the tunnel came up."
                    else -> "Transfer counters appear while the tunnel is up."
                },
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
            )

            Spacer(Modifier.height(AppSpace.xxl))
            Hairline()

            // ---- diagnostics ------------------------------------------------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenDiagnostics() }
                    .heightIn(min = 64.dp)
                    .padding(vertical = AppSpace.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_diagnostics),
                    contentDescription = null,
                    tint = c.inkSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(AppSpace.m))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Diagnostics", style = MaterialTheme.typography.bodyMedium, color = c.ink)
                    Text(
                        "Engine state, interface, DNS and logs",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_ui_chevron_right),
                    contentDescription = null,
                    tint = c.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.height(AppSpace.xxl))
        }
    }

    if (pickerOpen) {
        ModalBottomSheet(
            onDismissRequest = { pickerOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = c.surface,
            contentColor = c.ink,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.screenH)
                    .padding(bottom = AppSpace.xxl),
            ) {
                Text(
                    "Choose a profile",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.ink,
                )
                Spacer(Modifier.height(AppSpace.s))
                Text(
                    "The tunnel keeps running while you browse; connecting uses the selected profile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
                Spacer(Modifier.height(AppSpace.m))
                for (e in vm.entries) {
                    val selected = e.id == vm.curId
                    val running = e.id == vm.activeProfileId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button) {
                                vm.switchProfile(e.id)
                                pickerOpen = false
                            }
                            .padding(vertical = AppSpace.m)
                            .heightIn(min = AppSpace.touch),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.width(20.dp)) {
                            if (selected) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_check),
                                    contentDescription = "Selected",
                                    tint = c.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(AppSpace.s))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                ProfileStore.displayName(e),
                                style = MaterialTheme.typography.bodyLarge,
                                color = c.ink,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            )
                            Text(
                                pickerSummaries[e.id] ?: "Reading…",
                                style = AppType.monoSmall,
                                color = c.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (running) {
                                Text(
                                    "Currently connected",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.success,
                                )
                            }
                        }
                    }
                    Hairline()
                }
                Spacer(Modifier.height(AppSpace.m))
                AppButton(
                    text = "Manage profiles",
                    onClick = {
                        pickerOpen = false
                        onManageProfiles()
                    },
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun statusDetail(vm: AppViewModel): String {
    val cfg = vm.cfg
    val endpoint = if (cfg.host.isNotEmpty()) "${cfg.host}:${cfg.port} · ${cfg.hub}" else "no server configured"
    return when (vm.phase) {
        VpnPhase.Connected -> if (vm.activeProfileId.isNotEmpty() && vm.activeProfileId != vm.curId) {
            "Tunnel is up with ${vm.activeProfileLabel.ifEmpty { "another profile" }}."
        } else {
            "Tunnel to $endpoint"
        }
        VpnPhase.Connecting -> vm.statusText.ifEmpty { "Negotiating with $endpoint" }
        VpnPhase.Reconnecting -> vm.lastError.ifEmpty { "The session dropped; waiting to redial." }
        VpnPhase.Error -> vm.lastError.ifEmpty { "The engine reported a failure without a message." }
        VpnPhase.Disconnected -> "No active tunnel. $endpoint"
        VpnPhase.NoProfile -> "No profile is configured."
    }
}

// Server, port and hub of a stored profile, for the picker sheet. Parsing runs on
// the IO dispatcher; an unreadable profile still gets a row instead of a blank.
private fun endpointOf(cfgText: String): String {
    if (cfgText.isBlank()) return "No server configured"
    val cfg = runCatching { SeConfig.fromCfg(cfgText) }.getOrNull() ?: return "Unreadable profile"
    if (cfg.host.isEmpty()) return "No server configured"
    return "${cfg.host}:${cfg.port} · ${cfg.hub.ifEmpty { "no hub" }}"
}

@Composable
private fun RateCell(up: Boolean, value: String, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(
                if (up) R.drawable.ic_ui_arrow_up else R.drawable.ic_ui_arrow_down,
            ),
            contentDescription = if (up) "Upload rate" else "Download rate",
            tint = c.inkMuted,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(AppSpace.xs))
        Text(
            text = value,
            style = AppType.monoMedium,
            color = c.inkSecondary,
            maxLines = 1,
        )
    }
}
