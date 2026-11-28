package org.softether.android

import android.net.InetAddresses
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import java.net.Inet4Address
import java.net.Inet6Address

// Literal checks for the editor fields. parseNumericAddress accepts both families,
// so the family has to be checked afterwards: a v6 literal typed into the IPv4
// field is a user mistake, not a valid host address.
internal fun ipv4LiteralError(v: String): String? {
    if (v.isEmpty()) return null
    val parsed = try {
        InetAddresses.parseNumericAddress(v)
    } catch (e: IllegalArgumentException) {
        null
    }
    return if (parsed is Inet4Address) null else "Not a plain IPv4 address"
}

internal fun ipv6LiteralError(v: String): String? {
    if (v.isEmpty()) return null
    val parsed = try {
        InetAddresses.parseNumericAddress(v)
    } catch (e: IllegalArgumentException) {
        null
    }
    return if (parsed is Inet6Address) null else "Not a valid IPv6 address"
}

internal fun dnsNameError(v: String): String? {
    if (v.isEmpty()) return null
    if (v.length > 253) return "Name is too long"
    val labels = v.removeSuffix(".").split('.')
    if (labels.size < 1 || labels.any { it.isEmpty() }) return "Not a valid DNS name"
    val ok = labels.all { label ->
        label.length <= 63 &&
            label.all { it.isLetterOrDigit() || it == '-' || it == '_' } &&
            !label.startsWith('-') && !label.endsWith('-')
    }
    return if (ok) null else "Not a valid DNS name"
}

// Picks the stored value when there is one: written this way so it also reads
// core fields that are non-nullable with a default.
private fun <T : Any> orElse(v: T?, fallback: T): T = v ?: fallback

private fun methodLabel(m: ProbeMethod): String = when (m) {
    ProbeMethod.ICMP -> "ICMP (ping)"
    ProbeMethod.TCP -> "TCP port"
    ProbeMethod.BOTH -> "Both"
}

private fun methodShort(m: ProbeMethod): String = when (m) {
    ProbeMethod.ICMP -> "ICMP"
    ProbeMethod.TCP -> "TCP"
    ProbeMethod.BOTH -> "Both"
}

// Create/edit dialog for one monitored host. A new host is handed back with an
// empty id: minting the id is the caller's job (MonitorStore.newHostId), which
// keeps this dialog free of store writes.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostEditorDialog(
    initial: MonitorHost?,
    profileId: String,
    defaults: MonitorSettings,
    knownGroups: List<String>,
    onDismiss: () -> Unit,
    onSave: (MonitorHost) -> Unit,
) {
    val key = initial?.id ?: "new"

    var name by remember(key) { mutableStateOf(initial?.name.orEmpty()) }
    var address4 by remember(key) { mutableStateOf(initial?.address4.orEmpty()) }
    var address6 by remember(key) { mutableStateOf(initial?.address6.orEmpty()) }
    var dnsName by remember(key) { mutableStateOf(initial?.dnsName.orEmpty()) }
    var description by remember(key) { mutableStateOf(initial?.description.orEmpty()) }
    var group by remember(key) { mutableStateOf(initial?.group.orEmpty()) }
    var method by remember(key) { mutableStateOf(initial?.method ?: ProbeMethod.ICMP) }
    var port by remember(key) {
        mutableStateOf(orElse(initial?.tcpPort, 443).toString())
    }
    var interval by remember(key) {
        mutableStateOf(orElse(initial?.intervalSec, defaults.defaultIntervalSec).toString())
    }
    var timeout by remember(key) {
        mutableStateOf(orElse(initial?.timeoutMs, defaults.defaultTimeoutMs).toString())
    }
    var attempts by remember(key) {
        mutableStateOf(orElse(initial?.attempts, defaults.defaultAttempts).toString())
    }
    var enabled by remember(key) { mutableStateOf(initial?.enabled ?: true) }
    var notifyOnChange by remember(key) { mutableStateOf(initial?.notifyOnChange ?: true) }

    // errors are only painted once the user has touched a field, so a dialog
    // opening on empty values explains itself through hints instead of red text
    var touched by remember(key) { mutableStateOf(emptySet<String>()) }
    fun touch(field: String) {
        touched = touched + field
    }

    val needsPort = method != ProbeMethod.ICMP
    val nameErr = if (name.isBlank()) "Name is required" else null
    val a4Err = ipv4LiteralError(address4.trim())
    val a6Err = ipv6LiteralError(address6.trim())
    val dnsErr = dnsNameError(dnsName.trim())
    val anyAddress = address4.isNotBlank() || address6.isNotBlank() || dnsName.isNotBlank()
    val portNum = port.trim().toIntOrNull()
    val portErr = if (!needsPort) null
    else if (portNum == null || portNum !in 1..65535) "Port must be 1–65535" else null
    val intervalNum = interval.trim().toIntOrNull()
    val intervalErr = if (intervalNum == null || intervalNum < 5) "At least 5 seconds" else null
    val timeoutNum = timeout.trim().toIntOrNull()
    val timeoutErr =
        if (timeoutNum == null || timeoutNum !in 200..30000) "200–30000 ms" else null
    val attemptsNum = attempts.trim().toIntOrNull()
    val attemptsErr = if (attemptsNum == null || attemptsNum !in 1..10) "1–10 attempts" else null

    val valid = nameErr == null && anyAddress && a4Err == null && a6Err == null &&
        dnsErr == null && portErr == null && intervalErr == null && timeoutErr == null &&
        attemptsErr == null

    fun build(): MonitorHost = MonitorHost(
        id = initial?.id.orEmpty(),
        profileId = profileId,
        name = name.trim(),
        address4 = address4.trim(),
        address6 = address6.trim(),
        dnsName = dnsName.trim(),
        description = description.trim(),
        group = group.trim(),
        method = method,
        tcpPort = portNum ?: orElse(initial?.tcpPort, 443),
        intervalSec = intervalNum ?: orElse(initial?.intervalSec, defaults.defaultIntervalSec),
        timeoutMs = timeoutNum ?: orElse(initial?.timeoutMs, defaults.defaultTimeoutMs),
        attempts = attemptsNum ?: orElse(initial?.attempts, defaults.defaultAttempts),
        enabled = enabled,
        notifyOnChange = notifyOnChange,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add host" else "Edit host") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EditorField(
                    label = "Name",
                    value = name,
                    onValueChange = { name = it; touch("name") },
                    error = if ("name" in touched) nameErr else null,
                )

                Text("Addresses", style = MaterialTheme.typography.labelLarge)
                EditorField(
                    label = "IPv4 address",
                    value = address4,
                    onValueChange = { address4 = it; touch("address4") },
                    error = if ("address4" in touched) a4Err else null,
                    hint = "e.g. 10.0.0.10",
                )
                EditorField(
                    label = "IPv6 address",
                    value = address6,
                    onValueChange = { address6 = it; touch("address6") },
                    error = if ("address6" in touched) a6Err else null,
                    hint = "e.g. 2001:db8::10",
                )
                EditorField(
                    label = "DNS name",
                    value = dnsName,
                    onValueChange = { dnsName = it; touch("dnsName") },
                    error = if ("dnsName" in touched) dnsErr else null,
                    hint = "resolved by the core at check time",
                )
                Text(
                    text = if (anyAddress) "Checks use the first configured address for the method."
                    else "At least one address is required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (anyAddress) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error,
                )

                EditorField(
                    label = "Description",
                    value = description,
                    onValueChange = { description = it },
                    singleLine = false,
                )
                EditorField(
                    label = "Group",
                    value = group,
                    onValueChange = { group = it },
                    hint = if (knownGroups.isEmpty()) "optional, groups the list"
                    else "existing: " + knownGroups.joinToString(", "),
                )

                Text("Method", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in ProbeMethod.values()) {
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(methodShort(m)) },
                        )
                    }
                }
                Text(
                    if (method == ProbeMethod.ICMP) "Echo request through the device routing table."
                    else if (method == ProbeMethod.TCP) "TCP connect to the port below."
                    else "ICMP first, TCP as the fallback on the port below.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (needsPort) {
                    EditorField(
                        label = "TCP port",
                        value = port,
                        onValueChange = { port = it; touch("port") },
                        error = if ("port" in touched) portErr else null,
                        numeric = true,
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                EditorField(
                    label = "Interval (s)",
                    value = interval,
                    onValueChange = { interval = it; touch("interval") },
                    error = if ("interval" in touched) intervalErr else null,
                    hint = "5 s or more",
                    numeric = true,
                )
                EditorField(
                    label = "Timeout (ms)",
                    value = timeout,
                    onValueChange = { timeout = it; touch("timeout") },
                    error = if ("timeout" in touched) timeoutErr else null,
                    hint = "200–30000",
                    numeric = true,
                )
                EditorField(
                    label = "Attempts",
                    value = attempts,
                    onValueChange = { attempts = it; touch("attempts") },
                    error = if ("attempts" in touched) attemptsErr else null,
                    hint = "1–10, one status per round",
                    numeric = true,
                )

                SwitchLine("Enabled", enabled) { enabled = it }
                SwitchLine("Notify on change", notifyOnChange) { notifyOnChange = it }
                Text(
                    "A check round runs the attempts in a row; the host flips state " +
                        "only when the consecutive counter reaches the threshold.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { if (valid) onSave(build()) },
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun EditorField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String? = null,
    hint: String? = null,
    numeric: Boolean = false,
    singleLine: Boolean = true,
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
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        keyboardOptions = if (numeric)
            KeyboardOptions(keyboardType = KeyboardType.Number)
        else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
