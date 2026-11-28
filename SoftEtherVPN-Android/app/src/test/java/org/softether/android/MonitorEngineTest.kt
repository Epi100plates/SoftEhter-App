package org.softether.android

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Deterministic tests for the monitoring engine's state machine: MonitorCore is
// driven with a fake Prober and a fake clock, so no socket is opened, no VPN
// exists and nothing sleeps.
class MonitorEngineTest {

    private var now = 1_000_000L
    private val events = mutableListOf<MonitorEvent>()
    private val statusChanges = mutableListOf<Pair<String, HostStatus>>()

    private fun newCore(): MonitorCore = MonitorCore(
        clock = { now },
        sink = object : MonitorCore.Sink {
            override fun event(event: MonitorEvent) {
                events += event
            }

            override fun statusChanged(host: MonitorHost, runtime: HostRuntime) {
                statusChanges += host.id to runtime.status
            }
        },
    )

    private class FakeProber(var answer: (MonitorHost) -> ProbeResult) : Prober {
        val calls = mutableListOf<String>()
        override suspend fun probe(host: MonitorHost, timeoutMs: Int): ProbeResult {
            calls += host.id
            return answer(host)
        }
    }

    private fun host(
        id: String,
        profileId: String = "",
        name: String = "host-$id",
        intervalSec: Int = 30,
        attempts: Int = 1,
        timeoutMs: Int = 500,
    ) = MonitorHost(
        id = id,
        profileId = profileId,
        name = name,
        address4 = "10.0.0.1",
        method = ProbeMethod.ICMP,
        intervalSec = intervalSec,
        timeoutMs = timeoutMs,
        attempts = attempts,
    )

    private fun settings(
        failThreshold: Int = 2,
        recoverThreshold: Int = 1,
        concurrency: Int = 4,
        intervalSec: Int = 30,
    ) = MonitorSettings(
        defaultIntervalSec = intervalSec,
        defaultTimeoutMs = 500,
        defaultAttempts = 1,
        concurrency = concurrency,
        failThreshold = failThreshold,
        recoverThreshold = recoverThreshold,
    )

    private suspend fun tick(
        core: MonitorCore,
        prober: Prober,
        scope: CoroutineScope,
        vpnUp: Boolean = true,
        activeProfile: String = "p1",
    ) {
        core.tick(prober, vpnUp = vpnUp, activeProfile = activeProfile, scope = scope)
        core.awaitIdle()
    }

    private fun advance(ms: Long = 30_000L) {
        now += ms
    }

    private fun runtime(core: MonitorCore, id: String): HostRuntime =
        requireNotNull(core.runtimesSnapshot()[id]) { "no runtime for $id" }

    private fun status(core: MonitorCore, id: String): HostStatus = runtime(core, id).status

    private fun kinds(): List<String> = events.map { it.kind }

    // ---------------------------------------------------------------- hysteresis

    @Test
    fun failThresholdHysteresisGoesDownOnlyAfterN() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings(failThreshold = 2, recoverThreshold = 1))
        val prober = FakeProber { ProbeResult(false, -1, ProbeMethod.ICMP, "timeout") }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        assertEquals(HostStatus.CHECKING, status(core, "h1"))
        assertEquals(1, runtime(core, "h1").consecutiveFails)
        assertTrue("no down event below the threshold", events.none { it.kind == MONITOR_KIND_DOWN })

        advance()
        tick(core, prober, scope)
        assertEquals(HostStatus.DOWN, status(core, "h1"))
        assertEquals(2, runtime(core, "h1").consecutiveFails)
        assertEquals(1, events.count { it.kind == MONITOR_KIND_DOWN })

        // Still down, still failing: the status does not change, so no new event.
        advance()
        tick(core, prober, scope)
        assertEquals(HostStatus.DOWN, status(core, "h1"))
        assertEquals(1, events.count { it.kind == MONITOR_KIND_DOWN })
        assertEquals(3, prober.calls.size)
    }

    @Test
    fun recoverThresholdHysteresisNeedsConsecutiveSuccesses() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings(failThreshold = 2, recoverThreshold = 2))
        val prober = FakeProber { ProbeResult(false, -1, ProbeMethod.ICMP, "timeout") }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        repeat(2) {
            tick(core, prober, scope)
            advance()
        }
        assertEquals(HostStatus.DOWN, status(core, "h1"))

        prober.answer = { ProbeResult(true, 12, ProbeMethod.ICMP) }
        tick(core, prober, scope)
        advance()
        assertEquals("one success is not enough to recover", HostStatus.DOWN, status(core, "h1"))
        assertEquals(1, runtime(core, "h1").consecutiveOks)
        assertTrue(events.none { it.kind == MONITOR_KIND_UP })

        tick(core, prober, scope)
        advance()
        assertEquals(HostStatus.UP, status(core, "h1"))
        assertEquals(1, events.count { it.kind == MONITOR_KIND_UP })
        assertEquals(0, runtime(core, "h1").consecutiveFails)
    }

    // ---------------------------------------------------------------- VPN gating

    @Test
    fun vpnLossSetsNoVpnAndKeepsStatistics() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings(failThreshold = 2, recoverThreshold = 1))
        val prober = FakeProber { ProbeResult(true, 25, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        val up = runtime(core, "h1")
        assertEquals(HostStatus.UP, up.status)
        assertEquals(25, up.lastRttMs)
        assertEquals(25, up.avgRttMs)

        val callsBeforeLoss = prober.calls.size
        core.onVpnDown()

        val lost = runtime(core, "h1")
        assertEquals(HostStatus.NO_VPN, lost.status)
        assertEquals(up.successCount, lost.successCount)
        assertEquals(up.failCount, lost.failCount)
        assertEquals(up.lastRttMs, lost.lastRttMs)
        assertEquals(up.minRttMs, lost.minRttMs)
        assertEquals(up.maxRttMs, lost.maxRttMs)
        assertEquals(up.avgRttMs, lost.avgRttMs)
        assertEquals(1, events.count { it.kind == MONITOR_KIND_VPN_LOST })

        // While the tunnel is down nothing is probed and the event is not repeated.
        advance()
        tick(core, prober, scope, vpnUp = false)
        assertEquals(callsBeforeLoss, prober.calls.size)
        assertEquals(HostStatus.NO_VPN, status(core, "h1"))
        assertEquals(1, events.count { it.kind == MONITOR_KIND_VPN_LOST })

        // Reconnect: the host is queued at once, keeps its counters and recovers.
        core.onVpnUp()
        assertEquals(1, events.count { it.kind == MONITOR_KIND_VPN_RESUMED })
        tick(core, prober, scope)
        assertEquals(HostStatus.UP, status(core, "h1"))
        assertEquals(2, runtime(core, "h1").successCount)
        assertEquals(25, runtime(core, "h1").avgRttMs)
    }

    @Test
    fun vpnLossIsIdempotent() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings())
        assertTrue(core.onVpnDown())
        assertFalse("second loss must not report a transition", core.onVpnDown())
        assertEquals(1, events.count { it.kind == MONITOR_KIND_VPN_LOST })
        assertTrue(core.onVpnUp())
        assertFalse("no second resume", core.onVpnUp())
        assertEquals(1, events.count { it.kind == MONITOR_KIND_VPN_RESUMED })
    }

    // ---------------------------------------------------------------- ICMP blocked

    @Test
    fun icmpPermissionFailureMapsToIcmpBlocked() = runTest {
        val blockedText = ProbeErrors.icmpBlocked
        val core = newCore()
        // attempts = 3 would triple a "host down"; a permission error must not retry.
        core.configure(listOf(host("h1", attempts = 3)), settings(failThreshold = 2))
        val prober = FakeProber { ProbeResult(false, -1, ProbeMethod.ICMP, blockedText) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        val r = runtime(core, "h1")
        assertEquals(HostStatus.ICMP_BLOCKED, r.status)
        assertNotEquals(HostStatus.DOWN, r.status)
        assertTrue(r.lastError.contains(blockedText))
        assertEquals("a permission error is not retried within the cycle", 1, prober.calls.size)
        assertEquals(1, events.count { it.kind == MONITOR_KIND_ICMP_BLOCKED })

        // A second blocked cycle keeps the status (and does not emit AGAIN).
        advance()
        tick(core, prober, scope)
        assertEquals(HostStatus.ICMP_BLOCKED, status(core, "h1"))
        assertEquals(1, events.count { it.kind == MONITOR_KIND_ICMP_BLOCKED })
        assertTrue(events.none { it.kind == MONITOR_KIND_DOWN })
    }

    // ---------------------------------------------------------------- statistics

    @Test
    fun statisticsKeepWindowedRttAndLoss() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings(failThreshold = 5, recoverThreshold = 1))
        val answers = ArrayDeque(listOf(10, 20, 30, -1))
        val prober = FakeProber {
            val v = answers.removeFirst()
            if (v >= 0) ProbeResult(true, v, ProbeMethod.ICMP)
            else ProbeResult(false, -1, ProbeMethod.ICMP, "timeout")
        }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        repeat(4) {
            tick(core, prober, scope)
            advance()
        }
        val r = runtime(core, "h1")
        assertEquals(10, r.minRttMs)
        assertEquals(30, r.maxRttMs)
        assertEquals(20, r.avgRttMs)
        assertEquals(30, r.lastRttMs)
        assertEquals(3, r.successCount)
        assertEquals(1, r.failCount)
        assertEquals(25, r.lossPct)
        assertEquals("timeout", r.lastError)
        assertEquals(HostStatus.UP, r.status)
    }

    @Test
    fun hostIsNotProbedBeforeItsInterval() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1", intervalSec = 30)), settings())
        val prober = FakeProber { ProbeResult(true, 5, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        tick(core, prober, scope)
        assertEquals("same tick time must not re-probe", 1, prober.calls.size)
        advance(29_000)
        tick(core, prober, scope)
        assertEquals(1, prober.calls.size)
        advance(1_000)
        tick(core, prober, scope)
        assertEquals(2, prober.calls.size)
    }

    // ---------------------------------------------------------------- filtering

    @Test
    fun profileFilterGatesProbes() = runTest {
        val core = newCore()
        val universal = host("u", profileId = "")
        val pinned = host("p", profileId = "p2")
        core.configure(listOf(universal, pinned), settings())
        val prober = FakeProber { ProbeResult(true, 8, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope, activeProfile = "p1")
        assertEquals(listOf("u"), prober.calls)
        assertEquals(HostStatus.UNKNOWN, status(core, "p"))
        assertEquals(0L, runtime(core, "p").lastCheckAt)

        // Switching to the pinned profile probes both hosts.
        advance()
        tick(core, prober, scope, activeProfile = "p2")
        assertEquals(3, prober.calls.size)
        assertTrue(prober.calls.contains("p"))
        assertEquals(HostStatus.UP, status(core, "p"))

        // No known running profile: only the universal host is probed again.
        advance()
        tick(core, prober, scope, activeProfile = "")
        assertEquals(4, prober.calls.size)
        assertEquals(1, prober.calls.count { it == "p" })
    }

    @Test
    fun concurrencyLimitsProbesPerPass() = runTest {
        val core = newCore()
        core.configure(
            listOf(host("h1"), host("h2"), host("h3")),
            settings(concurrency = 1),
        )
        val prober = FakeProber { ProbeResult(true, 3, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        assertEquals(1, prober.calls.size)
        advance()
        tick(core, prober, scope)
        assertEquals(2, prober.calls.size)
        advance()
        tick(core, prober, scope)
        assertEquals(3, prober.calls.size)
    }

    // ---------------------------------------------------------------- events

    @Test
    fun eventsEmittedForLifecycleAndStatusChange() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1", name = "gateway")), settings())
        val prober = FakeProber { ProbeResult(true, 42, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        core.startEvent(1)
        tick(core, prober, scope)
        core.stopEvent("test")

        assertEquals(
            listOf(MONITOR_KIND_START, MONITOR_KIND_UP, MONITOR_KIND_STOP),
            kinds(),
        )
        val upEvent = events.first { it.kind == MONITOR_KIND_UP }
        assertEquals("h1", upEvent.hostId)
        assertEquals("gateway", upEvent.hostName)
        assertTrue(upEvent.text.contains("is up"))
        assertTrue(upEvent.text.contains("42 ms"))
        assertTrue(events.first { it.kind == MONITOR_KIND_START }.text.contains("started"))
        assertEquals(listOf("h1" to HostStatus.UP), statusChanges)
    }

    @Test
    fun deletingAHostDropsItsRuntimeOnReconfigure() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1"), host("h2")), settings())
        val prober = FakeProber { ProbeResult(true, 11, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        assertEquals(HostStatus.UP, status(core, "h1"))

        core.configure(listOf(host("h1")), settings())
        assertNull(core.runtimesSnapshot()["h2"])
        assertEquals("surviving host keeps its history", HostStatus.UP, status(core, "h1"))
    }
}
