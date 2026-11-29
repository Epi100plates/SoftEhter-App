package org.softether.android

import android.net.TrafficStats
import android.os.Process
import java.net.NetworkInterface

// Transfer counters for the running session. The engine tells this object when a
// session begins and ends; the UI only reads the difference, so the numbers are
// real bytes counted by the platform, never a synthetic figure.
//
// Source: the VPN interface when the platform exposes per-interface counters
// (tun0 and friends), otherwise the app's own UID counters. The caption on the
// connection screen names which one is shown.
object TrafficMeter {
    enum class Source { INTERFACE, APP }

    data class Sample(val txBytes: Long, val rxBytes: Long, val source: Source)

    @Volatile
    private var active = false
    private var baseTx = 0L
    private var baseRx = 0L
    private var cachedIface: String? = null
    private var cachedSource = Source.APP

    @Synchronized
    fun beginSession() {
        val now = readAbsolute()
        baseTx = now.first
        baseRx = now.second
        cachedSource = now.third
        active = true
    }

    @Synchronized
    fun endSession() {
        active = false
    }

    @Synchronized
    fun sample(): Sample? {
        if (!active) return null
        val now = readAbsolute()
        cachedSource = now.third
        val tx = (now.first - baseTx).coerceAtLeast(0L)
        val rx = (now.second - baseRx).coerceAtLeast(0L)
        return Sample(tx, rx, cachedSource)
    }

    fun sourceName(): String = when (cachedSource) {
        Source.INTERFACE -> cachedIface ?: "the VPN interface"
        Source.APP -> "app"
    }

    private fun readAbsolute(): Triple<Long, Long, Source> {
        // Per-interface counters became public API in Android 12 (31); older
        // releases fall back to the app's own UID counters.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val iface = cachedIface ?: findVpnInterface()
            if (iface != null) {
                val tx = TrafficStats.getTxBytes(iface)
                val rx = TrafficStats.getRxBytes(iface)
                if (tx != TrafficStats.UNSUPPORTED.toLong() && rx != TrafficStats.UNSUPPORTED.toLong()) {
                    cachedIface = iface
                    return Triple(tx, rx, Source.INTERFACE)
                }
            }
        }
        val uid = Process.myUid()
        val tx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L)
        val rx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
        return Triple(tx, rx, Source.APP)
    }

    // Android names a VpnService interface tun0 unless another tunnel already
    // holds that name; only an interface the platform can report on is adopted.
    private fun findVpnInterface(): String? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return null
        for (name in listOf("tun0", "tun1", "tun2", "tun3")) {
            val present = runCatching { NetworkInterface.getByName(name) != null }.getOrDefault(false)
            if (!present) continue
            val tx = TrafficStats.getTxBytes(name)
            if (tx != TrafficStats.UNSUPPORTED.toLong()) return name
        }
        return null
    }
}

