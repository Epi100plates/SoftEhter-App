package org.softether.android.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.softether.android.AUTH_ANONYMOUS
import org.softether.android.AUTH_CERT
import org.softether.android.ClientCertStore
import org.softether.android.ProfileStore
import org.softether.android.SeConfig
import org.softether.android.ui.components.AppButton
import org.softether.android.ui.components.AppDialog
import org.softether.android.ui.components.AppTextField
import org.softether.android.ui.components.ButtonVariant
import org.softether.android.ui.components.Hairline
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.LocalAppColors
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Validity of a stored client certificate, read from the certificate itself (not
 * from cached index timestamps, which only avoid parsing on every frame).
 */
object CertChecker {
    enum class State { VALID, EXPIRED, NOT_YET_VALID }

    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun parse(pem: String): X509Certificate? = try {
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8)))
            as? X509Certificate
    } catch (e: Exception) {
        null
    }

    fun state(cert: X509Certificate, now: Long = System.currentTimeMillis()): State = when {
        now < cert.notBefore.time -> State.NOT_YET_VALID
        now > cert.notAfter.time -> State.EXPIRED
        else -> State.VALID
    }

    fun describe(cert: X509Certificate, now: Long = System.currentTimeMillis()): String =
        when (state(cert, now)) {
            State.EXPIRED -> "expired ${day.format(Date(cert.notAfter.time))}"
            State.NOT_YET_VALID -> "not valid before ${day.format(Date(cert.notBefore.time))}"
            State.VALID -> "valid until ${day.format(Date(cert.notAfter.time))}"
        }
}

/**
 * Client-certificate part of the profile editor: import a PKCS#12 file, pick a
 * stored certificate, see its validity, delete it. Choosing a certificate
 * switches the profile to AuthType 3 and drops the password on save; clearing it
 * puts the profile back to password/anonymous authentication.
 */
@Composable
fun CertificateSection(
    cfg: SeConfig,
    onCfg: (SeConfig) -> Unit,
    modifier: Modifier = Modifier,
    profileId: String = "",
) {
    val context = LocalContext.current
    val c = LocalAppColors.current
    val id = profileId.ifEmpty { ProfileStore.currentId(context) }
    var entries by remember { mutableStateOf(ClientCertStore.entries(context)) }
    var note by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Uri?>(null) }
    var passphrase by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pending = uri
            passphrase = ""
        }
    }

    fun use(entryId: String) {
        val certPem = ClientCertStore.clientCertPem(context, entryId)
        val keyPem = ClientCertStore.clientKeyPem(context, entryId)
        if (certPem.isEmpty() || keyPem.isEmpty()) {
            note = "That certificate cannot be read (secure storage unavailable)."
            return
        }
        onCfg(cfg.copy(authType = AUTH_CERT, clientCertPem = certPem, clientKeyPem = keyPem))
        note = "This profile now authenticates with the certificate."
    }

    fun drop() {
        onCfg(cfg.copy(authType = AUTH_ANONYMOUS, clientCertPem = "", clientKeyPem = ""))
        note = "Certificate removed: the profile authenticates with a password again."
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpace.s)) {
        Text(
            "A certificate replaces the password: the hub accepts this key instead. " +
                "The password is dropped from the profile on save.",
            style = MaterialTheme.typography.bodySmall,
            color = c.inkSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.s)) {
            AppButton(
                text = "Import PKCS#12",
                onClick = { picker.launch(arrayOf("*/*")) },
                variant = ButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
            if (cfg.clientCertPem.isNotEmpty()) {
                AppButton(
                    text = "Remove",
                    onClick = { drop() },
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (note.isNotEmpty()) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
        }
        if (entries.isEmpty()) {
            Text("No certificate stored on this device.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
        }
        for (e in entries) {
            val cert = remember(e.id) { CertChecker.parse(ClientCertStore.clientCertPem(context, e.id)) }
            val selected = cfg.clientCertPem.isNotEmpty() && cfg.clientCertPem.trim() ==
                ClientCertStore.clientCertPem(context, e.id).trim()
            val state = cert?.let { CertChecker.state(it) }
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppSpace.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            e.cn,
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.ink,
                        )
                        Text(
                            if (cert != null) CertChecker.describe(cert) else "not a readable X.509 certificate",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state == CertChecker.State.VALID || state == null) c.inkMuted
                            else c.danger,
                        )
                    }
                    if (selected) {
                        Text(
                            "In use",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.success,
                            modifier = Modifier.padding(horizontal = AppSpace.s),
                        )
                    } else {
                        AppButton(
                            text = "Use",
                            onClick = { use(e.id) },
                            variant = ButtonVariant.Quiet,
                        )
                    }
                    AppButton(
                        text = "Delete",
                        onClick = {
                            ClientCertStore.delete(context, e.id)
                            entries = ClientCertStore.entries(context)
                            if (selected) drop()
                        },
                        variant = ButtonVariant.Quiet,
                    )
                }
                Hairline()
            }
        }
        if (id.isEmpty()) {
            Text("No profile selected.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
        }
    }

    pending?.let { uri ->
        AppDialog(
            title = "PKCS#12 passphrase",
            onDismiss = { pending = null },
            confirmLabel = "Import",
            onConfirm = {
                val result = ClientCertStore.importPkcs12(context, uri, passphrase)
                passphrase = ""
                pending = null
                entries = ClientCertStore.entries(context)
                val newId = result.getOrNull()
                if (newId != null) {
                    entries.find { it.id == newId }?.let { use(it.id) }
                } else {
                    note = "Import failed: " + (result.exceptionOrNull()?.message ?: "unknown error")
                }
            },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.s)) {
                    Text(
                        "The passphrase only unlocks the file you picked; it is not stored.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AppTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = "Passphrase",
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
        )
    }
}
