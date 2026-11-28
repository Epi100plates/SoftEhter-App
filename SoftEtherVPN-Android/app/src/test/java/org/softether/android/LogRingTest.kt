package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// LogRing is the in-process buffer behind the diagnostics screen's copy/export.
// It appends to the ring and only then forwards to android.util.Log, which the JVM
// unit-test runtime does not provide; the platform call is swallowed here so the
// ring, its capacity and the export format stay observable.
class LogRingTest {

    private fun add(level: Char, tag: String, text: String) {
        runCatching { LogRing.add(level, tag, text) }
    }

    @Test
    fun theRingKeepsOnlyTheNewestSixHundredEntries() {
        LogRing.clear()
        for (i in 1..601) add('I', "monitor", "e$i")

        val snapshot = LogRing.snapshot()
        assertEquals(600, snapshot.size)
        assertEquals("the oldest entry is the one that falls out", "e2", snapshot.first().text)
        assertEquals("e601", snapshot.last().text)
    }

    @Test
    fun entriesKeepTheirLevelTagAndOrder() {
        LogRing.clear()
        add('W', "monitor", "host down")
        add('E', "", "raw line")
        add('I', "routing", "applied")

        val snapshot = LogRing.snapshot()
        assertEquals(listOf('W', 'E', 'I'), snapshot.map { it.level })
        assertEquals(listOf("monitor", "", "routing"), snapshot.map { it.tag })
        assertEquals("raw line", snapshot[1].text)
    }

    @Test
    fun theExportCarriesAHeaderAndOneStampedLinePerEntry() {
        LogRing.clear()
        add('I', "monitor", "probe h1 (ICMP)")
        add('E', "ping", "native ping library unavailable")

        val lines = LogRing.export().split('\n').filter { it.isNotEmpty() }

        assertEquals("# SoftEther VPN Android — application log", lines[0])
        assertTrue(lines[1].startsWith("# exported "))
        assertTrue(
            "each line is a timestamp, the level, the tag and the text",
            Regex("""^\d\d:\d\d:\d\d\.\d\d\d I monitor: probe h1 \(ICMP\)$""").matches(lines[2]),
        )
        assertTrue(lines[3].endsWith(" E ping: native ping library unavailable"))
        assertEquals(4, lines.size)
    }

    @Test
    fun clearEmptiesTheRing() {
        add('I', "monitor", "x")
        LogRing.clear()
        assertEquals(emptyList<LogRing.Entry>(), LogRing.snapshot())
    }
}
