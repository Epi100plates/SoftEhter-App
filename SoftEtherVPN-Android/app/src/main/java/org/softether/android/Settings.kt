package org.softether.android

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private const val APP_MODE_OFF = "off"
private const val APP_MODE_ALLOW = "allow"

// ClientOption/ProxyType: the none/HTTP/SOCKS5 forms a user can pick
private val PROXY_MODES = listOf(
    PROXY_DIRECT to "None",
    PROXY_HTTP to "HTTP",
    PROXY_SOCKS5 to "SOCKS5",
)

private val APP_MODES = listOf(
    "off" to "Off",
    "allow" to "Only chosen",
    "block" to "Except chosen",
)

// Chosen apps bypass the VPN when the mode is "block"
private fun appPickerTitle(appMode: String): String =
    if (appMode == APP_MODE_ALLOW) "Only these apps use the VPN"
    else "These apps bypass the VPN"

private fun formatLabel(app: Triple<String, String, Boolean>): String = app.second

private fun loadInstalledApps(context: Context): List<Triple<String, String, Boolean>> {
    val pm = context.packageManager
    return try {
        pm.getInstalledApplications(0)
            .map { ai ->
                val label = try {
                    pm.getApplicationLabel(ai).toString()
                } catch (e: Exception) {
                    ai.packageName
                }
                Triple(
                    ai.packageName,
                    label,
                    (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }
            .sortedBy { it.second.lowercase() }
    } catch (e: Exception) {
        emptyList()
    }
}

// Full-screen configuration page; every piece of state is hoisted to App()
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    cfg: SeConfig,
    onCfg: (SeConfig) -> Unit,
    raw: String,
    onRaw: (String) -> Unit,
    rawMode: Boolean,
    onRawMode: (Boolean) -> Unit,
    appMode: String,
    appSet: Set<String>,
    onAppMode: (String) -> Unit,
    onShowAppPicker: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    // profile list and startup policy change in dialogs, not in this form: read once
    val storedProfiles = remember { ProfileStore.all(context) }
    var autoBoot by remember { mutableStateOf(StartupStore.autoConnectOnBoot(context)) }
    var defaultId by remember { mutableStateOf(StartupStore.defaultProfileId(context)) }
    var encState by remember { mutableStateOf(ProfileStore.encryptionState(context)) }
    var secNote by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(
                "Configuration",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        Text("Advanced configuration (raw)", modifier = Modifier.padding(top = 8.dp))
        Switch(checked = rawMode, onCheckedChange = onRawMode)

        if (rawMode) {
            OutlinedTextField(
                value = raw,
                onValueChange = onRaw,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                minLines = 8,
            )
            OutlinedButton(
                onClick = {
                    onRaw(
                        try {
                            SeNative.nativeCfgDefault("Android VPN Account")
                        } catch (e: Exception) {
                            SeNative.lastError = "CFG unavailable: ${e.message}"
                            raw
                        }
                    )
                },
            ) { Text("Load default CFG account") }
        } else {
            SwitchRow("Encrypt", cfg.encrypt) { onCfg(cfg.copy(encrypt = it)) }
            SwitchRow("Compress", cfg.compress) { onCfg(cfg.copy(compress = it)) }
            SwitchRow("Verify server cert", cfg.checkServerCert) {
                onCfg(cfg.copy(checkServerCert = it))
            }
            // The proxy type belongs to the profile (ClientOption/ProxyType): switching the
            // proxy off must not silently rewrite an HTTP proxy to SOCKS5 and back.
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Proxy:")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((key, lab) in PROXY_MODES) {
                        TextButton(onClick = { onCfg(cfg.copy(proxyType = key)) }) {
                            Text(
                                lab,
                                color = if (cfg.proxyType == key) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (cfg.proxyType != PROXY_DIRECT) {
                LabeledField("Proxy host", cfg.proxyHost) { onCfg(cfg.copy(proxyHost = it)) }
                LabeledField("Proxy port", if (cfg.proxyPort == 0) "" else cfg.proxyPort.toString()) {
                    onCfg(cfg.copy(proxyPort = it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0))
                }
            }

            // certificate auth: switching it on/off rewrites AuthType, ClientCert, ClientKey
            CertificateSection(cfg = cfg, onCfg = onCfg)
            SwitchRow("IPv4", cfg.useIpv4) { onCfg(cfg.copy(useIpv4 = it)) }
            if (cfg.useIpv4) {
                SwitchRow("IPv4 via DHCP", cfg.dhcp) { onCfg(cfg.copy(dhcp = it)) }
                if (!cfg.dhcp) {
                    LabeledField("Static IP", cfg.staticIp) { onCfg(cfg.copy(staticIp = it)) }
                    LabeledField("Subnet mask", cfg.staticMask) { onCfg(cfg.copy(staticMask = it)) }
                    LabeledField("Gateway", cfg.staticGw) { onCfg(cfg.copy(staticGw = it)) }
                    LabeledField("DNS 1", cfg.dns1) { onCfg(cfg.copy(dns1 = it)) }
                    LabeledField("DNS 2", cfg.dns2) { onCfg(cfg.copy(dns2 = it)) }
                }
                RoutePickerRow(
                    label = "IPv4 routes:",
                    autoLabel = "Auto from DHCP",
                    auto = cfg.routesAuto4,
                    onAuto = { onCfg(cfg.copy(routesAuto4 = it)) },
                )
                OutlinedTextField(
                    value = cfg.manualRoutes4,
                    onValueChange = { onCfg(cfg.copy(manualRoutes4 = it)) },
                    label = { Text("Manual routes (addr/prefix, comma sep)") },
                    supportingText = {
                        Text(
                            if (cfg.routesAuto4) "extra routes through the VPN"
                            else "the only routes through the VPN; add 0.0.0.0/0 for a default",
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cfg.ignoreRoutes4,
                    onValueChange = { onCfg(cfg.copy(ignoreRoutes4 = it)) },
                    label = { Text("Bypass routes (prefixes around the VPN)") },
                    supportingText = { Text("everything else still goes through the default route") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SwitchRow("IPv6", cfg.useIpv6) { onCfg(cfg.copy(useIpv6 = it)) }
            if (cfg.useIpv6) {
                SwitchRow("IPv6 via router RA", cfg.ra6) { onCfg(cfg.copy(ra6 = it)) }
                if (!cfg.ra6) {
                    LabeledField("Static IPv6 (e.g. 2001:db8::2)", cfg.staticIpv6) {
                        onCfg(cfg.copy(staticIpv6 = it))
                    }
                    LabeledField("Prefix length (64)", cfg.staticMask6) {
                        onCfg(cfg.copy(staticMask6 = it))
                    }
                    LabeledField("Gateway (link-local ok)", cfg.staticGw6) {
                        onCfg(cfg.copy(staticGw6 = it))
                    }
                }
                LabeledField("DNS (IPv6, optional)", cfg.dns6) { onCfg(cfg.copy(dns6 = it)) }
                RoutePickerRow(
                    label = "IPv6 routes:",
                    autoLabel = "Auto from RA",
                    auto = cfg.routesAuto6,
                    onAuto = { onCfg(cfg.copy(routesAuto6 = it)) },
                )
                OutlinedTextField(
                    value = cfg.manualRoutes6,
                    onValueChange = { onCfg(cfg.copy(manualRoutes6 = it)) },
                    label = { Text("Manual routes (addr/prefix, comma sep)") },
                    supportingText = {
                        Text(
                            if (cfg.routesAuto6) "extra routes through the VPN"
                            else "the only routes through the VPN; add ::/0 for a default",
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cfg.ignoreRoutes6,
                    onValueChange = { onCfg(cfg.copy(ignoreRoutes6 = it)) },
                    label = { Text("Bypass routes (prefixes around the VPN)") },
                    supportingText = { Text("everything else still goes through the default route") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // The inner MAC is a profile property: while it stays put the hub keeps handing
        // out the same DHCP lease and IPv6 link-local address across reconnects.
        SwitchRow("Randomize MAC per connect", cfg.randomMacPerConnect) {
            onCfg(cfg.copy(randomMacPerConnect = it))
        }
        Text(
            if (cfg.randomMacPerConnect) "Inner MAC: random on every connect"
            else "Inner MAC: " + cfg.macAddress.ifEmpty { "not set" },
            style = MaterialTheme.typography.bodySmall,
        )

        // The options always sit under the label: a weighted label inside a Row collapses
        // to one grapheme per line once a large system font makes the buttons too wide.
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Per-app routing")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((key, lab) in APP_MODES) {
                    TextButton(onClick = { onAppMode(key) }) {
                        Text(
                            lab,
                            color = if (appMode == key) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (appMode != APP_MODE_OFF) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(onClick = { onShowAppPicker(true) }) {
                    Text("Chosen apps (${appSet.size})")
                }
                Text(
                    "applies on next connect",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }

        Section("Security") {
            Text(
                if (encState == "keystore") {
                    "Profiles are encrypted with a key that never leaves the device Keystore."
                } else {
                    "Profiles are stored unencrypted: the device Keystore is unavailable, " +
                        "so the passwords in them can be read from a backup."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Storage: " + if (encState == "keystore") "Keystore" else "plain fallback",
                    modifier = Modifier.weight(1f),
                )
                // a plain button: it deliberately opens no system screen or app
                TextButton(onClick = {
                    encState = ProfileStore.encryptionState(context)
                    secNote = if (encState == "keystore") {
                        "Encrypted storage is working."
                    } else {
                        LogRing.e("profile", "secure storage check: Keystore unavailable, plaintext fallback in use")
                        "Keystore unavailable: profiles stay in plaintext."
                    }
                }) { Text("Re-check") }
            }
            if (secNote.isNotEmpty()) {
                Text(secNote, style = MaterialTheme.typography.bodySmall)
            }

            SwitchRow("Connect the default profile on boot", autoBoot) {
                autoBoot = it
                StartupStore.setAutoConnectOnBoot(context, it)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Default profile:")
                if (storedProfiles.isEmpty()) {
                    Text("No profiles yet.", style = MaterialTheme.typography.bodySmall)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (e in storedProfiles) {
                        TextButton(onClick = {
                            defaultId = if (defaultId == e.id) "" else e.id
                            if (defaultId.isEmpty()) ProfileDefaults.unmark(context, e.id)
                            else ProfileDefaults.mark(context, defaultId)
                        }) {
                            Text(
                                ProfileStore.displayName(e),
                                color = if (defaultId == e.id) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    if (autoBoot) {
                        "After a reboot the VPN starts with " +
                            (storedProfiles.find { it.id == defaultId }?.let { ProfileStore.displayName(it) }
                                ?: "no profile (choose one)")
                    } else {
                        "Boot connect is off; the VPN only starts from the app, the tile or the widget."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        BatteryOptOutRow()
    }
}

// One titled block of the configuration form; the shared shape of every section here.
@Composable
internal fun Section(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun LabeledField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutePickerRow(
    label: String,
    autoLabel: String,
    auto: Boolean,
    onAuto: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((on, lab) in listOf(true to autoLabel, false to "Manual")) {
                TextButton(onClick = { onAuto(on) }) {
                    Text(
                        lab,
                        color = if (auto == on) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryOptOutRow() {
    val context = LocalContext.current
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val ignoring = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (ignoring) "Battery optimization: exempt"
            else "Battery optimization: active",
            modifier = Modifier.weight(1f),
        )
        if (!ignoring) {
            TextButton(onClick = {
                try {
                    val i = Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    i.data = Uri.parse("package:${context.packageName}")
                    context.startActivity(i)
                } catch (e: Exception) {
                    SeNative.lastError = "Battery settings unavailable: ${e.message}"
                }
            }) { Text("Exempt") }
        }
    }
}

@Composable
fun AppPickerDialog(
    prefs: SharedPreferences,
    appMode: String,
    appSet: Set<String>,
    onAppSet: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ownPackage = context.packageName
    var query by remember { mutableStateOf("") }
    var showSys by remember { mutableStateOf(prefs.getBoolean("showSysApps", false)) }
    // order is fixed when the dialog opens: chosen apps first (as chosen then),
    // then the rest by name; our own app can never be chosen
    val ordered = remember {
        val chosenAtOpen = appSet.toSet()
        loadInstalledApps(context)
            .filter { it.first != ownPackage || it.first in chosenAtOpen }
            .sortedWith(compareBy({ it.first !in chosenAtOpen }, { it.second.lowercase() }))
    }
    val q = query.trim().lowercase()
    val visible = ordered.filter {
        (showSys || !it.third || it.first in appSet) &&
            (q.isEmpty() || it.second.lowercase().contains(q) || it.first.lowercase().contains(q))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appPickerTitle(appMode)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search name or package") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Show system apps",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(
                        checked = showSys,
                        onCheckedChange = {
                            showSys = it
                            prefs.edit().putBoolean("showSysApps", it).apply()
                        },
                    )
                }
                Text(
                    "${visible.size} shown, ${appSet.size} chosen",
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(visible) { app ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(formatLabel(app))
                                Text(app.first, style = MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(
                                checked = app.first in appSet,
                                onCheckedChange = {
                                    onAppSet(
                                        if (app.first in appSet) appSet - app.first
                                        else appSet + app.first
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
