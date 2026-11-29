package org.softether.android

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.BottomNav
import org.softether.android.ui.components.MainTab
import org.softether.android.ui.screens.ConnectionScreen
import org.softether.android.ui.screens.DiagnosticsScreen
import org.softether.android.ui.screens.HostDetailScreen
import org.softether.android.ui.screens.HostEditorScreen
import org.softether.android.ui.screens.MonitorSettingsScreen
import org.softether.android.ui.screens.MonitoringScreen
import org.softether.android.ui.screens.ProfileEditorScreen
import org.softether.android.ui.screens.ProfilesScreen
import org.softether.android.ui.screens.RoutingScreen
import org.softether.android.ui.screens.SettingsScreen
import org.softether.android.ui.theme.AppTheme
import org.softether.android.ui.theme.LocalAppColors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme(darkTheme = isSystemInDarkTheme()) {
                SoftEtherApp()
            }
        }
    }
}

private fun startVpn(context: Context, cfgText: String, profileId: String) {
    val i = Intent(context, VpnEngine::class.java)
    i.action = VpnEngine.ACTION_CONNECT
    i.putExtra(VpnEngine.EXTRA_CFG, cfgText)
    i.putExtra(VpnEngine.EXTRA_PROFILE, profileId)
    ContextCompat.startForegroundService(context, i)
}

private fun stopVpn(context: Context) {
    val i = Intent(context, VpnEngine::class.java)
    i.action = VpnEngine.ACTION_STOP
    context.startService(i)
}

// The activity keeps only navigation, activity-result launchers and dialogs that
// own an OS picker. Every screen gets its state from AppViewModel or its own store.
@Composable
private fun SoftEtherApp() {
    val context = LocalContext.current
    val vm: AppViewModel = viewModel()
    val colors = LocalAppColors.current

    var tabName by rememberSaveable { mutableStateOf(MainTab.Connection.name) }
    val tab = runCatching { MainTab.valueOf(tabName) }.getOrDefault(MainTab.Connection)
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    val stateHolder = rememberSaveableStateHolder()

    fun push(route: String) {
        stack = stack + route
    }

    fun pop() {
        if (stack.isNotEmpty()) stack = stack.dropLast(1)
    }

    fun openTab(t: MainTab) {
        stack = emptyList()
        tabName = t.name
    }

    // Leaving Routing with an unsaved route draft asks first. The guard covers
    // both the bottom navigation and the diagnostics entry in its app bar.
    var routingDirty by remember { mutableStateOf(false) }
    var pendingLeave by remember { mutableStateOf<String?>(null) }

    fun navigate(dest: String) {
        if (dest.startsWith("tab:")) {
            val target = runCatching { MainTab.valueOf(dest.removePrefix("tab:")) }.getOrNull()
            if (target != null) openTab(target)
        } else {
            push(dest)
        }
    }

    fun requestLeave(dest: String) {
        if (tab == MainTab.Routing && routingDirty) pendingLeave = dest else navigate(dest)
    }

    // transient data for a picker-driven flow
    var importCfg by remember { mutableStateOf<String?>(null) }
    var importName by remember { mutableStateOf("") }
    var pendingExportId by remember { mutableStateOf("") }
    var pendingLog by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val imported = vm.readImportedProfile(uri)
            if (imported == null) {
                errorText = SeNative.lastError.ifEmpty { "Import failed." }
            } else {
                importCfg = imported.first
                importName = imported.second
                openTab(MainTab.Profiles)
                push("profile:import")
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            try {
                val text = if (pendingExportId.isEmpty()) vm.effectiveCfg()
                else vm.profileText(pendingExportId)
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                }
            } catch (e: Exception) {
                errorText = "Export failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    val logExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(pendingLog.toByteArray(Charsets.UTF_8))
                }
            } catch (e: Exception) {
                errorText = "Log export failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            startVpn(context, vm.effectiveCfg(), vm.curId)
        }
    }

    fun connect() {
        val prep = VpnService.prepare(context)
        if (prep != null) {
            vpnPermission.launch(prep)
        } else {
            startVpn(context, vm.effectiveCfg(), vm.curId)
        }
    }

    fun exportProfile(id: String) {
        pendingExportId = id
        val entry = vm.entries.find { it.id == id }
        val base = (entry?.name ?: "profile").replace(Regex("""[\\/:*?"<>|]"""), "_")
        exportLauncher.launch("$base.vpn")
    }

    fun exportLog(text: String) {
        pendingLog = text
        logExportLauncher.launch("softether-log.txt")
    }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }
    BackHandler(enabled = stack.isEmpty() && tab != MainTab.Connection) {
        if (tab == MainTab.Routing && routingDirty) {
            pendingLeave = "tab:${MainTab.Connection.name}"
        } else {
            tabName = MainTab.Connection.name
        }
    }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (stack.isEmpty()) {
                BottomNav(
                    selected = tab,
                    onSelect = { requestLeave("tab:${it.name}") },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding()),
        ) {
            if (stack.isEmpty()) {
                stateHolder.SaveableStateProvider(tab.name) {
                    when (tab) {
                        MainTab.Connection -> ConnectionScreen(
                            vm = vm,
                            onConnect = { connect() },
                            onDisconnect = { stopVpn(context) },
                            onOpenDiagnostics = { push("diagnostics") },
                            onOpenSettings = { push("settings") },
                            onManageProfiles = { openTab(MainTab.Profiles) },
                        )

                        MainTab.Monitoring -> MonitoringScreen(
                            vm = vm,
                            onOpenHost = { push("host:$it") },
                            onEditHost = { push("hostedit:$it") },
                            onAddHost = { push("hostedit:new") },
                            onOpenSettings = { push("monitorsettings") },
                            onOpenConnection = { openTab(MainTab.Connection) },
                        )

                        MainTab.Routing -> RoutingScreen(
                            cfgText = vm.effectiveCfg(),
                            profileId = vm.curId,
                            profileLabel = vm.currentProfileLabel(),
                            onApply = { vm.adoptCfgText(it, "routing") },
                            onOpenDiagnostics = { requestLeave("diagnostics") },
                            onDirtyChange = { routingDirty = it },
                        )

                        MainTab.Profiles -> ProfilesScreen(
                            vm = vm,
                            onEditProfile = { push("profile:$it") },
                            onNewProfile = { push("profile:new") },
                            onImport = {
                                importLauncher.launch(arrayOf("application/octet-stream", "text/plain"))
                            },
                            onExportProfile = { exportProfile(it) },
                        )
                    }
                }
            } else {
                val route = stack.last()
                when {
                    route == "diagnostics" -> DiagnosticsScreen(
                        cfgText = vm.effectiveCfg(),
                        onBack = { pop() },
                        onExportLog = { exportLog(it) },
                    )

                    route == "settings" -> SettingsScreen(
                        vm = vm,
                        onBack = { pop() },
                        onOpenDiagnostics = { push("diagnostics") },
                        onOpenMonitoringSettings = { push("monitorsettings") },
                        onExportLog = { exportLog(LogRing.export()) },
                    )

                    route.startsWith("profile:") -> {
                        val key = route.removePrefix("profile:")
                        val isImport = key == "import"
                        ProfileEditorScreen(
                            vm = vm,
                            profileId = key.takeUnless { it == "new" || it == "import" },
                            initialCfg = if (isImport) importCfg else null,
                            initialName = if (isImport) importName else "",
                            onBack = { pop() },
                            onOpenRouting = { openTab(MainTab.Routing) },
                            onExport = { exportProfile(it) },
                        )
                    }

                    route.startsWith("host:") -> {
                        val hostId = route.removePrefix("host:")
                        HostDetailScreen(
                            hostId = hostId,
                            onBack = { pop() },
                            onEdit = { push("hostedit:$hostId") },
                            onDeleted = { pop() },
                        )
                    }

                    route.startsWith("hostedit:") -> {
                        val key = route.removePrefix("hostedit:")
                        HostEditorScreen(
                            hostId = key.takeUnless { it == "new" },
                            profileId = vm.curId,
                            onBack = { pop() },
                            onSaved = { pop() },
                        )
                    }

                    route == "monitorsettings" -> MonitorSettingsScreen(onBack = { pop() })
                }
            }
        }
    }

    val shownError = errorText
    if (shownError != null) {
        AppDialog(
            title = "Action failed",
            onDismiss = { errorText = null },
            confirmLabel = "OK",
            onConfirm = { errorText = null },
            dismissLabel = "Close",
            content = { androidx.compose.material3.Text(shownError) },
        )
    }

    val leave = pendingLeave
    if (leave != null) {
        AppDialog(
            title = "Discard route changes?",
            onDismiss = { pendingLeave = null },
            confirmLabel = "Discard",
            onConfirm = {
                pendingLeave = null
                routingDirty = false
                navigate(leave)
            },
            destructive = true,
            content = {
                androidx.compose.material3.Text(
                    "The routing draft has unsaved changes. Leaving this screen discards them; " +
                        "the profile keeps the routes it was saved with.",
                )
            },
        )
    }
}
