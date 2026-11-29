package org.softether.android

import org.junit.Assert.assertEquals
import org.junit.Test

// Display formatting for the numbers the connection screen and monitoring rows
// show. Byte units are binary; durations are colon-separated.
class FormatTest {

    @Test
    fun `bytes keep the byte count below one kilobyte`() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("999 B", formatBytes(999L))
        assertEquals("1.0 kB", formatBytes(1024L))
        assertEquals("1.5 kB", formatBytes(1536L))
    }

    @Test
    fun `bytes use binary megabytes and gigabytes`() {
        assertEquals("1.0 MB", formatBytes(1024L * 1024L))
        assertEquals("1.5 MB", formatBytes(1024L * 1024L * 3L / 2L))
        assertEquals("1.00 GB", formatBytes(1024L * 1024L * 1024L))
    }

    @Test
    fun `negative counters never render as negative traffic`() {
        assertEquals("0 B", formatBytes(-5L))
    }

    @Test
    fun `rate appends per second`() {
        assertEquals("512 B/s", formatRate(512L))
        assertEquals("1.0 kB/s", formatRate(1024L))
    }

    @Test
    fun `durations use hours only when needed`() {
        assertEquals("00:00", formatDuration(0L))
        assertEquals("00:59", formatDuration(59_000L))
        assertEquals("12:34", formatDuration(12L * 60_000L + 34_000L))
        assertEquals("1:02:03", formatDuration(3_723_000L))
    }

    @Test
    fun `negative duration is clamped to zero`() {
        assertEquals("00:00", formatDuration(-1000L))
    }

    @Test
    fun `relative times have one wording for every surface`() {
        val now = 10_000_000L
        assertEquals("never", agoText(0L, now))
        assertEquals("just now", agoText(now - 500L, now))
        assertEquals("12 s ago", agoText(now - 12_000L, now))
        assertEquals("3 min ago", agoText(now - 180_000L, now))
        assertEquals("2 h ago", agoText(now - 7_200_000L, now))
    }

    @Test
    fun `packet loss keeps one decimal only below ten percent`() {
        assertEquals("0 %", fmtLoss(0))
        assertEquals("2.5 %", fmtLoss(2.5))
        assertEquals("25 %", fmtLoss(25))
        assertEquals("—", fmtLoss(null))
    }

    @Test
    fun `latency renders milliseconds and a dash for no sample`() {
        assertEquals("100 ms", fmtRtt(100))
        assertEquals("—", fmtRtt(null))
        assertEquals("—", fmtRtt(0))
    }
}
