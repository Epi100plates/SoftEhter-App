package org.softether.android.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.softether.android.AppViewModel
import org.softether.android.LogRing
import org.softether.android.ProfileDefaults
import org.softether.android.ProfileStore
import org.softether.android.R
import org.softether.android.StartupStore
import org.softether.android.ui.components.AppMenu
import org.softether.android.ui.components.AppMenuItem
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.SettingSwitchRow
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// Application-level settings only: what happens without a tap (boot, reconnect,
// battery) and the entry points for diagnostics and monitoring. Per-tunnel
// settings live in the profile editor; that boundary is stated on screen.
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenMonitoringSettings: () -> Unit,
    onExportLog: () -> Unit,
) {
    val c = LocalAppColors.current
    val context = LocalContext.current

    var autoReconnect by remember { mutableStateOf(StartupStore.autoReconnect(context)) }
    var autoBoot by remember { mutableStateOf(StartupStore.autoConnectOnBoot(context)) }
    var defaultId by remember { mutableStateOf(StartupStore.defaultProfileId(context)) }
    var encState by remember { mutableStateOf(ProfileStore.encryptionState(context)) }
    var secNote by remember { mutableStateOf("") }
    var defaultMenu by remember { mutableStateOf(false) }

    val entries = remember(vm.entries) { vm.entries }
    val defaultLabel = entries.find { it.id == defaultId }?.let { ProfileStore.displayName(it) }
        ?: "Not set"
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val batteryExempt = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    val versionCode = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrNull() ?: 0L
    }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(title = "Settings", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = AppSpace.contentMax)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpace.screenH),
        ) {
            Spacer(Modifier.height(AppSpace.l))

            SectionHeader("Connection")
            SettingSwitchRow(
                title = "Reconnect automatically",
                description = "Redial after the session drops. Off stops the service with the error shown on the connection screen.",
                checked = autoReconnect,
                onCheckedChange = {
                    autoReconnect = it
                    StartupStore.setAutoReconnect(context, it)
                },
            )
            Hairline()
            SettingSwitchRow(
                title = "Connect at device boot",
                description = "Start the default profile after the phone restarts.",
                checked = autoBoot,
                onCheckedChange = {
                    autoBoot = it
                    StartupStore.setAutoConnectOnBoot(context, it)
                },
            )
            Hairline()
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = entries.isNotEmpty(), role = Role.Button) { defaultMenu = true }
                        .heightIn(min = AppSpace.touch)
                        .padding(vertical = AppSpace.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Default profile", style = MaterialTheme.typography.bodyMedium, color = c.ink)
                        Text(
                            if (autoBoot) {
                                if (defaultId.isEmpty()) "Choose the profile that boots with the device."
                                else "$defaultLabel starts with the device."
                            } else {
                                "Used by boot connect; the VPN otherwise starts from the app, the tile or the widget." +
                                    if (defaultId.isNotEmpty()) " Current: $defaultLabel." else ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (autoBoot && defaultId.isEmpty()) c.warning else c.inkMuted,
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_chevron_right),
                        contentDescription = null,
                        tint = c.inkMuted,
                        modifier = Modifier.size(18.dp).padding(start = 4.dp),
                    )
                }
                if (defaultMenu) {
                    AppMenu(expanded = true, onDismiss = { defaultMenu = false }) {
                        AppMenuItem("Not set", {
                            defaultMenu = false
                            StartupStore.setDefaultProfileId(context, "")
                            defaultId = ""
                        }, enabled = defaultId.isNotEmpty())
                        for (e in entries) {
                            AppMenuItem(
                                ProfileStore.displayName(e),
                                {
                                    defaultMenu = false
                                    StartupStore.setDefaultProfileId(context, e.id)
                                    defaultId = e.id
                                },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Background")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = AppSpace.touch)
                    .padding(vertical = AppSpace.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Battery optimization", style = MaterialTheme.typography.bodyMedium, color = c.ink)
                    Text(
                        if (batteryExempt) {
                            "This app is exempt. The tunnel keeps running with the screen off."
                        } else {
                            "Android may stop the tunnel in the background. Exempt this app to keep it connected."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (batteryExempt) c.inkMuted else c.warning,
                    )
                }
                if (!batteryExempt) {
                    Text(
                        "Exempt",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accent,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button) {
                                try {
                                    val i = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                    i.data = Uri.parse("package:${context.packageName}")
                                    context.startActivity(i)
                                } catch (e: Exception) {
                                    secNote = "Battery settings unavailable: ${e.message}"
                                }
                            }
                            .padding(AppSpace.s),
                    )
                }
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Monitoring")
            NavRow(
                title = "Monitoring settings",
                detail = "Defaults, thresholds, follow the VPN",
                icon = R.drawable.ic_ui_monitoring,
                onClick = onOpenMonitoringSettings,
            )

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Security")
            Text(
                if (encState == "keystore") {
                    "Profiles are sealed with a key that never leaves the device keystore."
                } else {
                    "Profiles are stored in plaintext: the device keystore is unavailable, so " +
                        "credentials in them can be read from a backup."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (encState == "keystore") c.inkSecondary else c.danger,
            )
            Spacer(Modifier.height(AppSpace.s))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Storage: " + if (encState == "keystore") "keystore" else "plaintext fallback",
                    style = AppType.monoSmall,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Re-check",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.accent,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button) {
                            encState = ProfileStore.encryptionState(context)
                            secNote = if (encState == "keystore") {
                                "Encrypted storage is working."
                            } else {
                                LogRing.e("profile", "secure storage check: keystore unavailable, plaintext fallback in use")
                                "Keystore unavailable: profiles stay in plaintext."
                            }
                        }
                        .padding(AppSpace.s),
                )
            }
            if (secNote.isNotEmpty()) {
                Text(secNote, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Diagnostics")
            NavRow(
                title = "Open diagnostics",
                detail = "Engine state, interface, DNS, reachability, logs",
                icon = R.drawable.ic_ui_diagnostics,
                onClick = onOpenDiagnostics,
            )
            Hairline()
            NavRow(
                title = "Export application log",
                detail = "Write the in-app log ring to a text file",
                icon = R.drawable.ic_ui_export,
                onClick = onExportLog,
            )

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("About")
            InfoLine("Application", "SoftEther VPN")
            InfoLine("Version", "$versionName (build $versionCode)")
            InfoLine("Core", vm.coreVer.ifEmpty { "not initialized" })
            InfoLine("Android", "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            Spacer(Modifier.height(AppSpace.s))
            Text(
                "Per-tunnel settings — server account, authentication, IP configuration, DNS, " +
                    "routing, proxy and per-app rules — are edited in the profile.",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
            )

            Spacer(Modifier.height(AppSpace.xxl))
            Text(
                "Settings on this screen are saved immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(AppSpace.xxxl))
        }
    }
}

@Composable
private fun NavRow(title: String, detail: String, icon: Int, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = AppSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = c.inkSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(AppSpace.m))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
        }
        Icon(
            painter = painterResource(R.drawable.ic_ui_chevron_right),
            contentDescription = null,
            tint = c.inkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val c = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AppSpace.xs)
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = c.inkSecondary,
            modifier = Modifier.width(108.dp),
        )
        Text(value, style = AppType.monoSmall, color = c.ink, modifier = Modifier.weight(1f))
    }
}
