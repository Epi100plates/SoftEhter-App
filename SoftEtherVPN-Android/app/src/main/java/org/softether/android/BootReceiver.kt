package org.softether.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat

/**
 * Dials the default profile after the device boots or after the app is updated.
 *
 * The intent is byte-for-byte the one MainActivity.startVpn builds (action
 * [VpnEngine.ACTION_CONNECT] plus [VpnEngine.EXTRA_CFG]/[VpnEngine.EXTRA_PROFILE]), so the
 * service cannot tell an automatic connect from a tapped one. Nothing is started when the
 * user has not enabled the toggle, when no default profile exists (or its id no longer
 * resolves after a reindex), or when the VPN consent was never granted / was revoked —
 * a foreground service started without consent would only fail on establish().
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        if (!StartupStore.autoConnectOnBoot(context)) return

        val id = StartupStore.defaultProfileId(context)
        if (id.isEmpty()) {
            LogRing.i("boot", "auto-connect is on but no default profile is chosen")
            return
        }
        if (ProfileStore.all(context).none { it.id == id }) {
            LogRing.i("boot", "auto-connect skipped: default profile $id no longer exists")
            return
        }
        val cfg = ProfileStore.cfgText(context, id)
        if (cfg.isEmpty()) {
            LogRing.e("boot", "auto-connect skipped: profile $id has no configuration")
            return
        }
        if (VpnService.prepare(context) != null) {
            LogRing.e("boot", "auto-connect skipped: VPN permission is not granted")
            return
        }

        val dial = Intent(context, VpnEngine::class.java).apply {
            action = VpnEngine.ACTION_CONNECT
            putExtra(VpnEngine.EXTRA_CFG, cfg)
            putExtra(VpnEngine.EXTRA_PROFILE, id)
        }
        try {
            ContextCompat.startForegroundService(context, dial)
            LogRing.i("boot", "auto-connect started for profile $id")
        } catch (e: Exception) {
            // Android 12+ refuses background foreground-service starts without an exemption;
            // the user still has the widget, the tile and the app itself
            LogRing.e("boot", "auto-connect refused: ${e.message}")
        }
    }
}
