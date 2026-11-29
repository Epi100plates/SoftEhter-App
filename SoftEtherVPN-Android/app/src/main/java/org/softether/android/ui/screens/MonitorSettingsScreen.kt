package org.softether.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.MonitorEngine
import org.softether.android.MonitorSettings
import org.softether.android.MonitorStore
import org.softether.android.ui.components.ActionBar
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.EmptyState
import org.softether.android.ui.components.ScreenColumn
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.SettingSwitchRow
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.LocalAppColors

// Monitoring settings, one screen: the defaults that seed a new host, the
// engine's pacing and hysteresis, and whether monitoring follows the tunnel.
// The store is the owner; the engine is told to reload after a save so the next
// check round uses the new numbers.

@Composable
fun MonitorSettingsScreen(onBack: () -> Unit) {
    val c = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var discardAsk by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(emptySet<String>()) }
    var saveAttempted by remember { mutableStateOf(false) }

    var interval by remember { mutableStateOf("") }
    var timeout by remember { mutableStateOf("") }
    var attempts by remember { mutableStateOf("") }
    var concurrency by remember { mutableStateOf("") }
    var failThreshold by remember { mutableStateOf("") }
    var recoverThreshold by remember { mutableStateOf("") }
    var autoStart by remember { mutableStateOf(true) }
    var autoStop by remember { mutableStateOf(true) }
    var notify by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val res = withContext(Dispatchers.IO) { runCatching { MonitorStore.settings(context) } }
        res.onSuccess { s ->
            interval = s.defaultIntervalSec.toString()
            timeout = s.defaultTimeoutMs.toString()
            attempts = s.defaultAttempts.toString()
            concurrency = s.concurrency.toString()
            failThreshold = s.failThreshold.toString()
            recoverThreshold = s.recoverThreshold.toString()
            autoStart = s.autoStartOnVpn
            autoStop = s.autoStopOnVpnLoss
            notify = s.notify
            loaded = true
            loadError = null
        }.onFailure {
            loadError = it.message ?: it.javaClass.simpleName
        }
        loading = false
    }

    fun touch(field: String) {
        touched = touched + field
    }

    fun touchedOr(field: String): Boolean = field in touched || saveAttempted

    val intervalNum = interval.trim().toIntOrNull()
    val timeoutNum = timeout.trim().toIntOrNull()
    val attemptsNum = attempts.trim().toIntOrNull()
    val concurrencyNum = concurrency.trim().toIntOrNull()
    val failNum = failThreshold.trim().toIntOrNull()
    val recoverNum = recoverThreshold.trim().toIntOrNull()

    val intervalErr = if (intervalNum == null || intervalNum < 5) "At least 5 seconds" else null
    val timeoutErr = if (timeoutNum == null || timeoutNum !in 200..30000) "200–30000 ms" else null
    val attemptsErr = if (attemptsNum == null || attemptsNum !in 1..10) "1–10 attempts" else null
    val concurrencyErr =
        if (concurrencyNum == null || concurrencyNum !in 1..16) "1–16 checks" else null
    val failErr =
        if (failNum == null || failNum !in 1..20) "1–20 failures" else null
    val recoverErr =
        if (recoverNum == null || recoverNum !in 1..20) "1–20 successes" else null
    val valid = intervalErr == null && timeoutErr == null && attemptsErr == null &&
        concurrencyErr == null && failErr == null && recoverErr == null

    fun save() {
        saveAttempted = true
        formError = null
        if (intervalNum == null || timeoutNum == null || attemptsNum == null ||
            concurrencyNum == null || failNum == null || recoverNum == null || !valid
        ) {
            formError = "Fix the highlighted values before saving."
            return
        }
        val updated = MonitorSettings(
            defaultIntervalSec = intervalNum,
            defaultTimeoutMs = timeoutNum,
            defaultAttempts = attemptsNum,
            concurrency = concurrencyNum,
            failThreshold = failNum,
            recoverThreshold = recoverNum,
            autoStartOnVpn = autoStart,
            autoStopOnVpnLoss = autoStop,
            notify = notify,
        )
        saving = true
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    MonitorStore.saveSettings(context, updated)
                    MonitorEngine.refresh(context)
                }.exceptionOrNull()?.let {
                    "Saving the settings failed: " + (it.message ?: it.javaClass.simpleName)
                }
            }
            saving = false
            if (err != null) formError = err else onBack()
        }
    }

    fun requestBack() {
        if (dirty) discardAsk = true else onBack()
    }

    BackHandler { requestBack() }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = "Monitoring settings",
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
                    title = "The monitoring settings could not be read",
                    body = loadError.orEmpty(),
                    actionLabel = "Back to monitoring",
                    onAction = onBack,
                )
                Spacer(Modifier.height(AppSpace.xxxl))
            }
        } else if (loaded) {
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
                    Text(
                        "These values decide how often and how hard a check runs. They seed a " +
                            "new host; a host that was already saved keeps its own numbers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                    )

                    // ---- defaults ---------------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Defaults for new hosts")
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
                        hint = "Waited for each attempt, 200–30000 ms",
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

                    // ---- engine -----------------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Engine")
                    Spacer(Modifier.height(AppSpace.s))
                    AppTextField(
                        value = concurrency,
                        onValueChange = {
                            concurrency = it.filter(Char::isDigit).take(2)
                            dirty = true
                            touch("concurrency")
                        },
                        label = "Concurrent checks",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        hint = "Hosts probed at the same time, 1–16",
                        error = if (touchedOr("concurrency")) concurrencyErr else null,
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = failThreshold,
                        onValueChange = {
                            failThreshold = it.filter(Char::isDigit).take(2)
                            dirty = true
                            touch("fail")
                        },
                        label = "Fail threshold",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        hint = "Consecutive failures before a host is down, 1–20",
                        error = if (touchedOr("fail")) failErr else null,
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = recoverThreshold,
                        onValueChange = {
                            recoverThreshold = it.filter(Char::isDigit).take(2)
                            dirty = true
                            touch("recover")
                        },
                        label = "Recover threshold",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        hint = "Consecutive successes before a host is up, 1–20",
                        error = if (touchedOr("recover")) recoverErr else null,
                    )
                    Spacer(Modifier.height(AppSpace.s))
                    Text(
                        "A round runs up to the attempt count in a row and stops at the first " +
                            "reply. A host flips state only when its consecutive counter reaches " +
                            "the threshold here, so one lost packet is not a verdict.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                    )

                    // ---- VPN following ----------------------------------
                    Spacer(Modifier.height(AppSpace.xxl))
                    SectionHeader("Following the VPN")
                    Spacer(Modifier.height(AppSpace.s))
                    SettingSwitchRow(
                        title = "Start with the VPN",
                        checked = autoStart,
                        onCheckedChange = {
                            autoStart = it
                            dirty = true
                        },
                        description = "Begin monitoring when the tunnel comes up",
                    )
                    SettingSwitchRow(
                        title = "Stop when the VPN drops",
                        checked = autoStop,
                        onCheckedChange = {
                            autoStop = it
                            dirty = true
                        },
                        description = "End the run when the tunnel goes down; statuses stay as they were",
                    )
                    SettingSwitchRow(
                        title = "Notify on status change",
                        checked = notify,
                        onCheckedChange = {
                            notify = it
                            dirty = true
                        },
                        description = "Applies to hosts that ask for a notification",
                    )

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
                    text = if (saving) "Saving…" else "Save settings",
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
            content = { Text("The monitoring settings were not saved.") },
        )
    }
}
