package org.softether.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

// Diagnostics page: every value below is read from the live engine, the applied
// interface snapshot, the profile CFG or a probe that was really executed — no
// placeholder rows. All blocking work runs on Dispatchers.IO from the screen's
// coroutine scope; composition only renders the polled snapshot.

private const val LOG_RENDER_CAP = 200

// Polled state of the engine and the applied interface.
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
    // null until the first poll has asked the native ping library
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

@Composable
private fun rememberDiagSnapshot(): MutableState<DiagSnap> {
    val context = LocalContext.current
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

// Cheap first frame: volatile fields and a prefs read only, no native
// status/conninfo call.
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

// One executed DNS check: a label for the button that ran it plus its results.
private data class DnsRun(val title: String, val results: List<DnsResult>)

@Composable
fun DiagnosticsScreen(cfgText: String, onBack: () -> Unit, onExportLog: (String) -> Unit) {
    val snap = rememberDiagSnapshot()
    val s = snap.value

    // profile CFG: parsed off the main thread (native CFG parse)
    var cfg by remember(cfgText) { mutableStateOf<SeConfig?>(null) }
    LaunchedEffect(cfgText) {
        cfg = withContext(Dispatchers.IO) {
            runCatching { SeConfig.fromCfg(cfgText) }.getOrNull() ?: SeConfig()
        }
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(
                "Diagnostics",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        EngineSection(s)
        HorizontalDivider()
        InterfaceSection(s)
        HorizontalDivider()
        ConnectionSection(cfg, s)
        HorizontalDivider()
        DnsSection(cfg, s)
        HorizontalDivider()
        MonitoringSection()
        HorizontalDivider()
        ReachabilitySection(s)
        HorizontalDivider()
        LogsSection(s, onExportLog = onExportLog)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
}

// One labelled fact: the label is small, the value wraps (long values scroll the
// page instead of being clipped).
@Composable
private fun KV(label: String, value: String, mono: Boolean = false) {
    if (value.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
        )
    }
}

@Composable
private fun EngineSection(s: DiagSnap) {
    val e = s.engine
    SectionTitle("Engine")
    KV("Core version", e.coreVersion.ifEmpty { "not initialized (no connect attempt yet)" })
    KV(
        "Native library",
        if (e.coreVersion.isNotEmpty()) "loaded, Mayaqua/Cedar initialized"
        else "not initialized — core version is only readable after initOnce()",
    )
    KV("Active handle", if (e.handle != 0L) e.handle.toString() else "0 (no session)")
    KV(
        "Handle status",
        if (e.handle != 0L) "${e.status} ${e.statusName}" else "no handle",
    )
    KV("Status text", e.statusText.ifEmpty { if (e.handle != 0L) "—" else "no running handle" })
    if (e.handle == 0L && e.negotiating.isNotEmpty()) KV("Dialing", e.negotiating)
    if (e.retryInSec >= 0L) KV("Next attempt", "in ${e.retryInSec}s")
    KV("Last error", e.lastError.ifEmpty { "none" })
}

@Composable
private fun InterfaceSection(s: DiagSnap) {
    SectionTitle("VPN interface")
    KV(
        "Profile",
        listOfNotNull(
            s.profileId.ifEmpty { null },
            s.profileLabel.ifEmpty { null },
        ).joinToString(" · ").ifEmpty { "unknown" },
    )
    KV("Assigned address", s.engine.negotiatedIp.ifEmpty { "no address acquired" })

    val a = s.applied
    if (a == null) {
        Text(
            "No interface established — nothing is configured, no route and no resolver is applied.",
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    KV("Configured", if (s.appliedAgeMs >= 0L) "${s.appliedAgeMs / 1000}s ago" else "just now")
    KV("Interface addresses", a.addresses.joinToString(", ").ifEmpty { "none" })
    KV("DNS servers (applied)", a.dns.joinToString(", ").ifEmpty { "none" })
    KV("Automatic routes", "IPv4 ${if (a.autoV4) "on" else "off"} · IPv6 ${if (a.autoV6) "on" else "off"}")
    KV("Routed prefixes, IPv4", a.routedV4.joinToString(", ").ifEmpty { "none" })
    KV("Routed prefixes, IPv6", a.routedV6.joinToString(", ").ifEmpty { "none" })
    KV("Manual prefixes, IPv4", a.manualV4.joinToString(", ").ifEmpty { "none" })
    KV("Manual prefixes, IPv6", a.manualV6.joinToString(", ").ifEmpty { "none" })
    KV("Ignored prefixes, IPv4", a.ignoredV4.joinToString(", ").ifEmpty { "none" })
    KV("Ignored prefixes, IPv6", a.ignoredV6.joinToString(", ").ifEmpty { "none" })
    KV(
        "Interface across reconnect",
        if (a.reused) "reused from the previous session" else "rebuilt for this session",
    )
}

@Composable
private fun ConnectionSection(cfg: SeConfig?, s: DiagSnap) {
    SectionTitle("Connection")
    if (cfg == null) {
        Text("Reading profile…", style = MaterialTheme.typography.bodyMedium)
        return
    }
    KV("Server", cfg.host.ifEmpty { "not set" } + ":" + cfg.port)
    KV("Virtual hub", cfg.hub.ifEmpty { "not set" })
    KV("User", cfg.user.ifEmpty { "not set" })
    KV("Authentication", authLabel(cfg))
    KV(
        "Transport",
        (if (cfg.encrypt) "TLS (SSL)" else "plain TCP") +
            " · compression " + (if (cfg.compress) "on" else "off") +
            " · " + when (cfg.proxyType) {
                PROXY_DIRECT -> "no proxy"
                PROXY_HTTP -> "HTTP proxy ${cfg.proxyHost}:${cfg.proxyPort}"
                PROXY_SOCKS5 -> "SOCKS5 proxy ${cfg.proxyHost}:${cfg.proxyPort}"
                else -> "proxy type ${cfg.proxyType} ${cfg.proxyHost}:${cfg.proxyPort}"
            },
    )
    KV(
        "Server certificate",
        if (cfg.checkServerCert) "verified against the system trust store"
        else "not verified (connection is encrypted, the hub is not authenticated)",
    )
    val info = s.engine.connInfo
    if (info.isEmpty()) {
        KV("Connection details", "no session")
    } else {
        val text = formatConnInfo(info.toTypedArray())
        KV("Connection details", text.ifEmpty { "no details reported" }, mono = true)
    }
}

// ClientAuth/AuthType of the profile, as parsed from the CFG triples, plus the
// plain password the form holds before it is hashed on save.
private fun authLabel(cfg: SeConfig): String {
    val typed = if (!cfg.pass.isNullOrEmpty()) " + password typed in the form (hashed on save)" else ""
    return when (cfg.authType) {
        AUTH_ANONYMOUS -> "anonymous (no credentials sent)" + typed
        AUTH_HASHED -> "password, SHA-1 hashed in the profile" + typed
        AUTH_PLAIN -> "password, obfuscated with the SoftEther key" + typed
        AUTH_CERT -> "client certificate (ClientCert/ClientKey in the profile)" + typed
        else -> "AuthType ${cfg.authType} has no provider on Android" + typed
    }
}

@Composable
private fun DnsSection(cfg: SeConfig?, s: DiagSnap) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SectionTitle("DNS")
    val applied = s.applied
    KV("Resolvers of the interface", applied?.dns?.joinToString(", ").orEmpty().ifEmpty { "none applied" })
    KV("Resolvers of the network", s.systemDns.joinToString(", ").ifEmpty { "not reported by the platform" })
    KV(
        "Profile resolvers",
        cfg?.let { listOf(it.dns1, it.dns2, it.dns6).filter { v -> v.isNotEmpty() }.joinToString(", ") }
            .orEmpty().ifEmpty { "none configured" },
    )

    var name by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var runs by remember { mutableStateOf(listOf<DnsRun>()) }
    var busy by remember { mutableStateOf(false) }

    // Real defaults: the resolver the tunnel installed, then the profile's, then the
    // system one; the name starts at the configured server if it is a host name.
    LaunchedEffect(cfg, applied, s.systemDns.joinToString(",")) {
        if (server.isEmpty()) {
            server = applied?.dns?.firstOrNull()
                ?: listOfNotNull(cfg?.dns1, cfg?.dns2).firstOrNull { it.isNotEmpty() }
                ?: s.systemDns.firstOrNull()
                ?: ""
        }
        if (name.isEmpty()) {
            val h = cfg?.host.orEmpty()
            if (h.isNotEmpty() && !h.contains(':') && h.any { it.isLetter() } && !h.matches(Regex("[0-9.]+"))) {
                name = h
            }
        }
    }

    fun run(label: String, block: suspend () -> List<DnsResult>) {
        scope.launch {
            busy = true
            val res = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { e ->
                    listOf(
                        DnsResult(
                            name, "", false, emptyList(), 0L,
                            "${e.javaClass.simpleName}: ${e.message}",
                        ),
                    )
                }
            }
            runs = (listOf(DnsRun(label, res)) + runs).take(12)
            busy = false
        }
    }

    fun fail(label: String, error: String) {
        runs = (listOf(DnsRun(label, listOf(DnsResult(name, "", false, emptyList(), 0L, error)))) + runs).take(12)
    }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Name to resolve") },
        placeholder = { Text("example.com") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = server,
        onValueChange = { server = it },
        label = { Text("DNS server (IPv4 or IPv6 literal)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            enabled = !busy && name.isNotBlank() && server.isNotBlank(),
            onClick = { run("A/AAAA via $server") { DnsProbe.queryBoth(server.trim(), name.trim()) } },
        ) { Text("Resolve") }
        OutlinedButton(
            enabled = !busy && name.isNotBlank(),
            onClick = { run("system resolver") { listOf(DnsProbe.querySystem(name.trim(), context)) } },
        ) { Text("System resolver") }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            enabled = !busy && name.isNotBlank(),
            onClick = {
                val srv = listOfNotNull(cfg?.dns1, cfg?.dns2).firstOrNull { it.isNotEmpty() }
                if (srv == null) fail("profile DNS", "no DNS server configured in the profile")
                else run("profile DNS A/AAAA via $srv") { DnsProbe.queryBoth(srv, name.trim()) }
            },
        ) { Text("Profile DNS") }
        OutlinedButton(
            enabled = !busy && name.isNotBlank(),
            onClick = {
                val srv = AppliedRoutes.current?.dns?.firstOrNull()
                if (srv == null) {
                    fail("hub DNS", "no resolver applied — the interface is not established")
                } else {
                    run("hub DNS A/AAAA via $srv") { DnsProbe.queryBoth(srv, name.trim()) }
                }
            },
        ) { Text("Hub DNS") }
    }

    for (r in runs) {
        Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(r.title, style = MaterialTheme.typography.labelMedium)
            for (res in r.results) {
                val fam = when {
                    res.addresses.any { it.contains(':') } -> "AAAA"
                    res.addresses.isNotEmpty() -> "A"
                    else -> ""
                }
                Text(
                    buildString {
                        if (fam.isNotEmpty()) append(fam).append(" · ")
                        append(if (res.ok) "OK" else "FAILED")
                        append(" · ")
                        append(res.elapsedMs)
                        append(" ms · ")
                        append(res.server.ifEmpty { "?" })
                        if (res.ok) append("\n" + res.addresses.joinToString("\n"))
                        else if (res.error.isNotEmpty()) append("\n" + res.error)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

// Host monitoring lives in another module of the app (MonitorStore/MonitorEngine).
// Everything here is read defensively: a broken store must only cost this section,
// never the diagnostics page.
@Composable
private fun MonitoringSection() {
    val context = LocalContext.current
    val running by MonitorEngine.running.collectAsState()
    val runtimes by MonitorEngine.runtimes.collectAsState()
    val lastReason by MonitorEngine.lastReason.collectAsState()

    var hosts by remember { mutableStateOf<List<MonitorHost>>(emptyList()) }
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

    SectionTitle("Host monitoring")
    if (readError.isNotEmpty()) {
        KV("Host store", "unreadable — $readError")
        return
    }

    val statuses = hosts.map { it.id to (runtimes[it.id]?.status ?: HostStatus.UNKNOWN) }
    fun count(st: HostStatus) = statuses.count { it.second == st }

    KV("Hosts", "${hosts.size} configured, ${hosts.count { it.enabled }} enabled")
    if (hosts.isEmpty()) {
        Text("No monitored hosts yet.", style = MaterialTheme.typography.bodyMedium)
    } else {
        KV(
            "Status",
            "UP ${count(HostStatus.UP)} · DOWN ${count(HostStatus.DOWN)} · " +
                "UNKNOWN ${count(HostStatus.UNKNOWN)}",
        )
        val others = HostStatus.values().filter {
            it != HostStatus.UP && it != HostStatus.DOWN && it != HostStatus.UNKNOWN && count(it) > 0
        }
        if (others.isNotEmpty()) {
            KV("Other states", others.joinToString(", ") { "${it.name} ${count(it)}" })
        }
    }
    KV(
        "Monitoring",
        (if (running) "running" else "stopped") +
            if (lastReason.isNotEmpty()) " — $lastReason" else "",
    )
}

@Composable
private fun ReachabilitySection(s: DiagSnap) {
    SectionTitle("Reachability")
    val scope = rememberCoroutineScope()

    KV(
        "ICMP socket",
        when (s.icmpSupported) {
            null -> "checking…"
            true -> "available"
            false -> "not permitted on this device"
        },
    )

    var target by remember { mutableStateOf("") }
    var pingMsg by remember { mutableStateOf("") }
    var pingBusy by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = target,
        onValueChange = { target = it },
        label = { Text("Ping target (IPv4 or IPv6)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = !pingBusy && target.isNotBlank(),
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
                        val rtt = if (addr is Inet4Address) NativePing.ping4(t, 3000) else NativePing.ping6(t, 3000)
                        if (rtt >= 0) {
                            "$t answered in $rtt ms"
                        } else {
                            val why = NativePing.lastError()
                            "$t: ${NativePing.describe(rtt)}" + if (why.isNotEmpty()) " — $why" else ""
                        }
                    }
                }
                pingMsg = msg
                pingBusy = false
            }
        },
    ) { Text(if (pingBusy) "Pinging…" else "Ping") }
    KV("ICMP result", pingMsg)

    var tcpHost by remember { mutableStateOf("") }
    var tcpPort by remember { mutableStateOf("") }
    var tcpMsg by remember { mutableStateOf("") }
    var tcpBusy by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = tcpHost,
        onValueChange = { tcpHost = it },
        label = { Text("TCP probe host") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = tcpPort,
        onValueChange = { tcpPort = it.filter(Char::isDigit).take(5) },
        label = { Text("TCP port") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        enabled = !tcpBusy && tcpHost.isNotBlank() && tcpPort.isNotBlank(),
        onClick = {
            tcpBusy = true
            tcpMsg = ""
            val host = tcpHost.trim()
            val port = tcpPort.toIntOrNull()
            scope.launch {
                val msg = withContext(Dispatchers.IO) {
                    if (port == null || port !in 1..65535) {
                        "invalid port '$tcpPort'"
                    } else {
                        tcpProbe(host, port, 3000)
                    }
                }
                tcpMsg = msg
                tcpBusy = false
            }
        },
    ) { Text(if (tcpBusy) "Probing…" else "TCP probe") }
    KV("TCP result", tcpMsg)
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copyMsg by remember { mutableStateOf("") }

    val entries = s.logs.takeLast(LOG_RENDER_CAP)
    val text = entries.joinToString("\n") {
        String.format("%1\$tT.%1\$tL %2\$s %3\$s: %4\$s", it.atMillis, it.level, it.tag, it.text)
    }

    SectionTitle("Logs")
    Text(
        "${s.logs.size} entries in the ring, showing the last ${entries.size}",
        style = MaterialTheme.typography.bodySmall,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp),
    ) {
        val scroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(8.dp),
        ) {
            Text(
                text.ifEmpty { "no log entries yet" },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        }
        LaunchedEffect(entries.size) { scroll.scrollTo(scroll.maxValue) }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            enabled = s.logs.isNotEmpty(),
            onClick = {
                scope.launch {
                    val clip = withContext(Dispatchers.IO) { LogRing.export() }
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    if (cm == null) {
                        copyMsg = "clipboard unavailable"
                    } else {
                        cm.setPrimaryClip(ClipData.newPlainText("SoftEther VPN log", clip))
                        copyMsg = "copied ${s.logs.size} entries"
                    }
                }
            },
        ) { Text("Copy") }
        OutlinedButton(
            enabled = s.logs.isNotEmpty(),
            onClick = {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { LogRing.export() }
                    onExportLog(text)
                }
            },
        ) { Text("Export") }
        OutlinedButton(
            enabled = s.logs.isNotEmpty(),
            onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) { LogRing.clear() }
                    copyMsg = "log cleared"
                }
            },
        ) { Text("Clear") }
    }
    if (copyMsg.isNotEmpty()) {
        Text(copyMsg, style = MaterialTheme.typography.bodySmall)
    }
}
