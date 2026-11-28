package org.softether.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Durable monitoring state: host list, settings, the latest runtime snapshot and
// the event history. Everything is JSON inside one SharedPreferences file, so a
// field added to a data class is a defaulted read rather than a migration. The
// store never touches SeNative or the engine: it can be called from the UI
// thread, the VPN service thread or a probe coroutine.
object MonitorStore {
    private const val PREFS = "monitor"
    private const val K_HOSTS = "hosts"
    private const val K_SETTINGS = "settings"
    private const val K_RUNTIMES = "runtimes"
    private const val K_EVENTS = "events"
    private const val K_SEQ = "seq"
    private const val HISTORY_CAP = 200

    private fun p(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- hosts -------------------------------------------------------------

    fun hosts(context: Context): List<MonitorHost> = runCatching {
        val raw = p(context).getString(K_HOSTS, "") ?: ""
        if (raw.isBlank()) return@runCatching emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(hostFromJson(o))
            }
        }
    }.onFailure {
        LogRing.w("monitor", "host list unreadable: ${it.javaClass.simpleName}")
    }.getOrDefault(emptyList())

    fun saveHosts(context: Context, list: List<MonitorHost>) {
        runCatching {
            val arr = JSONArray()
            for (h in list) arr.put(hostToJson(h))
            p(context).edit().putString(K_HOSTS, arr.toString()).apply()
        }.onFailure {
            LogRing.e("monitor", "host list not saved: ${it.javaClass.simpleName}")
        }
    }

    fun upsertHost(context: Context, host: MonitorHost) {
        val list = hosts(context)
        val i = list.indexOfFirst { it.id == host.id }
        saveHosts(context, if (i >= 0) list.toMutableList().also { it[i] = host } else list + host)
    }

    fun deleteHost(context: Context, id: String) {
        saveHosts(context, hosts(context).filterNot { it.id == id })
        // The runtime of a deleted host must not resurface after a restart.
        val runtimes = loadRuntimes(context)
        if (runtimes.containsKey(id)) saveRuntimes(context, runtimes - id)
    }

    // "h1", "h2", ... — lowest free slot, so a deleted host's number is reused.
    fun newHostId(context: Context): String {
        val prefs = p(context)
        val used = hosts(context).mapTo(HashSet()) { it.id }
        var n = prefs.getInt(K_SEQ, 0) + 1
        while ("h$n" in used) n++
        prefs.edit().putInt(K_SEQ, n).apply()
        return "h$n"
    }

    // ---- settings ----------------------------------------------------------

    fun settings(context: Context): MonitorSettings = runCatching {
        val raw = p(context).getString(K_SETTINGS, "") ?: ""
        if (raw.isBlank()) return@runCatching MonitorSettings()
        val o = JSONObject(raw)
        val d = MonitorSettings()
        MonitorSettings(
            defaultIntervalSec = o.optInt("defaultIntervalSec", d.defaultIntervalSec),
            defaultTimeoutMs = o.optInt("defaultTimeoutMs", d.defaultTimeoutMs),
            defaultAttempts = o.optInt("defaultAttempts", d.defaultAttempts),
            concurrency = o.optInt("concurrency", d.concurrency),
            failThreshold = o.optInt("failThreshold", d.failThreshold),
            recoverThreshold = o.optInt("recoverThreshold", d.recoverThreshold),
            autoStartOnVpn = o.optBoolean("autoStartOnVpn", d.autoStartOnVpn),
            autoStopOnVpnLoss = o.optBoolean("autoStopOnVpnLoss", d.autoStopOnVpnLoss),
            notify = o.optBoolean("notify", d.notify),
        )
    }.onFailure {
        LogRing.w("monitor", "settings unreadable: ${it.javaClass.simpleName}")
    }.getOrDefault(MonitorSettings())

    fun saveSettings(context: Context, s: MonitorSettings) {
        runCatching {
            val o = JSONObject()
                .put("defaultIntervalSec", s.defaultIntervalSec)
                .put("defaultTimeoutMs", s.defaultTimeoutMs)
                .put("defaultAttempts", s.defaultAttempts)
                .put("concurrency", s.concurrency)
                .put("failThreshold", s.failThreshold)
                .put("recoverThreshold", s.recoverThreshold)
                .put("autoStartOnVpn", s.autoStartOnVpn)
                .put("autoStopOnVpnLoss", s.autoStopOnVpnLoss)
                .put("notify", s.notify)
            p(context).edit().putString(K_SETTINGS, o.toString()).apply()
        }.onFailure {
            LogRing.e("monitor", "settings not saved: ${it.javaClass.simpleName}")
        }
    }

    // ---- runtimes ----------------------------------------------------------

    fun saveRuntimes(context: Context, map: Map<String, HostRuntime>) {
        runCatching {
            val o = JSONObject()
            for ((id, r) in map) o.put(id, runtimeToJson(r))
            p(context).edit().putString(K_RUNTIMES, o.toString()).apply()
        }.onFailure {
            LogRing.e("monitor", "runtime snapshot not saved: ${it.javaClass.simpleName}")
        }
    }

    fun loadRuntimes(context: Context): Map<String, HostRuntime> = runCatching {
        val raw = p(context).getString(K_RUNTIMES, "") ?: ""
        if (raw.isBlank()) return@runCatching emptyMap()
        val o = JSONObject(raw)
        val out = LinkedHashMap<String, HostRuntime>()
        for (id in o.keys()) {
            val e = o.optJSONObject(id) ?: continue
            out[id] = runtimeFromJson(id, e)
        }
        out
    }.onFailure {
        LogRing.w("monitor", "runtime snapshot unreadable: ${it.javaClass.simpleName}")
    }.getOrDefault(emptyMap())

    // ---- events ------------------------------------------------------------

    fun appendEvent(context: Context, event: MonitorEvent) {
        val kept = (events(context) + event).takeLast(HISTORY_CAP)
        runCatching {
            val arr = JSONArray()
            for (e in kept) arr.put(eventToJson(e))
            p(context).edit().putString(K_EVENTS, arr.toString()).apply()
        }.onFailure {
            LogRing.e("monitor", "event history not saved: ${it.javaClass.simpleName}")
        }
    }

    fun events(context: Context): List<MonitorEvent> = runCatching {
        val raw = p(context).getString(K_EVENTS, "") ?: ""
        if (raw.isBlank()) return@runCatching emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    MonitorEvent(
                        at = o.optLong("at", 0L),
                        hostId = o.optString("hostId", ""),
                        hostName = o.optString("hostName", ""),
                        kind = o.optString("kind", ""),
                        text = o.optString("text", ""),
                    )
                )
            }
        }
    }.onFailure {
        LogRing.w("monitor", "event history unreadable: ${it.javaClass.simpleName}")
    }.getOrDefault(emptyList())

    fun clearEvents(context: Context) {
        runCatching { p(context).edit().putString(K_EVENTS, "[]").apply() }
    }

    // ---- JSON mapping ------------------------------------------------------

    private fun hostToJson(h: MonitorHost): JSONObject = JSONObject()
        .put("id", h.id)
        .put("profileId", h.profileId)
        .put("name", h.name)
        .put("address4", h.address4)
        .put("address6", h.address6)
        .put("dnsName", h.dnsName)
        .put("description", h.description)
        .put("group", h.group)
        .put("method", h.method.name)
        .put("tcpPort", h.tcpPort)
        .put("intervalSec", h.intervalSec)
        .put("timeoutMs", h.timeoutMs)
        .put("attempts", h.attempts)
        .put("enabled", h.enabled)
        .put("notifyOnChange", h.notifyOnChange)

    private fun hostFromJson(o: JSONObject): MonitorHost {
        val d = MonitorHost(id = o.optString("id", ""), profileId = "", name = "")
        return MonitorHost(
            id = d.id,
            profileId = o.optString("profileId", ""),
            name = o.optString("name", d.id),
            address4 = o.optString("address4", ""),
            address6 = o.optString("address6", ""),
            dnsName = o.optString("dnsName", ""),
            description = o.optString("description", ""),
            group = o.optString("group", ""),
            method = runCatching { ProbeMethod.valueOf(o.optString("method", "ICMP")) }
                .getOrDefault(ProbeMethod.ICMP),
            tcpPort = o.optInt("tcpPort", 0),
            intervalSec = o.optInt("intervalSec", d.intervalSec),
            timeoutMs = o.optInt("timeoutMs", d.timeoutMs),
            attempts = o.optInt("attempts", d.attempts),
            enabled = o.optBoolean("enabled", true),
            notifyOnChange = o.optBoolean("notifyOnChange", false),
        )
    }

    private fun runtimeToJson(r: HostRuntime): JSONObject = JSONObject()
        .put("status", r.status.name)
        .put("lastRttMs", r.lastRttMs ?: JSONObject.NULL)
        .put("minRttMs", r.minRttMs ?: JSONObject.NULL)
        .put("maxRttMs", r.maxRttMs ?: JSONObject.NULL)
        .put("avgRttMs", r.avgRttMs ?: JSONObject.NULL)
        .put("successCount", r.successCount)
        .put("failCount", r.failCount)
        .put("lossPct", r.lossPct)
        .put("lastCheckAt", r.lastCheckAt)
        .put("lastChangeAt", r.lastChangeAt)
        .put("lastError", r.lastError)
        .put("consecutiveFails", r.consecutiveFails)
        .put("consecutiveOks", r.consecutiveOks)

    private fun runtimeFromJson(id: String, o: JSONObject): HostRuntime = HostRuntime(
        hostId = id,
        status = runCatching { HostStatus.valueOf(o.optString("status", "UNKNOWN")) }
            .getOrDefault(HostStatus.UNKNOWN),
        lastRttMs = if (o.isNull("lastRttMs")) null else o.optInt("lastRttMs"),
        minRttMs = if (o.isNull("minRttMs")) null else o.optInt("minRttMs"),
        maxRttMs = if (o.isNull("maxRttMs")) null else o.optInt("maxRttMs"),
        avgRttMs = if (o.isNull("avgRttMs")) null else o.optInt("avgRttMs"),
        successCount = o.optInt("successCount", 0),
        failCount = o.optInt("failCount", 0),
        lossPct = o.optInt("lossPct", 0),
        lastCheckAt = o.optLong("lastCheckAt", 0L),
        lastChangeAt = o.optLong("lastChangeAt", 0L),
        lastError = o.optString("lastError", ""),
        consecutiveFails = o.optInt("consecutiveFails", 0),
        consecutiveOks = o.optInt("consecutiveOks", 0),
    )

    private fun eventToJson(e: MonitorEvent): JSONObject = JSONObject()
        .put("at", e.at)
        .put("hostId", e.hostId)
        .put("hostName", e.hostName)
        .put("kind", e.kind)
        .put("text", e.text)
}
