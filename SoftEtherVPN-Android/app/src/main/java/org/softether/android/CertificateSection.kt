package org.softether.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Validity of a stored client certificate, read from the certificate itself (not from the
 * cached timestamps of the index, which only exist to avoid parsing on every frame).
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

    // "valid until 2027-05-01" / "expired 2026-01-01" / "not valid before 2027-01-01"
    fun describe(cert: X509Certificate, now: Long = System.currentTimeMillis()): String =
        when (state(cert, now)) {
            State.EXPIRED -> "expired ${day.format(Date(cert.notAfter.time))}"
            State.NOT_YET_VALID -> "not valid before ${day.format(Date(cert.notBefore.time))}"
            State.VALID -> "valid until ${day.format(Date(cert.notAfter.time))}"
        }
}

/**
 * Client-certificate part of the profile screen: import a PKCS#12 file, pick one of the
 * stored certificates for this profile, see its validity, delete it.
 *
 * Choosing a certificate switches the profile to `AuthType 3` and drops the password from
 * the CFG on save (a certificate replaces password authentication on the hub side);
 * clearing it puts the profile back to password/anonymous auth.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CertificateSection(
    cfg: SeConfig,
    onCfg: (SeConfig) -> Unit,
    profileId: String = "",
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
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

    Section("Client certificate (X.509)", modifier) {
        Text(
            "A certificate replaces password authentication: the hub accepts this key " +
                "instead of a password, and the profile's password is dropped on save.",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import PKCS#12 (.p12/.pfx)…") }
            if (cfg.clientCertPem.isNotEmpty()) {
                TextButton(onClick = { drop() }) { Text("Do not use a certificate") }
            }
        }
        if (note.isNotEmpty()) {
            Text(note, style = MaterialTheme.typography.bodySmall)
        }
        if (entries.isEmpty()) {
            Text("No certificate stored on this device.", style = MaterialTheme.typography.bodySmall)
        }
        for (e in entries) {
            val cert = remember(e.id) { CertChecker.parse(ClientCertStore.clientCertPem(context, e.id)) }
            val selected = cfg.clientCertPem.isNotEmpty() && cfg.clientCertPem.trim() ==
                ClientCertStore.clientCertPem(context, e.id).trim()
            val state = cert?.let { CertChecker.state(it) }
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (if (selected) "● " else "○ ") + e.cn,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { use(e.id) }) { Text(if (selected) "In use" else "Use") }
                    TextButton(onClick = {
                        ClientCertStore.delete(context, e.id)
                        entries = ClientCertStore.entries(context)
                        if (selected) drop()
                    }) { Text("Delete") }
                }
                Text(
                    if (cert != null) CertChecker.describe(cert) else "not a readable X.509 certificate",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state == CertChecker.State.VALID || state == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
        }
        if (id.isEmpty()) {
            Text("No profile selected.", style = MaterialTheme.typography.bodySmall)
        }
    }

    pending?.let { uri ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("PKCS#12 passphrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The passphrase only unlocks the file you picked; it is not stored.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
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
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { passphrase = ""; pending = null }) { Text("Cancel") }
            },
        )
    }
}
