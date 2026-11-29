package org.softether.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.softether.android.AppViewModel
import org.softether.android.ProfileDefaults
import org.softether.android.ProfileEntry
import org.softether.android.ProfileStore
import org.softether.android.R
import org.softether.android.StartupStore
import org.softether.android.SeConfig
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppMenu
import org.softether.android.ui.components.AppMenuItem
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.EmptyState
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.TopBarAction
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// Saved connections. Tapping a row opens the editor; the row menu holds the
// actions that change the list itself. The row shows what identifies a tunnel
// (server, hub), not the credentials.
@Composable
fun ProfilesScreen(
    vm: AppViewModel,
    onEditProfile: (String) -> Unit,
    onNewProfile: () -> Unit,
    onImport: () -> Unit,
    onExportProfile: (String) -> Unit,
) {
    val c = LocalAppColors.current
    val context = LocalContext.current
    var defaultId by remember { mutableStateOf(StartupStore.defaultProfileId(context)) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<ProfileEntry?>(null) }
    var notice by remember { mutableStateOf("") }
    var summaries by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // SecureStore decryption and the CFG parse are not free: read every row's
    // server line once per list change, off the main thread.
    LaunchedEffect(vm.entries.map { it.id + it.name }) {
        summaries = withContext(Dispatchers.IO) {
            vm.entries.associate { it.id to serverLine(vm.profileText(it.id)) }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = "Profiles",
            subtitle = if (vm.entries.isEmpty()) null else "${vm.entries.size} saved",
            actions = {
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_import),
                    description = "Import account file",
                    onClick = onImport,
                )
                TopBarAction(
                    icon = painterResource(R.drawable.ic_ui_add),
                    description = "Add profile",
                    onClick = onNewProfile,
                )
            },
        )

        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = AppSpace.contentMax)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpace.screenH),
        ) {
            Spacer(Modifier.height(AppSpace.l))
            if (vm.entries.isEmpty()) {
                EmptyState(
                    title = "No profiles yet",
                    body = "A profile stores the server, hub and credentials of one VPN account. " +
                        "Add one, or import an existing SoftEther .vpn file.",
                    actionLabel = "Add profile",
                    onAction = onNewProfile,
                )
            } else {
                SectionHeader("Saved profiles")
                Spacer(Modifier.height(AppSpace.s))
                for ((index, e) in vm.entries.withIndex()) {
                    ProfileRow(
                        entry = e,
                        current = e.id == vm.curId,
                        connected = e.id == vm.activeProfileId,
                        isDefault = e.id == defaultId,
                        server = summaries[e.id] ?: "Reading…",
                        onClick = { onEditProfile(e.id) },
                        onMenu = { menuFor = e.id },
                        menu = {
                            if (menuFor == e.id) {
                                AppMenu(expanded = true, onDismiss = { menuFor = null }) {
                                    AppMenuItem("Edit profile", {
                                        menuFor = null
                                        onEditProfile(e.id)
                                    })
                                    AppMenuItem("Duplicate", {
                                        menuFor = null
                                        if (vm.duplicateProfile(e.id) == null) {
                                            notice = "Could not duplicate this profile."
                                        }
                                    })
                                    AppMenuItem("Export account file", {
                                        menuFor = null
                                        onExportProfile(e.id)
                                    })
                                    AppMenuItem(
                                        if (e.id == defaultId) "Clear default" else "Set as default",
                                        {
                                            menuFor = null
                                            if (defaultId == e.id) {
                                                ProfileDefaults.unmark(context, e.id)
                                                defaultId = ""
                                            } else {
                                                ProfileDefaults.mark(context, e.id)
                                                defaultId = e.id
                                            }
                                        },
                                    )
                                    AppMenuItem(
                                        "Move up",
                                        {
                                            menuFor = null
                                            vm.moveProfile(e.id, -1)
                                            defaultId = StartupStore.defaultProfileId(context)
                                        },
                                        enabled = vm.entries.indexOfFirst { it.id == e.id } > 0,
                                    )
                                    AppMenuItem(
                                        "Move down",
                                        {
                                            menuFor = null
                                            vm.moveProfile(e.id, 1)
                                            defaultId = StartupStore.defaultProfileId(context)
                                        },
                                        enabled = vm.entries.indexOfFirst { it.id == e.id } in
                                            0 until vm.entries.lastIndex,
                                    )
                                    Hairline()
                                    AppMenuItem(
                                        "Delete profile",
                                        {
                                            menuFor = null
                                            deleteTarget = e
                                        },
                                        destructive = true,
                                    )
                                }
                            }
                        },
                    )
                    if (index != vm.entries.lastIndex) Hairline()
                }
                if (notice.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpace.m))
                    Text(notice, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                }
            }
            Spacer(Modifier.height(AppSpace.xxl))
            Text(
                "The active profile is used by the connection screen and by routing. " +
                    "Editing another profile does not interrupt a running tunnel.",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(AppSpace.xxxl))
        }
    }

    val doomed = deleteTarget
    if (doomed != null) {
        AppDialog(
            title = "Delete ${ProfileStore.displayName(doomed)}?",
            onDismiss = { deleteTarget = null },
            confirmLabel = "Delete",
            onConfirm = {
                deleteTarget = null
                vm.deleteProfile(doomed.id)
                defaultId = StartupStore.defaultProfileId(context)
                notice = "Profile deleted."
            },
            destructive = true,
            content = {
                Text(
                    "Its server, credentials and routing settings are removed from this device. " +
                        "A running tunnel is not stopped, but it can no longer be reconnected from this profile.",
                )
            },
        )
    }
}

@Composable
private fun ProfileRow(
    entry: ProfileEntry,
    current: Boolean,
    connected: Boolean,
    isDefault: Boolean,
    server: String,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    menu: @Composable () -> Unit = {},
) {
    val c = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp)
            .padding(vertical = AppSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ProfileStore.displayName(entry),
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.ink,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (current) {
                    Spacer(Modifier.width(AppSpace.s))
                    Tag("Active", c.accentSubtle, c.accent)
                }
                if (connected) {
                    Spacer(Modifier.width(AppSpace.xs))
                    Tag("Connected", c.successSubtle, c.success)
                }
                if (isDefault) {
                    Spacer(Modifier.width(AppSpace.xs))
                    Tag("Boot", c.surfaceAlt, c.inkSecondary)
                }
            }
            Spacer(Modifier.height(AppSpace.xxs))
            Text(
                text = server,
                style = AppType.monoSmall,
                color = c.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(
                onClick = onMenu,
                modifier = Modifier.size(AppSpace.touch),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_more),
                    contentDescription = "Actions for ${ProfileStore.displayName(entry)}",
                    tint = c.inkMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
            menu()
        }
    }
}

@Composable
private fun Tag(text: String, background: androidx.compose.ui.graphics.Color, foreground: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(background)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
            maxLines = 1,
        )
    }
}

// Server, port and hub as one scannable line; a profile that was never saved
// with a server says so instead of showing ":5555".
private fun serverLine(cfgText: String): String {
    if (cfgText.isBlank()) return "No server configured"
    val cfg = runCatching { SeConfig.fromCfg(cfgText) }.getOrNull() ?: return "Unreadable profile"
    if (cfg.host.isEmpty()) return "No server configured"
    return "${cfg.host}:${cfg.port} · ${cfg.hub.ifEmpty { "no hub" }}"
}

