package org.softether.android.ui.screens

import android.net.InetAddresses
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.MonitorEngine
import org.softether.android.MonitorHost
import org.softether.android.MonitorSettings
import org.softether.android.MonitorStore
import org.softether.android.ProbeMethod
import org.softether.android.R
import org.softether.android.ui.components.ActionBar
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.EmptyState
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.ScreenColumn
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.SettingSwitchRow
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.LocalAppColors
import java.net.Inet4Address
import java.net.Inet6Address

// Full-screen editor for one monitored host. The draft is local: nothing is
// written until Save, leaving with changes asks first, and an existing host keeps
// its own profileId so a host that applies to every profile is not narrowed just
// because it was edited here.

private data class EditorSource(
    val host: MonitorHost?,
    val settings: MonitorSettings,
    val groups: List<String>,
)

// parseNumericAddress accepts both families, so the family is checked afterwards:
// a v6 literal typed into the IPv4 field is a user mistake, not a valid address.
private fun ipv4Error(v: String): String? {
    if (v.isEmpty()) return null
    val parsed = try {
        InetAddresses.parseNumericAddress(v)
    } catch (e: IllegalArgumentException) {
        null
    }
    return if (parsed is Inet4Address) null else "Not a plain IPv4 address"
}

private fun ipv6Error(v: String): String? {
    if (v.isEmpty()) return null
    val parsed = try {
        InetAddresses.parseNumericAddress(v)
    } catch (e: IllegalArgumentException) {
        null
    }
    return if (parsed is Inet6Address) null else "Not a valid IPv6 address"
}

private fun dnsNameError(v: String): String? {
    if (v.isEmpty()) return null
    if (v.length > 253) return "Name is too long"
    val labels = v.removeSuffix(".").split('.')
    if (labels.any { it.isEmpty() }) return "Not a valid DNS name"
    val ok = labels.all { label ->
        label.length <= 63 &&
            label.all { char -> char.isLetterOrDigit() || char == '-' || char == '_' } &&
            !label.startsWith('-') && !label.endsWith('-')
    }
    return if (ok) null else "Not a valid DNS name"
}

private fun methodExplanation(m: ProbeMethod): String = when (m) {
    ProbeMethod.ICMP -> "An echo request sent through the tunnel's routing table."
    ProbeMethod.TCP -> "A TCP connect to the port below; the check for a host that filters ICMP."
    ProbeMethod.BOTH -> "ICMP first, then a TCP connect to the port below when ICMP is filtered."
}

@Composable
fun HostEditorScreen(
    hostId: String?,
    profileId: String,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val c = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = hostId == null

    var existing by remember(hostId) { mutableStateOf<MonitorHost?>(null) }
    var defaults by remember(hostId) { mutableStateOf(MonitorSettings()) }
    var knownGroups by remember(hostId) { mutableStateOf(listOf<String>()) }
    var loading by remember(hostId) { mutableStateOf(true) }
    var notFound by remember(hostId) { mutableStateOf(false) }
    var loadError by remember(hostId) { mutableStateOf<String?>(null) }

    var name by remember(hostId) { mutableStateOf("") }
    var address4 by remember(hostId) { mutableStateOf("") }
    var address6 by remember(hostId) { mutableStateOf("") }
    var dnsName by remember(hostId) { mutableStateOf("") }
    var description by remember(hostId) { mutableStateOf("") }
    var group by remember(hostId) { mutableStateOf("") }
    var method by remember(hostId) { mutableStateOf(ProbeMethod.ICMP) }
    var port by remember(hostId) { mutableStateOf("443") }
    var interval by remember(hostId) { mutableStateOf("") }
    var timeout by remember(hostId) { mutableStateOf("") }
    var attempts by remember(hostId) { mutableStateOf("") }
    var enabled by remember(hostId) { mutableStateOf(true) }
    var notifyOnChange by remember(hostId) { mutableStateOf(false) }
    var advancedOpen by remember(hostId) { mutableStateOf(!isNew) }

    var touched by remember(hostId) { mutableStateOf(emptySet<String>()) }
    var saveAttempted by remember(hostId) { mutableStateOf(false) }
    var dirty by remember(hostId) { mutableStateOf(false) }
    var saving by remember(hostId) { mutableStateOf(false) }
    var formError by remember(hostId) { mutableStateOf<String?>(null) }
    var discardAsk by remember(hostId) { mutableStateOf(false) }

    // One read of the store: the existing record, the settings that seed a new
    // host, and the groups already in use for the hint.
    LaunchedEffect(hostId) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val hosts = MonitorStore.hosts(context)
                EditorSource(
                    host = hostId?.let { id -> hosts.firstOrNull { it.id == id } },
                    settings = MonitorStore.settings(context),
                    groups = hosts.map { it.group.trim() }.filter { it.isNotEmpty() }
                        .distinct().sortedBy { it.lowercase() },
                )
            }
        }
        res.onSuccess { src ->
            existing = src.host
            defaults = src.settings
            knownGroups = src.groups
            val h = src.host
            if (hostId != null && h == null) {
                notFound = true
            } else {
                name = h?.name.orEmpty()
                address4 = h?.address4.orEmpty()
                address6 = h?.address6.orEmpty()
                dnsName = h?.dnsName.orEmpty()
                description = h?.description.orEmpty()
                group = h?.group.orEmpty()
                method = h?.method ?: ProbeMethod.ICMP
                port = ((h?.tcpPort?.takeIf { it > 0 }) ?: 443).toString()
                interval = ((h?.intervalSec?.takeIf { it > 0 }) ?: src.settings.defaultIntervalSec)
                    .toString()
                timeout = ((h?.timeoutMs?.takeIf { it > 0 }) ?: src.settings.defaultTimeoutMs)
                    .toString()
                attempts = ((h?.attempts?.takeIf { it > 0 }) ?: src.settings.defaultAttempts)
                    .toString()
                enabled = h?.enabled ?: true
                notifyOnChange = h?.notifyOnChange ?: false
                advancedOpen = h != null
            }
        }.onFailure {
            loadError = it.message ?: it.javaClass.simpleName
        }
        loading = false
    }

    fun touch(field: String) {
        touched = touched + field
    }

    fun touchedOr(field: String): Boolean = field in touched || saveAttempted

    val nameErr = if (name.isBlank()) "Name is required" else null
    val a4Err = ipv4Error(address4.trim())
    val a6Err = ipv6Error(address6.trim())
    val dnsErr = dnsNameError(dnsName.trim())
    val anyAddress = address4.isNotBlank() || address6.isNotBlank() || dnsName.isNotBlank()
    val needsPort = method != ProbeMethod.ICMP
    val portNum = port.trim().toIntOrNull()
    val portErr = if (!needsPort) {
        null
    } else if (portNum == null || portNum !in 1..65535) {
        "Port must be 1–65535"
    } else {
        null
    }
    val intervalNum = interval.trim().toIntOrNull()
    val intervalErr = if (intervalNum == null || intervalNum < 5) "At least 5 seconds" else null
    val timeoutNum = timeout.trim().toIntOrNull()
    val timeoutErr = if (timeoutNum == null || timeoutNum !in 200..30000) "200–30000 ms" else null
    val attemptsNum = attempts.trim().toIntOrNull()
    val attemptsErr = if (attemptsNum == null || attemptsNum !in 1..10) "1–10 attempts" else null
    val valid = nameErr == null && anyAddress && a4Err == null && a6Err == null &&
        dnsErr == null && portErr == null && intervalErr == null && timeoutErr == null &&
        attemptsErr == null

    fun save() {
        saveAttempted = true
        formError = null
        if (!valid) {
            formError = "Fix the highlighted fields before saving."
            return
        }
        saving = true
        val d = defaults
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    val base = MonitorHost(
                        id = existing?.id.orEmpty(),
                        // An existing host keeps its scope; an empty profileId means
                        // "every profile" and must not shrink to the active one.
                        profileId = existing?.profileId ?: profileId,
                        name = name.trim(),
                        address4 = address4.trim(),
                        address6 = address6.trim(),
                        dnsName = dnsName.trim(),
                        description = description.trim(),
                        group = group.trim(),
                        method = method,
                        tcpPort = portNum ?: 443,
                        intervalSec = intervalNum ?: d.defaultIntervalSec,
                        timeoutMs = timeoutNum ?: d.defaultTimeoutMs,
                        attempts = attemptsNum ?: d.defaultAttempts,
                        enabled = enabled,
                        notifyOnChange = notifyOnChange,
                    )
                    val toSave = if (existing == null) {
                        base.copy(id = MonitorStore.newHostId(context))
                    } else {
                        base
                    }
                    MonitorStore.upsertHost(context, toSave)
                    MonitorEngine.refresh(context)
                }.exceptionOrNull()?.let {
                    "Saving the host failed: " + (it.message ?: it.javaClass.simpleName)
                }
            }
            saving = false
            if (err != null) formError = err else onSaved()
        }
    }

    fun requestBack() {
        if (dirty) discardAsk = true else onBack()
    }

    BackHandler { requestBack() }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = if (isNew) "Add host" else "Edit host",
            onBack = { requestBack() },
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
                    title = "The host could not be read",
                    body = loadError.orEmpty(),
                    actionLabel = "Back to monitoring",
                    onAction = onBack,
                )
                Spacer(Modifier.height(AppSpace.xxxl))
            }
        } else if (notFound) {
            ScreenColumn {
                Spacer(Modifier.height(AppSpace.l))
                EmptyState(
                    title = "This host no longer exists",
                    body = "It may have been deleted on another screen.",
                    actionLabel = "Back to monitoring",
                    onAction = onBack,
                )
                Spacer(Modifier.height(AppSpace.xxxl))
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = AppSpace.contentMax)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
            ) {
                ScreenColumn {
                    Spacer(Modifier.height(AppSpace.l))

                    // ---- addresses --------------------------------------
                    SectionHeader("Address")
                    Spacer(Modifier.height(AppSpace.s))
                    AppTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            dirty = true
                            touch("name")
                        },
                        label = "Name",
                        placeholder = "core-switch-1",
                        error = if (touchedOr("name")) nameErr else null,
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = address4,
                        onValueChange = {
                            address4 = it
                            dirty = true
                            touch("address4")
                        },
                        label = "IPv4 address",
                        placeholder = "10.0.0.10",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        error = if (touchedOr("address4")) a4Err else null,
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = address6,
                        onValueChange = {
                            address6 = it
                            dirty = true
                            touch("address6")
                        },
                        label = "IPv6 address",
                        placeholder = "2001:db8::10",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        error = if (touchedOr("address6")) a6Err else null,
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = dnsName,
                        onValueChange = {
                            dnsName = it
                            dirty = true
                            touch("dnsName")
                        },
                        label = "DNS name",
                        placeholder = "gateway.example.com",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        hint = "resolved by the core at check time",
                        error = if (touchedOr("dnsName")) dnsErr else null,
                    )
                    Spacer(Modifier.height(AppSpace.s))
                    if (anyAddress) {
                        Text(
                            "A check uses the configured IPv4, IPv6 or DNS name, which is why " +
                                "one of them is enough.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted,
                        )
                    } else {
                        Text(
                            "At least one address is required.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (saveAttempted || "address4" in touched ||
                                "address6" in touched || "dnsName" in touched
                            ) c.danger else c.inkMuted,
                        )
                    }

                    // ---- method -----------------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Method")
                    Spacer(Modifier.height(AppSpace.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.xs)) {
                        for ((value, label) in listOf(
                            ProbeMethod.ICMP to "ICMP",
                            ProbeMethod.TCP to "TCP",
                            ProbeMethod.BOTH to "Both",
                        )) {
                            MethodOption(
                                label = label,
                                selected = method == value,
                                onClick = {
                                    method = value
                                    dirty = true
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(AppSpace.s))
                    Text(
                        methodExplanation(method),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary,
                    )
                    if (needsPort) {
                        Spacer(Modifier.height(AppSpace.m))
                        AppTextField(
                            value = port,
                            onValueChange = {
                                port = it.filter(Char::isDigit).take(5)
                                dirty = true
                                touch("port")
                            },
                            label = "TCP port",
                            placeholder = "443",
                            mono = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            error = if (touchedOr("port")) portErr else null,
                        )
                    }

                    // ---- advanced ---------------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    AdvancedHeader(
                        text = "Advanced",
                        open = advancedOpen,
                        onToggle = { advancedOpen = !advancedOpen },
                    )
                    if (advancedOpen) {
                        Spacer(Modifier.height(AppSpace.s))
                        AppTextField(
                            value = interval,
                            onValueChange = {
                                interval = it.filter(Char::isDigit).take(5)
                                dirty = true
                                touch("interval")
                            },
                            label = "Interval (s)",
                            mono = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            hint = "Seconds between check rounds, 5 or more",
                            error = if (touchedOr("interval")) intervalErr else null,
                        )
                        Spacer(Modifier.height(AppSpace.m))
                        AppTextField(
                            value = timeout,
                            onValueChange = {
                                timeout = it.filter(Char::isDigit).take(5)
                                dirty = true
                                touch("timeout")
                            },
                            label = "Timeout (ms)",
                            mono = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            hint = "Per attempt, 200–30000 ms",
                            error = if (touchedOr("timeout")) timeoutErr else null,
                        )
                        Spacer(Modifier.height(AppSpace.m))
                        AppTextField(
                            value = attempts,
                            onValueChange = {
                                attempts = it.filter(Char::isDigit).take(2)
                                dirty = true
                                touch("attempts")
                            },
                            label = "Attempts",
                            mono = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            hint = "Attempts in a row per round, 1–10",
                            error = if (touchedOr("attempts")) attemptsErr else null,
                        )
                        Spacer(Modifier.height(AppSpace.m))
                        AppTextField(
                            value = group,
                            onValueChange = {
                                group = it
                                dirty = true
                            },
                            label = "Group",
                            hint = if (knownGroups.isEmpty()) {
                                "Optional; groups the list"
                            } else {
                                "Existing: " + knownGroups.joinToString(", ")
                            },
                        )
                        Spacer(Modifier.height(AppSpace.m))
                        AppTextField(
                            value = description,
                            onValueChange = {
                                description = it
                                dirty = true
                            },
                            label = "Description",
                            singleLine = false,
                            minLines = 3,
                        )
                        Spacer(Modifier.height(AppSpace.s))
                        SettingSwitchRow(
                            title = "Notify on change",
                            checked = notifyOnChange,
                            onCheckedChange = {
                                notifyOnChange = it
                                dirty = true
                            },
                            description = "Send a notification when this host changes state",
                        )
                        Hairline()
                        SettingSwitchRow(
                            title = "Enabled",
                            checked = enabled,
                            onCheckedChange = {
                                enabled = it
                                dirty = true
                            },
                            description = "A paused host keeps its statistics and is not checked",
                        )
                        Spacer(Modifier.height(AppSpace.s))
                        Text(
                            "A round runs the attempts in a row and stops at the first reply. " +
                                "The state flips only when the consecutive counter reaches the " +
                                "thresholds set in the monitoring settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted,
                        )
                    }

                    val error = formError
                    if (error != null) {
                        Spacer(Modifier.height(AppSpace.l))
                        Text(error, style = MaterialTheme.typography.bodySmall, color = c.danger)
                    }
                    Spacer(Modifier.height(AppSpace.xxxl))
                }
            }

            ActionBar {
                AppButton(
                    text = if (saving) "Saving…" else "Save host",
                    onClick = { save() },
                    modifier = Modifier.weight(1f),
                    enabled = !saving,
                )
                AppButton(
                    text = "Cancel",
                    onClick = { requestBack() },
                    modifier = Modifier.weight(1f),
                    variant = ButtonVariant.Secondary,
                )
            }
        }
    }

    if (discardAsk) {
        AppDialog(
            title = "Discard changes?",
            onDismiss = { discardAsk = false },
            confirmLabel = "Discard",
            onConfirm = {
                discardAsk = false
                onBack()
            },
            destructive = true,
            content = {
                Text(
                    if (isNew) {
                        "This host was not added. The address and schedule you typed will be lost."
                    } else {
                        "The host was not saved. Changes made on this screen will be lost."
                    },
                )
            },
        )
    }
}

@Composable
private fun AdvancedHeader(text: String, open: Boolean, onToggle: () -> Unit) {
    val c = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggle)
            .heightIn(min = AppSpace.touch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionHeader(text, modifier = Modifier.weight(1f))
        Icon(
            painter = painterResource(
                if (open) R.drawable.ic_ui_arrow_up else R.drawable.ic_ui_arrow_down,
            ),
            contentDescription = if (open) "Collapse advanced settings" else "Expand advanced settings",
            tint = c.inkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

// Three equal-width choices on one row: the method is a short mutually exclusive
// pick, and a full-width radio row per option would bury the address fields.
@Composable
private fun MethodOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalAppColors.current
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) c.accentSubtle else c.surfaceAlt)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = AppSpace.touch),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) c.accent else c.inkSecondary,
            maxLines = 1,
        )
    }
}
