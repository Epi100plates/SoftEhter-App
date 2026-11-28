package org.softether.android

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

internal const val MONITOR_KIND_UP = "up"
internal const val MONITOR_KIND_DOWN = "down"
internal const val MONITOR_KIND_ICMP_BLOCKED = "icmp_blocked"
internal const val MONITOR_KIND_VPN_LOST = "vpn_lost"
internal const val MONITOR_KIND_VPN_RESUMED = "vpn_resumed"
internal const val MONITOR_KIND_START = "start"
internal const val MONITOR_KIND_STOP = "stop"

internal fun monitorHostLabel(host: MonitorHost): String = host.name.ifEmpty {
    host.address4.ifEmpty { host.dnsName.ifEmpty { host.address6.ifEmpty { host.id } } }
}

// A CIDR block as probe targets: network and broadcast addresses are skipped and
// the sweep never exceeds maxHosts (the user asks for a bounded scan, not for a
// port scan of the internet).
internal fun parseCidrTargets(cidr: String, maxHosts: Int): List<String> {
    val parts = cidr.trim().split('/')
    if (parts.size != 2) return emptyList()
    val octets = parts[0].split('.').mapNotNull { it.toIntOrNull() }
    val bits = parts[1].toIntOrNull() ?: return emptyList()
    if (octets.size != 4 || octets.any { it !in 0..255 } || bits !in 8..30) return emptyList()
    val base = (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
    val mask = (-1 shl (32 - bits))
    val network = base and mask
    val usable = (1 shl (32 - bits)) - 2
    val n = minOf(usable, maxHosts.coerceAtLeast(1))
    return (1..n).map { offset ->
        val a = network + offset
        "${(a ushr 24) and 0xFF}.${(a ushr 16) and 0xFF}.${(a ushr 8) and 0xFF}.${a and 0xFF}"
    }
}

// In-process monitoring scheduler. It runs only while the VPN foreground service
// keeps the process alive (no extra foreground service), gates every probe on the
// tunnel being up, and exposes the live state as StateFlows for the UI.
//
// The scheduling/state machine lives in MonitorCore, which has no Android
// dependencies (clock and side effects are injected), so the unit tests drive it
// with a fake Prober and a fake clock instead of real sockets.
object MonitorEngine {
    private const val TICK_MS = 250L

    // A CIDR sweep has no port in its signature, so TCP/BOTH sweeps probe 443.
    private const val SCAN_TCP_PORT = 443

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _runtimes = MutableStateFlow<Map<String, HostRuntime>>(emptyMap())
    val runtimes: StateFlow<Map<String, HostRuntime>> = _runtimes.asStateFlow()

    private val _events = MutableStateFlow<List<MonitorEvent>>(emptyList())
    val events: StateFlow<List<MonitorEvent>> = _events.asStateFlow()

    private val _lastReason = MutableStateFlow("")
    val lastReason: StateFlow<String> = _lastReason.asStateFlow()

    private var ctx: Context? = null
    private var scope: CoroutineScope? = null
    private var loop: Job? = null
    private var scanJob: Job? = null
    private var prober: Prober = DefaultProber()
    private var seeded = false

    // Scope for one-shot checks and subnet sweeps; independent of the run loop so
    // stopping monitoring still lets an explicit action finish or be cancelled.
    private val aux = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val core = MonitorCore(
        clock = { System.currentTimeMillis() },
        sink = object : MonitorCore.Sink {
            override fun runtimesChanged(map: Map<String, HostRuntime>) = publishRuntimes(map)
            override fun statusChanged(host: MonitorHost, runtime: HostRuntime) = notifyStatus(host, runtime)
            override fun event(event: MonitorEvent) = publishEvent(event)
            override fun log(level: Char, text: String) = logLine(level, text)
        },
    )

    // ---- lifecycle ---------------------------------------------------------

    fun start(context: Context, prober: Prober = DefaultProber()) {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            this.prober = prober
            if (_running.value) {
                logLine('I', "start ignored: already running")
                return
            }
            load(c)
            val hosts = core.hostsNow
            val settings = core.currentSettings
            val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = sc
            _running.value = true
            _lastReason.value = "started"
            core.startEvent(hosts.count { it.enabled })
            logLine('I', "start: ${hosts.size} hosts (${hosts.count { it.enabled }} enabled), " +
                "concurrency ${settings.concurrency}, fail>=${settings.failThreshold}, " +
                "recover>=${settings.recoverThreshold}")
            loop = sc.launch {
                while (isActive) {
                    val up = runCatching { VpnState.connectedNow() }.getOrDefault(false)
                    if (!up) {
                        core.onVpnDown()
                    } else {
                        try {
                            core.tick(prober, vpnUp = true, activeProfile = SeNative.activeProfileId, scope = sc)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (t: Throwable) {
                            LogRing.e("monitor", "scheduler pass failed: ${t.javaClass.simpleName}")
                        }
                    }
                    delay(TICK_MS)
                }
            }
        }
    }

    fun stop(context: Context, reason: String = "stopped") {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            val was = _running.value
            loop?.cancel()
            loop = null
            scope?.cancel()
            scope = null
            _running.value = false
            _lastReason.value = reason
            if (was) {
                core.stopEvent(reason)
                logLine('I', "stop: $reason")
            }
        }
    }

    // Reload hosts and settings from MonitorStore (after the UI edited them).
    fun refresh(context: Context) {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            load(c)
        }
    }

    // ---- VPN hooks (called by VpnEngine from the VPN service thread) --------

    fun onVpnConnected(context: Context) {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            if (!seeded) load(c)
            val settings = core.currentSettings
            if (!_running.value) {
                if (settings.autoStartOnVpn) {
                    logLine('I', "vpn connected: monitoring auto-started")
                    start(c, prober)
                    // start() reports "started"; the screen can tell an automatic
                    // start from a tapped one, which is what the operator needs to
                    // see when checks begin on their own.
                    _lastReason.value = "auto_vpn"
                    return
                }
                _lastReason.value = "vpn_connected"
                logLine('I', "vpn connected: monitoring is stopped (autoStartOnVpn off)")
                return
            }
            if (core.onVpnUp()) logLine('I', "vpn_resumed: probing resumes")
        }
    }

    fun onVpnLost(context: Context) {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            if (!seeded) load(c)
            // The scheduler loop notices the drop on its own tick, so this hook often
            // arrives after the core already paused probing: the stop decision must not
            // depend on who saw the drop first.
            if (core.onVpnDown()) {
                logLine('W', "vpn lost: probing paused, statuses set to NO_VPN")
            } else {
                logLine('I', "vpn lost: probing already paused by the scheduler")
            }
            val settings = core.currentSettings
            if (settings.autoStopOnVpnLoss && _running.value) {
                stop(c, "vpn_lost")
            }
        }
    }

    // ---- explicit user actions --------------------------------------------

    // While running, the host is re-queued for the next scheduler pass. While
    // stopped, one probe is sent right away (still gated on the tunnel being up),
    // so "Check now" is not a dead button before monitoring is started.
    fun checkNow(context: Context, hostId: String) {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            if (!seeded) load(c)
            core.checkNow(hostId)
            if (_running.value) {
                logLine('I', "check now: $hostId (queued)")
                return
            }
            val host = core.hostsNow.firstOrNull { it.id == hostId }
            if (host == null) {
                logLine('W', "check now: unknown host $hostId")
                return
            }
            val up = runCatching { VpnState.connectedNow() }.getOrDefault(false)
            if (!up) {
                logLine('W', "check now ignored: the tunnel is down")
                return
            }
            val p = prober
            // The tunnel is up, so the state machine leaves the NO_VPN state too.
            core.onVpnUp()
            aux.launch { core.oneShot(p, host) }
        }
    }

    // Bounded, cancellable IPv4 sweep of a CIDR block. Returns immediately;
    // onFound runs on a background thread for every address that answered, and
    // cancelScan() aborts the sweep. Nothing is sent while the tunnel is down.
    fun scanSubnet(
        context: Context,
        cidr: String,
        method: ProbeMethod,
        maxHosts: Int = 256,
        onFound: (String) -> Unit,
    ) {
        val c = context.applicationContext
        synchronized(this) {
            ctx = c
            if (!seeded) load(c)
            scanJob?.cancel()
            val targets = parseCidrTargets(cidr, maxHosts)
            if (targets.isEmpty()) {
                logLine('W', "scan \"$cidr\": not a usable IPv4 CIDR (/8../30)")
                return
            }
            if (!runCatching { VpnState.connectedNow() }.getOrDefault(false)) {
                logLine('W', "scan \"$cidr\" ignored: the tunnel is down")
                return
            }
            val settings = core.currentSettings
            val limit = settings.concurrency.coerceAtLeast(1)
            val timeout = settings.defaultTimeoutMs.coerceAtLeast(200)
            val p = prober
            logLine('I', "scan $cidr: ${targets.size} addresses ($method, concurrency $limit)")
            scanJob = aux.launch {
                val gate = Semaphore(limit)
                coroutineScope {
                    for (ip in targets) {
                        launch {
                            gate.withPermit {
                                val probeHost = MonitorHost(
                                    id = "scan-$ip",
                                    profileId = "",
                                    name = ip,
                                    address4 = ip,
                                    method = method,
                                    tcpPort = SCAN_TCP_PORT,
                                    timeoutMs = timeout,
                                    attempts = 1,
                                    enabled = true,
                                )
                                val r = runCatching { p.probe(probeHost, timeout) }.getOrNull()
                                if (r?.ok == true) runCatching { onFound(ip) }
                            }
                        }
                    }
                }
                logLine('I', "scan $cidr: finished")
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
    }

    // ---- store/flow plumbing ----------------------------------------------

    private fun load(c: Context) {
        if (!seeded) {
            core.hydrate(MonitorStore.loadRuntimes(c))
            core.seedEvents(MonitorStore.events(c))
            seeded = true
        }
        core.configure(MonitorStore.hosts(c), MonitorStore.settings(c))
        _runtimes.value = core.runtimesSnapshot()
        _events.value = core.eventsSnapshot()
    }

    private fun publishRuntimes(map: Map<String, HostRuntime>) {
        _runtimes.value = map
        val c = ctx ?: return
        runCatching { MonitorStore.saveRuntimes(c, map) }
    }

    private fun publishEvent(event: MonitorEvent) {
        _events.value = core.eventsSnapshot()
        val c = ctx ?: return
        runCatching { MonitorStore.appendEvent(c, event) }
        if (event.kind == MONITOR_KIND_VPN_LOST && core.currentSettings.notify) {
            runCatching { MonitorNotifications.onVpnLost(c) }
        }
    }

    private fun notifyStatus(host: MonitorHost, runtime: HostRuntime) {
        val c = ctx ?: return
        if (!core.currentSettings.notify || !host.notifyOnChange) return
        runCatching { MonitorNotifications.onStatusChange(c, host, runtime) }
    }

    private fun logLine(level: Char, text: String) {
        LogRing.add(level, "monitor", text)
    }
}

// The scheduler and status state machine. Pure Kotlin: the clock and every side
// effect (flows, persistence, notifications, log) arrive through Sink, which is
// what makes the engine testable without Android or real sockets.
internal class MonitorCore(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val sink: Sink = Sink.NONE,
) {
    internal interface Sink {
        fun runtimesChanged(map: Map<String, HostRuntime>) {}
        fun statusChanged(host: MonitorHost, runtime: HostRuntime) {}
        fun event(event: MonitorEvent) {}
        fun log(level: Char, text: String) {}

        companion object {
            val NONE: Sink = object : Sink {}
        }
    }

    private companion object {
        // RTT statistics are kept over a window, not for all history: a host that
        // was slow an hour ago must not dominate the average now.
        const val RTT_WINDOW = 16
        // Success/fail counters are halved beyond this, keeping the loss ratio.
        const val COUNTER_CAP = 1000
        const val EVENT_CAP = 200
    }

    private var hosts: List<MonitorHost> = emptyList()
    private var settings: MonitorSettings = MonitorSettings()
    private val rt = LinkedHashMap<String, HostRuntime>()
    private val nextDue = HashMap<String, Long>()
    private val rttWindow = HashMap<String, ArrayDeque<Int>>()
    private val inflight = ConcurrentHashMap<String, Job>()
    private val eventLog = ArrayDeque<MonitorEvent>()
    private var vpnDown = false

    val hostsNow: List<MonitorHost> get() = hosts
    val currentSettings: MonitorSettings get() = settings

    fun runtimesSnapshot(): Map<String, HostRuntime> = LinkedHashMap(rt)
    fun eventsSnapshot(): List<MonitorEvent> = eventLog.toList()

    // Runtime snapshot restored from disk: stats and statuses of the previous run
    // survive a process restart, so the UI does not flash "never checked".
    fun hydrate(runtimes: Map<String, HostRuntime>) {
        for ((id, r) in runtimes) if (id !in rt) rt[id] = r
    }

    fun seedEvents(list: List<MonitorEvent>) {
        if (eventLog.isEmpty()) for (e in list) addEvent(e)
    }

    // Hosts/settings changed (UI edit, start, refresh). Runtime history of hosts
    // that still exist is kept; hosts that were removed take their runtime with
    // them; a freshly added host is due immediately.
    fun configure(hosts: List<MonitorHost>, settings: MonitorSettings, now: Long = clock()) {
        this.settings = settings
        this.hosts = hosts
        val ids = hosts.mapTo(HashSet()) { it.id }
        val dropped = rt.keys.removeAll { it !in ids }
        rttWindow.keys.removeAll { it !in ids }
        nextDue.keys.removeAll { it !in ids }
        for (h in hosts) {
            if (h.id !in rt) rt[h.id] = emptyRuntime(h.id, now)
            nextDue.getOrPut(h.id) { now }
        }
        if (dropped) sink.runtimesChanged(runtimesSnapshot())
    }

    fun checkNow(hostId: String, now: Long = clock()) {
        if (hostId !in nextDue) return
        nextDue[hostId] = now
        sink.log('I', "check now queued for $hostId")
    }

    fun startEvent(enabledHosts: Int, now: Long = clock()) {
        emit(
            MonitorEvent(
                now, "", "", MONITOR_KIND_START,
                "Monitoring started ($enabledHosts host${if (enabledHosts == 1) "" else "s"} enabled)",
            )
        )
    }

    fun stopEvent(reason: String, now: Long = clock()) {
        emit(MonitorEvent(now, "", "", MONITOR_KIND_STOP, "Monitoring stopped ($reason)"))
    }

    // Tunnel is gone: no probe may run. Every host becomes NO_VPN but keeps its
    // statistics and last RTT — the history is what the user is watching.
    fun onVpnDown(now: Long = clock()): Boolean {
        val wasDown = vpnDown
        vpnDown = true
        val changed = mutableListOf<Pair<MonitorHost, HostRuntime>>()
        var checked = 0
        for (h in hosts) {
            val r = rt[h.id] ?: continue
            if (r.lastCheckAt > 0L) checked++
            if (r.status == HostStatus.NO_VPN) continue
            val upd = r.copy(
                status = HostStatus.NO_VPN,
                consecutiveFails = 0,
                consecutiveOks = 0,
                lastChangeAt = now,
            )
            rt[h.id] = upd
            changed += h to upd
        }
        if (changed.isNotEmpty()) sink.runtimesChanged(runtimesSnapshot())
        if (wasDown) return false
        sink.log('W', "vpn_lost: probing paused, ${changed.size} host(s) -> NO_VPN")
        emit(
            MonitorEvent(
                now, "", "", MONITOR_KIND_VPN_LOST,
                "VPN lost — monitoring paused" +
                    if (checked > 0) " ($checked checked host${if (checked == 1) "" else "s"} set to NO_VPN)" else "",
            )
        )
        for ((h, r) in changed) sink.statusChanged(h, r)
        return true
    }

    // Tunnel is back: NO_VPN hosts return to CHECKING and are due at once; the
    // statistics they kept are the baseline the next cycles extend.
    fun onVpnUp(now: Long = clock()): Boolean {
        if (!vpnDown) return false
        vpnDown = false
        var n = 0
        for (h in hosts) {
            val r = rt[h.id] ?: continue
            if (r.status != HostStatus.NO_VPN) continue
            rt[h.id] = r.copy(status = HostStatus.CHECKING)
            nextDue[h.id] = now
            n++
        }
        if (n > 0) sink.runtimesChanged(runtimesSnapshot())
        sink.log('I', "vpn_resumed: $n host(s) back to CHECKING")
        emit(
            MonitorEvent(
                now, "", "", MONITOR_KIND_VPN_RESUMED,
                "VPN reconnected — monitoring resumed" +
                    if (n > 0) " ($n host${if (n == 1) "" else "s"} queued)" else "",
            )
        )
        return true
    }

    // One scheduler pass: launch a probe for every host whose interval elapsed,
    // never more than settings.concurrency probes in flight. Returns how many
    // probes were started (0 = nothing due or nothing free).
    suspend fun tick(
        prober: Prober,
        vpnUp: Boolean,
        activeProfile: String,
        scope: CoroutineScope,
        now: Long = clock(),
    ): Int {
        if (!vpnUp) {
            onVpnDown(now)
            return 0
        }
        onVpnUp(now)
        val free = settings.concurrency.coerceAtLeast(1) - inflight.size
        if (free <= 0) return 0
        var launched = 0
        for (h in hosts) {
            if (launched >= free) break
            if (!h.enabled || !applies(h, activeProfile)) continue
            if (inflight.containsKey(h.id)) continue
            if ((nextDue[h.id] ?: now) > now) continue
            nextDue[h.id] = now + effectiveIntervalSec(h) * 1000L
            sink.log('I', "probe ${monitorHostLabel(h)} (${h.method})")
            val job = scope.launch { runCycle(prober, h) }
            inflight[h.id] = job
            job.invokeOnCompletion { if (inflight[h.id] === job) inflight.remove(h.id) }
            launched++
        }
        return launched
    }

    // A single probe outside the schedule (explicit "check now" while stopped).
    suspend fun oneShot(prober: Prober, host: MonitorHost) {
        runCycle(prober, host)
    }

    // Waits until no probe is in flight; used by tests and by callers that need a
    // settled snapshot (never by the scheduler loop itself).
    suspend fun awaitIdle() {
        while (true) {
            val jobs = inflight.values.toList()
            if (jobs.isEmpty()) return
            for (j in jobs) runCatching { j.join() }
        }
    }

    // ---- probing ----------------------------------------------------------

    private suspend fun runCycle(prober: Prober, host: MonitorHost) {
        val timeout = effectiveTimeoutMs(host)
        var last: ProbeResult? = null
        var success: ProbeResult? = null
        var attempt = 0
        while (attempt < effectiveAttempts(host)) {
            val r = try {
                prober.probe(host, timeout)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                ProbeResult(false, -1, host.method, "probe failed: ${t.javaClass.simpleName}")
            }
            if (r.ok) {
                success = r
                break
            }
            last = r
            attempt++
            // Repeating a permission failure just burns the interval.
            if (ProbeErrors.isIcmpBlocked(r)) break
        }
        // The host may have been deleted or re-pointed while the probe was out.
        if (hosts.none { it.id == host.id }) return
        // A probe that was already in the air when the tunnel dropped must not
        // report UP over NO_VPN: its result describes a path that no longer exists.
        if (vpnDown) {
            sink.log('I', "${monitorHostLabel(host)}: probe result dropped (tunnel is down)")
            return
        }
        applyCycle(host, success, last)
    }

    private fun applyCycle(host: MonitorHost, ok: ProbeResult?, fail: ProbeResult?) {
        val at = clock()
        val prev = rt[host.id] ?: emptyRuntime(host.id, at)
        val success = ok != null
        val blocked = !success && fail != null && ProbeErrors.isIcmpBlocked(fail)

        val window = rttWindow.getOrPut(host.id) { ArrayDeque() }
        if (success && ok!!.rttMs >= 0) {
            if (window.size >= RTT_WINDOW) window.removeFirst()
            window.addLast(ok.rttMs)
        }
        val samples = window.toList()
        val minRtt = if (samples.isEmpty()) prev.minRttMs else samples.min()
        val maxRtt = if (samples.isEmpty()) prev.maxRttMs else samples.max()
        val avgRtt = if (samples.isEmpty()) prev.avgRttMs else samples.sum() / samples.size
        val lastRtt = if (success) ok!!.rttMs else prev.lastRttMs

        var successes = prev.successCount + if (success) 1 else 0
        var failures = prev.failCount + if (success) 0 else 1
        if (successes + failures > COUNTER_CAP) {
            successes = (successes + 1) / 2
            failures = (failures + 1) / 2
        }
        val total = successes + failures
        val lossPct = if (total == 0) 0 else failures * 100 / total

        val status = nextStatus(prev, success, blocked)
        val changed = status != prev.status
        val upd = HostRuntime(
            hostId = host.id,
            status = status,
            lastRttMs = lastRtt,
            minRttMs = minRtt,
            maxRttMs = maxRtt,
            avgRttMs = avgRtt,
            successCount = successes,
            failCount = failures,
            lossPct = lossPct,
            lastCheckAt = at,
            lastChangeAt = if (changed) at else prev.lastChangeAt,
            lastError = if (success) "" else (fail?.error ?: "no reply"),
            consecutiveFails = if (success) 0 else prev.consecutiveFails + 1,
            consecutiveOks = if (success) prev.consecutiveOks + 1 else 0,
        )
        rt[host.id] = upd
        sink.runtimesChanged(runtimesSnapshot())
        sink.log(
            'I',
            "${monitorHostLabel(host)}: ${status.name} rtt=${upd.lastRttMs ?: "-"}ms " +
                "loss=${upd.lossPct}% fails=${upd.consecutiveFails} oks=${upd.consecutiveOks}",
        )
        if (!changed) return
        sink.statusChanged(host, upd)
        val kind = when (status) {
            HostStatus.UP -> MONITOR_KIND_UP
            HostStatus.DOWN -> MONITOR_KIND_DOWN
            HostStatus.ICMP_BLOCKED -> MONITOR_KIND_ICMP_BLOCKED
            else -> ""
        }
        if (kind.isEmpty()) return
        val label = monitorHostLabel(host)
        val text = when (status) {
            HostStatus.UP ->
                "$label is up — ${upd.lastRttMs ?: -1} ms (${ok?.method ?: host.method})"
            HostStatus.DOWN ->
                "$label is down — ${upd.consecutiveFails} failed check" +
                    "${if (upd.consecutiveFails == 1) "" else "s"}" +
                    if (upd.lastError.isEmpty()) "" else " (${upd.lastError})"
            else ->
                "$label: ICMP echo is not permitted — ${upd.lastError}"
        }
        emit(MonitorEvent(at, host.id, label, kind, text))
    }

    private fun nextStatus(prev: HostRuntime, success: Boolean, blocked: Boolean): HostStatus {
        if (blocked) return HostStatus.ICMP_BLOCKED
        return if (success) {
            when {
                prev.consecutiveOks + 1 >= effectiveRecover() -> HostStatus.UP
                prev.status == HostStatus.UNKNOWN || prev.status == HostStatus.NO_VPN -> HostStatus.CHECKING
                else -> prev.status
            }
        } else {
            when {
                prev.consecutiveFails + 1 >= effectiveFail() -> HostStatus.DOWN
                prev.status == HostStatus.UNKNOWN || prev.status == HostStatus.NO_VPN -> HostStatus.CHECKING
                else -> prev.status
            }
        }
    }

    // ---- helpers ----------------------------------------------------------

    // An empty profileId applies to every profile; a set one only to that profile.
    // With no known running profile only universal hosts may be probed.
    private fun applies(host: MonitorHost, activeProfile: String): Boolean =
        host.profileId.isEmpty() || (activeProfile.isNotEmpty() && host.profileId == activeProfile)

    // 0/negative on a host means "use the setting's default".
    private fun effectiveIntervalSec(h: MonitorHost): Int =
        (if (h.intervalSec > 0) h.intervalSec else settings.defaultIntervalSec).coerceAtLeast(1)

    private fun effectiveTimeoutMs(h: MonitorHost): Int =
        (if (h.timeoutMs > 0) h.timeoutMs else settings.defaultTimeoutMs).coerceAtLeast(1)

    private fun effectiveAttempts(h: MonitorHost): Int =
        (if (h.attempts > 0) h.attempts else settings.defaultAttempts).coerceAtLeast(1)

    private fun effectiveFail(): Int = settings.failThreshold.coerceAtLeast(1)
    private fun effectiveRecover(): Int = settings.recoverThreshold.coerceAtLeast(1)

    private fun emptyRuntime(id: String, now: Long) = HostRuntime(
        hostId = id,
        status = HostStatus.UNKNOWN,
        lastRttMs = null,
        minRttMs = null,
        maxRttMs = null,
        avgRttMs = null,
        successCount = 0,
        failCount = 0,
        lossPct = 0,
        lastCheckAt = 0L,
        lastChangeAt = now,
        lastError = "",
        consecutiveFails = 0,
        consecutiveOks = 0,
    )

    private fun emit(event: MonitorEvent) {
        addEvent(event)
        sink.event(event)
    }

    private fun addEvent(event: MonitorEvent) {
        if (eventLog.size >= EVENT_CAP) eventLog.removeFirst()
        eventLog.addLast(event)
    }
}
