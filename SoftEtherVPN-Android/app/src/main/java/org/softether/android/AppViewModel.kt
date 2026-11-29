package org.softether.android

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Durable screen state and flows: profiles, the connection snapshot, traffic and
// profile CRUD. Compose screens keep only transient UI state (open menus, form
// drafts). Polling the engine happens here so every screen reads one snapshot
// instead of each of them calling into JNI on its own.
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Context get() = getApplication()

    // The IPv6 address the status line shows, as of the last logged poll. The status
    // reads it live from the session (acquiredIp6), which on some hubs can lose the
    // address when the Router Advertisement answer arrives piecemeal.
    private var loggedIp6 = ""

    val prefs = app.getSharedPreferences("profile", Context.MODE_PRIVATE)

    var entries by mutableStateOf(listOf<ProfileEntry>())
    var curId by mutableStateOf("")

    var cfg by mutableStateOf(SeConfig())

    // SoftEther core version, readable only after prepareAndInit
    var coreVer by mutableStateOf(SeNative.coreVersion)

    // ---- connection snapshot ------------------------------------------------
    var phase by mutableStateOf(VpnPhase.Disconnected)
    var statusText by mutableStateOf("")
    var lastError by mutableStateOf("")
    var retryInSec by mutableStateOf(0L)
    var activeProfileId by mutableStateOf("")
    var activeProfileLabel by mutableStateOf("")
    var tunnelIp4 by mutableStateOf("")
    var tunnelIp6 by mutableStateOf("")
    var tunnelDns by mutableStateOf(listOf<String>())
    var connectedForMs by mutableStateOf(0L)
    var traffic by mutableStateOf<TrafficMeter.Sample?>(null)
    var txRate by mutableStateOf(0L)
    var rxRate by mutableStateOf(0L)
    var trafficSource by mutableStateOf("")

    private var lastTrafficTx = 0L
    private var lastTrafficRx = 0L
    private var lastTrafficAt = 0L

    init {
        load()
    }

    // A profile owns exactly one inner MAC: mint it on first load (new profile, import,
    // or the first run after this update) and it never changes again, so the hub's DHCP
    // lease and the MAC-derived IPv6 link-local address stop moving per reconnect.
    private fun ensureInnerMac(c: SeConfig, id: String): SeConfig {
        if (c.macAddress.isNotEmpty() || c.randomMacPerConnect) return c

        val updated = c.copy(macAddress = newInnerMac())
        ProfileStore.putCfg(ctx, id, updated.toCfg())

        return updated
    }

    private fun load() {
        curId = ProfileStore.currentId(ctx)
        entries = ProfileStore.all(ctx)
        val saved = ProfileStore.loadCurrent(ctx)
        SeNative.prepareAndInit(ctx)
        coreVer = SeNative.coreVersion
        cfg = SeConfig.fromCfg(saved)
        cfg = ensureInnerMac(cfg, curId)
        // one-time migration: pre-vc30 builds kept app routing in app-level
        // prefs; adopt it unless the profile carries its own value
        val legacyMode = prefs.getString("appMode", "off") ?: "off"
        if (legacyMode != "off" && cfg.appMode == "off") {
            cfg = cfg.copy(appMode = legacyMode, appList = prefs.getString("appList", "") ?: "")
            ProfileStore.putCfg(ctx, curId, cfg.toCfg())
        }
        prefs.edit().remove("appMode").remove("appList").apply()

        viewModelScope.launch {
            while (true) {
                poll()
                delay(500)
            }
        }
    }

    private fun poll() {
        val h = SeNative.handle
        val neg = SeNative.negotiating
        val dl = SeNative.retryDeadlineMs
        val rem = if (dl > 0L) ((dl - SystemClock.elapsedRealtime() + 999) / 1000) else -1L
        val act = SeNative.activeProfileId
        val otherActive = act.isNotEmpty() && act != curId
        val ip4 = if (h != 0L) acquiredIp4(h) else ""
        val ip6 = if (h != 0L) acquiredIp6(h) else ""

        if (ip6 != loggedIp6) {
            Log.i("SETH", "status: IPv6 " + loggedIp6.ifEmpty { "(none)" } + " -> " +
                ip6.ifEmpty { "(none)" } + " (IPv4 " + ip4.ifEmpty { "(none)" } + ")")
            loggedIp6 = ip6
        }

        val runtime = VpnRuntime(
            handle = h,
            negotiating = neg,
            retryInSec = rem,
            lastError = SeNative.lastError,
            activeProfileId = act,
            currentProfileId = curId,
            ip4 = ip4,
            ip6 = ip6,
        )
        val newPhase = phaseOf(runtime)
        phase = newPhase
        statusText = when {
            otherActive -> {
                val label = labelOf(act)
                "Idle, connected profile \"$label\""
            }
            h != 0L -> statusLine(SeNative.nativeGetStatusText(h), ip4, ip6)
            neg.isNotEmpty() -> neg
            SeNative.lastError.isNotEmpty() ->
                if (rem > 0L) SeNative.lastError + " (next attempt in ${rem}s)"
                else SeNative.lastError
            else -> "Idle"
        }
        lastError = SeNative.lastError
        retryInSec = rem.coerceAtLeast(0L)
        activeProfileId = act
        activeProfileLabel = if (act.isNotEmpty()) labelOf(act) else ""
        tunnelIp4 = ip4
        tunnelIp6 = ip6
        tunnelDns = AppliedRoutes.current?.dns.orEmpty()
        connectedForMs = if (h != 0L && SeNative.connectedAtMs > 0L) {
            (SystemClock.elapsedRealtime() - SeNative.connectedAtMs).coerceAtLeast(0L)
        } else {
            0L
        }

        // Traffic is sampled from platform counters; the rate needs a long enough
        // window, so the 500 ms poll only recomputes it roughly once a second.
        val nowElapsed = SystemClock.elapsedRealtime()
        var sample = if (h != 0L) TrafficMeter.sample() else null
        if (h != 0L && sample == null) {
            // The engine publishes a session before it starts a new one after an
            // app restart; restart the baseline so the screen never shows stale bytes.
            TrafficMeter.beginSession()
            sample = TrafficMeter.sample()
        }
        traffic = sample
        if (sample == null) {
            txRate = 0L
            rxRate = 0L
            lastTrafficAt = 0L
        } else if (lastTrafficAt == 0L) {
            lastTrafficTx = sample.txBytes
            lastTrafficRx = sample.rxBytes
            lastTrafficAt = nowElapsed
        } else if (nowElapsed - lastTrafficAt >= 900L) {
            val dt = (nowElapsed - lastTrafficAt) / 1000.0
            txRate = (((sample.txBytes - lastTrafficTx).coerceAtLeast(0L)) / dt).toLong()
            rxRate = (((sample.rxBytes - lastTrafficRx).coerceAtLeast(0L)) / dt).toLong()
            lastTrafficTx = sample.txBytes
            lastTrafficRx = sample.rxBytes
            lastTrafficAt = nowElapsed
        }
        trafficSource = if (sample != null) TrafficMeter.sourceName() else ""
    }

    fun labelOf(id: String): String =
        entries.find { it.id == id }?.let { ProfileStore.displayName(it) }
            ?: ProfileStore.all(ctx).find { it.id == id }?.let { ProfileStore.displayName(it) }
            ?: id

    fun currentProfileLabel(): String = entries.find { it.id == curId }
        ?.let { ProfileStore.displayName(it) } ?: curId.ifEmpty { "Default" }

    fun effectiveCfg(): String = cfg.toCfg()

    // Applies a CFG text produced by another screen (routing) to the current
    // profile and persists it, keeping the profile editor in sync.
    fun adoptCfgText(text: String, reason: String = "") {
        if (text.isBlank()) return
        val parsed = runCatching { SeConfig.fromCfg(text) }.getOrNull() ?: return
        cfg = parsed
        if (curId.isNotEmpty()) ProfileStore.putCfg(ctx, curId, text)
        LogRing.i("profile", "configuration saved" + (if (reason.isEmpty()) "" else " ($reason)") +
            " for profile $curId")
    }

    // ---- profile CRUD -------------------------------------------------------
    // The editor works on its own draft and hands the result back here; the
    // current profile is reloaded afterwards so the connection screen and the
    // engine's next dial read the saved text.

    private fun loadProfileIntoUi(id: String) {
        val loaded = ensureInnerMac(
            runCatching {
                SeConfig.fromCfg(ProfileStore.cfgText(ctx, id))
            }.getOrDefault(SeConfig()),
            id,
        )
        cfg = loaded
    }

    fun switchProfile(id: String) {
        if (id == curId) return
        curId = id
        ProfileStore.save(ctx, entries, id)
        loadProfileIntoUi(id)
    }

    fun createProfile(cfgText: String, name: String, makeCurrent: Boolean = true): String {
        val id = ProfileStore.newId(ctx)
        ProfileStore.putCfg(ctx, id, cfgText)
        val parsed = runCatching { SeConfig.fromCfg(cfgText) }.getOrNull()
        val clean = sanitizeName(name)
        val updated = ProfileStore.all(ctx) +
            ProfileEntry(id, clean.ifEmpty { ProfileStore.defaultName(parsed?.user, parsed?.host) },
                clean.isNotEmpty())
        ProfileStore.save(ctx, updated, if (makeCurrent) id else curId)
        entries = updated
        if (makeCurrent) {
            curId = id
            loadProfileIntoUi(id)
        }
        return id
    }

    fun saveProfile(id: String, cfgText: String, name: String) {
        if (id.isEmpty() || cfgText.isEmpty()) return
        ProfileStore.putCfg(ctx, id, cfgText)
        val clean = sanitizeName(name)
        val parsed = runCatching { SeConfig.fromCfg(cfgText) }.getOrNull()
        val updated = ProfileStore.all(ctx).map {
            if (it.id == id) {
                it.copy(
                    name = clean.ifEmpty { ProfileStore.defaultName(parsed?.user, parsed?.host) },
                    custom = clean.isNotEmpty(),
                )
            } else {
                it
            }
        }
        ProfileStore.save(ctx, updated, curId)
        entries = updated
        if (id == curId) loadProfileIntoUi(id)
    }

    fun duplicateProfile(id: String): String? {
        val text = ProfileStore.cfgText(ctx, id)
        if (text.isEmpty()) return null
        val e = entries.find { it.id == id } ?: return null
        val cfg = runCatching { SeConfig.fromCfg(text) }.getOrNull()
        val base = if (e.custom) e.name else ProfileStore.defaultName(cfg?.user, cfg?.host)
        return createProfile(text, "$base copy", makeCurrent = false)
    }

    fun deleteProfile(id: String) {
        if (id.isEmpty()) return
        ProfileStore.removeCfg(ctx, id)
        val rest = ProfileStore.all(ctx).filter { it.id != id }
        if (rest.isEmpty()) {
            val e = ProfileEntry("p1", "Default", false)
            ProfileStore.save(ctx, listOf(e), "p1")
            entries = listOf(e)
            curId = "p1"
            loadProfileIntoUi("p1")
            return
        }
        val act = SeNative.activeProfileId
        val (ren, newCur) = ProfileStore.reindex(ctx, rest, if (curId == id) rest.first().id else curId)
        // the connected *other* profile may be renumbered by the survivor shift
        if (act.isNotEmpty()) {
            val k = rest.indexOfFirst { it.id == act }
            if (k >= 0) SeNative.activeProfileId = ren[k].id
        }
        entries = ren
        curId = newCur
        loadProfileIntoUi(newCur)
    }

    // swap a profile with its neighbour; indexes renumber 1..N
    fun moveProfile(id: String, delta: Int) {
        val sorted = ProfileStore.all(ctx)
        val i = sorted.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j < 0 || j >= sorted.size) return
        val swapped = sorted.toMutableList()
        val tmp = swapped[i]
        swapped[i] = swapped[j]
        swapped[j] = tmp
        val act = SeNative.activeProfileId
        val cur = curId
        val (ren, newCur) = ProfileStore.reindex(ctx, swapped, cur)
        if (act.isNotEmpty()) {
            val k = swapped.indexOfFirst { it.id == act }
            if (k >= 0) SeNative.activeProfileId = ren[k].id
        }
        entries = ren
        curId = newCur
        loadProfileIntoUi(newCur)
    }

    fun profileText(id: String): String = ProfileStore.cfgText(ctx, id)

    private fun sanitizeName(name: String): String =
        name.replace('\t', ' ').replace('\n', ' ').trim()

    // SAF OpenDocument result: read, validate, upgrade vc29-era routing markers.
    // Returns null and leaves a user-facing message in SeNative.lastError on failure.
    fun readImportedProfile(uri: Uri): Pair<String, String>? {
        val text = try {
            ctx.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            }?.removePrefix("\uFEFF")
        } catch (e: Exception) {
            null
        }
        val ok = text != null && try {
            !text.contains("declare") || SeNative.nativeCfgParse(text) != null
        } catch (e: Exception) {
            false
        }
        if (!ok || text == null) {
            SeNative.lastError = "Import failed: not a valid VPN account file"
            return null
        }
        val c = runCatching { SeConfig.fromCfg(text) }.getOrNull()
        // vc29 exports carried routing in "#AndroidApp…" comment markers;
        // upgrade such files into native AndroidOptions keys
        if (c != null && c.appMode == "off") {
            val am = Regex("^#AndroidAppMode=(allow|block)$", RegexOption.MULTILINE)
                .find(text)?.groupValues?.get(1)
            if (am != null) {
                val al = Regex("^#AndroidAppList=(.*)$", RegexOption.MULTILINE)
                    .find(text)?.groupValues?.get(1)?.trim().orEmpty()
                c.appMode = am
                c.appList = al
                return c.toCfg() to ProfileStore.defaultName(c.user, c.host)
            }
        }
        return text to ProfileStore.defaultName(c?.user, c?.host)
    }
}
