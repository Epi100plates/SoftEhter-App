package org.softether.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// One host in depth: the engine's live runtime, the latency history, the recent
// events and the stored configuration. The runtime comes from the engine flow
// (it is the only owner of live status); the host and its event tail are read
// from the store once per open, off the main thread.

private val RTT_IN_TEXT = Regex("""(\d+(?:[.,]\d+)?)\s*ms""", RegexOption.IGNORE_CASE)

// The core keeps aggregates (min/max/avg/loss) plus the event log, not a series,
// so the plot is rebuilt from the events that carry a measured round-trip time
// ("… is up — 12 ms (ICMP)"). An event without a number (a failure, a status
// flip that measured nothing) contributes no point rather than a fake one.
internal fun latencySeries(events: List<MonitorEvent>, limit: Int = 60): List<SparkPoint> {
    val series = ArrayList<SparkPoint>(events.size)
    for (e in events.asReversed()) {
        val rtt = RTT_IN_TEXT.find(e.text)?.groupValues?.get(1)
            ?.replace(',', '.')?.toFloatOrNull() ?: continue
        series += SparkPoint(at = e.at, rttMs = rtt)
    }
    return if (series.size > limit) series.subList(series.size - limit, series.size).toList()
    else series
}

private fun eventTint(kind: String): Color? = when {
    kind.contains("down", true) || kind.contains("fail", true) ||
        kind.contains("error", true) -> Color(0xFFB3261E)

    kind.contains("up", true) || kind.contains("recover", true) ||
        kind.contains("ok", true) || kind.contains("success", true) -> Color(0xFF1B5E20)

    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostDetailScreen(hostId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)

    var host by remember(hostId) { mutableStateOf<MonitorHost?>(null) }
    var storedEvents by remember(hostId) { mutableStateOf(listOf<MonitorEvent>()) }
    var loading by remember(hostId) { mutableStateOf(true) }
    var loadError by remember(hostId) { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    val runtimes by MonitorEngine.runtimes.collectAsState()
    val liveEvents by MonitorEngine.events.collectAsState()
    val rt = runtimes[hostId]

    LaunchedEffect(hostId) {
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
        withContext(Dispatchers.IO) { runCatching { MonitorEngine.refresh(context) } }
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

    // keeps "checked 12 s ago" honest while the screen sits open
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    // the engine's tail wins once it has something for this host; before that
    // the snapshot read from the store explains why the list may be empty
    val events = (if (liveEvents.isNotEmpty()) liveEvents else storedEvents)
        .filter { it.hostId == hostId }
        .sortedByDescending { it.at }
    val series = latencySeries(events)
    val samples = series.mapNotNull { it.rttMs }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(
                text = host?.name?.takeIf { it.isNotBlank() } ?: "Host details",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
            )
        }

        when {
            loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp))
                    Text("Loading host…", style = MaterialTheme.typography.bodySmall)
                }
            }

            loadError != null -> {
                Text("Could not read this host.", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = loadError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = { loading = true; loadError = null; onBack() }) {
                    Text("Back to the list")
                }
            }

            host == null -> {
                Text(
                    "This host no longer exists — it may have been deleted on another screen.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onBack) { Text("Back to the list") }
            }

            else -> {
                val h = host!!
                val status = rt?.status ?: HostStatus.UNKNOWN
                val tint = statusColors(status).second

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StatusChip(status)
                    Button(onClick = { checkNow() }) { Text("Check now") }
                }
                if (actionError != null) {
                    Text(
                        text = actionError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Text(
                    text = "changed " + agoText(rt?.lastChangeAt, nowMs) +
                        " · checked " + agoText(rt?.lastCheckAt, nowMs) +
                        if (h.enabled) "" else " · paused",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (hasText(rt?.lastError)) {
                    Text(
                        text = "Last error",
                        style = MaterialTheme.typography.labelLarge,
                        color = tint,
                    )
                    Text(
                        text = textOr(rt?.lastError),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                HorizontalDivider()
                Text("Latency and loss", style = MaterialTheme.typography.titleSmall)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCell("Last", fmtRtt(rt?.lastRttMs), tint, Modifier.weight(1f))
                    StatCell("Average", fmtRtt(rt?.avgRttMs), null, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCell("Minimum", fmtRtt(rt?.minRttMs), null, Modifier.weight(1f))
                    StatCell("Maximum", fmtRtt(rt?.maxRttMs), null, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCell("Loss", fmtLoss(rt?.lossPct), null, Modifier.weight(1f))
                    StatCell(
                        "Checks",
                        checksText(rt),
                        null,
                        Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCell(
                        "Consecutive failures",
                        countText(rt?.consecutiveFails),
                        null,
                        Modifier.weight(1f),
                    )
                    StatCell(
                        "Consecutive OKs",
                        countText(rt?.consecutiveOks),
                        null,
                        Modifier.weight(1f),
                    )
                }

                HorizontalDivider()
                Text("History", style = MaterialTheme.typography.titleSmall)
                if (samples.isEmpty()) {
                    Text(
                        text = "No latency samples yet — the plot appears after the first " +
                            "status change that measured a round-trip time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = samples.size.toString() + " samples · fastest " +
                            fmtRtt(samples.minOrNull()) + " · slowest " + fmtRtt(samples.maxOrNull()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LatencySparkline(
                        points = series,
                        description = "Latency history of ${h.name}",
                    )
                }

                HorizontalDivider()
                Text("Configuration", style = MaterialTheme.typography.titleSmall)
                InfoLine("Name", h.name)
                if (h.group.isNotBlank()) InfoLine("Group", h.group)
                if (h.description.isNotBlank()) InfoLine("Description", h.description)
                InfoLine("IPv4", h.address4.ifBlank { "—" })
                InfoLine("IPv6", h.address6.ifBlank { "—" })
                InfoLine("DNS name", h.dnsName.ifBlank { "—" })
                InfoLine(
                    "Method",
                    methodText(h.method) + if (h.method == ProbeMethod.ICMP) "" else " · port " +
                        h.tcpPort,
                )
                InfoLine("Interval", h.intervalSec.toString() + " s")
                InfoLine("Timeout", h.timeoutMs.toString() + " ms")
                InfoLine("Attempts", h.attempts.toString())
                InfoLine("Enabled", if (h.enabled) "yes" else "no")
                InfoLine("Notify on change", if (h.notifyOnChange) "yes" else "no")
                InfoLine("Profile", h.profileId.ifBlank { "all profiles" })

                HorizontalDivider()
                Text("Recent events", style = MaterialTheme.typography.titleSmall)
                if (events.isEmpty()) {
                    Text(
                        text = "No events recorded for this host yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    events.take(20).forEach { ev ->
                        val tintEv = eventTint(ev.kind.toString())
                        Text(
                            text = agoText(ev.at, nowMs) + " · " + ev.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = tintEv ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (events.size > 20) {
                        Text(
                            text = "${events.size - 20} older events not shown",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    valueColor: Color?,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun countText(v: Number?): String = if (v == null) "—" else v.toLong().toString()

private fun checksText(rt: HostRuntime?): String =
    if (rt == null) "—" else "${rt.successCount} ok / ${rt.failCount} fail"

@Composable
private fun InfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(0.6f),
        )
    }
}
