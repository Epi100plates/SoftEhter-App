package org.softether.android

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate

/**
 * Client certificates (X.509) for `ClientAuth/AuthType 3`.
 *
 * The leaf certificate and its private key leave a PKCS#12 file once, are kept in
 * [SecureStore] (AES-256-GCM under the non-exportable AndroidKeyStore key) and are handed
 * to the profile as PEM. Nothing here touches the native library: the profile model turns
 * the PEM into the DER/Base64 form the engine reads (`ClientAuth/ClientCert` and
 * `ClientAuth/ClientKey`, Client.c:9258-9271).
 */
object ClientCertStore {
    private const val NS = "ccert"
    private const val INDEX = "index"
    private const val TAG = "cert"
    private const val MAX_P12_BYTES = 1 shl 20

    data class Entry(
        val id: String,
        val cn: String,
        val notBeforeMs: Long,
        val notAfterMs: Long,
    )

    /**
     * Imports a PKCS#12 keystore (.p12/.pfx) picked by the caller through the system file
     * picker. Both the file access and the password check happen before anything is
     * stored, so a wrong passphrase leaves the store untouched.
     */
    fun importPkcs12(context: Context, uri: Uri, passphrase: String): Result<String> =
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                ?: throw IllegalArgumentException("the file cannot be opened")
            val store = KeyStore.getInstance("PKCS12")
            store.load(ByteArrayInputStream(bytes), passphrase.toCharArray())

            val alias = store.aliases().toList().firstOrNull { store.isKeyEntry(it) }
                ?: throw IllegalArgumentException("the file contains no private key")
            val key = store.getKey(alias, passphrase.toCharArray()) as? PrivateKey
                ?: throw IllegalArgumentException("the private key format is not supported")
            val chain = store.getCertificateChain(alias)
                ?.filterIsInstance<X509Certificate>()
                .orEmpty()
            val leaf = chain.firstOrNull()
                ?: throw IllegalArgumentException("the file contains no certificate")

            val id = idOf(leaf)
            // the whole chain travels: the engine sends it during the TLS handshake
            val certPem = chain.joinToString("") { PemCodec.derToPem(it.encoded, "CERTIFICATE") }
            val keyPem = PemCodec.derToPem(key.encoded, "PRIVATE KEY")

            SecureStore.put(context, NS, "cert.$id", certPem)
            SecureStore.put(context, NS, "key.$id", keyPem)
            upsert(
                context,
                Entry(id, subjectCn(leaf), leaf.notBefore.time, leaf.notAfter.time),
            )
            LogRing.i(TAG, "imported client certificate \"${subjectCn(leaf)}\" ($id)")
            id
        }.onFailure {
            LogRing.e(TAG, "PKCS#12 import failed: ${it.message}")
        }

    fun clientCertPem(context: Context, id: String): String =
        SecureStore.get(context, NS, "cert.$id") ?: ""

    // PKCS#8 PEM (what Java's PrivateKey hands out); the CFG conversion strips the wrapper.
    fun clientKeyPem(context: Context, id: String): String =
        SecureStore.get(context, NS, "key.$id") ?: ""

    fun delete(context: Context, id: String) {
        if (id.isEmpty()) return
        SecureStore.remove(context, NS, "cert.$id")
        SecureStore.remove(context, NS, "key.$id")
        writeIndex(context, entries(context).filter { it.id != id })
    }

    /** Stored certificates as (id, subject CN), for pickers and lists. */
    fun list(context: Context): List<Pair<String, String>> =
        entries(context).map { it.id to it.cn }

    fun entries(context: Context): List<Entry> =
        (SecureStore.get(context, NS, INDEX) ?: "")
            .split('\n')
            .mapNotNull { line ->
                val p = line.split('\t')
                if (p.size < 4 || p[0].isEmpty()) return@mapNotNull null
                Entry(p[0], p[1], p[2].toLongOrNull() ?: 0L, p[3].toLongOrNull() ?: 0L)
            }

    fun find(context: Context, id: String): Entry? = entries(context).find { it.id == id }

    // The id is derived from the certificate itself, so re-importing the same file updates
    // the stored copy instead of piling up duplicates.
    private fun idOf(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return "c" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun subjectCn(cert: X509Certificate): String {
        val dn = cert.subjectX500Principal.name
        // RFC 2253 puts the CN first in practice; fall back to the whole DN
        return dn.split(',').firstOrNull { it.trim().startsWith("CN=") }
            ?.trim()?.removePrefix("CN=") ?: dn
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_P12_BYTES) throw IllegalArgumentException("the file is too large")
        }
        return out.toByteArray()
    }

    private fun upsert(context: Context, e: Entry) {
        writeIndex(context, entries(context).filter { it.id != e.id } + e)
    }

    private fun writeIndex(context: Context, list: List<Entry>) {
        val text = list.joinToString("\n") { "${it.id}\t${it.cn}\t${it.notBeforeMs}\t${it.notAfterMs}" }
        SecureStore.put(context, NS, INDEX, text)
    }
}
