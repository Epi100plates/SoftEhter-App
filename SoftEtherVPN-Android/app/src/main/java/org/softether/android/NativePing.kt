package org.softether.android

// Unprivileged ICMP echo probe (Linux ping socket) from se_ping.c.
// The socket is deliberately NOT protected with VpnService.protect(): the probe
// must follow the device routing table, so a host behind the VPN is reachable
// only through the tunnel — which is what makes the monitoring result meaningful.
object NativePing {
    const val TIMEOUT = -1
    const val BAD_ADDRESS = -2
    const val NO_PERMISSION = -3
    const val SEND_FAILED = -4
    const val RECV_FAILED = -5

    @Volatile
    private var loaded = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (!loaded) {
                try {
                    System.loadLibrary("softether")
                    loaded = true
                } catch (e: Throwable) {
                    LogRing.e("ping", "native ping library unavailable: ${e.javaClass.simpleName}")
                    loaded = false
                }
            }
        }
        return loaded
    }

    // Round-trip time in ms, or one of the negative codes above.
    fun ping4(addr: String, timeoutMs: Int): Int =
        if (ensureLoaded()) runCatching { pingV4(addr, timeoutMs) }.getOrDefault(SEND_FAILED)
        else NO_PERMISSION

    fun ping6(addr: String, timeoutMs: Int): Int =
        if (ensureLoaded()) runCatching { pingV6(addr, timeoutMs) }.getOrDefault(SEND_FAILED)
        else NO_PERMISSION

    fun lastError(): String = if (ensureLoaded()) runCatching { nativeLastError() }.getOrDefault("") else ""

    fun supported(): Boolean = ensureLoaded() && runCatching { nativeSupported() }.getOrDefault(false)

    fun describe(code: Int): String = when (code) {
        TIMEOUT -> "timeout"
        BAD_ADDRESS -> "invalid address"
        NO_PERMISSION -> "ICMP not permitted"
        SEND_FAILED -> "send failed"
        RECV_FAILED -> "receive failed"
        else -> "$code ms"
    }

    private external fun pingV4(addr: String, timeoutMs: Int): Int
    private external fun pingV6(addr: String, timeoutMs: Int): Int
    private external fun nativeLastError(): String
    private external fun nativeSupported(): Boolean
}
