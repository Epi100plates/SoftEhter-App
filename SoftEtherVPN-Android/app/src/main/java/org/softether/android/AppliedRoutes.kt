package org.softether.android

// Snapshot of what the running VPN interface was really configured with.
// VpnEngine fills it right after Builder.establish(); the routing and
// diagnostics screens read it and must never claim a route is applied unless the
// interface was actually configured with it.
object AppliedRoutes {
    data class Snapshot(
        val profileId: String,
        val addresses: List<String>,
        val dns: List<String>,
        val routedV4: List<String>,
        val routedV6: List<String>,
        val manualV4: List<String>,
        val manualV6: List<String>,
        val ignoredV4: List<String>,
        val ignoredV6: List<String>,
        val autoV4: Boolean,
        val autoV6: Boolean,
        val atElapsedMs: Long,
        val reused: Boolean,
    )

    @Volatile
    var current: Snapshot? = null

    fun clear() {
        current = null
    }

    // "10.0.0.0/8" style formatting for a raw route added to the Builder.
    fun fmt(host: String, plen: Int): String = "$host/$plen"
}
