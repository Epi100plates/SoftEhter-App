package org.softether.android

import android.content.Context

/**
 * Startup policy of the VPN client: what happens to the connection without a user tap.
 *
 * Stored unencrypted in SharedPreferences "startup" — these are switches and one profile
 * id, not secrets; the CFG text behind the id stays in [SecureStore].
 */
object StartupStore {
    private const val PREF = "startup"
    private const val AUTO_CONNECT = "autoConnectOnBoot"
    private const val DEFAULT_PROFILE = "defaultProfileId"
    private const val AUTO_RECONNECT = "autoReconnect"

    // Kept here, updated in place, moved with its profile by ProfileStore.reindex so the
    // id never points at a renumbered profile.
    fun defaultProfileId(context: Context): String = p(context).getString(DEFAULT_PROFILE, "") ?: ""

    fun setDefaultProfileId(context: Context, id: String) {
        p(context).edit().putString(DEFAULT_PROFILE, id).apply()
    }

    fun autoConnectOnBoot(context: Context): Boolean = p(context).getBoolean(AUTO_CONNECT, false)

    fun setAutoConnectOnBoot(context: Context, on: Boolean) {
        p(context).edit().putBoolean(AUTO_CONNECT, on).apply()
    }

    // Persisted for the connection policy of the engine; the reconnect loop itself lives in
    // VpnEngine, which reads this flag on its next dial.
    fun autoReconnect(context: Context): Boolean = p(context).getBoolean(AUTO_RECONNECT, true)

    fun setAutoReconnect(context: Context, on: Boolean) {
        p(context).edit().putBoolean(AUTO_RECONNECT, on).apply()
    }

    private fun p(context: Context) =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}

/** The one profile that may be dialled without a user tap (boot, "connect default"). */
object ProfileDefaults {
    fun mark(context: Context, id: String) {
        if (id.isEmpty()) return
        StartupStore.setDefaultProfileId(context, id)
    }

    fun unmark(context: Context, id: String) {
        if (id.isNotEmpty() && StartupStore.defaultProfileId(context) == id) {
            StartupStore.setDefaultProfileId(context, "")
        }
    }

    fun isDefault(context: Context, id: String): Boolean =
        id.isNotEmpty() && StartupStore.defaultProfileId(context) == id
}
