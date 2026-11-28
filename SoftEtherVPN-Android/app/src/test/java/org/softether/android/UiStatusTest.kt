package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Test

// The status surfaces of the main screen are pure formatting: the engine hands over
// an array of strings and the phase text, the helpers decide what the user reads.
class UiStatusTest {

    @Test
    fun missingInformationFormatsAsNothing() {
        assertEquals("", formatConnInfo(null))
        assertEquals("", formatConnInfo(arrayOf("true", "TLS1.3", "AES256")))
        assertEquals("", formatConnInfo(Array(8) { "" }))
    }

    @Test
    fun theTlsLineComesFirst() {
        val info = arrayOf("true", "TLS1.3", "AES256", "", "", "", "", "")
        assertEquals("TLS TLS1.3 · AES256 (encrypt true)", formatConnInfo(info))
    }

    @Test
    fun theCertificateBlockFollowsTheTlsLine() {
        val info = arrayOf(
            "true", "TLS1.3", "AES256",
            "CN=hub.example.com", "CN=hub-ca", "2030-01-01", "AB:CD:EF", "OK",
        )
        assertEquals(
            "TLS TLS1.3 · AES256 (encrypt true)\n" +
                "Server cert: CN=hub.example.com\n" +
                "Issuer: CN=hub-ca\n" +
                "Expires: 2030-01-01\n" +
                "SHA-1: AB:CD:EF\n" +
                "Verification: OK",
            formatConnInfo(info),
        )
    }

    @Test
    fun aMissingIssuerSkipsItsLineButTheRestStays() {
        val info = arrayOf("false", "TLS1.2", "CHACHA20", "CN=hub", "", "2031-02-03", "12:34", "MISMATCH")
        assertEquals(
            "TLS TLS1.2 · CHACHA20 (encrypt false)\n" +
                "Server cert: CN=hub\n" +
                "Expires: 2031-02-03\n" +
                "SHA-1: 12:34\n" +
                "Verification: MISMATCH",
            formatConnInfo(info),
        )
    }

    @Test
    fun theCertificateFieldsAreDroppedWithoutACertificate() {
        // expires/sha1/verification only make sense with a subject in front of them
        val info = arrayOf("true", "", "", "", "", "2030-01-01", "AB", "OK")
        assertEquals("", formatConnInfo(info))
    }

    @Test
    fun aConnectedPhaseIsShownVerbatim() {
        assertEquals("Connected (IPv4)", statusLine("Connected (IPv4)", "10.0.0.2", ""))
        assertEquals("Connected", statusLine("Connected", "", "2001:db8::2"))
    }

    @Test
    fun aSplitFamilyPhaseNamesTheFamilyThatIsStillPending() {
        val joint = "Applying IPv4/IPv6 configuration"
        assertEquals(
            "Applying IPv6 configuration (waiting for router advertisement)...",
            statusLine(joint, "10.0.0.2", ""),
        )
        assertEquals("Applying IPv4 configuration...", statusLine(joint, "", "2001:db8::2"))
        assertEquals(
            "both families are in, so the generic text stays",
            joint,
            statusLine(joint, "10.0.0.2", "2001:db8::2"),
        )
        assertEquals(joint, statusLine(joint, "", ""))
    }

    @Test
    fun otherPhasesArePassedThroughUnchanged() {
        assertEquals("Connecting...", statusLine("Connecting...", "10.0.0.2", ""))
        assertEquals("Disconnecting", statusLine("Disconnecting", "", ""))
    }

    @Test
    fun theAcquiredAddressesFallBackToEmptyWithoutTheNativeLibrary() {
        // no JNI library is loaded in a unit test; the helper must not throw
        assertEquals("", acquiredIp4(1L))
        assertEquals("", acquiredIp6(1L))
    }
}
