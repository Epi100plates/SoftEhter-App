package org.softether.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

// Host monitoring for one profile: the VPN banner, the engine's running state,
// the per-host status list, the host editor and the monitoring settings.
// Mounted by MainActivity; the screen owns no navigation library, only the
// list -> detail switch (detailHostId).

private enum class StatusFilter(val label: String) {
    All("All"),
    Up("Up"),
    Down("Down"),
    Unknown("Unknown"),
}

private fun matchesFilter(filter: StatusFilter, rt: HostRuntime?): Boolean {
    val st = rt?.status
    return when (filter) {
        StatusFilter.All -> true
        StatusFilter.Up -> st == HostStatus.UP
        StatusFilter.Down -> st == HostStatus.DOWN
        StatusFilter.Unknown -> st != HostStatus.UP && st != HostStatus.DOWN
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MonitoringScreen(profileId: String, profileLabel: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---- store state, loaded off the main thread -------------------------
    var hosts by remember { mutableStateOf(listOf<MonitorHost>()) }
    var settings by remember { mutableStateOf<MonitorSettings?>(null) }
    var loading by remember { mutableStateOf(true) }
    var storeError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }

    // transient screen state: which screen is open and which dialog is up
    var detailHostId by remember { mutableStateOf<String?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var editorHost by remember { mutableStateOf<MonitorHost?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<MonitorHost?>(null) }
    var filter by remember { mutableStateOf(StatusFilter.All) }

    suspend fun loadAll() {
        val res = withContext(Dispatchers.IO) {
            runCatching { MonitorStore.hosts(context) to MonitorStore.settings(context) }
        }
        res.onSuccess { pair ->
            hosts = pair.first
            settings = pair.second
            storeError = null
        }.onFailure {
            storeError = it.message ?: it.javaClass.simpleName
        }
        loading = false
    }

    fun reload() {
        scope.launch { loadAll() }
    }

    fun storeFailure(what: String, e: Throwable): String =
        "$what failed: " + (e.message ?: e.javaClass.simpleName)

    // one store write per action, then a fresh engine load so the list shows what
    // the engine will show on its next round
    fun storeWrite(what: String, block: () -> Unit) {
        actionError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    block()
                    MonitorEngine.refresh(context)
                }.exceptionOrNull()?.let { storeFailure(what, it) }
            }
            actionError = err
            loadAll()
        }
    }

    fun saveHost(host: MonitorHost) {
        storeWrite(if (host.id.isEmpty()) "Adding the host" else "Saving the host") {
            if (host.id.isEmpty()) {
                MonitorStore.upsertHost(
                    context,
                    host.copy(id = MonitorStore.newHostId(context), profileId = profileId),
                )
            } else {
                // editing keeps the host's own scope: a host that applies to every
                // profile must not be narrowed just because it was edited here
                val existing = hosts.firstOrNull { it.id == host.id }
                MonitorStore.upsertHost(
                    context,
                    host.copy(profileId = existing?.profileId ?: host.profileId),
                )
            }
        }
        editorOpen = false
    }

    // Engine calls read the store and start background loops: off the UI thread,
    // and their failures become a line above the list instead of a crash.
    fun engineCall(what: String, block: () -> String?) {
        actionError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { storeFailure(what, it) }
            }
            actionError = err
        }
    }

    // ---- engine state ----------------------------------------------------
    val running by MonitorEngine.running.collectAsState()
    val runtimes by MonitorEngine.runtimes.collectAsState()
    val reason by MonitorEngine.lastReason.collectAsState()

    // ---- VPN presence and the clock behind every "12 s ago" --------------
    var vpnUp by remember { mutableStateOf(VpnState.connectedNow()) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            vpnUp = VpnState.connectedNow()
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    LaunchedEffect(profileId) {
        loadAll()
        withContext(Dispatchers.IO) { runCatching { MonitorEngine.refresh(context) } }
    }

    // ---- transient screen state -----------------------------------------
    val profileHosts = hosts.filter { it.profileId == profileId || it.profileId.isEmpty() }
    val enabledCount = profileHosts.count { it.enabled }
    val knownGroups = profileHosts.map { it.group.trim() }.filter { it.isNotEmpty() }
        .distinct().sortedBy { it.lowercase() }
    val cfg = settings

    val open = detailHostId
    if (open != null) {
        HostDetailScreen(hostId = open, onBack = { detailHostId = null })
        return
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(
                text = "Monitoring · $profileLabel",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
            )
            TextButton(
                enabled = cfg != null,
                onClick = { showSettings = true },
            ) { Text("Settings") }
        }

        VpnBanner(up = vpnUp)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (running) "Monitoring: running" else "Monitoring: stopped",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (enabledCount == 1) "1 host enabled" else "$enabledCount hosts enabled",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (reason.isNotEmpty()) {
            Text(
                text = reasonText(reason),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button(
                enabled = !running,
                onClick = {
                    engineCall("Starting monitoring") {
                        MonitorEngine.start(context)
                        null
                    }
                },
            ) { Text("Start") }
            OutlinedButton(
                enabled = running,
                onClick = {
                    engineCall("Stopping monitoring") {
                        MonitorEngine.stop(context)
                        null
                    }
                },
            ) { Text("Stop") }
            OutlinedButton(
                enabled = profileHosts.any { it.enabled },
                onClick = {
                    engineCall("Checking hosts") {
                        var failed = 0
                        for (h in profileHosts.filter { it.enabled }) {
                            try {
                                MonitorEngine.checkNow(context, h.id)
                            } catch (e: Exception) {
                                failed++
                            }
                        }
                        if (failed > 0) "Could not start $failed check(s)" else null
                    }
                },
            ) { Text("Check all now") }
            OutlinedButton(
                onClick = {
                    editorHost = null
                    editorOpen = true
                },
            ) { Text("Add host") }
        }

        if (actionError != null) {
            Text(
                text = actionError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        when {
            loading && cfg == null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp))
                    Text("Loading hosts…", style = MaterialTheme.typography.bodySmall)
                }
            }

            storeError != null -> {
                Text("Could not read the monitoring store.", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = storeError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = { loading = true; reload() }) { Text("Retry") }
            }

            profileHosts.isEmpty() -> {
                Text(
                    text = "No hosts monitored yet",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Add a host to watch its reachability through the VPN. " +
                        "A check runs ICMP, TCP or both on the interval you set.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> {
                val filtered = profileHosts.filter { matchesFilter(filter, runtimes[it.id]) }
                StatusFilterRow(
                    filter = filter,
                    hosts = profileHosts,
                    runtimes = runtimes,
                    onFilter = { filter = it },
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = "No hosts with this status.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // grouped hosts first, ungrouped last; inside a group, by name
                    val groups = filtered.groupBy { it.group.trim() }.toList()
                        .sortedWith(
                            compareBy<Pair<String, List<MonitorHost>>> { it.first.isEmpty() }
                                .thenBy { it.first.lowercase() },
                        )
                    for (g in groups) {
                        Text(
                            text = g.first.ifEmpty { "Ungrouped" },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        for (h in g.second.sortedBy { it.name.lowercase() }) {
                            HostRow(
                                host = h,
                                rt = runtimes[h.id],
                                now = nowMs,
                                onOpen = { detailHostId = h.id },
                                onCheck = {
                                    engineCall("Checking ${h.name}") {
                                        MonitorEngine.checkNow(context, h.id)
                                        null
                                    }
                                },
                                onEdit = {
                                    editorHost = h
                                    editorOpen = true
                                },
                                onDuplicate = {
                                    storeWrite("Duplicating the host") {
                                        MonitorStore.upsertHost(
                                            context,
                                            h.copy(
                                                id = MonitorStore.newHostId(context),
                                                name = h.name + " copy",
                                            ),
                                        )
                                    }
                                },
                                onToggleEnabled = {
                                    storeWrite("Changing the host") {
                                        MonitorStore.upsertHost(
                                            context,
                                            h.copy(enabled = !h.enabled),
                                        )
                                    }
                                },
                                onDelete = { deleteTarget = h },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (editorOpen && cfg != null) {
        HostEditorDialog(
            initial = editorHost,
            profileId = profileId,
            defaults = cfg,
            knownGroups = knownGroups,
            onDismiss = { editorOpen = false },
            onSave = { saveHost(it) },
        )
    }

    if (showSettings && cfg != null) {
        MonitorSettingsSheet(
            settings = cfg,
            onDismiss = { showSettings = false },
            onSave = { updated ->
                showSettings = false
                storeWrite("Saving the settings") { MonitorStore.saveSettings(context, updated) }
            },
        )
    }

    val doomed = deleteTarget
    if (doomed != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete host?") },
            text = {
                Text(
                    "\"${doomed.name}\" stops being monitored and its stored statistics are " +
                        "removed. Its events stay in the history of this device.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    storeWrite("Deleting the host") { MonitorStore.deleteHost(context, doomed.id) }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun VpnBanner(up: Boolean) {
    val bg = if (up) Color(0xFFD7F0DA) else Color(0xFFE4E2E6)
    val fg = if (up) Color(0xFF1B5E20) else Color(0xFF44474A)
    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = if (up) "VPN connected — checks use the tunnel"
            else "VPN disconnected — checks are paused, statuses show the last known result",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusFilterRow(
    filter: StatusFilter,
    hosts: List<MonitorHost>,
    runtimes: Map<String, HostRuntime>,
    onFilter: (StatusFilter) -> Unit,
) {
    val up = hosts.count { runtimes[it.id]?.status == HostStatus.UP }
    val down = hosts.count { runtimes[it.id]?.status == HostStatus.DOWN }
    val unknown = hosts.size - up - down
    val counts = mapOf(
        StatusFilter.All to hosts.size,
        StatusFilter.Up to up,
        StatusFilter.Down to down,
        StatusFilter.Unknown to unknown,
    )

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (f in StatusFilter.values()) {
            FilterChip(
                selected = filter == f,
                onClick = { onFilter(f) },
                label = { Text("${f.label} ${counts[f] ?: 0}") },
            )
        }
    }
}

@Composable
private fun HostRow(
    host: MonitorHost,
    rt: HostRuntime?,
    now: Long,
    onOpen: () -> Unit,
    onCheck: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val status = rt?.status ?: HostStatus.UNKNOWN

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = "Open details for ${host.name}",
                role = Role.Button,
                onClick = onOpen,
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusChip(status)
                Text(
                    text = host.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = hostAddressLine(host),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = hostMetricsLine(host, rt, now),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val showError = status == HostStatus.DOWN || status == HostStatus.ERROR ||
                status == HostStatus.ICMP_BLOCKED
            if (showError && hasText(rt?.lastError)) {
                Text(
                    text = textOr(rt?.lastError, ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box {
            TextButton(
                onClick = { menuOpen = true },
                modifier = Modifier.semantics {
                    contentDescription = "Actions for ${host.name}"
                },
            ) { Text("⋮", style = MaterialTheme.typography.titleMedium) }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Check now") },
                    onClick = { menuOpen = false; onCheck() },
                )
                DropdownMenuItem(
                    text = { Text(if (host.enabled) "Disable" else "Enable") },
                    onClick = { menuOpen = false; onToggleEnabled() },
                )
                DropdownMenuItem(
                    text = { Text("Edit") },
                    onClick = { menuOpen = false; onEdit() },
                )
                DropdownMenuItem(
                    text = { Text("Duplicate") },
                    onClick = { menuOpen = false; onDuplicate() },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Delete") },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonitorSettingsSheet(
    settings: MonitorSettings,
    onDismiss: () -> Unit,
    onSave: (MonitorSettings) -> Unit,
) {
    var interval by remember { mutableStateOf(settings.defaultIntervalSec.toString()) }
    var timeout by remember { mutableStateOf(settings.defaultTimeoutMs.toString()) }
    var attempts by remember { mutableStateOf(settings.defaultAttempts.toString()) }
    var concurrency by remember { mutableStateOf(settings.concurrency.toString()) }
    var failThreshold by remember { mutableStateOf(settings.failThreshold.toString()) }
    var recoverThreshold by remember { mutableStateOf(settings.recoverThreshold.toString()) }
    var autoStart by remember { mutableStateOf(settings.autoStartOnVpn) }
    var autoStop by remember { mutableStateOf(settings.autoStopOnVpnLoss) }
    var notify by remember { mutableStateOf(settings.notify) }
    var touched by remember { mutableStateOf(emptySet<String>()) }

    val intervalNum = interval.trim().toIntOrNull()
    val timeoutNum = timeout.trim().toIntOrNull()
    val attemptsNum = attempts.trim().toIntOrNull()
    val concurrencyNum = concurrency.trim().toIntOrNull()
    val failNum = failThreshold.trim().toIntOrNull()
    val recoverNum = recoverThreshold.trim().toIntOrNull()

    val intervalErr = if (intervalNum == null || intervalNum < 5) "At least 5 seconds" else null
    val timeoutErr = if (timeoutNum == null || timeoutNum !in 200..30000) "200–30000 ms" else null
    val attemptsErr = if (attemptsNum == null || attemptsNum !in 1..10) "1–10" else null
    val concurrencyErr = if (concurrencyNum == null || concurrencyNum !in 1..16) "1–16" else null
    val failErr = if (failNum == null || failNum !in 1..20) "1–20" else null
    val recoverErr = if (recoverNum == null || recoverNum !in 1..20) "1–20" else null

    val valid = intervalErr == null && timeoutErr == null && attemptsErr == null &&
        concurrencyErr == null && failErr == null && recoverErr == null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Monitoring settings", style = MaterialTheme.typography.titleMedium)
            Text(
                "Defaults for new hosts, the engine's pacing, and when monitoring follows the VPN.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SettingsField(
                label = "Default interval (s)",
                value = interval,
                onValueChange = { interval = it; touched = touched + "interval" },
                error = if ("interval" in touched) intervalErr else null,
            )
            SettingsField(
                label = "Default timeout (ms)",
                value = timeout,
                onValueChange = { timeout = it; touched = touched + "timeout" },
                error = if ("timeout" in touched) timeoutErr else null,
            )
            SettingsField(
                label = "Default attempts",
                value = attempts,
                onValueChange = { attempts = it; touched = touched + "attempts" },
                error = if ("attempts" in touched) attemptsErr else null,
            )
            SettingsField(
                label = "Concurrent checks",
                value = concurrency,
                onValueChange = { concurrency = it; touched = touched + "concurrency" },
                error = if ("concurrency" in touched) concurrencyErr else null,
            )
            SettingsField(
                label = "Fail threshold",
                value = failThreshold,
                onValueChange = { failThreshold = it; touched = touched + "fail" },
                error = if ("fail" in touched) failErr else null,
                hint = "consecutive failures before a host is DOWN",
            )
            SettingsField(
                label = "Recover threshold",
                value = recoverThreshold,
                onValueChange = { recoverThreshold = it; touched = touched + "recover" },
                error = if ("recover" in touched) recoverErr else null,
                hint = "consecutive successes before a host is UP",
            )

            SettingsSwitch("Start with the VPN", autoStart) { autoStart = it }
            SettingsSwitch("Stop when the VPN drops", autoStop) { autoStop = it }
            SettingsSwitch("Notify on status change", notify) { notify = it }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Button(
                    enabled = valid,
                    onClick = {
                        if (valid) {
                            onSave(
                                settings.copy(
                                    defaultIntervalSec = intervalNum!!,
                                    defaultTimeoutMs = timeoutNum!!,
                                    defaultAttempts = attemptsNum!!,
                                    concurrency = concurrencyNum!!,
                                    failThreshold = failNum!!,
                                    recoverThreshold = recoverNum!!,
                                    autoStartOnVpn = autoStart,
                                    autoStopOnVpnLoss = autoStop,
                                    notify = notify,
                                ),
                            )
                        }
                    },
                ) { Text("Save") }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun SettingsField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String? = null,
    hint: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = if (error != null) {
            { Text(error) }
        } else if (hint != null) {
            { Text(hint) }
        } else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// ---- formatting shared by the list and the detail screen ------------------

internal fun hasText(v: String?): Boolean = !v.isNullOrBlank()

// The engine reports why it is (not) running as a short token; the screen owes
// the user a sentence.
internal fun reasonText(reason: String): String = when (reason) {
    "" -> ""
    "started" -> "Started by you"
    "auto_vpn" -> "Auto-started when the VPN connected"
    "stopped" -> "Stopped by you"
    "vpn_lost" -> "Stopped because the VPN dropped"
    "vpn_connected" -> "VPN connected — monitoring stays stopped (auto-start is off)"
    else -> "Last change: " + reason
}

internal fun textOr(v: String?, fallback: String = "—"): String =
    if (v.isNullOrBlank()) fallback else v

internal fun fmtRtt(ms: Number?): String =
    if (ms == null || ms.toLong() <= 0L) "—" else ms.toLong().toString() + " ms"

internal fun fmtLoss(pct: Number?): String {
    if (pct == null) return "—"
    val v = pct.toDouble()
    if (v <= 0.0) return "0 %"
    return if (v < 10.0) String.format(Locale.US, "%.1f %%", v)
    else String.format(Locale.US, "%.0f %%", v)
}

internal fun agoText(at: Number?, now: Long): String {
    val t = at?.toLong() ?: 0L
    if (t <= 0L) return "never"
    val d = (now - t) / 1000L
    return when {
        d < 0L -> "just now"
        d < 1L -> "just now"
        d < 60L -> "$d s ago"
        d < 3600L -> (d / 60L).toString() + " min ago"
        d < 86400L -> (d / 3600L).toString() + " h ago"
        else -> (d / 86400L).toString() + " d ago"
    }
}

internal fun statusLabel(s: HostStatus): String = when (s) {
    HostStatus.UNKNOWN -> "Unknown"
    HostStatus.CHECKING -> "Checking"
    HostStatus.UP -> "Up"
    HostStatus.DOWN -> "Down"
    HostStatus.NO_VPN -> "No VPN"
    HostStatus.ERROR -> "Error"
    HostStatus.ICMP_BLOCKED -> "ICMP blocked"
}

// Colour carries the state: green up, red down, amber for "not a verdict"
// (in flight or ICMP filtered), grey for unknown / paused / error.
internal fun statusColors(s: HostStatus): Pair<Color, Color> = when (s) {
    HostStatus.UP -> Color(0xFFD7F0DA) to Color(0xFF1B5E20)
    HostStatus.DOWN -> Color(0xFFFFDAD6) to Color(0xFFB3261E)
    HostStatus.CHECKING, HostStatus.ICMP_BLOCKED -> Color(0xFFFFE9C2) to Color(0xFF7A4F01)
    else -> Color(0xFFE4E2E6) to Color(0xFF44474A)
}

@Composable
internal fun StatusChip(status: HostStatus, modifier: Modifier = Modifier) {
    val colors = statusColors(status)
    Surface(
        color = colors.first,
        contentColor = colors.second,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Text(
            text = statusLabel(status),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

internal fun methodText(m: ProbeMethod): String = when (m) {
    ProbeMethod.ICMP -> "ICMP"
    ProbeMethod.TCP -> "TCP"
    ProbeMethod.BOTH -> "ICMP+TCP"
}

// The address a check actually uses, so the row never hides which family ran.
internal fun hostAddressLine(host: MonitorHost): String {
    val parts = mutableListOf<String>()
    val a4 = host.address4.trim()
    val a6 = host.address6.trim()
    val dns = host.dnsName.trim()
    if (a4.isNotEmpty()) parts += a4
    if (a6.isNotEmpty()) parts += a6
    if (dns.isNotEmpty()) parts += dns
    val method = methodText(host.method)
    val port = if (host.method == ProbeMethod.ICMP) "" else ":${host.tcpPort}"
    val addr = if (parts.isEmpty()) "no address" else parts.joinToString(" · ")
    return "$addr · $method$port"
}

internal fun hostMetricsLine(host: MonitorHost, rt: HostRuntime?, now: Long): String {
    val parts = mutableListOf<String>()
    if (!host.enabled) parts += "disabled"
    if (rt == null) {
        parts += "not checked yet"
        return parts.joinToString(" · ")
    }
    parts += "last " + fmtRtt(rt.lastRttMs)
    parts += "checked " + agoText(rt.lastCheckAt, now)
    parts += "loss " + fmtLoss(rt.lossPct)
    return parts.joinToString(" · ")
}
