package org.softether.android

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Device-bound store for everything secret a profile carries: the CFG text (which holds
 * the hashed/encrypted password) and imported client-key material.
 *
 * Values are AES-256-GCM ciphertexts under a non-exportable AndroidKeyStore key, written
 * to SharedPreferences "profiles_secure" as "v1:" + Base64(iv || ciphertext). The key
 * never leaves the Keystore, so a backup or a root copy of the preferences yields nothing.
 *
 * When the Keystore cannot produce the key (broken/absent provider, key invalidated), the
 * store degrades to the pre-Keystore behaviour: plaintext in the legacy "profiles"
 * preferences. That is deliberately loud — [LogRing] gets an error entry and
 * [ProfileStore.encryptionState] reports "fallback" — because a silent downgrade of a
 * password store is worse than a visible one.
 */
object SecureStore {
    private const val TAG = "profile"
    private const val PREF = "profiles_secure"
    private const val LEGACY_PREF = "profiles"
    private const val LEGACY_SINGLE = "profile"
    private const val ALIAS = "seth-profile-key"
    private const val PREFIX = "v1:"
    private const val MIGRATED = "migrated"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    @Volatile
    private var secret: SecretKey? = null

    // Keystore usability is fixed for the process: a provider that cannot hand out the
    // key now will not start doing it between two reads.
    @Volatile
    private var usable: Boolean? = null

    private var warnedFallback = false
    private val warnedUnreadable = HashSet<String>()

    fun isAvailable(context: Context): Boolean = key() != null

    fun cfg(context: Context, id: String): String = read(context, cfgKey(id)) ?: ""

    fun putCfg(context: Context, id: String, text: String) = write(context, cfgKey(id), text)

    fun removeCfg(context: Context, id: String) = remove(context, cfgKey(id))

    // Namespaced values for the other secret-bearing stores (client certificates).
    internal fun get(context: Context, namespace: String, key: String): String? =
        read(context, "$namespace.$key")

    internal fun put(context: Context, namespace: String, key: String, value: String) =
        write(context, "$namespace.$key", value)

    internal fun remove(context: Context, namespace: String, key: String) =
        remove(context, "$namespace.$key")

    private fun cfgKey(id: String) = "cfg_$id"

    private fun securePrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun legacyPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE)

    // ---- key -------------------------------------------------------------------------

    private fun key(): SecretKey? {
        secret?.let { return it }
        usable?.let { if (!it) return null }
        return synchronized(this) {
            secret?.let { return it }
            usable?.let { if (!it) return null }
            try {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val existing = ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry
                val k = existing?.secretKey ?: generate()
                secret = k
                usable = true
                k
            } catch (t: Throwable) {
                usable = false
                noteFallback("Keystore key unavailable (${t.javaClass.simpleName}: ${t.message})")
                null
            }
        }
    }

    private fun generate(): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // no user-auth gate: profiles are read by the VPN service at boot, before
                // any activity is on screen
                .setUserAuthenticationRequired(false)
                // a fresh random IV per encryption (checked by the provider, never reused)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }

    // ---- crypto ----------------------------------------------------------------------

    private fun seal(plain: String): String? {
        val k = key() ?: return null
        return try {
            val c = Cipher.getInstance(TRANSFORM)
            // let the provider pick the IV: randomizedEncryptionRequired then holds by
            // construction, and the IV travels with the ciphertext
            c.init(Cipher.ENCRYPT_MODE, k)
            val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            val iv = c.iv ?: return null
            val both = ByteArray(iv.size + ct.size).also {
                iv.copyInto(it, 0)
                ct.copyInto(it, iv.size)
            }
            PREFIX + Base64.getEncoder().encodeToString(both)
        } catch (t: Throwable) {
            noteFallback("encryption failed (${t.javaClass.simpleName}: ${t.message})")
            null
        }
    }

    private fun open(sealed: String): String? {
        val k = key() ?: return null
        return try {
            val raw = Base64.getDecoder().decode(sealed.substring(PREFIX.length))
            if (raw.size <= 12) return null
            val c = Cipher.getInstance(TRANSFORM)
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(TAG_BITS, raw, 0, 12))
            String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
        } catch (t: Throwable) {
            null
        }
    }

    // ---- storage ---------------------------------------------------------------------

    private fun read(context: Context, key: String): String? {
        migrateLegacy(context)
        val stored = securePrefs(context).getString(key, null)
        if (stored != null) {
            if (!stored.startsWith(PREFIX)) return stored // plaintext written while the Keystore was down
            val plain = open(stored)
            if (plain == null && synchronized(warnedUnreadable) { warnedUnreadable.add(key) }) {
                LogRing.e(TAG, "$key cannot be decrypted (Keystore key changed or profile store restored elsewhere)")
            }
            return plain
        }
        // plaintext left by the pre-Keystore build (migration could not run yet)
        return legacyPrefs(context).getString(key, null)
    }

    private fun write(context: Context, key: String, value: String) {
        migrateLegacy(context)
        val sealed = seal(value)
        if (sealed != null) {
            securePrefs(context).edit().putString(key, sealed).apply()
            // a second plaintext copy of the same value must not survive next to it
            legacyPrefs(context).edit().remove(key).apply()
        } else {
            noteFallback("profile data is stored unencrypted")
            securePrefs(context).edit().remove(key).apply()
            legacyPrefs(context).edit().putString(key, value).apply()
        }
    }

    private fun remove(context: Context, key: String) {
        securePrefs(context).edit().remove(key).apply()
        legacyPrefs(context).edit().remove(key).apply()
    }

    private fun noteFallback(why: String) {
        synchronized(this) {
            if (warnedFallback) return
            warnedFallback = true
        }
        LogRing.e(TAG, "$why — falling back to the plaintext profile store")
    }

    /**
     * Moves the plaintext profile store written by earlier builds into the Keystore-backed
     * one and clears the plaintext copies. Runs at most once per install; a failed seal
     * (Keystore down) leaves everything untouched so the next run can retry, because a
     * half-migrated profile list would silently lose profiles.
     */
    @Synchronized
    private fun migrateLegacy(context: Context) {
        val secure = securePrefs(context)
        if (secure.getBoolean(MIGRATED, false)) return

        val legacy = legacyPrefs(context)
        val single = context.getSharedPreferences(LEGACY_SINGLE, Context.MODE_PRIVATE)
        val cfgs = legacy.all.mapNotNull { (k, v) ->
            val text = v as? String
            if (!k.startsWith("cfg_") || text.isNullOrEmpty()) null else k to text
        }
        val singleCfg = single.getString("cfg", "") ?: ""

        if (cfgs.isEmpty() && singleCfg.isEmpty()) {
            secure.edit().putBoolean(MIGRATED, true).apply()
            return
        }

        val sealed = LinkedHashMap<String, String>()
        for ((k, text) in cfgs) sealed[k] = seal(text) ?: return
        // a lone legacy "profile"/cfg only describes the very first profile ("p1"); once
        // the multi-profile store exists it was already adopted there
        if (cfgs.isEmpty() && singleCfg.isNotEmpty()) sealed["cfg_p1"] = seal(singleCfg) ?: return

        val edit = secure.edit()
        for ((k, v) in sealed) edit.putString(k, v)
        edit.putBoolean(MIGRATED, true).apply()

        val legacyEdit = legacy.edit()
        for ((k, _) in cfgs) legacyEdit.remove(k)
        legacyEdit.apply()
        if (singleCfg.isNotEmpty()) single.edit().remove("cfg").apply()

        if (sealed.isNotEmpty()) LogRing.i(TAG, "migrated ${sealed.size} profile(s) into the encrypted store")
    }
}
