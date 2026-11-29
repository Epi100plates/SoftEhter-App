package org.softether.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.HostStatus
import org.softether.android.LatencySparkline
import org.softether.android.MonitorEngine
import org.softether.android.MonitorEvent
import org.softether.android.MonitorHost
import org.softether.android.MonitorStore
import org.softether.android.ProbeMethod
import org.softether.android.ProfileStore
import org.softether.android.R
import org.softether.android.SparkPoint
import org.softether.android.agoText
import org.softether.android.fmtLoss
import org.softether.android.fmtRtt
import org.softether.android.statusLabel
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppMenu
import org.softether.android.ui.components.AppMenuItem
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.EmptyState
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.InfoRow
import org.softether.android.ui.components.MetaText
import org.softether.android.ui.components.Metric
import org.softether.android.ui.components.MonoText
import org.softether.android.ui.components.ScreenColumn
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.StatusDot
import org.softether.android.ui.components.TopBarAction
import org.softether.android.ui.hostStatusColor
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// One host in depth: the live runtime from the engine, the latency history that
// can be rebuilt from the events, the recent event tail and the stored
// configuration. The engine is the only owner of live status; the host record
// and the stored events are read from the store once per open, off the main
// thread, and the 1 s clock keeps every relative time honest.

private val RTT_IN_TEXT = Regex("""(\d+(?:[.,]\d+)?)\s*ms""", RegexOption.IGNORE_CASE)

// The core keeps aggregates (min/max/avg/loss) and an event log, not a series,
// so the plot is rebuilt from the events that carry a measured round-trip time
// ("… is up — 12 ms (ICMP)"). An event without a number contributes no point
// instead of an invented one. `events` arrives newest first.
private fun latencySeries(events: List<MonitorEvent>, limit: Int = 60): List<SparkPoint> {
    val series = ArrayList<SparkPoint>(events.size)
    for (e in events.asReversed()) {
        val rtt = RTT_IN_TEXT.find(e.text)?.groupValues?.get(1)
            ?.replace(',', '.')?.toFloatOrNull() ?: continue
        series += SparkPoint(at = e.at, rttMs = rtt)
    }
    return if (series.size > limit) series.subList(series.size - limit, series.size).toList() else series
}

private fun methodName(m: ProbeMethod): String = when (m) {
    ProbeMethod.ICMP -> "ICMP"
    ProbeMethod.TCP -> "TCP"
    ProbeMethod.BOTH -> "Both"
}

@Composable
private fun eventColor(kind: String): Color {
    val c = LocalAppColors.current
    return when {
        kind.contains("down", true) || kind.contains("fail", true) ||
            kind.contains("error", true) -> c.danger

        kind.contains("up", true) || kind.contains("recover", true) ||
            kind.contains("ok", true) -> c.success

        else -> c.inkSecondary
    }
}

@Composable
private fun MetricRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    leftColor: Color? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.l)) {
        Metric(leftLabel, leftValue, Modifier.weight(1f), valueColor = leftColor)
        Metric(rightLabel, rightValue, Modifier.weight(1f))
    }
}

@Composable
fun HostDetailScreen(hostId: String, onBack: () -> Unit, onEdit: () -> Unit, onDeleted: () -> Unit) {
    val c = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var host by remember(hostId) { mutableStateOf<MonitorHost?>(null) }
    var storedEvents by remember(hostId) { mutableStateOf(listOf<MonitorEvent>()) }
    var loading by remember(hostId) { mutableStateOf(true) }
    var loadError by remember(hostId) { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    val runtimes by MonitorEngine.runtimes.collectAsState()
    val liveEvents by MonitorEngine.events.collectAsState()
    val rt = runtimes[hostId]

    LaunchedEffect(hostId) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            runCatching {
                MonitorStore.hosts(context).find { it.id == hostId } to
                    MonitorStore.events(context).filter { it.hostId == hostId }
            }
        }
        res.onSuccess { pair ->
            host = pair.first
            storedEvents = pair.second
            loadError = null
        }.onFailure {
            loadError = it.message ?: it.javaClass.simpleName
        }
        loading = false
        // The engine may not have loaded this installation's hosts yet.
        withContext(Dispatchers.IO) { runCatching { MonitorEngine.refresh(context) } }
    }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    fun checkNow() {
        actionError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching { MonitorEngine.checkNow(context, hostId) }
                    .exceptionOrNull()
                    ?.let { "Check failed: " + (it.message ?: it.javaClass.simpleName) }
            }
            actionError = err
        }
    }

    fun deleteHost() {
        deleting = true
        actionError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    MonitorStore.deleteHost(context, hostId)
                    MonitorEngine.refresh(context)
                }.exceptionOrNull()?.let {
                    "Delete failed: " + (it.message ?: it.javaClass.simpleName)
                }
            }
            deleting = false
            deleteAsk = false
            if (err != null) actionError = err else onDeleted()
        }
    }

    BackHandler(onBack = onBack)

    val h = host
    val title = h?.name?.takeIf { it.isNotBlank() } ?: "Host details"

    // The engine's tail wins once it has something for this host; before that the
    // snapshot read from the store is what exists.
    val liveForHost = liveEvents.filter { it.hostId == hostId }
    val events = (if (liveForHost.isNotEmpty()) liveForHost else storedEvents)
        .sortedByDescending { it.at }
    val series = latencySeries(events)
    val samples = series.mapNotNull { it.rttMs }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = title,
            onBack = onBack,
            actions = {
                if (h != null) {
                    TopBarAction(
                        icon = painterResource(R.drawable.ic_ui_edit),
                        description = "Edit host",
                        onClick = onEdit,
                    )
                    Box {
                        TopBarAction(
                            icon = painterResource(R.drawable.ic_ui_more),
                            description = "More host actions",
                            onClick = { menuOpen = true },
                        )
                        AppMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                            AppMenuItem(
                                text = "Check now",
                                onClick = {
                                    menuOpen = false
                                    checkNow()
                                },
                                enabled = h.enabled,
                            )
                            Hairline()
                            AppMenuItem(
                                text = "Delete host",
                                onClick = {
                                    menuOpen = false
                                    deleteAsk = true
                                },
                                destructive = true,
                            )
                        }
                    }
                }
            },
        )

        if (loading) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = c.accent,
                    strokeWidth = 2.dp,
                )
            }
        } else if (loadError != null) {
            ScreenColumn {
                Spacer(Modifier.height(AppSpace.l))
                EmptyState(
                    title = "This host could not be read",
                    body = loadError.orEmpty(),
                    actionLabel = "Back to monitoring",
                    onAction = onBack,
                )
                Spacer(Modifier.height(AppSpace.xxxl))
            }
        } else if (h == null) {
            ScreenColumn {
                Spacer(Modifier.height(AppSpace.l))
                EmptyState(
                    title = "This host no longer exists",
                    body = "It may have been deleted on another screen. The list of monitored " +
                        "hosts is the only source of hosts.",
                    actionLabel = "Back to monitoring",
                    onAction = onBack,
                )
                Spacer(Modifier.height(AppSpace.xxxl))
            }
        } else {
            val status = rt?.status ?: HostStatus.UNKNOWN
            val tint = hostStatusColor(status)
            val checks = if (rt == null) "—" else "${rt.successCount} ok / ${rt.failCount} fail"
            val lastError = rt?.lastError.orEmpty()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = AppSpace.contentMax)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState()),
            ) {
                ScreenColumn {
                    Spacer(Modifier.height(AppSpace.l))

                    // ---- header -----------------------------------------
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(color = tint, size = 10.dp)
                        Spacer(Modifier.width(AppSpace.m))
                        Text(
                            text = statusLabel(status),
                            style = MaterialTheme.typography.titleLarge,
                            color = c.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(AppSpace.s))
                        AppButton(
                            text = "Check now",
                            onClick = { checkNow() },
                            variant = ButtonVariant.Secondary,
                            enabled = h.enabled,
                            leadingIcon = painterResource(R.drawable.ic_ui_play),
                        )
                    }
                    Spacer(Modifier.height(AppSpace.xs))
                    MonoText(
                        text = "changed " + agoText(rt?.lastChangeAt, nowMs) +
                            " · checked " + agoText(rt?.lastCheckAt, nowMs) +
                            if (h.enabled) "" else " · paused",
                        style = AppType.monoSmall,
                        color = c.inkMuted,
                    )

                    val error = actionError
                    if (error != null) {
                        Spacer(Modifier.height(AppSpace.s))
                        Text(error, style = MaterialTheme.typography.bodySmall, color = c.danger)
                    }
                    if (lastError.isNotBlank()) {
                        Spacer(Modifier.height(AppSpace.s))
                        Text(lastError, style = MaterialTheme.typography.bodySmall, color = c.danger)
                    }

                    Spacer(Modifier.height(AppSpace.l))
                    Hairline()

                    // ---- latency and loss -------------------------------
                    Spacer(Modifier.height(AppSpace.xl))
                    SectionHeader("Latency and loss")
                    Spacer(Modifier.height(AppSpace.m))
                    MetricRow(
                        leftLabel = "Last",
                        leftValue = fmtRtt(rt?.lastRttMs),
                        rightLabel = "Average",
                        rightValue = fmtRtt(rt?.avgRttMs),
                        leftColor = tint,
                    )
                    Spacer(Modifier.height(AppSpace.l))
                    MetricRow(
                        leftLabel = "Minimum",
                        leftValue = fmtRtt(rt?.minRttMs),
                        rightLabel = "Maximum",
                        rightValue = fmtRtt(rt?.maxRttMs),
                    )
                    Spacer(Modifier.height(AppSpace.l))
                    MetricRow(
                        leftLabel = "Loss",
                        leftValue = fmtLoss(rt?.lossPct),
                        rightLabel = "Checks",
                        rightValue = checks,
                    )
                    Spacer(Modifier.height(AppSpace.l))
                    MetricRow(
                        leftLabel = "Consecutive failures",
                        leftValue = rt?.consecutiveFails?.toString() ?: "—",
                        rightLabel = "Consecutive OKs",
                        rightValue = rt?.consecutiveOks?.toString() ?: "—",
                    )

                    // ---- history ---------------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("History")
                    Spacer(Modifier.height(AppSpace.s))
                    if (samples.isEmpty()) {
                        Text(
                            "No latency samples yet. A sample is recorded when a check measures " +
                                "a round trip, so the plot fills in as the host answers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted,
                        )
                    } else {
                        val count = samples.size
                        MonoText(
                            text = if (count == 1) {
                                "1 status-change sample · " + fmtRtt(samples.first())
                            } else {
                                "$count status-change samples · fastest " + fmtRtt(samples.minOrNull()) +
                                    " · slowest " + fmtRtt(samples.maxOrNull())
                            },
                            style = AppType.monoSmall,
                            color = c.inkSecondary,
                        )
                        if (count < 2) {
                            Spacer(Modifier.height(AppSpace.xs))
                            Text(
                                "The plot appears once a second measurement exists; it uses the " +
                                    "round-trip times recorded on status changes, not every check.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkMuted,
                            )
                        } else {
                            Spacer(Modifier.height(AppSpace.xs))
                            Text(
                                "Drawn from the round-trip times recorded on status changes; the " +
                                    "live counters above include every check.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkMuted,
                            )
                            Spacer(Modifier.height(AppSpace.s))
                            LatencySparkline(
                                points = series,
                                lineColor = c.accent,
                                gridColor = c.border,
                                height = 112.dp,
                                description = "Latency history of ${h.name}",
                            )
                        }
                    }

                    // ---- configuration ---------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Configuration")
                    Spacer(Modifier.height(AppSpace.xs))
                    InfoRow("Name", h.name, mono = false)
                    InfoRow("Group", h.group.ifBlank { "—" }, mono = false)
                    InfoRow("Description", h.description.ifBlank { "—" }, mono = false)
                    InfoRow("IPv4 address", h.address4.ifBlank { "—" })
                    InfoRow("IPv6 address", h.address6.ifBlank { "—" })
                    InfoRow("DNS name", h.dnsName.ifBlank { "—" })
                    InfoRow(
                        label = "Method",
                        value = methodName(h.method) +
                            if (h.method == ProbeMethod.ICMP) "" else " · port ${h.tcpPort}",
                    )
                    InfoRow("Interval", "${h.intervalSec} s")
                    InfoRow("Timeout", "${h.timeoutMs} ms")
                    InfoRow("Attempts", h.attempts.toString())
                    InfoRow("Enabled", if (h.enabled) "yes" else "no", mono = false)
                    InfoRow(
                        "Notify on change",
                        if (h.notifyOnChange) "yes" else "no",
                        mono = false,
                    )
                    val profileName = remember(h.profileId) {
                        runCatching {
                            ProfileStore.all(context).find { it.id == h.profileId }
                                ?.let { ProfileStore.displayName(it) }
                        }.getOrNull()
                    }
                    InfoRow(
                        "Profile",
                        profileName ?: h.profileId.ifBlank { "all profiles" },
                        mono = false,
                    )

                    // ---- recent events ---------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Recent events")
                    Spacer(Modifier.height(AppSpace.s))
                    if (events.isEmpty()) {
                        Text(
                            "No events recorded for this host yet. A status change appears " +
                                "here as it happens.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted,
                        )
                    } else {
                        for (ev in events.take(20)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = AppSpace.xs),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = agoText(ev.at, nowMs),
                                    style = AppType.monoSmall,
                                    color = c.inkMuted,
                                    maxLines = 1,
                                    modifier = Modifier.width(92.dp),
                                )
                                Spacer(Modifier.width(AppSpace.s))
                                Text(
                                    text = ev.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = eventColor(ev.kind),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (events.size > 20) {
                            Spacer(Modifier.height(AppSpace.xs))
                            MetaText("${events.size - 20} older events not shown")
                        }
                    }

                    Spacer(Modifier.height(AppSpace.xxxl))
                }
            }
        }
    }

    if (deleteAsk && h != null) {
        AppDialog(
            title = "Delete host?",
            onDismiss = { if (!deleting) deleteAsk = false },
            confirmLabel = if (deleting) "Deleting…" else "Delete",
            onConfirm = { deleteHost() },
            confirmEnabled = !deleting,
            destructive = true,
            content = {
                Text(
                    "\"${h.name}\" stops being monitored and its stored statistics are removed. " +
                        "The events it already produced stay in the history of this device.",
                )
            },
        )
    }
}
