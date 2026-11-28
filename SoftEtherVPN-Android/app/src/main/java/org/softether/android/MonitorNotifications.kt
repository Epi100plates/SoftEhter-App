package org.softether.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

// Host-monitoring notifications: one channel, one notification per host (so a
// flapping host updates its own line instead of overwriting another host's), plus
// a single "tunnel lost" notice. Every call is safe without POST_NOTIFICATIONS:
// a denied permission surfaces as SecurityException and is swallowed (the state
// itself lives in MonitorEngine's flows, the notification is only a hint).
internal object MonitorNotifications {
    const val CHANNEL_ID = "monitor"
    private const val LOST_ID = 3
    private const val HOST_ID_BASE = 1000

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Host monitoring", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Host reachability changes while the VPN is connected" }
            )
        }
    }

    fun onStatusChange(context: Context, host: MonitorHost, runtime: HostRuntime) {
        ensureChannel(context)
        val title = monitorHostLabel(host)
        val text = when (runtime.status) {
            HostStatus.UP -> buildString {
                append("UP")
                runtime.lastRttMs?.let { append(" — ").append(it).append(" ms") }
                if (runtime.lossPct > 0) append(" — loss ").append(runtime.lossPct).append('%')
            }
            HostStatus.DOWN -> "DOWN" + runtime.lastError.takeIf { it.isNotEmpty() }?.let { " — $it" }.orEmpty()
            HostStatus.ICMP_BLOCKED -> "ICMP blocked — " +
                runtime.lastError.ifEmpty { "ICMP echo is not permitted on this network" }
            HostStatus.NO_VPN -> "Tunnel down — not probed"
            HostStatus.ERROR -> "Check failed — " + runtime.lastError.ifEmpty { "configuration error" }
            HostStatus.CHECKING -> "Checking…"
            HostStatus.UNKNOWN -> "Not checked yet"
        }
        notify(context, HOST_ID_BASE + (host.id.hashCode() and 0xFF), title, text, ongoing = false)
    }

    fun onVpnLost(context: Context) {
        ensureChannel(context)
        notify(
            context, LOST_ID,
            "Host monitoring paused",
            "The VPN tunnel is down — no host probe is sent until it is back.",
            ongoing = false,
        )
    }

    private fun notify(context: Context, id: Int, title: String, text: String, ongoing: Boolean) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, build(context, title, text, ongoing))
        }.onFailure { t ->
            // SecurityException without POST_NOTIFICATIONS (API 33+); a notification
            // is never allowed to break a status transition.
            if (t !is SecurityException) {
                LogRing.w("monitor", "notification failed: ${t.javaClass.simpleName}")
            }
        }
    }

    private fun build(context: Context, title: String, text: String, ongoing: Boolean): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val content = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            flags,
        )
        return Notification.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(false)
            .setAutoCancel(!ongoing)
            .setContentIntent(content)
            .build()
    }
}
