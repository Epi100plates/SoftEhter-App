package org.softether.android.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.AppViewModel
import org.softether.android.HostRuntime
import org.softether.android.HostStatus
import org.softether.android.MonitorEngine
import org.softether.android.MonitorHost
import org.softether.android.MonitorStore
import org.softether.android.ProbeMethod
import org.softether.android.R
import org.softether.android.VpnPhase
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
import org.softether.android.ui.components.MetaText
import org.softether.android.ui.components.MonoText
import org.softether.android.ui.components.NoticeBanner
import org.softether.android.ui.components.NoticeTone
import org.softether.android.ui.components.ScreenColumn
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.SegmentedFilter
import org.softether.android.ui.components.StatusDot
import org.softether.android.ui.components.StatusLine
import org.softether.android.ui.components.TopBarAction
import org.softether.android.ui.hostStatusColor
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// Reachability list for the active profile. The screen owns nothing but its
// filter, menu and dialog state: hosts come from MonitorStore, live status from
// MonitorEngine, and every write goes back through the store followed by an
// engine reload, so what is drawn is what the scheduler will use next round.

private enum class MonitorFilter { All, Up, Down, Unknown }

private fun matchesFilter(filter: MonitorFilter, rt: HostRuntime?): Boolean {
    val status = rt?.status
    return when (filter) {
        MonitorFilter.All -> true
        MonitorFilter.Up -> status == HostStatus.UP
        MonitorFilter.Down -> status == HostStatus.DOWN
        MonitorFilter.Unknown -> status != HostStatus.UP && status != HostStatus.DOWN
    }
}

private fun methodText(m: ProbeMethod): String = when (m) {
    ProbeMethod.ICMP -> "ICMP"
    ProbeMethod.TCP -> "TCP"
    ProbeMethod.BOTH -> "Both"
}

// Addresses and the probe method as one scannable line. The method is always
// present, so a host without a usable address still says what a check would use.
private fun addressLine(host: MonitorHost): String {
    val parts = buildList {
        host.address4.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        host.address6.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        host.dnsName.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        if (isEmpty()) add("no address")
        add(methodText(host.method) + if (host.method == ProbeMethod.ICMP) "" else " " + host.tcpPort)
    }
    return parts.joinToString(" · ")
}

// The third line of a row: whether the host is watched at all, when it was last
// checked and how much of that traffic was lost. A host that was never checked
// says so instead of showing a zero that reads like a measurement.
private fun metricsText(host: MonitorHost, rt: HostRuntime?, now: Long): String {
    val parts = mutableListOf<String>()
    if (!host.enabled) parts += "disabled"
    if (rt == null || rt.lastCheckAt <= 0L) {
        parts += "not checked yet"
    } else {
        parts += "checked " + agoText(rt.lastCheckAt, now)
        parts += "loss " + fmtLoss(rt.lossPct)
    }
    return parts.joinToString(" · ")
}

private fun hostsEnabledText(n: Int): String = if (n == 1) "1 host enabled" else "$n hosts enabled"

@Composable
fun MonitoringScreen(
    vm: AppViewModel,
    onOpenHost: (String) -> Unit,
    onAddHost: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConnection: () -> Unit,
    onEditHost: (String) -> Unit = onOpenHost,
) {
    val c = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hosts by remember { mutableStateOf(listOf<MonitorHost>()) }
    var loaded by remember { mutableStateOf(false) }
    var storeError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var filterIndex by rememberSaveable { mutableStateOf(0) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<MonitorHost?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    val running by MonitorEngine.running.collectAsState()
    val runtimes by MonitorEngine.runtimes.collectAsState()
    val vpnUp = vm.phase == VpnPhase.Connected

    suspend fun loadHosts() {
        val res = withContext(Dispatchers.IO) { runCatching { MonitorStore.hosts(context) } }
        res.onSuccess {
            hosts = it
            storeError = null
        }.onFailure {
            storeError = it.message ?: it.javaClass.simpleName
        }
        loaded = true
    }

    // First composition and every profile switch: the list is profile-scoped, so
    // a stale list from another profile would be a lie about what is watched.
    LaunchedEffect(vm.curId) {
        loaded = false
        loadHosts()
        withContext(Dispatchers.IO) { runCatching { MonitorEngine.refresh(context) } }
    }

    // Keeps every "checked 12 s ago" honest while the screen stays open.
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    fun reload() {
        scope.launch { loadHosts() }
    }

    // Engine calls read the store and touch the scheduler: off the main thread,
    // and a failure becomes a line above the list instead of a crash.
    fun engineCall(what: String, block: () -> String?) {
        actionError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse {
                    "$what failed: " + (it.message ?: it.javaClass.simpleName)
                }
            }
            actionError = err
        }
    }

    // One store write, then an engine load, then a fresh read so the list shows
    // exactly what was persisted rather than the optimistic intent.
    fun storeWrite(what: String, block: () -> Unit) {
        actionError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    block()
                    MonitorEngine.refresh(context)
                }.exceptionOrNull()?.let {
                    "$what failed: " + (it.message ?: it.javaClass.simpleName)
                }
            }
            actionError = err
            loadHosts()
        }
    }

    // A host with no profileId applies to every profile, so it is listed here too.
    val profileHosts = hosts.filter { it.profileId == vm.curId || it.profileId.isEmpty() }
    val upCount = profileHosts.count { runtimes[it.id]?.status == HostStatus.UP }
    val downCount = profileHosts.count { runtimes[it.id]?.status == HostStatus.DOWN }
    val unknownCount = profileHosts.size - upCount - downCount
    val enabledCount = profileHosts.count { it.enabled }
    val filter = MonitorFilter.entries[filterIndex.coerceIn(0, MonitorFilter.entries.size - 1)]
    val visible = profileHosts.filter { matchesFilter(filter, runtimes[it.id]) }
    val groups = visible.groupBy { it.group.trim() }
        .toList()
        .sortedWith(
            compareBy<Pair<String, List<MonitorHost>>> { it.first.isEmpty() }
                .thenBy { it.first.lowercase() },
        )

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = "Host monitoring",
            subtitle = vm.currentProfileLabel().takeIf { it.isNotBlank() },
            actions = {
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_settings),
                    description = "Monitoring settings",
                    onClick = onOpenSettings,
                )
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_add),
                    description = "Add host",
                    onClick = onAddHost,
                )
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = AppSpace.contentMax)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState()),
        ) {
            ScreenColumn {
                Spacer(Modifier.height(AppSpace.l))

                // ---- VPN and engine state --------------------------------
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.xl)) {
                    StatusLine(
                        color = if (vpnUp) c.success else c.inkMuted,
                        label = "VPN",
                        detail = if (vpnUp) "connected" else "disconnected",
                    )
                    StatusLine(
                        color = if (running) c.success else c.inkMuted,
                        label = "Monitoring",
                        detail = if (running) "running" else "stopped",
                    )
                }
                Spacer(Modifier.height(AppSpace.m))
                MonoText(
                    text = "$upCount up · $downCount down · $unknownCount unknown",
                    style = AppType.monoSmall,
                    color = c.inkSecondary,
                )
                Spacer(Modifier.height(AppSpace.xxs))
                if (profileHosts.isNotEmpty()) {
                    MetaText(hostsEnabledText(enabledCount))
                }

                if (!vpnUp) {
                    Spacer(Modifier.height(AppSpace.l))
                    NoticeBanner(
                        tone = NoticeTone.Info,
                        title = "VPN is disconnected",
                        body = "Checks pause while the tunnel is down; the rows keep their last known state.",
                        actionLabel = "Open connection",
                        onAction = onOpenConnection,
                    )
                }
                if (!running && profileHosts.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpace.s))
                    NoticeBanner(
                        tone = NoticeTone.Warning,
                        title = "Monitoring is stopped",
                        body = "Statuses are not being refreshed.",
                        actionLabel = "Start",
                        onAction = {
                            engineCall("Starting monitoring") {
                                MonitorEngine.start(context)
                                null
                            }
                        },
                    )
                }

                // ---- controls -------------------------------------------
                // With no hosts there is nothing to start; the empty state below
                // owns the next step instead of a dead Start button.
                if (profileHosts.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpace.xl))
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.s)) {
                        AppButton(
                            text = if (running) "Stop" else "Start",
                            onClick = {
                                engineCall(if (running) "Stopping monitoring" else "Starting monitoring") {
                                    if (running) MonitorEngine.stop(context) else MonitorEngine.start(context)
                                    null
                                }
                            },
                            modifier = Modifier.weight(1f),
                            variant = if (running) ButtonVariant.Secondary else ButtonVariant.Primary,
                            leadingIcon = painterResource(
                                if (running) R.drawable.ic_ui_stop else R.drawable.ic_ui_play,
                            ),
                        )
                        AppButton(
                            text = "Check all",
                            onClick = {
                                val targets = profileHosts.filter { it.enabled }
                                engineCall("Checking hosts") {
                                    var failed = 0
                                    for (h in targets) {
                                        try {
                                            MonitorEngine.checkNow(context, h.id)
                                        } catch (e: Exception) {
                                            failed++
                                        }
                                    }
                                    if (failed > 0) "Could not queue $failed check(s)" else null
                                }
                            },
                            modifier = Modifier.weight(1f),
                            variant = ButtonVariant.Secondary,
                            enabled = profileHosts.any { it.enabled },
                            leadingIcon = painterResource(R.drawable.ic_ui_refresh),
                        )
                    }
                }

                // ---- list -----------------------------------------------
                // The header and the filter only exist once there is something to
                // filter; an empty screen says what to do instead of labelling a
                // section that holds nothing.
                val error = actionError
                val hasHosts = loaded && storeError == null && profileHosts.isNotEmpty()
                if (hasHosts) {
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Hosts")
                    Spacer(Modifier.height(AppSpace.s))
                    SegmentedFilter(
                        options = listOf(
                            "All" to profileHosts.size,
                            "Up" to upCount,
                            "Down" to downCount,
                            "Unknown" to unknownCount,
                        ),
                        selectedIndex = filterIndex,
                        onSelect = { filterIndex = it },
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(if (hasHosts) AppSpace.m else AppSpace.xxl))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = c.danger)
                }

                Spacer(Modifier.height(AppSpace.m))
                when {
                    !loaded -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = c.accent,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(AppSpace.s))
                        MetaText("Loading hosts…")
                    }

                    storeError != null -> EmptyState(
                        title = "The monitored hosts could not be read",
                        body = storeError.orEmpty(),
                        actionLabel = "Retry",
                        onAction = {
                            loaded = false
                            reload()
                        },
                    )

                    profileHosts.isEmpty() -> EmptyState(
                        title = "No hosts monitored yet",
                        body = "A host is one address to watch through the tunnel: an ICMP echo, " +
                            "a TCP connect, or both, repeated on the interval you set. " +
                            "Add the first one to see whether it answers.",
                        actionLabel = "Add host",
                        onAction = onAddHost,
                    )

                    visible.isEmpty() -> {
                        MetaText("No hosts with this status.")
                        Spacer(Modifier.height(AppSpace.xs))
                        AppButton(
                            text = "Clear filter",
                            onClick = { filterIndex = 0 },
                            variant = ButtonVariant.Quiet,
                        )
                    }

                    else -> for (group in groups) {
                        Text(
                            text = group.first.ifEmpty { "Ungrouped" },
                            style = MaterialTheme.typography.labelLarge,
                            color = c.inkSecondary,
                            modifier = Modifier.padding(top = AppSpace.s, bottom = AppSpace.xs),
                        )
                        for ((index, host) in group.second.sortedBy { it.name.lowercase() }.withIndex()) {
                            HostRow(
                                host = host,
                                rt = runtimes[host.id],
                                now = nowMs,
                                menuOpen = menuFor == host.id,
                                onOpen = { onOpenHost(host.id) },
                                onMenuOpen = { menuFor = host.id },
                                onMenuDismiss = { menuFor = null },
                                onCheckNow = {
                                    engineCall("Checking ${host.name}") {
                                        MonitorEngine.checkNow(context, host.id)
                                        null
                                    }
                                },
                                onToggleEnabled = {
                                    storeWrite(if (host.enabled) "Disabling the host" else "Enabling the host") {
                                        MonitorStore.upsertHost(context, host.copy(enabled = !host.enabled))
                                    }
                                },
                                onEdit = { onEditHost(host.id) },
                                onDuplicate = {
                                    storeWrite("Duplicating the host") {
                                        MonitorStore.upsertHost(
                                            context,
                                            host.copy(
                                                id = MonitorStore.newHostId(context),
                                                name = (host.name.ifBlank { "Host" }) + " copy",
                                            ),
                                        )
                                    }
                                },
                                onDelete = { deleteTarget = host },
                            )
                            if (index != group.second.lastIndex) Hairline()
                        }
                    }
                }

                Spacer(Modifier.height(AppSpace.xxxl))
            }
        }
    }

    val doomed = deleteTarget
    if (doomed != null) {
        AppDialog(
            title = "Delete host?",
            onDismiss = { deleteTarget = null },
            confirmLabel = "Delete",
            onConfirm = {
                deleteTarget = null
                storeWrite("Deleting the host") {
                    MonitorStore.deleteHost(context, doomed.id)
                }
            },
            destructive = true,
            content = {
                Text(
                    "\"${doomed.name}\" stops being monitored and its stored statistics are " +
                        "removed. The events it already produced stay in the history of this device.",
                )
            },
        )
    }
}

@Composable
private fun HostRow(
    host: MonitorHost,
    rt: HostRuntime?,
    now: Long,
    menuOpen: Boolean,
    onOpen: () -> Unit,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onCheckNow: () -> Unit,
    onToggleEnabled: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = LocalAppColors.current
    val status = rt?.status ?: HostStatus.UNKNOWN
    val tint = hostStatusColor(status)
    // A 10 dp dot centred on the 24 dp name line, and everything below it aligned
    // to the name rather than to the dot.
    val textIndent = 10.dp + AppSpace.m

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                role = Role.Button,
                onClickLabel = "Open details for ${host.name}",
                onClick = onOpen,
            )
            .heightIn(min = 64.dp)
            .padding(vertical = AppSpace.m),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color = tint, size = 10.dp)
                Spacer(Modifier.width(AppSpace.m))
                Text(
                    text = host.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(AppSpace.s))
                MonoText(
                    text = if (host.enabled) fmtRtt(rt?.lastRttMs) else "—",
                    style = AppType.mono,
                    color = c.ink,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(AppSpace.xxs))
            Column(modifier = Modifier.padding(start = textIndent)) {
                Text(
                    text = addressLine(host),
                    style = AppType.monoSmall,
                    color = c.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = statusLabel(status),
                        style = MaterialTheme.typography.bodySmall,
                        color = tint,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(AppSpace.xs))
                    Text(
                        text = "· " + metricsText(host, rt, now),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val lastError = rt?.lastError.orEmpty()
                if (lastError.isNotBlank() &&
                    (status == HostStatus.DOWN || status == HostStatus.ERROR ||
                        status == HostStatus.ICMP_BLOCKED)
                ) {
                    Text(
                        text = lastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box {
            IconButton(onClick = onMenuOpen, modifier = Modifier.size(AppSpace.touch)) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_more),
                    contentDescription = "Actions for ${host.name}",
                    tint = c.inkMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
            AppMenu(expanded = menuOpen, onDismiss = onMenuDismiss) {
                AppMenuItem(
                    text = "Check now",
                    onClick = {
                        onMenuDismiss()
                        onCheckNow()
                    },
                    enabled = host.enabled,
                )
                AppMenuItem(
                    text = if (host.enabled) "Disable" else "Enable",
                    onClick = {
                        onMenuDismiss()
                        onToggleEnabled()
                    },
                )
                AppMenuItem(
                    text = "Edit",
                    onClick = {
                        onMenuDismiss()
                        onEdit()
                    },
                )
                AppMenuItem(
                    text = "Duplicate",
                    onClick = {
                        onMenuDismiss()
                        onDuplicate()
                    },
                )
                Hairline()
                AppMenuItem(
                    text = "Delete",
                    onClick = {
                        onMenuDismiss()
                        onDelete()
                    },
                    destructive = true,
                )
            }
        }
    }
}
