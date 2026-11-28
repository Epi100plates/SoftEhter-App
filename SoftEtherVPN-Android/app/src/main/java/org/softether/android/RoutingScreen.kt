package org.softether.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

// Route editing page. The profile's CFG text is the only input: the screen
// parses it, keeps the edits locally and hands the recomposed CFG back through
// onApply — persisting it stays with the caller (AppViewModel).
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutingScreen(
    cfgText: String,
    profileId: String,
    profileLabel: String,
    onApply: (String) -> Unit,
    onBack: () -> Unit,
) {
    var cfg by remember(cfgText) { mutableStateOf(SeConfig.fromCfg(cfgText)) }
    var mode by remember(cfgText) { mutableStateOf(RouteRules.modeOf(cfg)) }
    var rows4 by remember(cfgText) { mutableStateOf(RouteRules.rowsOf(cfg, false)) }
    var rows6 by remember(cfgText) { mutableStateOf(RouteRules.rowsOf(cfg, true)) }
    var editing by remember { mutableStateOf<RouteRow?>(null) }
    var addingV6 by remember { mutableStateOf<Boolean?>(null) }
    var idSeq by remember { mutableStateOf(0) }

    fun nextRowId(): String {
        idSeq += 1
        return "new-$idSeq"
    }

    fun upsert(row: RouteRow) {
        rows4 = rows4.filter { it.id != row.id }
        rows6 = rows6.filter { it.id != row.id }
        if (row.v6) rows6 = rows6 + row else rows4 = rows4 + row
    }

    // How the CFG would look right now; both the applied markers and the save
    // button work off this draft, never off the state the profile started with.
    val draft = RouteRules.withRows(RouteRules.withRows(cfg, false, rows4), true, rows6)
    val allRows = rows4 + rows6
    val snapshot = remember { AppliedRoutes.current }
    val applied = RouteApplied.status(allRows, draft, snapshot)
    val issues = RouteRules.conflicts(
        allRows,
        snapshot?.addresses?.firstOrNull { it.isNotEmpty() && !it.contains(':') }
            ?: cfg.staticIp.takeIf { it.isNotEmpty() && !cfg.dhcp },
        snapshot?.addresses?.firstOrNull { it.contains(':') }
            ?: cfg.staticIpv6.takeIf { it.isNotEmpty() && !cfg.ra6 },
    )

    Column(
        // The routing screen is longer than a phone viewport (modes, both families,
        // checks, actions): the root owns the vertical scroll so the save/cancel row
        // and the route checks are always reachable.
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Column(modifier = Modifier.padding(start = 8.dp)) {
                Text("Routing", style = MaterialTheme.typography.titleMedium)
                Text(
                    profileLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider()

        Text("Routing mode", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (m in RouteMode.entries) {
                TextButton(onClick = {
                    mode = m
                    cfg = RouteRules.applyMode(cfg, m)
                    rows4 = RouteRules.rowsOf(cfg, false)
                    rows6 = RouteRules.rowsOf(cfg, true)
                }) {
                    Text(
                        m.label,
                        color = if (mode == m) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            mode.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (mode == RouteMode.FULL_TUNNEL) {
            FullTunnelWarning()
        }

        RunningStateLine(rows = allRows, applied = applied, snapshot = snapshot, profileId = profileId)

        HorizontalDivider()

        Text("Automatic routes", style = MaterialTheme.typography.titleSmall)
        AutoRoutesLine(
            v6 = false,
            auto = cfg.routesAuto4,
            bypassed = rows4.filter { !it.active }.map { it.cidr },
        )
        AutoRoutesLine(
            v6 = true,
            auto = cfg.routesAuto6,
            bypassed = rows6.filter { !it.active }.map { it.cidr },
        )
        if (mode != RouteMode.AUTO && mode != RouteMode.MIXED) {
            Text(
                "With automatic routes off, the bypass list still shapes a manual default route " +
                    "and removes covered manual entries.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider()

        Text("Routes through the tunnel", style = MaterialTheme.typography.titleSmall)
        Text(
            "Switch a route off to keep it in the profile but bypass it: a bypassed prefix is " +
                "excluded from the automatic default route instead of being routed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        RouteFamilySection(
            title = "IPv4",
            rows = rows4,
            applied = applied,
            issues = issues,
            onAdd = { addingV6 = false },
            onToggle = { row, on -> rows4 = rows4.map { if (it.id == row.id) it.copy(active = on) else it } },
            onEdit = { editing = it },
            onDelete = { row -> rows4 = rows4.filter { it.id != row.id } },
        )
        RouteFamilySection(
            title = "IPv6",
            rows = rows6,
            applied = applied,
            issues = issues,
            onAdd = { addingV6 = true },
            onToggle = { row, on -> rows6 = rows6.map { if (it.id == row.id) it.copy(active = on) else it } },
            onEdit = { editing = it },
            onDelete = { row -> rows6 = rows6.filter { it.id != row.id } },
        )

        if (issues.isNotEmpty()) {
            HorizontalDivider()
            Text("Route checks", style = MaterialTheme.typography.titleSmall)
            for (issue in issues) {
                Text(
                    issue.cidr + " — " + issuePrefix(issue) + issue.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (issue.severity == RouteSeverity.ERROR) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        HorizontalDivider()

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val text = draft.toCfg()
                if (text.isNotEmpty()) {
                    onApply(text)
                } else {
                    SeNative.lastError = SeNative.lastError.ifEmpty { "CFG save failed." }
                }
            }) { Text("Save routes") }
            OutlinedButton(onClick = onBack) { Text("Cancel") }
        }
        Text(
            "Routes are installed when the VPN interface is built: while connected, disconnect " +
                "and connect again for a change to take effect.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val initial = editing
    if (initial != null || addingV6 != null) {
        RouteDialog(
            startV6 = initial?.v6 ?: (addingV6 == true),
            initial = initial,
            onSave = { row ->
                upsert(if (initial == null) row.copy(id = nextRowId()) else row)
                editing = null
                addingV6 = null
            },
            onDismiss = {
                editing = null
                addingV6 = null
            },
        )
    }
}

private fun issuePrefix(issue: RouteIssue): String =
    if (issue.severity == RouteSeverity.ERROR) "Error: " else "Warning: "

@Composable
private fun FullTunnelWarning() {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                "Full tunnel selected",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                "All traffic goes through the tunnel; remote LAN and local services may become " +
                    "unreachable while the VPN is connected.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun RunningStateLine(
    rows: List<RouteRow>,
    applied: Map<String, Boolean>,
    snapshot: AppliedRoutes.Snapshot?,
    profileId: String,
) {
    val routed = rows.filter { it.active }
    val onInterface = routed.count { applied[it.id] == true }
    val text = when {
        snapshot == null -> "No VPN is running: nothing is applied yet."
        snapshot.profileId.isNotEmpty() && snapshot.profileId != profileId ->
            "The running VPN was built from another profile (${snapshot.profileId}); reconnect after saving."
        routed.isEmpty() -> "VPN running, no route rows to apply."
        else -> "Applied in the running VPN: $onInterface of ${routed.size} route(s)" +
            (if (snapshot.reused) " (interface reused)." else ".")
    }
    Text(text, style = MaterialTheme.typography.bodySmall)

    val bypassed = rows.filter { !it.active }
    if (bypassed.isNotEmpty() && snapshot != null) {
        val live = bypassed.count { applied[it.id] == true }
        Text(
            "Bypass prefixes in effect: $live of ${bypassed.size}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoRoutesLine(v6: Boolean, auto: Boolean, bypassed: List<String>) {
    val family = if (v6) "IPv6" else "IPv4"
    val defaultCidr = if (v6) "::/0" else "0.0.0.0/0"
    val nets = bypassed.mapNotNull { net46Of(it) }
        .filter { it.bits == if (v6) 128 else 32 }
    val entries = netSubtract(if (v6) netV6Default else netV4Default, nets, 96).size
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("$family: " + (if (auto) "automatic" else "off"))
        Text(
            if (auto) {
                val extra = if (v6) {
                    " The router-advertised prefix is added as well."
                } else {
                    " Classless static routes from DHCP option 121 are added too; their " +
                        "gateway is informational, the API installs the route in the tunnel."
                }
                "Installs $defaultCidr as $entries prefix(es) around the bypassed prefixes.$extra"
            } else {
                "No default route and no server-supplied routes: only the routed rows are installed."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (bypassed.isEmpty()) "Bypassed prefixes: none"
            else "Bypassed prefixes: " + bypassed.joinToString(", "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RouteFamilySection(
    title: String,
    rows: List<RouteRow>,
    applied: Map<String, Boolean>,
    issues: List<RouteIssue>,
    onAdd: () -> Unit,
    onToggle: (RouteRow, Boolean) -> Unit,
    onEdit: (RouteRow) -> Unit,
    onDelete: (RouteRow) -> Unit,
) {
    val routed = rows.count { it.active }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$title routes ($routed routed, ${rows.size - routed} bypassed)",
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAdd) { Text("Add $title route") }
        }
        if (rows.isEmpty()) {
            Text(
                "No $title routes yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (row in rows) {
            RouteRowItem(
                row = row,
                applied = applied[row.id] == true,
                issues = issues.filter { it.cidr == RouteRules.normalizeCidr(row.cidr) },
                onToggle = { onToggle(row, it) },
                onEdit = { onEdit(row) },
                onDelete = { onDelete(row) },
            )
        }
    }
}

@Composable
private fun RouteRowItem(
    row: RouteRow,
    applied: Boolean,
    issues: List<RouteIssue>,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    row.cidr,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (row.active) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val meta = listOf(row.label, row.description)
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    when {
                        !row.active -> "Bypassed: kept in the profile, not routed"
                        applied -> "Applied in the running VPN"
                        else -> "Not in the running VPN yet"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.active && applied) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = row.active, onCheckedChange = onToggle)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onEdit) { Text("Edit") }
            TextButton(onClick = onDelete) { Text("Delete") }
        }
        for (issue in issues) {
            Text(
                issuePrefix(issue) + issue.message,
                style = MaterialTheme.typography.bodySmall,
                color = if (issue.severity == RouteSeverity.ERROR) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun RouteDialog(
    startV6: Boolean,
    initial: RouteRow?,
    onSave: (RouteRow) -> Unit,
    onDismiss: () -> Unit,
) {
    val split = initial?.cidr?.let { c ->
        val i = c.indexOf('/')
        if (i < 0) c to "" else c.substring(0, i) to c.substring(i + 1)
    }
    var fam6 by remember { mutableStateOf(startV6) }
    var net by remember { mutableStateOf(split?.first ?: "") }
    var plen by remember { mutableStateOf(split?.second ?: (if (startV6) "64" else "24")) }
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }

    val combined = "$net/$plen"
    val error = if (plen.isBlank()) {
        "Prefix length is missing (0-" + (if (fam6) 128 else 32) + ")."
    } else {
        RouteRules.validateCidr(combined, fam6)
    }
    val normalized = if (error == null) RouteRules.normalizeCidr(combined) else null
    val canSave = error == null && normalized != null && net.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add route" else "Edit route") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Address family",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    for (v6 in listOf(false, true)) {
                        TextButton(onClick = {
                            if (fam6 != v6) {
                                fam6 = v6
                                net = ""
                                plen = if (v6) "64" else "24"
                            }
                        }) {
                            Text(
                                if (v6) "IPv6" else "IPv4",
                                color = if (fam6 == v6) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = net,
                    onValueChange = { net = it },
                    label = { Text("Network address") },
                    placeholder = { Text(if (fam6) "2001:db8::" else "10.0.0.0") },
                    singleLine = true,
                    isError = net.isNotBlank() && error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = plen,
                    onValueChange = { input -> plen = input.filter { it.isDigit() } },
                    label = { Text("Prefix length") },
                    placeholder = { Text(if (fam6) "64" else "24") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    error != null && net.isNotBlank() -> Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    normalized != null -> Text(
                        "Saved as $normalized",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    normalized?.let { cidr ->
                        onSave(
                            RouteRow(
                                id = initial?.id ?: "",
                                cidr = cidr,
                                label = label.trim(),
                                description = description.trim(),
                                active = initial?.active ?: true,
                                v6 = fam6,
                            ),
                        )
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
