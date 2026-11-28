package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Test

// The profile list is stored as "p<N>\t<name>[\tc]" lines, so the slot number is
// derived from the id and never stored separately. Both helpers are pure; the store
// around them needs a Context and is therefore not covered here.
class ProfileStoreTest {

    @Test
    fun theSlotNumberIsParsedFromTheIdShape() {
        assertEquals(3, ProfileStore.num("p3"))
        assertEquals(10, ProfileStore.num("p10"))
        assertEquals("anything unparsable is slot 0", 0, ProfileStore.num("x"))
        assertEquals(0, ProfileStore.num(""))
        assertEquals(0, ProfileStore.num("p"))
    }

    @Test
    fun theDisplayNamePrefixesTheSlot() {
        assertEquals("7: home", ProfileStore.displayName(ProfileEntry("p7", "home", custom = true)))
        assertEquals("0: unnamed", ProfileStore.displayName(ProfileEntry("", "unnamed", custom = false)))
    }

    @Test
    fun theDefaultNamePrefersTheUserAndHostPair() {
        assertEquals("alice @ vpn.example.com", ProfileStore.defaultName("alice", "vpn.example.com"))
        assertEquals("vpn.example.com", ProfileStore.defaultName(null, "vpn.example.com"))
        assertEquals("alice", ProfileStore.defaultName("alice", null))
        assertEquals("Default", ProfileStore.defaultName(null, null))
        assertEquals("an empty user and host are no name either", "Default", ProfileStore.defaultName("", ""))
    }
}
