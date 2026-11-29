package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Test

// The connection phase is what the whole home screen hangs on; the mapping from
// engine fields to the user-visible state is pure and must stay that way.
class VpnPhaseTest {

    private fun runtime(
        handle: Long = 0L,
        negotiating: String = "",
        retryInSec: Long = -1L,
        lastError: String = "",
        activeProfileId: String = "p1",
        currentProfileId: String = "p1",
        ip4: String = "",
        ip6: String = "",
    ) = VpnRuntime(
        handle = handle,
        negotiating = negotiating,
        retryInSec = retryInSec,
        lastError = lastError,
        activeProfileId = activeProfileId,
        currentProfileId = currentProfileId,
        ip4 = ip4,
        ip6 = ip6,
    )

    @Test
    fun `a live handle is connected`() {
        assertEquals(VpnPhase.Connected, phaseOf(runtime(handle = 42L)))
        assertEquals(
            VpnPhase.Connected,
            phaseOf(runtime(handle = 42L, lastError = "old failure")),
        )
    }

    @Test
    fun `negotiating without a retry deadline is connecting`() {
        assertEquals(
            VpnPhase.Connecting,
            phaseOf(runtime(negotiating = "Negotiating with the server")),
        )
    }

    @Test
    fun `negotiating with a retry deadline is reconnecting`() {
        assertEquals(
            VpnPhase.Reconnecting,
            phaseOf(runtime(negotiating = "Dialing", retryInSec = 8L)),
        )
    }

    @Test
    fun `a scheduled retry without negotiation is reconnecting`() {
        assertEquals(
            VpnPhase.Reconnecting,
            phaseOf(runtime(retryInSec = 4L, lastError = "TLS handshake failed")),
        )
    }

    @Test
    fun `a failure with no session is an error`() {
        assertEquals(
            VpnPhase.Error,
            phaseOf(runtime(lastError = "Connection to the server failed")),
        )
    }

    @Test
    fun `idle engine with a configured profile is disconnected`() {
        assertEquals(VpnPhase.Disconnected, phaseOf(runtime()))
    }

    @Test
    fun `no profile at all is its own state`() {
        assertEquals(
            VpnPhase.NoProfile,
            phaseOf(runtime(activeProfileId = "", currentProfileId = "")),
        )
    }

    @Test
    fun `the current profile alone still means a profile exists`() {
        assertEquals(VpnPhase.Disconnected, phaseOf(runtime(activeProfileId = "")))
    }
}
