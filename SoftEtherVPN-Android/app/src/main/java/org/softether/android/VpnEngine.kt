package org.softether.android

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.InetAddresses
import android.net.VpnService
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import java.io.File

class VpnEngine : VpnService() {

    companion object {
        const val ACTION_CONNECT = "org.softether.android.action.CONNECT"
        const val ACTION_STOP = "org.softether.android.action.STOP"
        const val ACTION_STATE_CHANGED = "org.softether.android.action.STATE_CHANGED"
        const val EXTRA_CFG = "cfg"
        const val EXTRA_PROFILE = "profile"
        private const val RECONNECT_BASE_MS = 5000L
        private const val RECONNECT_MAX_MS = 30000L
        private const val CONNECT_TIMEOUT_MS = 90000L
        // A session that dies sooner than this is a flap: the dial worked but the tunnel
        // did not survive, so the reconnect backoff must keep escalating instead of
        // restarting from the base and redial-storming the server.
        private const val FLAP_SESSION_MS = 10000L
        // Consecutive quick drops of a session that reused the interface before the
        // interface itself is blamed and rebuilt (see reusedQuickDrops).
        private const val QUICK_DROP_LIMIT = 2
        private const val ACTION_REVOKE = "android.net.VpnService.ACTION_REVOKE"
    }

    private var lastNotified = ""

    @Volatile
    private var stopRequested = false

    @Volatile
    private var generation = 0

    @Volatile
    private var pendingCfg = ""

    @Volatile
    private var worker: Thread? = null

    // Retry policy parameters taken from the profile CFG (native semantics):
    // NumRetry extra attempts after the first failure, RetryInterval ms between.
    private var cfgRetries = 3
    private var cfgRetryIntervalMs = 10000L
    private var lastParsedCfg = ""

    // Protocol enable flags (profile AndroidOptions.UseIPv4/UseIPv6). The VPN
    // interface is only established when every enabled protocol is configured.
    private var cfgUseIpv4 = true
    private var cfgUseIpv6 = false
    private var cfgRoutesAuto4 = true
    private var cfgRoutesAuto6 = true
    private var cfgManualRoutes4 = ""
    private var cfgIgnoreRoutes4 = ""
    private var cfgManualRoutes6 = ""
    private var cfgIgnoreRoutes6 = ""
    // Manually configured DNS (profile AndroidOptions Dns1/Dns2/StaticDns6).
    // When set they replace the hub's DNS on the interface (the profile knows the
    // remote network's resolvers; the hub's answer is only a default).
    private var cfgDns1 = ""
    private var cfgDns2 = ""
    private var cfgDns6 = ""
    // Server host of the profile being dialled (used to keep the transport path out
    // of the tunnel routes).
    private var cfgHost = ""
    // Per-app routing (profile AndroidOptions.AppMode/AppList)
    private var cfgAppMode = "off"
    private var cfgAppPkgs = setOf<String>()

    // The VPN interface outlives a session. The VpnService object itself always
    // survives; keeping the tun descriptor across a re-dial is what stops a reconnect
    // from being an Android network change: other apps keep their sockets, the DNS
    // resolver stays bound, the address does not move. The worker thread owns the
    // descriptor and closes it when it exits, never in the per-session teardown.
    private var keptTun: ParcelFileDescriptor? = null
    private var keptFingerprint = ""

    // Consecutive sessions that reused the interface and died inside the flap window.
    // The framework can take our interface away with the underlying network, and a
    // black-holing interface then redials forever, so stop reusing it after this many
    // quick drops and let the next dial build a fresh one.
    private var reusedQuickDrops = 0

    // Last complete hub configuration (its DHCPv4 answer / RA-derived IPv6). The hub
    // keys the lease on the inner MAC, which the profile owns now, so when a new
    // session's DHCP or RA answer fails to arrive, the previous grant is still the
    // hub's own answer for this profile and can be reused instead of failing.
    private var lastInfo4: Array<String>? = null
    private var lastV6: Array<String>? = null

    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i("SETH", "service: ${intent?.action ?: "restart"}")
        when (intent?.action) {
            ACTION_CONNECT -> {
                startForegroundNotification()
                pendingCfg = intent.getStringExtra(EXTRA_CFG) ?: loadSavedCfg()
                SeNative.activeProfileId = intent.getStringExtra(EXTRA_PROFILE)
                    ?.takeIf { it.isNotEmpty() } ?: ProfileStore.currentId(this)
                val w = worker
                if (w != null && w.isAlive) {
                    generation++
                    SeNative.lastError = ""
                    SeNative.disconnectOnce(SeNative.handle)
                } else {
                    stopRequested = false
                    SeNative.lastError = ""
                    worker = Thread { workerMain() }.also { it.start() }
                }
                notifyStatus("Connecting…")
            }
            ACTION_STOP -> {
                stopRequested = true
                generation++
                SeNative.activeProfileId = ""
                // A user-initiated stop is not an error: the last failure belonged to
                // the session the user just ended and must not linger on screen.
                SeNative.lastError = ""
                SeNative.connectedAtMs = 0L
                TrafficMeter.endSession()
                // A complete stop ends the connection, so the hub's answers of this
                // session are forgotten: the next dial re-acquires them (the hub's
                // configuration can have changed in between).
                SeNative.nativeResetAddressCache()
                SeNative.disconnectOnce(SeNative.handle)
                AppliedRoutes.clear()
                sendStateUpdate()
                val w = worker
                if (SeNative.handle == 0L && (w == null || !w.isAlive)) {
                    stopSelf()
                }
            }
            ACTION_REVOKE -> {
                stopRequested = true
                generation++
                SeNative.activeProfileId = ""
                SeNative.nativeResetAddressCache()
                SeNative.lastError = "VPN permission was revoked."
                SeNative.disconnectOnce(SeNative.handle)
                sendStateUpdate()
                stopSelf()
            }
            null -> {
                val w = worker
                if (SeNative.handle == 0L && (w == null || !w.isAlive)) {
                    startForegroundNotification()
                    pendingCfg = loadSavedCfg()
                    SeNative.activeProfileId = ProfileStore.currentId(this)
                    if (pendingCfg.isNotEmpty()) {
                        stopRequested = false
                        worker = Thread { workerMain() }.also { it.start() }
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        Log.i("SETH", "service: onRevoke")
        stopRequested = true
        generation++
        SeNative.activeProfileId = ""
        SeNative.nativeResetAddressCache()
        SeNative.lastError = "VPN permission was revoked."
        SeNative.disconnectOnce(SeNative.handle)
        sendStateUpdate()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopRequested = true
        SeNative.activeProfileId = ""
        SeNative.connectedAtMs = 0L
        TrafficMeter.endSession()
        SeNative.nativeResetAddressCache()
        SeNative.disconnectOnce(SeNative.handle)
        // The service is going away, so the interface goes with it (idempotent: the
        // worker's own exit path may already have closed it).
        closeKeptTun("service destroyed")
        AppliedRoutes.clear()
        sendStateUpdate()
        super.onDestroy()
    }

    private fun loadSavedCfg(): String = ProfileStore.loadCurrent(this)

    // "10.0.0.0/8" — the text form used by the applied-route snapshot and the UI.
    private fun netLabel(n: Net46): String =
        "${bigToIp(n.addr, n.bits) ?: "?"}/${n.plen}"

    private fun netLabel(addr: String, plen: Int): String = "$addr/$plen"

    private fun hasNetwork(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun startForegroundNotification() {
        VpnNotifier.ensureChannel(this)
        lastNotified = ""
        startForeground(VpnNotifier.NOTIFICATION_ID, VpnNotifier.build(this, "Connecting…"))
    }

    // Single funnel for the notification text: phase changes come through here,
    // no addresses; each accepted change also pushes the widget/QS-tile refresh.
    private fun notifyStatus(text: String) {
        if (text == lastNotified) return
        lastNotified = text
        LogRing.i("vpn", text)
        VpnNotifier.notifyText(this, text)
        sendStateUpdate()
    }

    private fun sendStateUpdate() = VpnNotifier.broadcastState(this)

    private fun sleepWithWake(ms: Long, myGen: Int): Boolean {
        var remaining = ms
        while (remaining > 0) {
            if (stopRequested || generation != myGen) return false
            try {
                Thread.sleep(minOf(200L, remaining))
            } catch (e: InterruptedException) {
                return false
            }
            remaining -= 200
        }
        return true
    }

    private fun parseRetryParams(cfg: String) {
        if (cfg == lastParsedCfg) return
        lastParsedCfg = cfg
        var tries = 3
        var interval = 10000L
        var v4a: Boolean? = null
        var v6a: Boolean? = null
        var routes: String? = null
        var r4: String? = null
        var r6: String? = null
        var man4: String? = null
        var ign4: String? = null
        var man6: String? = null
        var ign6: String? = null
        var appM: String? = null
        var appL: String? = null
        var d1: String? = null
        var d2: String? = null
        var d6: String? = null
        var hostSpec: String? = null
        try {
            val t = SeNative.nativeCfgParse(cfg)
            if (t != null) {
                for (i in t.indices step 3) {
                    when (t[i]) {
                        "AccountDatabase/Account0/ClientOption/NumRetry" ->
                            tries = t[i + 2].toIntOrNull() ?: tries
                        "AccountDatabase/Account0/ClientOption/RetryInterval" ->
                            interval = t[i + 2].toLongOrNull() ?: interval
                        "AccountDatabase/Account0/AndroidOptions/UseIPv4" ->
                            v4a = t[i + 2].toBooleanStrictOrNull()
                        "AccountDatabase/Account0/AndroidOptions/UseIPv6" ->
                            v6a = t[i + 2].toBooleanStrictOrNull()
                        "AccountDatabase/Account0/AndroidOptions/RoutesMode" ->
                            routes = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/RoutesMode4" ->
                            r4 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/RoutesMode6" ->
                            r6 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/ManualRoutes4" ->
                            man4 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/IgnoreRoutes4" ->
                            ign4 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/ManualRoutes6" ->
                            man6 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/IgnoreRoutes6" ->
                            ign6 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/AppMode" ->
                            appM = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/AppList" ->
                            appL = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/Dns1" ->
                            d1 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/Dns2" ->
                            d2 = t[i + 2]
                        "AccountDatabase/Account0/AndroidOptions/StaticDns6" ->
                            d6 = t[i + 2]
                        "AccountDatabase/Account0/ClientOption/Hostname" ->
                            hostSpec = t[i + 2]
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("SETH", "retry cfg parse: ${e.javaClass.simpleName}")
        }
        fun legacy(key: String): String? =
            Regex("^$key=(.*)$", RegexOption.MULTILINE)
                .find(cfg)?.groupValues?.get(1)?.trim()
        val routesLegacy = routes ?: legacy("routes")
        cfgRetries = tries.coerceIn(0, 100)
        cfgRetryIntervalMs = interval.coerceIn(1000L, 600000L)
        cfgUseIpv4 = v4a ?: true
        cfgUseIpv6 = v6a ?: false
        cfgRoutesAuto4 = (r4 ?: legacy("routes4") ?: routesLegacy ?: "auto") != "manual"
        cfgRoutesAuto6 = (r6 ?: legacy("routes6") ?: routesLegacy ?: "auto") != "manual"
        cfgManualRoutes4 = man4 ?: legacy("routes4_manual") ?: ""
        cfgIgnoreRoutes4 = ign4 ?: legacy("routes4_ignore") ?: ""
        cfgManualRoutes6 = man6 ?: legacy("routes6_manual") ?: ""
        cfgIgnoreRoutes6 = ign6 ?: legacy("routes6_ignore") ?: ""
        cfgAppMode = appM?.takeIf { it == "allow" || it == "block" } ?: "off"
        cfgAppPkgs = (appL ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        cfgDns1 = (d1 ?: legacy("dns1") ?: "").trim()
        cfgDns2 = (d2 ?: legacy("dns2") ?: "").trim()
        cfgDns6 = (d6 ?: legacy("dns6") ?: "").trim()
        cfgHost = (hostSpec ?: legacy("host") ?: "").trim()
    }

    // Host prefixes of the server the tunnel is dialled to: their traffic must stay
    // on the underlying network, otherwise the transport socket is routed into its
    // own tunnel and the session dies. Returned as /32 and /128 prefixes so they can
    // be subtracted from the default route exactly like user-ignored prefixes.
    private fun resolveServerPrefixes(hostSpec: String): Pair<List<Net46>, List<Net46>> {
        val host = hostSpec.substringBefore('/').trim()
        val v4 = ArrayList<Net46>()
        val v6 = ArrayList<Net46>()
        if (host.isEmpty()) return v4 to v6
        try {
            for (a in java.net.InetAddress.getAllByName(host)) {
                val ip = (a.hostAddress ?: continue).substringBefore('%')
                val isV6 = a is java.net.Inet6Address
                val n = parseNetList(ip, isV6).firstOrNull() ?: continue
                if (isV6) v6.add(n) else v4.add(n)
            }
        } catch (e: Exception) {
            // A name that does not resolve here is not fatal: the dial itself reports
            // the real resolver error, and the route split stays unchanged.
            LogRing.w("engine", "server address '$host' did not resolve: ${e.javaClass.simpleName}")
        }
        return v4 to v6
    }

    private fun workerMain() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            val wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "SETH:vpn")
            wl.setReferenceCounted(false)
            wl.acquire()
            wakeLock = wl
            workerLoop()
        } catch (e: Exception) {
            SeNative.lastError = "Unexpected error: ${e.javaClass.simpleName}"
            Log.e("SETH", "worker: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
        } finally {
            try {
                wakeLock?.release()
            } catch (e: Exception) {
                // ignore
            }
            wakeLock = null
            // Single exit point of the worker thread: drop the session (only an
            // unexpected exception can leave one attached) and then the interface, so
            // the descriptor is never closed under a live native reader.
            val h = SeNative.handle
            if (h != 0L) SeNative.nativeDisconnect(h)
            SeNative.handle = 0L
            SeNative.connectedAtMs = 0L
            TrafficMeter.endSession()
            closeKeptTun("worker exit")
            SeNative.negotiating = ""
            SeNative.negotiatedIp = ""
            SeNative.retryDeadlineMs = 0L
            SeNative.activeProfileId = ""
            AppliedRoutes.clear()
            runCatching { MonitorEngine.onVpnLost(this) }
            sendStateUpdate()
        }
    }

    private fun fail(h: Long, msg: String): Outcome {
        SeNative.negotiating = ""
        if (h != 0L && SeNative.handle == h) {
            SeNative.handle = 0L
        }
        return Outcome.Failed(msg)
    }

    // Central retry funnel: every failure/down event goes through here so the
    // UI shows one consistent message + live countdown to the next attempt.
    private fun retryWait(msg: String, delayMs: Long, myGen: Int): Boolean {
        SeNative.lastError = msg
        SeNative.retryDeadlineMs = SystemClock.elapsedRealtime() + delayMs
        notifyStatus(msg)
        return sleepWithWake(delayMs, myGen)
    }

    private fun workerLoop() {
        var attempt = 0
        var reconnectDelay = RECONNECT_BASE_MS
        var lastGen = -1
        var fatal: String? = null
        while (!stopRequested) {
            val myGen = generation
            val cfg = pendingCfg
            if (cfg.isBlank()) break
            if (myGen != lastGen) {
                attempt = 0
                reconnectDelay = RECONNECT_BASE_MS
                lastGen = myGen
            }
            SeNative.retryDeadlineMs = 0L
            when (val r = establishSession(cfg, myGen)) {
                // A generation bump without an explicit stop is the "connect
                // while a worker is already running" restart (profile switch
                // from the app, tile or widget): re-enter with the new config
                // instead of ending the thread.
                is Outcome.Stopped -> if (stopRequested) break else continue
                is Outcome.Down -> {
                    if (stopRequested || generation != myGen) continue
                    // A dropped session is exactly what the reconnect policy governs:
                    // with it off the service stops and says so instead of dialling again.
                    if (!StartupStore.autoReconnect(this)) {
                        fatal = r.message + " (auto-reconnect is off)"
                        break
                    }
                    // Reaching "Connected" restarts the dial-failure budget, and a session
                    // that stayed up longer than the flap window restarts the reconnect
                    // backoff too; only a fast flap (live, dead within seconds, repeat)
                    // keeps the delay escalated towards the cap.
                    attempt = 0
                    if (r.livedMs >= FLAP_SESSION_MS) reconnectDelay = RECONNECT_BASE_MS
                    if (!retryWait(r.message, reconnectDelay, myGen)) continue
                    reconnectDelay = minOf(reconnectDelay * 2, RECONNECT_MAX_MS)
                }
                is Outcome.Failed -> {
                    if (!hasNetwork()) {
                        if (!StartupStore.autoReconnect(this)) {
                            fatal = r.message + " (no network, auto-reconnect is off)"
                            break
                        }
                        reconnectDelay = minOf(reconnectDelay * 2, RECONNECT_MAX_MS)
                        if (!retryWait(r.message + " (waiting for network)", reconnectDelay, myGen)) continue
                    } else {
                        attempt++
                        if (attempt > cfgRetries) {
                            fatal = r.message
                            break
                        }
                        if (!retryWait(
                                r.message + " (retry $attempt/$cfgRetries)",
                                cfgRetryIntervalMs, myGen
                            )
                        ) continue
                    }
                }
            }
        }
        fatal?.let {
            SeNative.lastError = it
            notifyStatus(it)
            val h = SeNative.handle
            if (h != 0L) SeNative.nativeDisconnect(h)
            SeNative.handle = 0L
        }
        stopSelf()
    }

    // Release the kept interface; idempotent, so the worker exit, the service teardown
    // and a failed rebuild can all call it without racing each other.
    private fun closeKeptTun(reason: String) {
        val t = keptTun
        keptTun = null
        keptFingerprint = ""
        if (t == null) return
        try {
            t.close()
        } catch (e: Exception) {
            // ignore
        }
        Log.i("SETH", "interface: closed ($reason)")
    }

    // Fingerprint of everything the Builder is fed; the MTU and the session name are
    // constants here so only the changing values need listing. Equal inputs produce an
    // equal interface, so an unchanged fingerprint means the existing tun can stay
    // exactly as it is. The two config arrays are joined in full, which also covers the
    // routes: the hub's classless static routes (DHCP option 121) arrive as info[5] and
    // the manual/bypass prefixes are separate inputs. The app filter is inside because
    // changing it has to force a rebuild, and it is order-normalised because a Set's
    // iteration order is not defined.
    private fun ifaceFingerprint(info: Array<String>?, v6: Array<String>?): String =
        listOf(
            "mtu1500",
            cfgUseIpv4, cfgUseIpv6,
            info?.joinToString("|") ?: "",
            v6?.joinToString("|") ?: "",
            cfgRoutesAuto4, cfgRoutesAuto6,
            cfgIgnoreRoutes4, cfgManualRoutes4,
            cfgIgnoreRoutes6, cfgManualRoutes6,
            cfgAppMode,
            cfgAppPkgs.toSortedSet().joinToString(","),
        ).joinToString(";")

    private fun establishSession(cfg: String, myGen: Int): Outcome {
        // The framework can take the interface away together with the underlying
        // network, and an interface that routes nowhere black-holes every packet: when
        // there is no network at all right now, do not trust the kept one.
        if (!hasNetwork()) closeKeptTun("no network")

        val (hamcorePath, tmpDir) = prepareAssets()
        SeNative.nativeSetPaths(hamcorePath, tmpDir)
        SeNative.initOnce()
        parseRetryParams(cfg)

        SeNative.negotiating = "Creating session..."
        notifyStatus("Creating session...")

        // Whether this dial is going to be handed the interface of the previous
        // session is decided below, from what the hub answers - but the answer is
        // already known when the previous session's answer still applies: the hub's
        // IPv4 lease and IPv6 answer belong to the profile's inner MAC, and the
        // interface inputs are unchanged. So evaluate that condition here from the
        // cached inputs, and let the dial configure its inner NIC from those answers
        // instead of running the hub's DHCP exchange and waiting for its Router
        // Advertisement again (the "Applying IPv4 configuration..." phase of a
        // reconnect is exactly that exchange). One decision, evaluated once: if the
        // seeds are used, the dial hands back these same values and the check below
        // reuses the interface.
        val cachedFp = ifaceFingerprint(lastInfo4, if (cfgUseIpv6) lastV6 else null)
        val reuseIface = keptTun != null && cfgUseIpv4 && lastInfo4 != null &&
            reusedQuickDrops < QUICK_DROP_LIMIT && cachedFp == keptFingerprint

        val h = SeNative.nativeConnect(cfg, reuseIface)
        if (h == 0L) {
            return fail(0L, "Connection failed (check address, port and hub).")
        }

        SeNative.handle = h
        SeNative.negotiatedIp = "" // a dialing session has no assigned address yet
        SeNative.negotiating = ""
        var pollDeadline = SystemClock.elapsedRealtime() + CONNECT_TIMEOUT_MS
        var lastPhase = ""
        while (true) {
            if (stopRequested || generation != myGen) {
                SeNative.nativeDisconnect(h)
                return Outcome.Stopped
            }
            when (SeNative.nativeGetStatus(h)) {
                SeNative.STATUS_CONFIG_OK -> {
                    break
                }
                SeNative.STATUS_CONFIG_ERROR, SeNative.STATUS_DISCONNECTED -> {
                    val t = SeNative.nativeGetStatusText(h)
                    SeNative.nativeDisconnect(h)
                    return fail(h, if (t.isEmpty()) "Could not establish the session." else t)
                }
            }
            // Session thread is still retrying: its status text (phase, retry
            // count, error) is progress. Only time out if it stops progressing.
            val phase = SeNative.nativeGetStatusText(h)
            if (phase != lastPhase) {
                lastPhase = phase
                pollDeadline = SystemClock.elapsedRealtime() + CONNECT_TIMEOUT_MS
                notifyStatus(phase)
            }
            if (SystemClock.elapsedRealtime() > pollDeadline) {
                SeNative.nativeDisconnect(h)
                return fail(h, "Connection timed out.")
            }
            Thread.sleep(200)
        }

        if (!cfgUseIpv4 && !cfgUseIpv6) {
            SeNative.nativeDisconnect(h)
            return fail(h, "Both IPv4 and IPv6 are disabled in the profile.")
        }

        val freshInfo = SeNative.nativeGetIPv4Info(h)
        val freshV6 = if (cfgUseIpv6) SeNative.nativeGetIPv6Config(h) else null

        // Cache only complete answers from the hub itself.
        if (freshInfo != null && freshInfo[0].isNotEmpty()) lastInfo4 = freshInfo
        if (freshV6 != null && freshV6[0].isNotEmpty()) lastV6 = freshV6

        var info = freshInfo
        if (cfgUseIpv4 && (info == null || info[0].isEmpty())) {
            // The hub's DHCP answer did not arrive in this session. The lease belongs
            // to the profile's inner MAC, so the address the hub handed out before is
            // still its answer for this profile: reuse it instead of failing the dial.
            val c = lastInfo4
            if (c != null) {
                Log.i("SETH", "interface: no DHCP answer this session, reusing ${c[0]}")
                info = c
            } else {
                SeNative.nativeDisconnect(h)
                return fail(h, "No IPv4 configuration received.")
            }
        }

        var v6 = freshV6
        if (cfgUseIpv6 && v6 == null) {
            // Same for the RA-derived address (it is built from the MAC, so with the
            // profile's stable MAC it is the same address the last RA produced).
            val c = lastV6
            if (c != null) {
                Log.i("SETH", "interface: no RA answer this session, reusing ${c[0]}")
                v6 = c
            } else {
                SeNative.nativeDisconnect(h)
                return fail(h, "No IPv6 configuration received.")
            }
        } else if (cfgUseIpv6 && v6 != null && v6[0].isEmpty()) {
            // The hub answered for IPv6 - there is a prefix and a router - but its Router
            // Advertisement authorised no address: RFC 4861 section 4.6.2 lets a prefix
            // route without granting autonomous address configuration, and this client has
            // no DHCPv6 client to ask for one. Not a failure, and not a case for the
            // cached address either (that would contradict the hub's current answer): the
            // interface keeps its link-local, and the kernel installs the prefix and
            // default routes itself from the Router Advertisement it receives (device:
            // "proto kernel" prefix route and "proto ra" default route in table tun0).
            Log.i("SETH", "interface: the hub's Router Advertisement authorised no " +
                "autonomous IPv6 prefix, IPv6 stays link-local")
        }

        SeNative.negotiating = "Setting up VPN interface..."
        notifyStatus("Setting up VPN interface...")
        val appMode = cfgAppMode
        val appList = cfgAppPkgs
        val ignore4 = parseNetList(cfgIgnoreRoutes4, false)
        val manual4 = parseNetList(cfgManualRoutes4, false)
        val ignore6 = parseNetList(cfgIgnoreRoutes6, true)
        val manual6 = parseNetList(cfgManualRoutes6, true)
        // The app itself stays inside the interface: host monitoring, DNS probes and
        // the diagnostics socket checks are app sockets and must follow the VPN
        // routes. The VPN transport must not — so the server's own addresses are
        // subtracted from the routes instead of excluding the whole app.
        val (server4, server6) = resolveServerPrefixes(cfgHost)
        val bypass4 = ignore4 + server4
        val bypass6 = ignore6 + server6
        val routedV4 = ArrayList<String>()
        val routedV6 = ArrayList<String>()
        val appliedDns = ArrayList<String>()
        val routeAdded = HashSet<String>()

        // Reconnect decision: keep the interface the previous session used unless the
        // hub configuration, the routes or the app filter actually changed. A new
        // establish() is what Android treats as a network change, so skipping it is the
        // whole point; the descriptor goes straight to the new session below.
        val fp = ifaceFingerprint(info, v6)
        val reused = keptTun != null && fp == keptFingerprint &&
            reusedQuickDrops < QUICK_DROP_LIMIT
        val oldTun = keptTun
        val tun: ParcelFileDescriptor? = if (reused) keptTun else try {
            Builder().apply {
                setSession("SoftEtherVPN Android")
                setBlocking(true)
                setMtu(1500)
                fun applyApp(pkg: String) {
                    try {
                        if (appMode == "allow") addAllowedApplication(pkg)
                        else addDisallowedApplication(pkg)
                    } catch (e: Exception) {
                        Log.w("SETH", "app filter skip $pkg: ${e.javaClass.simpleName}")
                    }
                }
                when (appMode) {
                    // Allowed-application mode: the VPN app must itself stay inside the
                    // interface, otherwise its own probes bypass the tunnel.
                    "allow" -> {
                        try {
                            addAllowedApplication(packageName)
                        } catch (e: Exception) {
                            Log.w("SETH", "app filter self: ${e.javaClass.simpleName}")
                        }
                        (appList - packageName).forEach { applyApp(it) }
                    }
                    "block" -> appList.forEach { applyApp(it) }
                    else -> {}
                }
                // Route install helper: the public VpnService API has no
                // gateway variant (addRoute is dest/prefix only; verified via
                // javap on the platform jar) — gateways in DHCP option 121
                // are therefore informational, the routes land in the tunnel.
                fun addRouteAddr(dest: String, plen: Int): Boolean {
                    return try {
                        addRoute(InetAddresses.parseNumericAddress(dest), plen)
                        true
                    } catch (e: Exception) {
                        Log.w("SETH", "route skip $dest/$plen: ${e.javaClass.simpleName}")
                        false
                    }
                }
                fun addNetRoute(n: Net46) {
                    val host = bigToIp(n.addr, n.bits) ?: return
                    val key = host + "/" + n.plen
                    if (!routeAdded.add(key)) return
                    if (routeAdded.size > 96) {
                        routeAdded.remove(key)
                        Log.w("SETH", "route cap reached, skip $key")
                        return
                    }
                    if (addRouteAddr(host, n.plen)) {
                        if (n.bits == 32) routedV4.add(key) else routedV6.add(key)
                    }
                }
                // default route (auto modes) split around bypass prefixes;
                // manual default prefixes get the same treatment
                fun addDefaultSplit(n: Net46, ignores: List<Net46>) {
                    netSubtract(n, ignores, 96).forEach { addNetRoute(it) }
                }
                fun addManualRoutes(manual: List<Net46>, ignores: List<Net46>) {
                    for (n in manual) {
                        if (n.plen == 0) addDefaultSplit(n, ignores)
                        else if (!ignores.any { netContains(it, n) }) addNetRoute(n)
                    }
                }
                if (cfgUseIpv4 && info != null && info[0].isNotEmpty()) {
                    addAddress(info[0], prefixFromMask(info[1]))
                    if (cfgRoutesAuto4) {
                        addDefaultSplit(netV4Default, bypass4)
                        // DHCP classless static routes (option 121),
                        // serialized by the native side as "dest/plen@gw;..."
                        info.getOrNull(5)?.split(';')?.forEach { entry ->
                            val n = parseNetList(entry.substringBefore('@'), false)
                                .firstOrNull()
                            if (n != null && !bypass4.any { ig -> netContains(ig, n) }) {
                                addNetRoute(n)
                            }
                        }
                    }
                    addManualRoutes(manual4, bypass4)
                    // A manually configured resolver wins over the hub's answer: the
                    // profile is what knows the remote network's DNS.
                    val dns4 = listOf(cfgDns1, cfgDns2).filter { it.isNotEmpty() }
                        .ifEmpty { listOf(info[3], info[4]).filter { it.isNotEmpty() } }
                    dns4.forEach { d ->
                        try {
                            addDnsServer(d)
                            appliedDns.add(d)
                        } catch (e: Exception) {
                            Log.w("SETH", "dns skip $d: ${e.javaClass.simpleName}")
                        }
                    }
                }
                if (v6 != null && v6[0].isNotEmpty()) {
                    val plen6 = v6[1].toIntOrNull() ?: 64
                    addAddress(InetAddresses.parseNumericAddress(v6[0]), plen6)
                    if (cfgRoutesAuto6) {
                        addDefaultSplit(netV6Default, bypass6)
                        // The RA/learned prefix (or the static network) as an
                        // explicit route, so it is installed in every routing
                        // table too (auto-derived routes only appear in the
                        // default table)
                        v6.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let { pfx ->
                            val n = parseNetList("$pfx/$plen6", true).firstOrNull()
                            if (n != null && !bypass6.any { ig -> netContains(ig, n) }) {
                                addNetRoute(n)
                            }
                        }
                    }
                    addManualRoutes(manual6, bypass6)
                    val dns6 = listOf(cfgDns6).filter { it.isNotEmpty() }
                        .ifEmpty { listOf(v6[4]).filter { it.isNotEmpty() } }
                    dns6.forEach { d ->
                        try {
                            addDnsServer(d)
                            appliedDns.add(d)
                        } catch (e: Exception) {
                            Log.w("SETH", "dns6 skip $d: ${e.javaClass.simpleName}")
                        }
                    }
                }
            }.establish()
        } catch (e: Exception) {
            Log.w("SETH", "establish: ${e.javaClass.simpleName}: ${e.message}")
            null
        }

        if (tun == null) {
            // A rebuild was attempted and failed. Android tears our previous tunnel
            // down as soon as it accepts a new one, so the kept interface is gone
            // either way: forget it and let the next dial build a fresh one.
            closeKeptTun("rebuild failed")
            SeNative.nativeDisconnect(h)
            return fail(h, "Could not create the VPN interface.")
        }

        if (!reused && oldTun != null && oldTun !== tun) {
            // establish() has already closed the previous tunnel; this only releases
            // the descriptor (ParcelFileDescriptor.close is idempotent).
            try {
                oldTun.close()
            } catch (e: Exception) {
                // ignore
            }
        }
        if (!reused) {
            keptTun = tun
            keptFingerprint = fp
            reusedQuickDrops = 0
        }
        val addrDesc = info?.getOrNull(0)?.takeIf { it.isNotEmpty() }
            ?: v6?.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: "no address"
        Log.i("SETH", "interface: ${if (reused) "reused" else "rebuilt"} ($addrDesc)")

        var ipDesc = ""
        if (cfgUseIpv4 && info != null && info[0].isNotEmpty()) {
            ipDesc = info[0] + "/" + prefixFromMask(info[1])
        }
        if (v6 != null && v6[0].isNotEmpty()) {
            ipDesc = (if (ipDesc.isNotEmpty()) ipDesc + "   " else "") +
                v6[0] + "/" + (v6[1].toIntOrNull() ?: 64)
        }
        SeNative.negotiatedIp = ipDesc
        SeNative.nativeSetTunFd(h, tun.fd)
        SeNative.handle = h
        SeNative.negotiating = ""
        // Publish what the interface was really configured with, so the routing and
        // diagnostics screens can distinguish "saved in the profile" from "applied to
        // the running tunnel".
        val appliedAddresses = ArrayList<String>()
        if (cfgUseIpv4 && info != null && info[0].isNotEmpty()) {
            appliedAddresses.add(netLabel(info[0], prefixFromMask(info[1])))
        }
        if (v6 != null && v6[0].isNotEmpty()) {
            appliedAddresses.add(netLabel(v6[0], v6[1].toIntOrNull() ?: 64))
        }
        AppliedRoutes.current = AppliedRoutes.Snapshot(
            profileId = SeNative.activeProfileId,
            addresses = appliedAddresses,
            dns = appliedDns.toList(),
            routedV4 = routedV4.toList(),
            routedV6 = routedV6.toList(),
            manualV4 = manual4.map { netLabel(it) },
            manualV6 = manual6.map { netLabel(it) },
            ignoredV4 = ignore4.map { netLabel(it) },
            ignoredV6 = ignore6.map { netLabel(it) },
            autoV4 = cfgRoutesAuto4,
            autoV6 = cfgRoutesAuto6,
            atElapsedMs = SystemClock.elapsedRealtime(),
            reused = reused,
        )
        LogRing.i("engine", "interface ${if (reused) "reused" else "rebuilt"}: " +
            "$ipDesc dns=$appliedDns routes v4=${routedV4.size} v6=${routedV6.size} " +
            "auto4=$cfgRoutesAuto4 auto6=$cfgRoutesAuto6")
        // Host monitoring is bound to the tunnel: it resumes here and pauses when the
        // session leaves this state, so no probe ever runs without a VPN route.
        runCatching { MonitorEngine.onVpnConnected(this) }
            .onFailure { LogRing.w("monitor", "auto-start failed: ${it.javaClass.simpleName}") }
        notifyStatus("Connected")
        Log.i("SETH", "worker: vpn established")
        val connectedAt = SystemClock.elapsedRealtime()
        SeNative.connectedAtMs = connectedAt
        TrafficMeter.beginSession()

        while (SeNative.nativeGetStatus(h) != SeNative.STATUS_DISCONNECTED) {
            if (stopRequested || generation != myGen) break
            Thread.sleep(500)
        }

        val downText = SeNative.nativeGetStatusText(h)
        SeNative.handle = 0L
        SeNative.negotiating = ""
        SeNative.connectedAtMs = 0L
        TrafficMeter.endSession()
        val livedMs = SystemClock.elapsedRealtime() - connectedAt
        // The interface and its descriptor survive this session: the worker closes them
        // when it exits, and a re-dial gets the same tun, addresses, routes and DNS back
        // when the hub configuration is unchanged. The native session is disconnected
        // here and its reader thread stops with it, so the descriptor has exactly one
        // reader at a time; the next session's VLanAndroidSetTunFd() drops whatever the
        // apps queued while the tunnel had no reader.
        SeNative.nativeDisconnect(h)
        // A session that reused the interface and died inside the flap window is the
        // signal that the interface itself went stale under us - the framework took it
        // away with the underlying network, or it is administratively down and the
        // session connected into a black hole. Give up reusing after that many quick
        // drops so the next dial builds a fresh interface. Only an unsolicited drop
        // counts: reconnecting by hand ends a session on purpose and quickly, and says
        // nothing about the interface.
        val stopped = stopRequested || generation != myGen
        if (reused && !stopped) {
            if (livedMs < FLAP_SESSION_MS) {
                reusedQuickDrops++
                if (reusedQuickDrops >= QUICK_DROP_LIMIT) {
                    closeKeptTun("reused interface not holding")
                }
            } else {
                reusedQuickDrops = 0
            }
        }
        return if (stopped) {
            Outcome.Stopped
        } else {
            // livedMs lets the worker tell a live-then-dropped session from a fast flap
            Outcome.Down(
                if (downText.isEmpty()) "link down" else downText,
                livedMs,
            )
        }
    }

    private fun prepareAssets(): Pair<String, String> {
        val hamcore = File(filesDir, "hamcore.se2")
        if (!hamcore.exists() || hamcore.length() == 0L) {
            assets.open("hamcore.se2").use { input ->
                hamcore.outputStream().use { out -> input.copyTo(out) }
            }
            Log.i("SETH", "worker: hamcore extracted ${hamcore.length()} bytes")
        }
        return Pair(hamcore.absolutePath, cacheDir.absolutePath)
    }
}

private sealed class Outcome {
    object Stopped : Outcome()
    data class Failed(val message: String) : Outcome()
    data class Down(val message: String, val livedMs: Long) : Outcome()
}
