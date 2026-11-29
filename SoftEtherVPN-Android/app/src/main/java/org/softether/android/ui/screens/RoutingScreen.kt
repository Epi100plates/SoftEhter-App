package org.softether.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.AppliedRoutes
import org.softether.android.R
import org.softether.android.RouteApplied
import org.softether.android.RouteIssue
import org.softether.android.RouteMode
import org.softether.android.RouteRow
import org.softether.android.RouteRules
import org.softether.android.RouteSeverity
import org.softether.android.SeConfig
import org.softether.android.net46Of
import org.softether.android.netSubtract
import org.softether.android.netV4Default
import org.softether.android.netV6Default
import org.softether.android.ui.components.ActionBar
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppMenuItem
import org.softether.android.ui.components.AppMenu
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.ChoiceRow
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.InfoRow
import org.softether.android.ui.components.MonoText
import org.softether.android.ui.components.NoticeBanner
import org.softether.android.ui.components.NoticeTone
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.StatusLine
import org.softether.android.ui.components.TopBarAction
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// Routing is a property of the selected profile, so this screen owns nothing but a
// draft: it parses the profile CFG, keeps the route edits locally and hands the
// recomposed CFG back through onApply — persisting it stays with AppViewModel.
// Every "applied" marker is derived from AppliedRoutes through RouteApplied, so the
// screen can never claim that the running interface carries a route it does not.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutingScreen(
    cfgText: String,
    profileId: String,
    profileLabel: String,
    onApply: (String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onDirtyChange: (Boolean) -> Unit = {},
) {
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()

    // AppliedRoutes is a volatile field written by VpnEngine from another thread, not
    // Compose state. A slow poll is what keeps this tab honest while it stays open:
    // without it the applied markers would freeze at the moment the tab was opened.
    val snapshot by produceState(initialValue = AppliedRoutes.current) {
        while (true) {
            value = AppliedRoutes.current
            delay(2000)
        }
    }

    // The draft is keyed on the profile text: switching profiles hands this screen a
    // different CFG and starts again from a clean copy.
    var cfg by remember(cfgText) { mutableStateOf<SeConfig?>(null) }
    var mode by remember(cfgText) { mutableStateOf(RouteMode.AUTO) }
    var rows4 by remember(cfgText) { mutableStateOf<List<RouteRow>>(emptyList()) }
    var rows6 by remember(cfgText) { mutableStateOf<List<RouteRow>>(emptyList()) }
    var dirty by remember(cfgText) { mutableStateOf(false) }
    var saving by remember(cfgText) { mutableStateOf(false) }
    var reloadKey by remember(cfgText) { mutableStateOf(0) }
    var idSeq by remember(cfgText) { mutableStateOf(0) }
    var editing by remember(cfgText) { mutableStateOf<RouteRow?>(null) }
    var addingV6 by remember(cfgText) { mutableStateOf<Boolean?>(null) }
    // Save feedback survives the cfgText reload a save causes (same profile) but not a
    // profile switch, which is a different profile's routes.
    var feedback by remember(profileId) { mutableStateOf<SaveFeedback?>(null) }

    // The tab host asks before leaving: an unsaved route draft must not disappear
    // because the user tapped another destination.
    LaunchedEffect(dirty) { onDirtyChange(dirty) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onDirtyChange(false) }
    }

    LaunchedEffect(cfgText, reloadKey) {
        val parsed = withContext(Dispatchers.IO) { SeConfig.fromCfg(cfgText) }
        cfg = parsed
        mode = RouteRules.modeOf(parsed)
        rows4 = RouteRules.rowsOf(parsed, false)
        rows6 = RouteRules.rowsOf(parsed, true)
        dirty = false
    }

    val base = cfg
    val rows = rows4 + rows6
    // The CFG the profile would carry right now: both the applied markers and the
    // save button work off this draft, never off the state the profile started with.
    val draft = base?.let {
        RouteRules.withRows(RouteRules.withRows(it, false, rows4), true, rows6)
    }
    val applied: Map<String, Boolean> =
        if (draft == null) emptyMap() else RouteApplied.status(rows, draft, snapshot)
    val issues: List<RouteIssue> = if (base == null) {
        emptyList()
    } else {
        RouteRules.conflicts(
            rows = rows,
            vpnAddressV4 = snapshot?.addresses?.firstOrNull { it.isNotEmpty() && !it.contains(':') }
                ?: base.staticIp.takeIf { it.isNotEmpty() && !base.dhcp },
            vpnAddressV6 = snapshot?.addresses?.firstOrNull { it.contains(':') }
                ?: base.staticIpv6.takeIf { it.isNotEmpty() && !base.ra6 },
        )
    }

    fun edited() {
        dirty = true
        feedback = null
    }

    fun nextRowId(): String {
        idSeq += 1
        return "new-$idSeq"
    }

    fun selectMode(next: RouteMode) {
        val current = cfg ?: return
        // Re-selecting the current mode is not an edit: it would only enable Save
        // for a configuration that did not change.
        if (next == mode) return
        val changed = RouteRules.applyMode(current, next)
        cfg = changed
        mode = next
        rows4 = RouteRules.rowsOf(changed, false)
        rows6 = RouteRules.rowsOf(changed, true)
        edited()
    }

    fun upsertRow(row: RouteRow) {
        rows4 = rows4.filter { it.id != row.id }
        rows6 = rows6.filter { it.id != row.id }
        if (row.v6) rows6 = rows6 + row else rows4 = rows4 + row
        edited()
    }

    fun toggleRow(row: RouteRow, active: Boolean) {
        if (row.v6) {
            rows6 = rows6.map { if (it.id == row.id) it.copy(active = active) else it }
        } else {
            rows4 = rows4.map { if (it.id == row.id) it.copy(active = active) else it }
        }
        edited()
    }

    fun deleteRow(row: RouteRow) {
        if (row.v6) rows6 = rows6.filter { it.id != row.id } else rows4 = rows4.filter { it.id != row.id }
        edited()
    }

    fun save() {
        val current = draft ?: return
        if (saving || !dirty) return
        saving = true
        scope.launch {
            // Composing the CFG runs native code: never on the main thread.
            val text = withContext(Dispatchers.IO) {
                runCatching { current.toCfg() }.getOrDefault("")
            }
            saving = false
            if (text.isEmpty()) {
                feedback = SaveFeedback("The configuration could not be saved.", danger = true)
            } else {
                onApply(text)
                dirty = false
                feedback = SaveFeedback(
                    if (snapshot == null) "Saved. Connect to apply." else "Saved. Reconnect to apply.",
                    danger = false,
                )
            }
        }
    }

    fun discard() {
        if (saving) return
        feedback = null
        reloadKey += 1
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            // The tab host already spends the navigation-bar inset on the bottom
            // navigation, so the shared ActionBar must not pad it a second time here.
            .consumeWindowInsets(WindowInsets.navigationBars),
    ) {
        AppTopBar(
            title = "Routing",
            subtitle = profileLabel,
            actions = {
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_diagnostics),
                    description = "Open diagnostics",
                    onClick = onOpenDiagnostics,
                )
            },
        )

        if (base == null || draft == null) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = c.accent,
                    strokeWidth = 2.dp,
                )
            }
        } else {
            val routed = rows.filter { it.active }
            val bypassed = rows.filter { !it.active }
            val appliedRouted = routed.count { applied[it.id] == true }
            val appliedBypassed = bypassed.count { applied[it.id] == true }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = AppSpace.contentMax)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AppSpace.screenH),
            ) {
                Spacer(Modifier.height(AppSpace.l))

                // ---- mode ---------------------------------------------------
                SectionHeader("Mode")
                Spacer(Modifier.height(AppSpace.xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.xs),
                    modifier = Modifier.selectableGroup(),
                ) {
                    RouteMode.entries.forEach { option ->
                        FamilyChoice(
                            label = option.label,
                            selected = option == mode,
                            onClick = { selectMode(option) },
                        )
                    }
                }
                Spacer(Modifier.height(AppSpace.s))
                Text(
                    text = mode.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary,
                )
                if (mode == RouteMode.FULL_TUNNEL) {
                    Spacer(Modifier.height(AppSpace.m))
                    NoticeBanner(
                        tone = NoticeTone.Warning,
                        title = "Full tunnel",
                        body = "All traffic goes through the tunnel; remote LAN and local " +
                            "services may become unreachable.",
                    )
                }

                Spacer(Modifier.height(AppSpace.xxl))

                // ---- what the running tunnel really carries ------------------
                RunningRoutesStatus(
                    profileId = profileId,
                    snapshot = snapshot,
                    routedCount = routed.size,
                    appliedRouted = appliedRouted,
                    bypassCount = bypassed.size,
                    appliedBypass = appliedBypassed,
                    dirty = dirty,
                )

                Spacer(Modifier.height(AppSpace.xxl))

                // ---- route rows ---------------------------------------------
                SectionHeader("Routes")
                Spacer(Modifier.height(AppSpace.xs))
                RouteFamilyBlock(
                    family = "IPv4",
                    rows = rows4,
                    applied = applied,
                    onAdd = { addingV6 = false },
                    onToggle = { row, active -> toggleRow(row, active) },
                    onEdit = { editing = it },
                    onDelete = { deleteRow(it) },
                )
                Spacer(Modifier.height(AppSpace.l))
                RouteFamilyBlock(
                    family = "IPv6",
                    rows = rows6,
                    applied = applied,
                    onAdd = { addingV6 = true },
                    onToggle = { row, active -> toggleRow(row, active) },
                    onEdit = { editing = it },
                    onDelete = { deleteRow(it) },
                )

                Spacer(Modifier.height(AppSpace.xxl))

                // ---- automatic routes ---------------------------------------
                SectionHeader("Automatic routes")
                Spacer(Modifier.height(AppSpace.xs))
                InfoRow(
                    label = "IPv4",
                    value = automaticSummary(base.routesAuto4),
                    mono = false,
                )
                InfoRow(
                    label = "IPv6",
                    value = if (!base.useIpv6) "Off (IPv6 disabled)" else automaticSummary(base.routesAuto6),
                    mono = false,
                )
                InfoRow(
                    label = "Bypassed prefixes",
                    value = if (bypassed.isEmpty()) "None" else bypassed.joinToString(", ") { it.cidr },
                )
                Spacer(Modifier.height(AppSpace.s))
                Text(
                    text = "Automatic installs the default route plus the routes DHCP option 121 " +
                        "hands out; IPv6 also takes the router-advertised prefix.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )

                Spacer(Modifier.height(AppSpace.xl))

                // ---- checks -------------------------------------------------
                if (issues.isEmpty()) {
                    Text(
                        text = "No route conflicts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                    )
                } else {
                    SectionHeader("Checks")
                    Spacer(Modifier.height(AppSpace.xs))
                    issues.forEach { RouteIssueRow(it) }
                }

                Spacer(Modifier.height(AppSpace.xxl))
            }

            // ---- sticky save bar --------------------------------------------
            val saved = feedback
            if (dirty || saved != null) {
                val stateText = saved?.text ?: INSTALL_NOTE
                val stateColor = when {
                    saved == null -> c.inkMuted
                    saved.danger -> c.danger
                    else -> c.success
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.surface)
                        .padding(horizontal = AppSpace.screenH, vertical = AppSpace.s),
                ) {
                    Text(text = stateText, style = MaterialTheme.typography.bodySmall, color = stateColor)
                }
                if (dirty) {
                    ActionBar {
                        AppButton(
                            text = if (saving) "Saving…" else "Save routes",
                            onClick = { save() },
                            enabled = !saving,
                            modifier = Modifier.weight(1f),
                        )
                        AppButton(
                            text = "Discard",
                            onClick = { discard() },
                            enabled = !saving,
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    // ---- add/edit dialog ----------------------------------------------------
    val editingRow = editing
    if (editingRow != null || addingV6 != null) {
        RouteDialog(
            startV6 = editingRow?.v6 ?: (addingV6 == true),
            initial = editingRow,
            onSave = { row ->
                // An untouched edit dialog is not an edit: nothing gets marked dirty.
                if (editingRow == null) {
                    upsertRow(row.copy(id = nextRowId()))
                } else if (row != editingRow) {
                    upsertRow(row)
                }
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

private const val INSTALL_NOTE =
    "Routes are installed when the VPN interface is built; while connected, reconnect to " +
        "apply a change."

private data class SaveFeedback(val text: String, val danger: Boolean)

// What the running interface carries right now. The three cases are exclusive on
// purpose: nothing running, another profile's tunnel, or this profile's routes — and
// the last one only ever reports prefixes RouteApplied confirmed.
@Composable
private fun RunningRoutesStatus(
    profileId: String,
    snapshot: AppliedRoutes.Snapshot?,
    routedCount: Int,
    appliedRouted: Int,
    bypassCount: Int,
    appliedBypass: Int,
    dirty: Boolean,
) {
    val c = LocalAppColors.current
    val snap = snapshot
    when {
        snap == null -> NoticeBanner(
            tone = NoticeTone.Info,
            title = "Not applied yet",
            body = "No VPN is running. Routes are installed when the tunnel connects.",
        )

        snap.profileId.isNotEmpty() && snap.profileId != profileId -> NoticeBanner(
            tone = NoticeTone.Warning,
            title = "Running VPN uses another profile",
            body = "The running tunnel was built from ${snap.profileId}. Reconnect after " +
                "saving to apply these routes.",
        )

        else -> Column {
            val autoOn = snap.autoV4 || snap.autoV6
            when {
                routedCount == 0 && autoOn -> {
                    StatusLine(
                        color = c.success,
                        label = "Automatic routes applied",
                        detail = "${snap.routedV4.size} IPv4 · ${snap.routedV6.size} IPv6 prefixes",
                    )
                    Spacer(Modifier.height(AppSpace.xs))
                    Text(
                        text = "No manual routes: the hub's routes carry the tunnel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                    )
                }

                routedCount == 0 -> StatusLine(
                    color = c.inkMuted,
                    label = "No routes go through the tunnel",
                    detail = "Automatic routes are off and no manual row is routed.",
                )

                appliedRouted == routedCount -> StatusLine(
                    color = c.success,
                    label = "Applied in the running VPN: $appliedRouted of $routedCount manual routes",
                    detail = if (snap.reused) "interface reused" else null,
                )

                else -> {
                    StatusLine(
                        color = c.warning,
                        label = "Applied in the running VPN: $appliedRouted of $routedCount manual routes",
                    )
                    Spacer(Modifier.height(AppSpace.xs))
                    Text(
                        text = if (dirty) {
                            "These rows are not on the running interface yet — save, then reconnect."
                        } else {
                            "Saved, not applied yet — reconnect to apply."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.warning,
                    )
                }
            }
            if (autoOn && routedCount > 0) {
                Spacer(Modifier.height(AppSpace.xs))
                Text(
                    text = "Automatic routes also apply: ${snap.routedV4.size} IPv4 · " +
                        "${snap.routedV6.size} IPv6 prefixes on the interface.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
            }
            // Only meaningful while the draft and the saved profile agree; with
            // unsaved edits RouteApplied reports every row as not applied.
            if (!dirty && bypassCount > 0) {
                Spacer(Modifier.height(AppSpace.xs))
                Text(
                    text = "Bypass prefixes in effect: $appliedBypass of $bypassCount.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun RouteFamilyBlock(
    family: String,
    rows: List<RouteRow>,
    applied: Map<String, Boolean>,
    onAdd: () -> Unit,
    onToggle: (RouteRow, Boolean) -> Unit,
    onEdit: (RouteRow) -> Unit,
    onDelete: (RouteRow) -> Unit,
) {
    val c = LocalAppColors.current
    val routed = rows.count { it.active }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .padding(vertical = AppSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = family, style = MaterialTheme.typography.labelLarge, color = c.ink)
        Spacer(Modifier.weight(1f))
        Text(
            text = "$routed routed · ${rows.size - routed} bypassed",
            style = AppType.monoSmall,
            color = c.inkMuted,
        )
        IconButton(onClick = onAdd, modifier = Modifier.size(40.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_ui_add),
                contentDescription = "Add $family route",
                tint = c.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    Hairline()

    if (rows.isEmpty()) {
        Spacer(Modifier.height(AppSpace.s))
        Text(
            text = "No $family routes yet.",
            style = MaterialTheme.typography.bodySmall,
            color = c.inkMuted,
        )
        Spacer(Modifier.height(AppSpace.xs))
        AppButton(
            text = "Add $family route",
            onClick = onAdd,
            variant = ButtonVariant.Quiet,
        )
    } else {
        rows.forEachIndexed { index, row ->
            key(row.id) {
                RouteRowItem(
                    row = row,
                    applied = applied[row.id] == true,
                    onToggle = { active -> onToggle(row, active) },
                    onEdit = { onEdit(row) },
                    onDelete = { onDelete(row) },
                )
            }
            if (index != rows.lastIndex) Hairline()
        }
    }
}

@Composable
private fun RouteRowItem(
    row: RouteRow,
    applied: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = LocalAppColors.current
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AppSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = AppSpace.s)) {
            MonoText(
                text = row.cidr,
                style = AppType.monoMedium,
                color = if (row.active) c.ink else c.inkMuted,
                maxLines = 1,
            )
            val meta = listOf(row.label, row.description)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val (stateText, stateColor) = when {
                !row.active -> "Bypassed — kept, not routed" to c.warning
                applied -> "Applied" to c.success
                else -> "Not applied — reconnect" to c.inkMuted
            }
            Text(text = stateText, style = MaterialTheme.typography.bodySmall, color = stateColor)
        }

        Switch(
            checked = row.active,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent,
                checkedTrackColor = c.accentFill,
                checkedBorderColor = c.accentFill,
                uncheckedThumbColor = c.inkMuted,
                uncheckedTrackColor = c.surfaceAlt,
                uncheckedBorderColor = c.borderStrong,
            ),
        )

        Box {
            IconButton(
                onClick = { menuOpen = true },
                modifier = Modifier.size(AppSpace.touch),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_more),
                    contentDescription = "Route actions",
                    tint = c.inkMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
            AppMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                AppMenuItem(
                    text = "Edit",
                    onClick = {
                        menuOpen = false
                        onEdit()
                    },
                )
                AppMenuItem(
                    text = "Delete",
                    onClick = {
                        menuOpen = false
                        onDelete()
                    },
                    destructive = true,
                )
            }
        }
    }
}

@Composable
private fun RouteIssueRow(issue: RouteIssue) {
    val c = LocalAppColors.current
    val isError = issue.severity == RouteSeverity.ERROR
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AppSpace.s),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_ui_warning),
            contentDescription = if (isError) "Error" else "Warning",
            tint = if (isError) c.danger else c.warning,
            modifier = Modifier.size(16.dp).padding(top = 2.dp),
        )
        Spacer(Modifier.width(AppSpace.s))
        Column(modifier = Modifier.weight(1f)) {
            MonoText(text = issue.cidr, style = AppType.monoSmall, color = c.ink)
            Spacer(Modifier.height(AppSpace.xxs))
            Text(
                text = issue.message,
                style = MaterialTheme.typography.bodySmall,
                color = c.inkSecondary,
            )
        }
    }
}

// "Automatic" installs the default route plus whatever the hub supplies; the exact
// applied prefix count is reported by the status block from the interface snapshot.
private fun automaticSummary(auto: Boolean): String =
    if (auto) "Default route + server-supplied routes" else "Off"

@Composable
private fun FamilyChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalAppColors.current
    val shape = MaterialTheme.shapes.small
    Row(
        modifier = modifier
            .heightIn(min = AppSpace.touch)
            .clip(shape)
            .background(if (selected) c.accentSubtle else c.surface)
            .border(1.dp, if (selected) c.accent else c.border, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = AppSpace.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) c.accent else c.ink,
        )
        if (selected) {
            Spacer(Modifier.width(AppSpace.xs))
            Icon(
                painter = painterResource(R.drawable.ic_ui_check),
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(16.dp),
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
    val c = LocalAppColors.current
    val split = initial?.cidr?.let { cidr ->
        val slash = cidr.indexOf('/')
        if (slash < 0) cidr to "" else cidr.substring(0, slash) to cidr.substring(slash + 1)
    }
    var v6 by remember { mutableStateOf(initial?.v6 ?: startV6) }
    var network by remember { mutableStateOf(split?.first ?: "") }
    var prefix by remember { mutableStateOf(split?.second ?: if (v6) "64" else "24") }
    var labelText by remember { mutableStateOf(initial?.label ?: "") }
    var descriptionText by remember { mutableStateOf(initial?.description ?: "") }

    val bits = if (v6) 128 else 32
    val combined = "$network/$prefix"
    val error = if (prefix.isBlank()) {
        "Prefix length is missing (0-$bits)."
    } else {
        RouteRules.validateCidr(combined, v6)
    }
    // A prefix-length problem belongs under the prefix field; everything else is
    // about the address. Neither field shouts before something was typed.
    val prefixBad = prefix.isBlank() || (prefix.toIntOrNull() ?: 0) > bits
    val networkError = if (network.isNotBlank() && error != null && !prefixBad) error else null
    val prefixError = if (error != null && prefixBad) error else null
    val normalized = if (error == null) RouteRules.normalizeCidr(combined) else null
    val canSave = network.isNotBlank() && error == null && normalized != null

    AppDialog(
        title = if (initial == null) "Add route" else "Edit route",
        onDismiss = onDismiss,
        confirmLabel = "Save",
        onConfirm = {
            normalized?.let { cidr ->
                onSave(
                    RouteRow(
                        // Editing keeps the row's identity and its bypass state.
                        id = initial?.id ?: "",
                        cidr = cidr,
                        label = labelText.trim(),
                        description = descriptionText.trim(),
                        active = initial?.active ?: true,
                        v6 = v6,
                    ),
                )
            }
        },
        confirmEnabled = canSave,
        content = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AppSpace.m),
            ) {
                Row(
                    modifier = Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.s),
                ) {
                    FamilyChoice(
                        label = "IPv4",
                        selected = !v6,
                        onClick = {
                            if (v6) {
                                v6 = false
                                network = ""
                                prefix = "24"
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    FamilyChoice(
                        label = "IPv6",
                        selected = v6,
                        onClick = {
                            if (!v6) {
                                v6 = true
                                network = ""
                                prefix = "64"
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                AppTextField(
                    value = network,
                    onValueChange = { network = it },
                    label = "Network address",
                    placeholder = if (v6) "2001:db8::" else "10.0.0.0",
                    error = networkError,
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                AppTextField(
                    value = prefix,
                    onValueChange = { input -> prefix = input.filter(Char::isDigit).take(3) },
                    label = "Prefix length",
                    placeholder = if (v6) "64" else "24",
                    error = prefixError,
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (normalized != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Saves as ",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary,
                        )
                        MonoText(text = normalized, style = AppType.monoSmall, color = c.ink)
                    }
                }
                AppTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = "Label (optional)",
                    placeholder = "Office LAN",
                )
                AppTextField(
                    value = descriptionText,
                    onValueChange = { descriptionText = it },
                    label = "Description (optional)",
                    singleLine = false,
                    minLines = 2,
                )
            }
        },
    )
}
