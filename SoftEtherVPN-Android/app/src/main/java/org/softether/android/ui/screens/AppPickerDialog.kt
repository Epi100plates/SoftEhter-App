package org.softether.android.ui.screens

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.SettingSwitchRow
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

private data class InstalledApp(val packageName: String, val label: String, val system: Boolean)

private fun loadInstalledApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    return try {
        pm.getInstalledApplications(0)
            .map { ai ->
                val label = try {
                    pm.getApplicationLabel(ai).toString()
                } catch (e: Exception) {
                    ai.packageName
                }
                InstalledApp(
                    ai.packageName,
                    label,
                    (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }
            .sortedBy { it.label.lowercase() }
    } catch (e: Exception) {
        emptyList()
    }
}

// Per-app routing picker. A bottom sheet keeps the profile form underneath and
// gives the list the full height it needs; the same component serves "only these"
// and "except these".
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerDialog(
    prefs: SharedPreferences,
    appMode: String,
    appSet: Set<String>,
    onAppSet: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val c = LocalAppColors.current
    val ownPackage = context.packageName
    var query by remember { mutableStateOf("") }
    var showSys by remember { mutableStateOf(prefs.getBoolean("showSysApps", false)) }
    // order is fixed when the sheet opens: chosen apps first, then the rest by name
    val installed = remember {
        val chosenAtOpen = appSet.toSet()
        loadInstalledApps(context)
            .filter { it.packageName != ownPackage || it.packageName in chosenAtOpen }
            .sortedWith(compareBy({ it.packageName !in chosenAtOpen }, { it.label.lowercase() }))
    }
    val q = query.trim().lowercase()
    val visible = installed.filter {
        (showSys || !it.system || it.packageName in appSet) &&
            (q.isEmpty() || it.label.lowercase().contains(q) ||
                it.packageName.lowercase().contains(q))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        contentColor = c.ink,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.screenH)
                .padding(bottom = AppSpace.l),
        ) {
            Text(
                if (appMode == "allow") "Only these apps use the VPN" else "These apps bypass the VPN",
                style = MaterialTheme.typography.titleMedium,
                color = c.ink,
            )
            Text(
                "The list applies the next time the tunnel connects.",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(AppSpace.s))
            AppTextField(
                value = query,
                onValueChange = { query = it },
                label = "Search",
                placeholder = "App name or package",
                singleLine = true,
            )
            Spacer(Modifier.height(AppSpace.s))
            SettingSwitchRow(
                title = "Show system apps",
                checked = showSys,
                onCheckedChange = {
                    showSys = it
                    prefs.edit().putBoolean("showSysApps", it).apply()
                },
            )
            Text(
                "${visible.size} shown · ${appSet.size} chosen",
                style = AppType.monoSmall,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(AppSpace.xs))
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(visible, key = { it.packageName }) { app ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                app.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                app.packageName,
                                style = AppType.monoSmall,
                                color = c.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Checkbox(
                            checked = app.packageName in appSet,
                            onCheckedChange = {
                                if (app.packageName in appSet) onAppSet(appSet - app.packageName)
                                else onAppSet(appSet + app.packageName)
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = c.accentFill,
                                checkmarkColor = c.onAccent,
                                uncheckedColor = c.borderStrong,
                            ),
                        )
                    }
                    Hairline()
                }
            }
            Spacer(Modifier.height(AppSpace.s))
        }
    }
}
