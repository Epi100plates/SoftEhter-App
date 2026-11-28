package org.softether.android

import java.math.BigInteger

// Routing domain model and the pure logic behind the routing screen: mode
// mapping onto the profile's route fields, CIDR validation/normalisation, and
// the checks the screen shows next to the rows. Nothing here touches Android,
// so the JVM unit tests exercise exactly what the screen runs.

enum class RouteMode(val label: String, val hint: String) {
    AUTO(
        "Automatic",
        "The hub decides: the interface installs the default route plus every classless " +
            "static route DHCP option 121 hands out (and the RA prefix for IPv6).",
    ),
    FULL_TUNNEL(
        "Full tunnel",
        "Everything goes through the tunnel: the default route is set explicitly and no " +
            "prefix is bypassed.",
    ),
    SPLIT(
        "Split tunnel",
        "Only the routes listed below go through the tunnel; all other traffic keeps using " +
            "the phone's own network.",
    ),
    MANUAL(
        "Manual",
        "No automatic routes and nothing listed yet: no traffic is routed through the tunnel " +
            "until you add a route.",
    ),
    MIXED(
        "Mixed",
        "Automatic routes stay on and your own routes and bypassed prefixes are added on top.",
    ),
}

data class RouteRow(
    val id: String,
    val cidr: String,
    val label: String = "",
    val description: String = "",
    val active: Boolean = true,
    val v6: Boolean = false,
)

enum class RouteSeverity { ERROR, WARNING }

data class RouteIssue(val severity: RouteSeverity, val cidr: String, val message: String)

// ---- pure CIDR parsing/formatting -------------------------------------------

private const val BITS4 = 32
private const val BITS6 = 128

// A parsed "addr/prefix" with the network address already masked.
private class Cidr(val addr: BigInteger, val plen: Int, val v6: Boolean) {
    val bits: Int get() = if (v6) BITS6 else BITS4

    val masked: BigInteger
        get() = if (plen == 0) BigInteger.ZERO
        else addr.shiftRight(bits - plen).shiftLeft(bits - plen)

    // canonical text: mask applied, IPv6 compressed and lowercase
    val text: String get() = fmtAddr(masked, v6) + "/" + plen

    fun net(): Net46 = Net46(masked, plen, bits)
}

private fun fmtV4(bi: BigInteger): String {
    val sb = StringBuilder()
    for (i in 0 until 4) {
        if (i > 0) sb.append('.')
        sb.append(bi.shiftRight(8 * (3 - i)).and(BigInteger.valueOf(0xFF)).toInt())
    }
    return sb.toString()
}

// RFC 5952 style: lowercase, no leading zeros, longest run (>= 2) of zero
// groups compressed, leftmost run on a tie.
private fun fmtV6(bi: BigInteger): String {
    val g = IntArray(8) { i -> bi.shiftRight(16 * (7 - i)).and(BigInteger.valueOf(0xFFFF)).toInt() }
    var bestStart = -1
    var bestLen = 0
    var i = 0
    while (i < 8) {
        if (g[i] == 0) {
            var j = i
            while (j < 8 && g[j] == 0) j++
            if (j - i > bestLen) {
                bestLen = j - i
                bestStart = i
            }
            i = j
        } else {
            i++
        }
    }
    val hex = g.map { Integer.toHexString(it) }
    if (bestLen < 2) return hex.joinToString(":")
    return hex.subList(0, bestStart).joinToString(":") + "::" +
        hex.subList(bestStart + bestLen, 8).joinToString(":")
}

private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

private fun parseV4(s: String): BigInteger? {
    val parts = s.split('.')
    if (parts.size != 4) return null
    var bi = BigInteger.ZERO
    for (p in parts) {
        if (p.isEmpty() || p.length > 3 || p.any { it !in '0'..'9' }) return null
        // leading zeros are ambiguous ("010" is octal to some resolvers)
        if (p.length > 1 && p[0] == '0') return null
        val v = p.toInt()
        if (v > 255) return null
        bi = bi.shiftLeft(8).or(BigInteger.valueOf(v.toLong()))
    }
    return bi
}

private fun parseV6Groups(part: String): List<Int>? {
    if (part.isEmpty()) return emptyList()
    val toks = part.split(':')
    val out = ArrayList<Int>(toks.size)
    for ((i, g) in toks.withIndex()) {
        if (g.isEmpty()) return null
        if (i == toks.size - 1 && g.contains('.')) {
            // embedded IPv4 tail, e.g. "::ffff:192.0.2.1"
            val v4 = parseV4(g) ?: return null
            out.add(v4.shiftRight(16).and(BigInteger.valueOf(0xFFFF)).toInt())
            out.add(v4.and(BigInteger.valueOf(0xFFFF)).toInt())
        } else {
            if (g.length > 4 || !g.all(::isHex)) return null
            out.add(g.toInt(16))
        }
    }
    return out
}

private fun parseV6(s: String): BigInteger? {
    var t = s
    val pct = t.indexOf('%')
    if (pct >= 0) t = t.substring(0, pct) // zone id
    if (t.isEmpty()) return null
    val parts = t.split("::")
    if (parts.size > 2) return null
    val left = parseV6Groups(parts[0]) ?: return null
    val right = if (parts.size == 2) (parseV6Groups(parts[1]) ?: return null) else emptyList()
    val groups: List<Int> = if (parts.size == 2) {
        // "::" must stand for at least one group
        if (left.size + right.size > 7) return null
        left + List(8 - left.size - right.size) { 0 } + right
    } else {
        if (left.size != 8) return null
        left
    }
    var bi = BigInteger.ZERO
    for (gr in groups) bi = bi.shiftLeft(16).or(BigInteger.valueOf(gr.toLong()))
    return bi
}

private fun fmtAddr(bi: BigInteger, v6: Boolean): String = if (v6) fmtV6(bi) else fmtV4(bi)

private fun parseCidrInner(text: String): Cidr? {
    val e = text.trim()
    if (e.isEmpty()) return null
    val sl = e.indexOf('/')
    val addrStr = (if (sl >= 0) e.substring(0, sl) else e).trim()
    if (addrStr.isEmpty()) return null
    val v6 = addrStr.contains(':')
    val bits = if (v6) BITS6 else BITS4
    val plen = if (sl < 0) {
        bits // bare address is a host route, same as the engine's parseNetList
    } else {
        val ps = e.substring(sl + 1).trim()
        if (ps.isEmpty() || ps.length > 3 || ps.any { it !in '0'..'9' }) return null
        ps.toInt()
    }
    if (plen < 0 || plen > bits) return null
    val a = (if (v6) parseV6(addrStr) else parseV4(addrStr)) ?: return null
    return Cidr(a, plen, v6)
}

// Narrowed net for a route entry; used by the screen's automatic-route preview.
internal fun net46Of(text: String): Net46? = parseCidrInner(text)?.net()

object RouteRules {
    // null when the text is a usable CIDR for the family; the message is shown
    // verbatim under the dialog's address field.
    fun validateCidr(text: String, v6: Boolean): String? {
        val e = text.trim()
        val fam = if (v6) "IPv6" else "IPv4"
        if (e.isEmpty()) return "$fam network is required."
        val slash = e.indexOf('/')
        if (slash >= 0 && e.indexOf('/', slash + 1) >= 0) return "Only one '/' is allowed."
        val addrStr = (if (slash >= 0) e.substring(0, slash) else e).trim()
        if (addrStr.isEmpty()) return "Network address is missing."
        val bits = if (v6) BITS6 else BITS4
        val ok = (if (v6) parseV6(addrStr) else parseV4(addrStr)) != null
        if (!ok) {
            val otherFamily = if (v6) parseV4(addrStr) != null else parseV6(addrStr) != null
            return if (otherFamily) {
                "That is an ${if (v6) "IPv4" else "IPv6"} address; this row is $fam."
            } else {
                "Not a valid $fam address."
            }
        }
        if (slash >= 0) {
            val ps = e.substring(slash + 1).trim()
            if (ps.isEmpty()) return "Prefix length is missing (0-$bits)."
            if (ps.length > 3 || ps.any { it !in '0'..'9' }) {
                return "Prefix length must be a number between 0 and $bits."
            }
            if (ps.toInt() > bits) return "Prefix length must be between 0 and $bits."
        }
        return null
    }

    // (network address, prefix length) in canonical form; null when unparsable
    fun parseCidr(text: String): Pair<String, Int>? {
        val c = parseCidrInner(text) ?: return null
        return fmtAddr(c.masked, c.v6) to c.plen
    }

    fun normalizeCidr(text: String): String? = parseCidrInner(text)?.text

    // CFG field text -> canonical entries of one family; blanks and entries the
    // engine would silently drop are skipped, order and duplicates are kept.
    fun parseList(s: String, v6: Boolean): List<String> {
        val out = ArrayList<String>()
        for (raw in s.split(',', ';', ' ', '\n', '\r', '\t')) {
            val e = raw.trim()
            if (e.isEmpty()) continue
            val c = parseCidrInner(e) ?: continue
            if (c.v6 != v6) continue
            out.add(c.text)
        }
        return out
    }

    // CFG field text for the rows that are routed through the tunnel
    fun joinList(rows: List<RouteRow>): String = joinCidrs(rows.filter { it.active })

    private fun joinCidrs(rows: List<RouteRow>): String =
        rows.mapNotNull { parseCidrInner(it.cidr)?.text }.joinToString(",")

    // Everything the screen flags next to the rows. Only routed rows take part;
    // a bypassed prefix is an exclusion, overlapping it is the whole point.
    fun conflicts(
        rows: List<RouteRow>,
        vpnAddressV4: String?,
        vpnAddressV6: String?,
    ): List<RouteIssue> {
        val routed = rows.filter { it.active }.mapNotNull { r ->
            parseCidrInner(r.cidr)?.let { r to it }
        }
        val issues = ArrayList<RouteIssue>()

        // duplicates: two entries that normalise to the same prefix
        val counts = LinkedHashMap<String, Int>()
        for ((_, c) in routed) counts[c.text] = (counts[c.text] ?: 0) + 1
        for ((cidr, n) in counts) {
            if (n > 1) issues.add(RouteIssue(RouteSeverity.ERROR, cidr, "Duplicate route (listed $n times)."))
        }

        // containment: a wider route already carries the narrower one
        for (i in routed.indices) {
            for (j in i + 1 until routed.size) {
                val (ca, cb) = routed[i].second to routed[j].second
                if (ca.v6 != cb.v6 || ca.text == cb.text) continue
                if (!netOverlaps(ca.net(), cb.net())) continue
                val wider = if (ca.plen < cb.plen) ca else cb
                val inner = if (ca.plen < cb.plen) cb else ca
                issues.add(
                    RouteIssue(RouteSeverity.WARNING, inner.text, "Already covered by ${wider.text}."),
                )
            }
        }

        // default route = every packet through the tunnel
        for ((_, c) in routed) {
            if (c.plen != 0) continue
            issues.add(
                RouteIssue(
                    RouteSeverity.WARNING,
                    c.text,
                    "Default route: all traffic goes through the tunnel (full tunnel).",
                ),
            )
        }

        val vpn4 = vpnNet(vpnAddressV4, false)
        val vpn6 = vpnNet(vpnAddressV6, true)
        for ((_, c) in routed) {
            val vpn = (if (c.v6) vpn6 else vpn4) ?: continue
            val vpnText = fmtAddr(vpn.addr, c.v6) + "/" + vpn.plen
            val net = c.net()
            when {
                c.text == vpnText -> issues.add(
                    RouteIssue(
                        RouteSeverity.WARNING,
                        c.text,
                        "Same as the VPN's own subnet ($vpnText); the interface already carries it.",
                    ),
                )
                netContains(net, vpn) -> issues.add(
                    RouteIssue(
                        RouteSeverity.WARNING,
                        c.text,
                        "Covers the VPN's own subnet ($vpnText); hub-side hosts may become unreachable.",
                    ),
                )
            }
        }

        // one issue per (cidr, message), errors first
        val seen = LinkedHashSet<String>()
        return issues
            .filter { seen.add(it.severity.name + "|" + it.cidr + "|" + it.message) }
            .sortedBy { it.severity.ordinal }
    }

    private fun vpnNet(addr: String?, v6: Boolean): Net46? {
        val c = addr?.let { parseCidrInner(it) } ?: return null
        if (c.v6 != v6) return null
        // A bare lease address ("10.0.0.5") or a host-length one ("/32") still
        // describes the subnet the hub handed out, not a single host.
        val plen = if (c.plen == c.bits) (if (v6) 64 else 24) else c.plen
        return Net46(
            if (plen == 0) BigInteger.ZERO else c.addr.shiftRight(c.bits - plen).shiftLeft(c.bits - plen),
            plen,
            c.bits,
        )
    }

    fun modeOf(cfg: SeConfig): RouteMode {
        val man4 = parseList(cfg.manualRoutes4, false)
        val man6 = parseList(cfg.manualRoutes6, true)
        val ign4 = parseList(cfg.ignoreRoutes4, false)
        val ign6 = parseList(cfg.ignoreRoutes6, true)
        val defaultManual = { list: List<String>, v6: Boolean ->
            list.any { (parseCidrInner(it)?.plen ?: -1) == 0 && it.contains(if (v6) ':' else '.') }
        }
        if ((!cfg.routesAuto4 && defaultManual(man4, false)) ||
            (!cfg.routesAuto6 && defaultManual(man6, true))
        ) {
            return RouteMode.FULL_TUNNEL
        }
        if (cfg.routesAuto4 && cfg.routesAuto6) {
            return if (man4.isEmpty() && man6.isEmpty() && ign4.isEmpty() && ign6.isEmpty()) {
                RouteMode.AUTO
            } else {
                RouteMode.MIXED
            }
        }
        return if (man4.isNotEmpty() || man6.isNotEmpty()) RouteMode.SPLIT else RouteMode.MANUAL
    }

    fun applyMode(cfg: SeConfig, mode: RouteMode): SeConfig = when (mode) {
        RouteMode.AUTO -> cfg.copy(
            routesAuto4 = true,
            routesAuto6 = true,
            manualRoutes4 = "",
            manualRoutes6 = "",
            ignoreRoutes4 = "",
            ignoreRoutes6 = "",
        )
        // An explicit default route is what the engine turns into a full tunnel
        // when automatic routes are off; keeping it in the manual list is also
        // what makes modeOf() report FULL_TUNNEL back.
        RouteMode.FULL_TUNNEL -> {
            val manual6 = if (cfg.useIpv6 && !cfg.routesAuto6) {
                val listed = parseList(cfg.manualRoutes6, true)
                if (listed.contains("::/0")) listed else listOf("::/0") + listed
            } else {
                null
            }
            cfg.copy(
                routesAuto4 = false,
                manualRoutes4 = "0.0.0.0/0",
                manualRoutes6 = manual6?.joinToString(",") ?: cfg.manualRoutes6,
                ignoreRoutes4 = "",
                ignoreRoutes6 = "",
            )
        }
        RouteMode.SPLIT, RouteMode.MANUAL -> cfg.copy(
            routesAuto4 = false,
            routesAuto6 = false,
            ignoreRoutes4 = "",
            ignoreRoutes6 = "",
        )
        RouteMode.MIXED -> cfg.copy(routesAuto4 = true, routesAuto6 = true)
    }

    // Routed rows come from the manual list, bypassed rows from the ignore list:
    // the CFG has exactly those two fields per family, and a bypassed prefix is
    // the only persisted form of "kept, but not routed".
    fun rowsOf(cfg: SeConfig, v6: Boolean): List<RouteRow> {
        val manual = parseList(if (v6) cfg.manualRoutes6 else cfg.manualRoutes4, v6)
        val ignored = parseList(if (v6) cfg.ignoreRoutes6 else cfg.ignoreRoutes4, v6)
        val fam = if (v6) "v6" else "v4"
        val out = ArrayList<RouteRow>(manual.size + ignored.size)
        manual.forEachIndexed { i, c -> out.add(RouteRow("$fam-m$i-$c", c, v6 = v6)) }
        ignored.forEachIndexed { i, c -> out.add(RouteRow("$fam-x$i-$c", c, active = false, v6 = v6)) }
        return out
    }

    fun withRows(cfg: SeConfig, v6: Boolean, rows: List<RouteRow>): SeConfig {
        val fam = rows.filter { it.v6 == v6 }
        val routed = joinCidrs(fam.filter { it.active })
        val bypassed = joinCidrs(fam.filter { !it.active })
        return if (v6) {
            cfg.copy(manualRoutes6 = routed, ignoreRoutes6 = bypassed)
        } else {
            cfg.copy(manualRoutes4 = routed, ignoreRoutes4 = bypassed)
        }
    }
}

// Whether the running interface really carries a row. A row is only reported as
// applied when a snapshot exists, that snapshot was taken from this very route
// configuration, and the prefix is in the corresponding list.
object RouteApplied {
    fun status(
        rows: List<RouteRow>,
        cfg: SeConfig,
        snapshot: AppliedRoutes.Snapshot?,
    ): Map<String, Boolean> {
        val out = LinkedHashMap<String, Boolean>()
        if (snapshot == null || !matches(snapshot, cfg)) {
            rows.forEach { out[it.id] = false }
            return out
        }
        val routed4 = keys(snapshot.routedV4) + keys(snapshot.manualV4)
        val routed6 = keys(snapshot.routedV6) + keys(snapshot.manualV6)
        val ignored4 = keys(snapshot.ignoredV4)
        val ignored6 = keys(snapshot.ignoredV6)
        for (r in rows) {
            val key = parseCidrInner(r.cidr)?.text
            out[r.id] = key != null && (
                if (r.active) key in (if (r.v6) routed6 else routed4)
                else key in (if (r.v6) ignored6 else ignored4)
                )
        }
        return out
    }

    // The snapshot describes the interface as configured, so it has to agree with
    // the profile on every route field before any row may be called applied.
    private fun matches(s: AppliedRoutes.Snapshot, cfg: SeConfig): Boolean =
        s.autoV4 == cfg.routesAuto4 &&
            s.autoV6 == cfg.routesAuto6 &&
            keys(s.manualV4) == RouteRules.parseList(cfg.manualRoutes4, false).toSet() &&
            keys(s.manualV6) == RouteRules.parseList(cfg.manualRoutes6, true).toSet() &&
            keys(s.ignoredV4) == RouteRules.parseList(cfg.ignoreRoutes4, false).toSet() &&
            keys(s.ignoredV6) == RouteRules.parseList(cfg.ignoreRoutes6, true).toSet()

    private fun keys(list: List<String>): Set<String> =
        list.mapNotNull { parseCidrInner(it)?.text }.toSet()
}
