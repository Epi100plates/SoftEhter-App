package org.softether.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.softether.android.AUTH_ANONYMOUS
import org.softether.android.AUTH_CERT
import org.softether.android.AUTH_HASHED
import org.softether.android.AUTH_PLAIN
import org.softether.android.AppViewModel
import org.softether.android.PROXY_DIRECT
import org.softether.android.PROXY_HTTP
import org.softether.android.PROXY_SOCKS5
import org.softether.android.ProfileStore
import org.softether.android.R
import org.softether.android.RouteRules
import org.softether.android.SeConfig
import org.softether.android.SeNative
import org.softether.android.ui.components.ActionBar
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.AppTopBar
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.ChoiceRow
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.components.SectionHeader
import org.softether.android.ui.components.SettingSwitchRow
import org.softether.android.ui.components.TopBarAction
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// Full profile editor. It owns a draft and saves it on demand: nothing is written
// to SecureStore until Save, and leaving with changes asks first. The draft is a
// copy, so editing profile B never changes the running profile A.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditorScreen(
    vm: AppViewModel,
    profileId: String?,
    initialCfg: String?,
    initialName: String,
    onBack: () -> Unit,
    onOpenRouting: () -> Unit,
    onExport: (String) -> Unit,
) {
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val isNew = profileId == null
    val entry = profileId?.let { id -> vm.entries.find { it.id == id } }

    var draft by remember { mutableStateOf<SeConfig?>(null) }
    var rawText by remember { mutableStateOf("") }
    var rawMode by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(if (isNew) initialName else "") }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveAttempted by remember { mutableStateOf(false) }
    var portTouched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var discardAsk by remember { mutableStateOf(false) }
    var advancedOpen by remember { mutableStateOf(false) }
    var certOpen by remember { mutableStateOf(false) }
    var appPickerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(profileId, initialCfg) {
        val text = initialCfg ?: profileId?.let { vm.profileText(it) } ?: ""
        val parsed = withContext(Dispatchers.IO) {
            if (text.isBlank()) SeConfig() else runCatching { SeConfig.fromCfg(text) }.getOrDefault(SeConfig())
        }
        draft = parsed
        rawText = withContext(Dispatchers.IO) { runCatching { parsed.toCfg() }.getOrDefault("") }
        if (!isNew && name.isEmpty() && entry?.custom == true) name = entry.name
    }

    fun edit(block: (SeConfig) -> SeConfig) {
        draft = draft?.let(block)
        dirty = true
        error = null
    }

    fun toggleRawMode(on: Boolean) {
        if (on) {
            val d = draft ?: return
            rawMode = true
            scope.launch {
                rawText = withContext(Dispatchers.IO) {
                    runCatching { d.toCfg() }.getOrDefault("")
                }
            }
        } else {
            scope.launch {
                val parsed = withContext(Dispatchers.IO) {
                    runCatching { SeConfig.fromCfg(rawText) }.getOrNull()
                }
                if (parsed == null) {
                    error = "The raw configuration could not be parsed; stay in raw mode and fix it."
                } else {
                    rawMode = false
                    draft = parsed
                    dirty = true
                }
            }
        }
    }

    fun save(thenOpenRouting: Boolean = false) {
        val d = draft ?: return
        error = null
        saveAttempted = true
        if (!rawMode) {
            val invalid = when {
                d.port !in 1..65535 -> "Port must be between 1 and 65535."
                d.useIpv6 && !d.ra6 &&
                    (d.staticMask6.toIntOrNull() ?: -1) !in 0..128 ->
                    "IPv6 prefix length must be between 0 and 128."
                else -> null
            }
            if (invalid != null) {
                error = invalid
                return
            }
        }
        saving = true
        scope.launch {
            val text: String? = withContext(Dispatchers.IO) {
                if (rawMode) {
                    val triples = runCatching { SeNative.nativeCfgParse(rawText) }.getOrNull()
                    if (triples == null || triples.isEmpty() || triples.size % 3 != 0) null
                    else rawText
                } else {
                    runCatching { d.toCfg() }.getOrDefault("").ifEmpty { null }
                }
            }
            if (text == null) {
                saving = false
                error = if (rawMode) {
                    "Not a valid SoftEther account configuration."
                } else {
                    "The profile could not be composed. Check the fields and try again."
                }
                return@launch
            }
            if (profileId == null) {
                vm.createProfile(text, name, makeCurrent = true)
            } else {
                vm.saveProfile(profileId, text, name)
            }
            saving = false
            dirty = false
            if (thenOpenRouting) onOpenRouting() else onBack()
        }
    }

    fun requestBack() {
        if (dirty) discardAsk = true else onBack()
    }

    BackHandler { requestBack() }

    val subtitle = if (isNew) null else entry?.let { ProfileStore.displayName(it) } ?: "Profile"
    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        AppTopBar(
            title = if (isNew) "New profile" else "Edit profile",
            subtitle = subtitle,
            onBack = { requestBack() },
            actions = {
                if (!isNew && profileId != null) {
                    TopBarAction(
                        icon = painterResource(R.drawable.ic_ui_export),
                        description = "Export account file",
                        onClick = { onExport(profileId) },
                    )
                }
            },
        )

        val d = draft
        if (d == null) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = c.accent,
                    strokeWidth = 2.dp,
                )
            }
            return@Column
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = AppSpace.contentMax)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpace.screenH),
        ) {
            Spacer(Modifier.height(AppSpace.l))

            // ---- connection ------------------------------------------------
            SectionHeader("Connection")
            Spacer(Modifier.height(AppSpace.s))
            AppTextField(
                value = name,
                onValueChange = { name = it; dirty = true },
                label = "Profile name",
                hint = "Empty uses the automatic name from username and server",
            )
            Spacer(Modifier.height(AppSpace.m))
            AppTextField(
                value = d.host,
                onValueChange = { v -> edit { it.copy(host = v.trim()) } },
                label = "Server address",
                placeholder = "vpn.example.com or 203.0.113.10",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                mono = true,
            )
            Spacer(Modifier.height(AppSpace.m))
            AppTextField(
                value = if (d.port == 0) "" else d.port.toString(),
                onValueChange = { v ->
                    portTouched = true
                    val digits = v.filter(Char::isDigit).take(5)
                    edit { it.copy(port = digits.toIntOrNull() ?: 0) }
                },
                label = "Port",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                mono = true,
                error = if ((portTouched || saveAttempted) && d.port !in 1..65535) {
                    "Port must be between 1 and 65535"
                } else {
                    null
                },
            )
            Spacer(Modifier.height(AppSpace.m))
            AppTextField(
                value = d.hub,
                onValueChange = { v -> edit { it.copy(hub = v.trim()) } },
                label = "Virtual Hub",
                placeholder = "VPN",
                mono = true,
            )
            Spacer(Modifier.height(AppSpace.m))
            AppTextField(
                value = d.user,
                onValueChange = { v -> edit { it.copy(user = v) } },
                label = "Username",
                hint = "Leave empty for anonymous accounts",
            )
            Spacer(Modifier.height(AppSpace.m))
            AppTextField(
                value = d.pass ?: "",
                onValueChange = { v -> edit { it.copy(pass = v) } },
                label = "Password",
                visualTransformation = PasswordVisualTransformation(),
                hint = when {
                    d.authType == AUTH_CERT -> "Certificate authentication is active."
                    d.pass == null -> "A password is stored as a hash. Type a new one to replace it."
                    d.pass!!.isEmpty() -> "Empty means anonymous login."
                    d.authType == AUTH_PLAIN -> "Stored obfuscated. Type a new value to replace it."
                    else -> "Hashed on save. Type a new value to replace it."
                },
            )

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Authentication")
            Spacer(Modifier.height(AppSpace.s))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button) { certOpen = !certOpen }
                    .heightIn(min = AppSpace.touch),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Client certificate", style = MaterialTheme.typography.bodyMedium, color = c.ink)
                    Text(
                        authSummary(d),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (d.authType == AUTH_CERT) c.success else c.inkMuted,
                    )
                }
                Icon(
                    painter = painterResource(
                        if (certOpen) R.drawable.ic_ui_arrow_up else R.drawable.ic_ui_arrow_down,
                    ),
                    contentDescription = null,
                    tint = c.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (certOpen) {
                Spacer(Modifier.height(AppSpace.s))
                CertificateSection(
                    cfg = d,
                    onCfg = { updated -> edit { updated } },
                    profileId = profileId ?: vm.curId,
                )
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Network")
            Spacer(Modifier.height(AppSpace.s))
            SettingSwitchRow(
                title = "IPv4",
                description = "Assign an IPv4 address to the tunnel",
                checked = d.useIpv4,
                onCheckedChange = { on -> edit { it.copy(useIpv4 = on) } },
            )
            if (d.useIpv4) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.xs)) {
                    QuickChoice(
                        label = "DHCP",
                        selected = d.dhcp,
                        onClick = { edit { it.copy(dhcp = true) } },
                        modifier = Modifier.weight(1f),
                    )
                    QuickChoice(
                        label = "Static",
                        selected = !d.dhcp,
                        onClick = { edit { it.copy(dhcp = false) } },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!d.dhcp) {
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.staticIp,
                        onValueChange = { v -> edit { it.copy(staticIp = v) } },
                        label = "IPv4 address",
                        placeholder = "10.0.0.2",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.staticMask,
                        onValueChange = { v -> edit { it.copy(staticMask = v) } },
                        label = "Subnet mask",
                        placeholder = "255.255.255.0",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.staticGw,
                        onValueChange = { v -> edit { it.copy(staticGw = v) } },
                        label = "Gateway",
                        placeholder = "10.0.0.1",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
                Spacer(Modifier.height(AppSpace.m))
                AppTextField(
                    value = d.dns1,
                    onValueChange = { v -> edit { it.copy(dns1 = v) } },
                    label = "DNS server 1",
                    placeholder = "Optional, e.g. 10.0.0.1",
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(AppSpace.m))
                AppTextField(
                    value = d.dns2,
                    onValueChange = { v -> edit { it.copy(dns2 = v) } },
                    label = "DNS server 2",
                    placeholder = "Optional",
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            Hairline(modifier = Modifier.padding(vertical = AppSpace.m))
            SettingSwitchRow(
                title = "IPv6",
                description = "Assign an IPv6 address to the tunnel",
                checked = d.useIpv6,
                onCheckedChange = { on -> edit { it.copy(useIpv6 = on) } },
            )
            if (d.useIpv6) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.xs)) {
                    QuickChoice(
                        label = "Router advertisement",
                        selected = d.ra6,
                        onClick = { edit { it.copy(ra6 = true) } },
                        modifier = Modifier.weight(1f),
                    )
                    QuickChoice(
                        label = "Static",
                        selected = !d.ra6,
                        onClick = { edit { it.copy(ra6 = false) } },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!d.ra6) {
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.staticIpv6,
                        onValueChange = { v -> edit { it.copy(staticIpv6 = v) } },
                        label = "IPv6 address",
                        placeholder = "2001:db8::2",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.staticMask6,
                        onValueChange = { v ->
                            edit { it.copy(staticMask6 = v.filter(Char::isDigit).take(3)) }
                        },
                        label = "Prefix length",
                        placeholder = "64",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.staticGw6,
                        onValueChange = { v -> edit { it.copy(staticGw6 = v) } },
                        label = "Gateway",
                        placeholder = "fe80::1",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
                Spacer(Modifier.height(AppSpace.m))
                AppTextField(
                    value = d.dns6,
                    onValueChange = { v -> edit { it.copy(dns6 = v) } },
                    label = "IPv6 DNS server",
                    placeholder = "Optional",
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }

            Spacer(Modifier.height(AppSpace.xxl))
            SectionHeader("Routing")
            Spacer(Modifier.height(AppSpace.s))
            val mode = RouteRules.modeOf(d)
            Text(mode.label, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            Text(mode.hint, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
            Spacer(Modifier.height(AppSpace.m))
            if (profileId == vm.curId || isNew) {
                AppButton(
                    text = "Open routing",
                    onClick = {
                        // Routing edits the current profile. Persist this draft first so
                        // the screen never shows a mix of saved and unsaved routes.
                        save(thenOpenRouting = true)
                    },
                    variant = ButtonVariant.Secondary,
                )
            } else {
                Text(
                    "Routing is edited for the active profile. Switch to this profile on the " +
                        "connection screen to change its routes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
            }

            Spacer(Modifier.height(AppSpace.xxl))
            ExpandHeader("Advanced", advancedOpen) { advancedOpen = !advancedOpen }
            if (advancedOpen) {
                Spacer(Modifier.height(AppSpace.s))
                SettingSwitchRow(
                    title = "Encrypt the session (TLS)",
                    checked = d.encrypt,
                    onCheckedChange = { on -> edit { it.copy(encrypt = on) } },
                )
                SettingSwitchRow(
                    title = "Compress traffic",
                    checked = d.compress,
                    onCheckedChange = { on -> edit { it.copy(compress = on) } },
                )
                SettingSwitchRow(
                    title = "Verify the server certificate",
                    description = "Reject a hub whose certificate is not trusted by the system",
                    checked = d.checkServerCert,
                    onCheckedChange = { on -> edit { it.copy(checkServerCert = on) } },
                )
                Spacer(Modifier.height(AppSpace.m))
                Text("Proxy", style = MaterialTheme.typography.labelLarge, color = c.ink)
                Spacer(Modifier.height(AppSpace.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.xs)) {
                    for ((key, label) in listOf(
                        PROXY_DIRECT to "None",
                        PROXY_HTTP to "HTTP",
                        PROXY_SOCKS5 to "SOCKS5",
                    )) {
                        QuickChoice(
                            label = label,
                            selected = d.proxyType == key,
                            onClick = { edit { it.copy(proxyType = key) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (d.proxyType != PROXY_DIRECT) {
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = d.proxyHost,
                        onValueChange = { v -> edit { it.copy(proxyHost = v.trim()) } },
                        label = "Proxy host",
                        mono = true,
                    )
                    Spacer(Modifier.height(AppSpace.m))
                    AppTextField(
                        value = if (d.proxyPort == 0) "" else d.proxyPort.toString(),
                        onValueChange = { v ->
                            edit {
                                it.copy(proxyPort = v.filter(Char::isDigit).take(5).toIntOrNull() ?: 0)
                            }
                        },
                        label = "Proxy port",
                        mono = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                Hairline(modifier = Modifier.padding(vertical = AppSpace.m))
                SettingSwitchRow(
                    title = "Randomize the inner MAC on every connect",
                    description = "Off keeps the same DHCP lease across reconnects",
                    checked = d.randomMacPerConnect,
                    onCheckedChange = { on -> edit { it.copy(randomMacPerConnect = on) } },
                )
                if (!d.randomMacPerConnect) {
                    Text(
                        "Inner MAC: ${d.macAddress.ifEmpty { "not set" }}",
                        style = AppType.monoSmall,
                        color = c.inkMuted,
                    )
                }
                Hairline(modifier = Modifier.padding(vertical = AppSpace.m))
                Text("Per-app routing", style = MaterialTheme.typography.labelLarge, color = c.ink)
                Text(
                    when (d.appMode) {
                        "allow" -> "Only the chosen apps use the tunnel."
                        "block" -> "The chosen apps bypass the tunnel."
                        else -> "Every app uses the tunnel."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
                Spacer(Modifier.height(AppSpace.s))
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.xs)) {
                    for ((key, label) in listOf("off" to "Off", "allow" to "Only chosen", "block" to "Except chosen")) {
                        QuickChoice(
                            label = label,
                            selected = d.appMode == key,
                            onClick = { edit { it.copy(appMode = key) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (d.appMode != "off") {
                    Spacer(Modifier.height(AppSpace.s))
                    AppButton(
                        text = "Choose apps (${d.appList.split(',').count { it.isNotBlank() }})",
                        onClick = { appPickerOpen = true },
                        variant = ButtonVariant.Secondary,
                    )
                }
                Hairline(modifier = Modifier.padding(vertical = AppSpace.m))
                SettingSwitchRow(
                    title = "Raw configuration",
                    description = "Edit the SoftEther account CFG directly; for experienced use",
                    checked = rawMode,
                    onCheckedChange = { toggleRawMode(it) },
                )
                if (rawMode) {
                    Spacer(Modifier.height(AppSpace.s))
                    AppTextField(
                        value = rawText,
                        onValueChange = { rawText = it; dirty = true },
                        label = "Account CFG",
                        singleLine = false,
                        minLines = 12,
                        mono = true,
                    )
                    Spacer(Modifier.height(AppSpace.s))
                    AppButton(
                        text = "Load default account",
                        onClick = {
                            val text = runCatching { SeNative.nativeCfgDefault("Android VPN Account") }
                                .getOrDefault("")
                            if (text.isNotEmpty()) {
                                rawText = text
                                dirty = true
                            } else {
                                error = "The native template could not be loaded."
                            }
                        },
                        variant = ButtonVariant.Secondary,
                    )
                }
            }

            Spacer(Modifier.height(AppSpace.xxl))
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = c.danger)
                Spacer(Modifier.height(AppSpace.m))
            }
            Text(
                "Saved in the device keystore; a password is hashed before it is written.",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(AppSpace.xxl))
        }

        ActionBar {
            AppButton(
                text = if (saving) "Saving…" else "Save profile",
                onClick = { save() },
                enabled = !saving,
                modifier = Modifier.weight(1f),
            )
            AppButton(
                text = "Cancel",
                onClick = { requestBack() },
                variant = ButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (appPickerOpen) {
        AppPickerDialog(
            prefs = vm.prefs,
            appMode = draft?.appMode ?: "off",
            appSet = (draft?.appList ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            onAppSet = { set ->
                edit { it.copy(appList = set.joinToString(",")) }
            },
            onDismiss = { appPickerOpen = false },
        )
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
            content = { Text("The profile was not saved. Changes made on this screen will be lost.") },
        )
    }
}

@Composable
private fun ExpandHeader(text: String, open: Boolean, onToggle: () -> Unit) {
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
            contentDescription = if (open) "Collapse" else "Expand",
            tint = c.inkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun QuickChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalAppColors.current
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) c.accentSubtle else c.surfaceAlt)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .height(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) c.accent else c.inkSecondary,
            maxLines = 2,
        )
    }
}

private fun authSummary(cfg: SeConfig): String = when {
    cfg.authType == AUTH_CERT -> "Certificate authentication in use"
    cfg.pass != null && cfg.pass!!.isNotEmpty() ->
        if (cfg.authType == AUTH_PLAIN) "Password, obfuscated on save" else "Password, hashed on save"
    cfg.authType == AUTH_PLAIN -> "Password, obfuscated in the account"
    cfg.authType == AUTH_HASHED -> "Password, hashed in the account"
    cfg.authType == AUTH_ANONYMOUS -> "Anonymous account"
    else -> "AuthType ${cfg.authType} has no provider on Android"
}
