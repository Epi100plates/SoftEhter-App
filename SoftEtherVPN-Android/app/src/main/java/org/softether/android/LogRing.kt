package org.softether.android

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// In-process ring buffer of application events, kept for the diagnostics screen
// (copy/export). Never receives secrets: callers pass status texts, addresses and
// error messages only — passwords, hashes and certificate material must not be
// logged here.
object LogRing {
    data class Entry(val atMillis: Long, val level: Char, val tag: String, val text: String)

    private const val CAP = 600
    private val buf = ArrayDeque<Entry>(CAP)
    private val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(level: Char, tag: String, text: String) {
        if (buf.size >= CAP) buf.removeFirst()
        buf.addLast(Entry(System.currentTimeMillis(), level, tag, text))
        Log.println(
            when (level) { 'E' -> Log.ERROR; 'W' -> Log.WARN; else -> Log.INFO },
            "SETH", if (tag.isEmpty()) text else "[$tag] $text",
        )
    }

    fun i(tag: String, text: String) = add('I', tag, text)
    fun w(tag: String, text: String) = add('W', tag, text)
    fun e(tag: String, text: String) = add('E', tag, text)

    @Synchronized
    fun snapshot(): List<Entry> = buf.toList()

    @Synchronized
    fun clear() = buf.clear()

    @Synchronized
    fun export(): String {
        val sb = StringBuilder()
        sb.appendLine("# SoftEther VPN Android — application log")
        sb.appendLine("# exported ${stamp.format(Date())}")
        for (e in buf) sb.appendLine("${stamp.format(Date(e.atMillis))} ${e.level} ${e.tag}: ${e.text}")
        return sb.toString()
    }
}
