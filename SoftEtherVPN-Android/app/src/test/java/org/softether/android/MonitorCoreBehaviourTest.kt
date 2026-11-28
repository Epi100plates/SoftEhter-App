package org.softether.android

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// MonitorCore is the scheduler and status machine behind the monitoring screen.
// Its clock, prober and side effects are injected, so every case here runs with a
// fake clock and a fake Prober: no socket, no VPN, nothing sleeps.
class MonitorCoreBehaviourTest {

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
        intervalSec: Int = 30,
        attempts: Int = 1,
        timeoutMs: Int = 500,
    ) = MonitorHost(
        id = id,
        profileId = "",
        name = "host-$id",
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
    ) = MonitorSettings(
        defaultIntervalSec = 30,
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
    ) {
        core.tick(prober, vpnUp = vpnUp, activeProfile = "p1", scope = scope)
        core.awaitIdle()
    }

    private fun advance(ms: Long = 30_000L) {
        now += ms
    }

    private fun runtime(core: MonitorCore, id: String): HostRuntime =
        requireNotNull(core.runtimesSnapshot()[id]) { "no runtime for $id" }

    private fun status(core: MonitorCore, id: String): HostStatus = runtime(core, id).status

    private fun kinds(): List<String> = events.map { it.kind }

    // ---- statistics ------------------------------------------------------------

    @Test
    fun rttStatisticsAreWindowedToTheNewestSixteenSamples() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1", intervalSec = 1)), settings(failThreshold = 5))
        var rtt = 0
        val prober = FakeProber { ProbeResult(true, ++rtt, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        repeat(20) {
            tick(core, prober, scope)
            advance(1_000)
        }

        val r = runtime(core, "h1")
        // samples 1..4 left the window: min/avg/max describe the last 16, not history
        assertEquals(5, r.minRttMs)
        assertEquals(20, r.maxRttMs)
        assertEquals(12, r.avgRttMs)
        assertEquals(20, r.lastRttMs)
        assertEquals(20, r.successCount)
        assertEquals(0, r.failCount)
        assertEquals(0, r.lossPct)
    }

    @Test
    fun theSuccessCounterIsHalvedAboveItsCap() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1", intervalSec = 1)), settings(failThreshold = 5))
        val prober = FakeProber { ProbeResult(true, 1, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        // COUNTER_CAP is 1000; the cycle after that halves both counters
        repeat(1001) {
            tick(core, prober, scope)
            advance(1_000)
        }

        val r = runtime(core, "h1")
        assertEquals(501, r.successCount)
        assertEquals(0, r.failCount)
        assertEquals("the loss ratio survives the halving", 0, r.lossPct)
        assertEquals(HostStatus.UP, r.status)
    }

    // ---- probe results ---------------------------------------------------------

    @Test
    fun aProberThatThrowsIsRecordedAsAFailure() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings(failThreshold = 2))
        val prober = FakeProber { throw IllegalStateException("boom") }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        val first = runtime(core, "h1")
        assertEquals(HostStatus.CHECKING, first.status)
        assertEquals("probe failed: IllegalStateException", first.lastError)
        assertEquals(1, first.consecutiveFails)
        assertTrue(kinds().none { it == MONITOR_KIND_DOWN })

        advance()
        tick(core, prober, scope)
        assertEquals(HostStatus.DOWN, status(core, "h1"))
        val down = events.first { it.kind == MONITOR_KIND_DOWN }
        assertTrue(down.text.contains("2 failed checks"))
        assertTrue(down.text.contains("probe failed: IllegalStateException"))
    }

    @Test
    fun theAttemptsOfAHostAreTriedUntilTheFirstSuccess() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1", attempts = 3)), settings())
        val answers = ArrayDeque(listOf(false, false, true))
        val prober = FakeProber {
            if (answers.removeFirst()) ProbeResult(true, 7, ProbeMethod.ICMP)
            else ProbeResult(false, -1, ProbeMethod.ICMP, "timeout")
        }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)

        assertEquals("two failures, then the success ends the cycle", 3, prober.calls.size)
        val r = runtime(core, "h1")
        assertEquals(1, r.successCount)
        assertEquals(0, r.failCount)
        assertEquals(7, r.lastRttMs)
        assertEquals(HostStatus.UP, r.status)
    }

    @Test
    fun aProbeStillInFlightWhenTheTunnelDropsIsDiscarded() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings(failThreshold = 1))
        // the tunnel dies while the probe is out: its answer describes a path that
        // no longer exists, so it must not report UP over NO_VPN
        val prober = FakeProber {
            core.onVpnDown()
            ProbeResult(true, 10, ProbeMethod.ICMP)
        }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)

        assertEquals(HostStatus.NO_VPN, status(core, "h1"))
        assertEquals(0, runtime(core, "h1").successCount)
        assertNull("no RTT was taken from the discarded answer", runtime(core, "h1").lastRttMs)
        assertTrue(kinds().contains(MONITOR_KIND_VPN_LOST))
        assertTrue(kinds().none { it == MONITOR_KIND_UP })
    }

    @Test
    fun oneShotProbesAHostOutsideTheSchedule() = runTest {
        val core = newCore()
        val h = host("h1")
        core.configure(listOf(h), settings())
        val prober = FakeProber { ProbeResult(true, 33, ProbeMethod.ICMP) }

        core.oneShot(prober, h)

        assertEquals(listOf("h1"), prober.calls)
        assertEquals(HostStatus.UP, status(core, "h1"))
        assertEquals(33, runtime(core, "h1").lastRttMs)
    }

    // ---- persistence seam ------------------------------------------------------

    @Test
    fun aHydratedRuntimeKeepsItsHistoryAcrossReconfigure() = runTest {
        val core = newCore()
        core.hydrate(
            mapOf(
                "h1" to HostRuntime(
                    hostId = "h1",
                    status = HostStatus.UP,
                    lastRttMs = 42,
                    minRttMs = 30,
                    maxRttMs = 90,
                    avgRttMs = 42,
                    successCount = 7,
                    failCount = 1,
                    lossPct = 12,
                    lastCheckAt = 999_000L,
                    lastChangeAt = 900_000L,
                    lastError = "",
                    consecutiveFails = 0,
                    consecutiveOks = 3,
                ),
            ),
        )
        core.configure(listOf(host("h1")), settings())

        val restored = runtime(core, "h1")
        assertEquals(HostStatus.UP, restored.status)
        assertEquals(7, restored.successCount)
        assertEquals(42, restored.lastRttMs)
        assertEquals(900_000L, restored.lastChangeAt)

        val prober = FakeProber { ProbeResult(true, 42, ProbeMethod.ICMP) }
        tick(core, prober, CoroutineScope(Dispatchers.Unconfined))
        assertEquals("the restored history is the baseline of the next cycle", 8, runtime(core, "h1").successCount)
    }

    @Test
    fun seededEventsAreOnlyAdoptedIntoAnEmptyLog() {
        val core = newCore()
        core.seedEvents(listOf(MonitorEvent(1L, "h1", "gateway", MONITOR_KIND_STOP, "old")))
        assertEquals(listOf("old"), core.eventsSnapshot().map { it.text })

        core.seedEvents(listOf(MonitorEvent(2L, "h1", "gateway", MONITOR_KIND_STOP, "newer")))
        assertEquals("a live log is never overwritten by the stored one", listOf("old"), core.eventsSnapshot().map { it.text })
    }

    // ---- scheduling ------------------------------------------------------------

    @Test
    fun aDisabledHostIsSkippedUntilItIsEnabledAgain() = runTest {
        val core = newCore()
        val prober = FakeProber { ProbeResult(true, 5, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        core.configure(listOf(host("h1").copy(enabled = false)), settings())
        tick(core, prober, scope)
        assertTrue(prober.calls.isEmpty())
        assertEquals(HostStatus.UNKNOWN, status(core, "h1"))

        core.configure(listOf(host("h1").copy(enabled = true)), settings())
        tick(core, prober, scope)
        assertEquals(listOf("h1"), prober.calls)
        assertEquals(HostStatus.UP, status(core, "h1"))
    }

    @Test
    fun theInjectedClockDrivesCheckAndChangeTimestamps() = runTest {
        val core = newCore()
        core.configure(listOf(host("h1")), settings())
        val prober = FakeProber { ProbeResult(true, 5, ProbeMethod.ICMP) }
        val scope = CoroutineScope(Dispatchers.Unconfined)

        tick(core, prober, scope)
        assertEquals(1_000_000L, runtime(core, "h1").lastCheckAt)
        assertEquals(1_000_000L, runtime(core, "h1").lastChangeAt)

        advance()
        tick(core, prober, scope)
        assertEquals(1_030_000L, runtime(core, "h1").lastCheckAt)
        assertEquals("no status change, so the change stamp stays", 1_000_000L, runtime(core, "h1").lastChangeAt)
        assertNotNull(runtime(core, "h1").avgRttMs)
    }
}
