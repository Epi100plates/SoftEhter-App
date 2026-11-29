package org.softether.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.AppliedRoutes
import org.softether.android.DnsProbe
import org.softether.android.DnsResult
import org.softether.android.DnsWire
import org.softether.android.LogRing
import org.softether.android.MonitorEngine
import org.softether.android.MonitorStore
import org.softether.android.NativePing
import org.softether.android.ProfileStore
import org.softether.android.R
import org.softether.android.SeConfig
import org.softether.android.SeNative
import org.softether.android.formatConnInfo
import org.softether.android.ui.components.ActionBar
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.InfoRow
import org.softether.android.ui.components.NoticeBanner
import org.softether.android.ui.components.NoticeTone
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.SegmentedFilter
import org.softether.android.ui.components.StatusDot
import org.softether.android.ui.components.StatusLine
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

private const val LOG_RENDER_CAP = 200

private data class EngineSnap(
    val coreVersion: String,
    val handle: Long,
    val status: Int,
    val statusText: String,
    val lastError: String,
    val negotiating: String,
    val retryInSec: Long,
    val negotiatedIp: String,
    val connInfo: List<String>,
) {
    val statusName: String
        get() = when (status) {
            SeNative.STATUS_CONNECTING -> "CONNECTING"
            SeNative.STATUS_CONFIG_OK -> "CONFIG_OK"
            SeNative.STATUS_CONFIG_ERROR -> "CONFIG_ERROR"
            SeNative.STATUS_DISCONNECTED -> "DISCONNECTED"
            else -> "no session"
        }
}

private data class DiagSnap(
    val engine: EngineSnap,
    val applied: AppliedRoutes.Snapshot?,
    val appliedAgeMs: Long,
    val systemDns: List<String>,
    val profileLabel: String,
    val profileId: String,
    val logs: List<LogRing.Entry>,
    val icmpSupported: Boolean?,
)

private fun pollSnapshot(context: Context): DiagSnap {
    val h = SeNative.handle
    val applied = AppliedRoutes.current
    val dl = SeNative.retryDeadlineMs
    val now = SystemClock.elapsedRealtime()
    val retrySec = if (dl > 0L) ((dl - now + 999) / 1000) else -1L

    val activeId = SeNative.activeProfileId
    val curId = runCatching { ProfileStore.currentId(context) }.getOrDefault("")
    val id = applied?.profileId?.takeIf { it.isNotEmpty() }
        ?: activeId.takeIf { it.isNotEmpty() }
        ?: curId
    val label = runCatching {
        ProfileStore.all(context).find { it.id == id }?.let { ProfileStore.displayName(it) }
    }.getOrNull().orEmpty()

    return DiagSnap(
        engine = EngineSnap(
            coreVersion = SeNative.coreVersion,
            handle = h,
            status = if (h != 0L) runCatching { SeNative.nativeGetStatus(h) }.getOrDefault(-1) else -1,
            statusText = if (h != 0L) runCatching { SeNative.nativeGetStatusText(h) }.getOrDefault("") else "",
            lastError = SeNative.lastError,
            negotiating = SeNative.negotiating,
            retryInSec = retrySec,
            negotiatedIp = SeNative.negotiatedIp,
            connInfo = if (h != 0L) {
                runCatching { SeNative.nativeGetConnInfo(h)?.toList() }.getOrNull().orEmpty()
            } else {
                emptyList()
            },
        ),
        applied = applied,
        appliedAgeMs = if (applied != null) now - applied.atElapsedMs else -1L,
        systemDns = DnsProbe.systemDnsServers(context),
        profileLabel = label,
        profileId = id,
        logs = LogRing.snapshot(),
        icmpSupported = runCatching { NativePing.supported() }.getOrDefault(false),
    )
}

private fun pollSnapshotLite(context: Context): DiagSnap {
    val id = AppliedRoutes.current?.profileId?.takeIf { it.isNotEmpty() }
        ?: SeNative.activeProfileId.ifEmpty { runCatching { ProfileStore.currentId(context) }.getOrDefault("") }
    val label = runCatching {
        ProfileStore.all(context).find { it.id == id }?.let { ProfileStore.displayName(it) }
    }.getOrNull().orEmpty()
    return DiagSnap(
        engine = EngineSnap(
            coreVersion = SeNative.coreVersion,
            handle = SeNative.handle,
            status = -1,
            statusText = "",
            lastError = SeNative.lastError,
            negotiating = SeNative.negotiating,
            retryInSec = -1L,
            negotiatedIp = SeNative.negotiatedIp,
            connInfo = emptyList(),
        ),
        applied = AppliedRoutes.current,
        appliedAgeMs = -1L,
        systemDns = emptyList(),
        profileLabel = label,
        profileId = id,
        logs = emptyList(),
        icmpSupported = null,
    )
}

@Composable
private fun rememberDiagSnapshot(): MutableState<DiagSnap> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = remember { mutableStateOf(pollSnapshotLite(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            val s = withContext(Dispatchers.IO) { pollSnapshot(context) }
            state.value = s
            delay(1000)
        }
    }
    return state
}

private data class DnsRun(val title: String, val results: List<DnsResult>)

// Diagnostics is for an operator: real values from the live engine, grouped so a
// failing layer can be found without reading the whole page.
@Composable
fun DiagnosticsScreen(cfgText: String, onBack: () -> Unit, onExportLog: (String) -> Unit) {
    val c = LocalAppColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val snap = rememberDiagSnapshot()
    val s = snap.value

    var cfg by remember(cfgText) { mutableStateOf<SeConfig?>(null) }
    LaunchedEffect(cfgText) {
        cfg = withContext(Dispatchers.IO) {
            runCatching { SeConfig.fromCfg(cfgText) }.getOrNull() ?: SeConfig()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(title = "Diagnostics", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = AppSpace.contentMax)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpace.screenH),
        ) {
            Spacer(Modifier.height(AppSpace.l))
            val engine = s.engine
            val connected = engine.handle != 0L
            StatusLine(
                color = if (connected) c.success else if (engine.lastError.isNotEmpty()) c.danger else c.inkMuted,
                label = if (connected) "Session established" else if (engine.negotiating.isNotEmpty()) "Negotiating" else "No session",
                detail = if (engine.negotiating.isNotEmpty()) engine.negotiating else null,
            )
            Spacer(Modifier.height(AppSpace.m))
            InfoRow("Profile", s.profileLabel.ifEmpty { s.profileId.ifEmpty { "unknown" } }, mono = false)
            InfoRow(
                "Server",
                cfg?.let { c0 ->
                    if (c0.host.isEmpty()) "not configured" else "${c0.host}:${c0.port} · ${c0.hub}"
                } ?: "reading…",
            )
            InfoRow("Assigned address", engine.negotiatedIp.ifEmpty { "—" })
            if (engine.lastError.isNotEmpty()) {
                Spacer(Modifier.height(AppSpace.s))
                NoticeBanner(NoticeTone.Danger, "Last error", body = engine.lastError)
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Engine")
            Spacer(Modifier.height(AppSpace.s))
            InfoRow("Core version", engine.coreVersion.ifEmpty { "not initialized" })
            InfoRow("Handle", if (engine.handle != 0L) engine.handle.toString() else "0")
            InfoRow(
                "Status",
                if (engine.handle != 0L) "${engine.status} · ${engine.statusName}" else "no handle",
            )
            InfoRow("Status text", engine.statusText.ifEmpty { "—" }, mono = false)
            if (engine.retryInSec >= 0L) InfoRow("Next attempt", "in ${engine.retryInSec}s")
            InfoRow("Last error", engine.lastError.ifEmpty { "none" }, mono = false)
            if (engine.connInfo.isNotEmpty()) {
                val text = formatConnInfo(engine.connInfo.toTypedArray())
                if (text.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpace.s))
                    Text("Connection details", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                    Text(text, style = AppType.monoSmall, color = c.inkSecondary)
                }
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("VPN interface")
            Spacer(Modifier.height(AppSpace.s))
            val a = s.applied
            if (a == null) {
                NoticeBanner(
                    NoticeTone.Info,
                    "No interface established",
                    body = "Nothing is configured: no address, route or resolver is applied.",
                )
            } else {
                InfoRow("Configured", if (s.appliedAgeMs >= 0L) "${s.appliedAgeMs / 1000}s ago" else "just now")
                InfoRow("Addresses", a.addresses.joinToString(", ").ifEmpty { "none" })
                InfoRow("DNS applied", a.dns.joinToString(", ").ifEmpty { "none" })
                InfoRow(
                    "Automatic routes",
                    "IPv4 " + (if (a.autoV4) "on" else "off") +
                        " · IPv6 " + when {
                            (cfg?.useIpv6 != true) -> "off (disabled in profile)"
                            a.autoV6 -> "on"
                            else -> "off"
                        },
                )
                PrefixRow("Routed IPv4", a.routedV4)
                PrefixRow("Routed IPv6", a.routedV6)
                PrefixRow("Manual IPv4", a.manualV4)
                PrefixRow("Manual IPv6", a.manualV6)
                PrefixRow("Bypassed IPv4", a.ignoredV4)
                PrefixRow("Bypassed IPv6", a.ignoredV6)
                InfoRow(
                    "Across reconnect",
                    if (a.reused) "interface reused from the previous session" else "rebuilt for this session",
                    mono = false,
                )
            }

            Spacer(Modifier.height(AppSpace.xxl))
            DnsSection(cfg, s)

            Spacer(Modifier.height(AppSpace.xxl))
            ReachabilitySection(s)

            Spacer(Modifier.height(AppSpace.xxl))
            LogsSection(s, onExportLog = onExportLog)

            Spacer(Modifier.height(AppSpace.xxl))
            MonitoringSummary()

            Spacer(Modifier.height(AppSpace.xxl))
        }
    }
}

// A prefix list can hold 30+ entries; show a short preview and let the operator
// open the full list instead of turning the page into a wall of CIDRs.
@Composable
private fun PrefixRow(label: String, values: List<String>) {
    val c = LocalAppColors.current
    var expanded by remember(label, values.size) { mutableStateOf(false) }
    if (values.isEmpty()) {
        InfoRow(label, "none")
        return
    }
    val shown = if (expanded) values else values.take(4)
    InfoRow(label, shown.joinToString(", ") + if (!expanded && values.size > shown.size) ", …" else "")
    if (values.size > 4) {
        Text(
            text = if (expanded) "Show fewer" else "Show all ${values.size}",
            style = MaterialTheme.typography.labelLarge,
            color = c.accent,
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { expanded = !expanded }
                .padding(vertical = AppSpace.xs, horizontal = AppSpace.xs)
                .padding(start = 124.dp),
        )
    }
}

@Composable
private fun DnsSection(cfg: SeConfig?, s: DiagSnap) {
    val c = LocalAppColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    SectionHeader("DNS lookup")
    Spacer(Modifier.height(AppSpace.s))
    InfoRow("Interface resolvers", s.applied?.dns?.joinToString(", ").orEmpty().ifEmpty { "none applied" })
    InfoRow("Network resolvers", s.systemDns.joinToString(", ").ifEmpty { "not reported" })
    InfoRow(
        "Profile resolvers",
        cfg?.let { listOf(it.dns1, it.dns2, it.dns6).filter { v -> v.isNotEmpty() }.joinToString(", ") }
            .orEmpty().ifEmpty { "none configured" },
    )
    Spacer(Modifier.height(AppSpace.s))

    var name by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var runs by remember { mutableStateOf(listOf<DnsRun>()) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(cfg, s.applied, s.systemDns.joinToString(",")) {
        if (server.isEmpty()) {
            server = s.applied?.dns?.firstOrNull()
                ?: listOfNotNull(cfg?.dns1, cfg?.dns2).firstOrNull { it.isNotEmpty() }
                ?: s.systemDns.firstOrNull()
                ?: ""
        }
        if (name.isEmpty()) {
            val h = cfg?.host.orEmpty()
            if (h.isNotEmpty() && !h.contains(':') && h.any { it.isLetter() } &&
                !h.matches(Regex("[0-9.]+"))
            ) {
                name = h
            }
        }
    }

    fun run(label: String, block: suspend () -> List<DnsResult>) {
        scope.launch {
            busy = true
            val res = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { e ->
                    listOf(DnsResult(name, "", false, emptyList(), 0L, "${e.javaClass.simpleName}: ${e.message}"))
                }
            }
            runs = (listOf(DnsRun(label, res)) + runs).take(8)
            busy = false
        }
    }

    AppTextField(
        value = name,
        onValueChange = { name = it },
        label = "Name to resolve",
        placeholder = "example.com",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    Spacer(Modifier.height(AppSpace.s))
    AppTextField(
        value = server,
        onValueChange = { server = it },
        label = "Resolver (IPv4 or IPv6 literal)",
        mono = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    Spacer(Modifier.height(AppSpace.s))
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.s)) {
        AppButton(
            text = if (busy) "Resolving…" else "Resolve",
            onClick = { run("A/AAAA via $server") { DnsProbe.queryBoth(server.trim(), name.trim()) } },
            enabled = !busy && name.isNotBlank() && server.isNotBlank(),
            modifier = Modifier.weight(1f),
        )
        AppButton(
            text = "System resolver",
            onClick = { run("system resolver") { listOf(DnsProbe.querySystem(name.trim(), context)) } },
            enabled = !busy && name.isNotBlank(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(AppSpace.xs))
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.s)) {
        AppButton(
            text = "Profile resolver",
            onClick = {
                val srv = listOfNotNull(cfg?.dns1, cfg?.dns2).firstOrNull { it.isNotEmpty() }
                if (srv == null) {
                    runs = listOf(
                        DnsRun("profile resolver", listOf(DnsResult(name, "", false, emptyList(), 0L, "no resolver configured")))
                    ) + runs
                } else {
                    run("A/AAAA via $srv") { DnsProbe.queryBoth(srv, name.trim()) }
                }
            },
            enabled = !busy && name.isNotBlank(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
        AppButton(
            text = "Hub resolver",
            onClick = {
                val srv = AppliedRoutes.current?.dns?.firstOrNull()
                if (srv == null) {
                    runs = listOf(
                        DnsRun("hub resolver", listOf(DnsResult(name, "", false, emptyList(), 0L, "no resolver applied")))
                    ) + runs
                } else {
                    run("A/AAAA via $srv") { DnsProbe.queryBoth(srv, name.trim()) }
                }
            },
            enabled = !busy && name.isNotBlank(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
    }

    for (r in runs) {
        Spacer(Modifier.height(AppSpace.m))
        Text(r.title, style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
        for (res in r.results) {
            val fam = when {
                res.addresses.any { it.contains(':') } -> "AAAA"
                res.addresses.isNotEmpty() -> "A"
                else -> ""
            }
            val head = buildString {
                if (fam.isNotEmpty()) append(fam).append(" · ")
                append(if (res.ok) "ok" else "failed")
                append(" · ")
                append(res.elapsedMs)
                append(" ms · ")
                append(res.server.ifEmpty { "?" })
            }
            Text(head, style = AppType.monoSmall, color = if (res.ok) c.ink else c.danger)
            if (res.ok) {
                for (addr in res.addresses) {
                    Text(
                        addr,
                        style = AppType.monoSmall,
                        color = c.inkSecondary,
                        modifier = Modifier.padding(start = AppSpace.l),
                    )
                }
            } else if (res.error.isNotEmpty()) {
                Text(res.error, style = MaterialTheme.typography.bodySmall, color = c.danger)
            }
        }
    }
}

@Composable
private fun ReachabilitySection(s: DiagSnap) {
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()
    SectionHeader("Reachability")
    Spacer(Modifier.height(AppSpace.s))
    InfoRow(
        "ICMP socket",
        when (s.icmpSupported) {
            null -> "checking…"
            true -> "available"
            false -> "not permitted on this device"
        },
        mono = false,
    )

    var target by remember { mutableStateOf("") }
    var pingMsg by remember { mutableStateOf("") }
    var pingBusy by remember { mutableStateOf(false) }
    Spacer(Modifier.height(AppSpace.s))
    AppTextField(
        value = target,
        onValueChange = { target = it },
        label = "Ping target",
        placeholder = "10.0.0.1 or 2001:db8::1",
        mono = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        trailing = {
            AppButton(
                text = if (pingBusy) "…" else "Ping",
                onClick = {
                    pingBusy = true
                    pingMsg = ""
                    scope.launch {
                        val t = target.trim()
                        val msg = withContext(Dispatchers.IO) {
                            val addr = runCatching { DnsWire.parseServerLiteral(t) }.getOrNull()
                            if (addr == null) {
                                "invalid address: '$t' is not an IPv4 or IPv6 literal"
                            } else {
                                val rtt = if (addr is Inet4Address) NativePing.ping4(t, 3000)
                                else NativePing.ping6(t, 3000)
                                if (rtt >= 0) "$t answered in $rtt ms"
                                else {
                                    val why = NativePing.lastError()
                                    "$t: ${NativePing.describe(rtt)}" + if (why.isNotEmpty()) " — $why" else ""
                                }
                            }
                        }
                        pingMsg = msg
                        pingBusy = false
                    }
                },
                enabled = !pingBusy && target.isNotBlank(),
                variant = ButtonVariant.Quiet,
            )
        },
    )
    if (pingMsg.isNotEmpty()) {
        Spacer(Modifier.height(AppSpace.xs))
        Text(pingMsg, style = AppType.monoSmall, color = c.inkSecondary)
    }

    var tcpHost by remember { mutableStateOf("") }
    var tcpPort by remember { mutableStateOf("") }
    var tcpMsg by remember { mutableStateOf("") }
    var tcpBusy by remember { mutableStateOf(false) }
    Spacer(Modifier.height(AppSpace.m))
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.s)) {
        AppTextField(
            value = tcpHost,
            onValueChange = { tcpHost = it },
            label = "TCP host",
            mono = true,
            modifier = Modifier.weight(2f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        AppTextField(
            value = tcpPort,
            onValueChange = { v -> tcpPort = v.filter(Char::isDigit).take(5) },
            label = "Port",
            mono = true,
            modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    Spacer(Modifier.height(AppSpace.s))
    AppButton(
        text = if (tcpBusy) "Probing…" else "TCP probe",
        onClick = {
            tcpBusy = true
            tcpMsg = ""
            val host = tcpHost.trim()
            val port = tcpPort.toIntOrNull()
            scope.launch {
                val msg = withContext(Dispatchers.IO) {
                    if (port == null || port !in 1..65535) "invalid port '$tcpPort'"
                    else tcpProbe(host, port, 3000)
                }
                tcpMsg = msg
                tcpBusy = false
            }
        },
        enabled = !tcpBusy && tcpHost.isNotBlank() && tcpPort.isNotBlank(),
        variant = ButtonVariant.Secondary,
    )
    if (tcpMsg.isNotEmpty()) {
        Spacer(Modifier.height(AppSpace.xs))
        Text(tcpMsg, style = AppType.monoSmall, color = c.inkSecondary)
    }
}

// Plain socket connect with a timeout: no VpnService.protect(), so the probe
// follows the device routing exactly like the ping and DNS probes do.
private fun tcpProbe(host: String, port: Int, timeoutMs: Int): String {
    val addr = runCatching { InetAddress.getByName(host) }.getOrElse {
        return "cannot resolve '$host': ${it.message ?: it.javaClass.simpleName}"
    }
    val t0 = System.nanoTime()
    var sock: Socket? = null
    return try {
        sock = Socket()
        sock.connect(InetSocketAddress(addr, port), timeoutMs)
        val ms = (System.nanoTime() - t0) / 1_000_000L
        "$host:$port connected in $ms ms"
    } catch (e: Exception) {
        "$host:$port: ${e.javaClass.simpleName}: ${e.message ?: "failed"}"
    } finally {
        runCatching { sock?.close() }
    }
}

@Composable
private fun LogsSection(s: DiagSnap, onExportLog: (String) -> Unit) {
    val c = LocalAppColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var level by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var copyMsg by remember { mutableStateOf("") }
    var clearAsk by remember { mutableStateOf(false) }

    val levels = listOf("All", "Info", "Warn", "Error")
    val filtered = s.logs.filter { e ->
        val okLevel = when (level) {
            1 -> e.level == 'I'
            2 -> e.level == 'W'
            3 -> e.level == 'E'
            else -> true
        }
        val okText = query.isBlank() ||
            e.text.contains(query, ignoreCase = true) ||
            e.tag.contains(query, ignoreCase = true)
        okLevel && okText
    }
    val shown = filtered.takeLast(LOG_RENDER_CAP)
    val text = shown.joinToString("\n") {
        String.format(
            java.util.Locale.US,
            "%1\$tT.%1\$tL %2\$s %3\$s: %4\$s",
            it.atMillis, it.level, it.tag, it.text,
        )
    }

    SectionHeader("Logs")
    Spacer(Modifier.height(AppSpace.s))
    Text(
        "${s.logs.size} entries in the ring · ${filtered.size} match the filter",
        style = AppType.monoSmall,
        color = c.inkMuted,
    )
    Spacer(Modifier.height(AppSpace.s))
    SegmentedFilter(
        options = levels.mapIndexed { i, label ->
            label to when (i) {
                1 -> s.logs.count { it.level == 'I' }
                2 -> s.logs.count { it.level == 'W' }
                3 -> s.logs.count { it.level == 'E' }
                else -> s.logs.size
            }
        },
        selectedIndex = level,
        onSelect = { level = it },
    )
    Spacer(Modifier.height(AppSpace.s))
    AppTextField(
        value = query,
        onValueChange = { query = it },
        label = "Search",
        placeholder = "Text or tag",
    )
    Spacer(Modifier.height(AppSpace.s))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(MaterialTheme.shapes.small)
            .background(c.surfaceSunken),
    ) {
        val scroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(AppSpace.s),
        ) {
            Text(
                text = text.ifEmpty { "No matching entries." },
                style = AppType.monoSmall,
                color = c.inkSecondary,
            )
        }
        LaunchedEffect(shown.size, level, query) { scroll.scrollTo(scroll.maxValue) }
    }
    Spacer(Modifier.height(AppSpace.s))
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.s)) {
        AppButton(
            text = "Copy",
            onClick = {
                scope.launch {
                    val clip = withContext(Dispatchers.IO) {
                        shown.joinToString("\n") {
                            String.format(
                                java.util.Locale.US,
                                "%1\$tT.%1\$tL %2\$s %3\$s: %4\$s",
                                it.atMillis, it.level, it.tag, it.text,
                            )
                        }
                    }
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    if (cm == null) {
                        copyMsg = "Clipboard unavailable."
                    } else {
                        cm.setPrimaryClip(ClipData.newPlainText("SoftEther VPN log", clip))
                        copyMsg = "Copied ${shown.size} entries."
                    }
                }
            },
            enabled = shown.isNotEmpty(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
        AppButton(
            text = "Export",
            onClick = {
                scope.launch {
                    val full = withContext(Dispatchers.IO) { LogRing.export() }
                    onExportLog(full)
                }
            },
            enabled = s.logs.isNotEmpty(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
        AppButton(
            text = "Clear",
            onClick = { clearAsk = true },
            enabled = s.logs.isNotEmpty(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
    }
    if (copyMsg.isNotEmpty()) {
        Spacer(Modifier.height(AppSpace.xs))
        Text(copyMsg, style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
    }

    if (clearAsk) {
        AppDialog(
            title = "Clear the log?",
            onDismiss = { clearAsk = false },
            confirmLabel = "Clear",
            onConfirm = {
                clearAsk = false
                scope.launch {
                    withContext(Dispatchers.IO) { LogRing.clear() }
                    copyMsg = "Log cleared."
                }
            },
            destructive = true,
            content = { Text("Every application log entry on this device is removed. Exported copies are not affected.") },
        )
    }
}

// Host monitoring lives in another module; this is a summary, not a second
// monitoring screen. A broken store must only cost this section.
@Composable
private fun MonitoringSummary() {
    val c = LocalAppColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val running by MonitorEngine.running.collectAsState()
    val runtimes by MonitorEngine.runtimes.collectAsState()
    val lastReason by MonitorEngine.lastReason.collectAsState()

    var hosts by remember { mutableStateOf<List<org.softether.android.MonitorHost>>(emptyList()) }
    var readError by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            withContext(Dispatchers.IO) {
                val r = runCatching { MonitorStore.hosts(context) }
                readError = r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }.orEmpty()
                hosts = r.getOrDefault(emptyList())
            }
            delay(2000)
        }
    }

    SectionHeader("Host monitoring")
    Spacer(Modifier.height(AppSpace.s))
    if (readError.isNotEmpty()) {
        InfoRow("Host store", "unreadable — $readError", mono = false)
        return
    }
    val statuses = hosts.map { runtimes[it.id]?.status ?: org.softether.android.HostStatus.UNKNOWN }
    InfoRow("Hosts", "${hosts.size} configured · ${hosts.count { it.enabled }} enabled")
    InfoRow(
        "Status",
        "up ${statuses.count { it == org.softether.android.HostStatus.UP }} · " +
            "down ${statuses.count { it == org.softether.android.HostStatus.DOWN }} · " +
            "unknown ${statuses.count { it == org.softether.android.HostStatus.UNKNOWN }}",
    )
    InfoRow(
        "Engine",
        (if (running) "running" else "stopped") + if (lastReason.isNotEmpty()) " · $lastReason" else "",
        mono = false,
    )
}

