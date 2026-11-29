package com.narra.browser

import java.io.BufferedReader

/**
 * 広告ブロック用のフィルターエンジン(Adblock Plus 形式のフィルターの主要部分に対応)。
 * Android に依存しない純粋な Kotlin なので、単体でテストできる。
 *
 * 対応: ||domain^ / |先頭 / 末尾| / * / ^ / @@例外 / $third-party, $script, $image などの種類, $domain=
 * 要素の非表示: ##セレクタ / ドメイン##セレクタ
 * 非対応(読み飛ばす): 正規表現ルール、$redirect, $csp, $removeparam, 拡張セレクタ(:has-text など)、スクリプトレット
 */
class FilterEngine {
    companion object {
        const val T_SCRIPT = 1
        const val T_IMAGE = 2
        const val T_STYLE = 4
        const val T_XHR = 8
        const val T_SUBDOC = 16
        const val T_MEDIA = 32
        const val T_FONT = 64
        const val T_OTHER = 128
        const val T_ALL = 255

        private const val MAX_GENERIC_SELECTORS = 4000
        private val OPT_RE = Regex("^[~a-zA-Z0-9_=|.,\\-*/:]+$")
        private val TWO_LEVEL = hashSetOf(
            "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp", "ed.jp", "gr.jp", "lg.jp",
            "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au",
            "com.cn", "net.cn", "org.cn", "com.br", "co.kr", "or.kr", "co.nz", "com.tw",
            "com.hk", "co.in", "com.sg", "co.id", "com.mx", "com.tr", "co.za"
        )
        private val BAD_SELECTOR = listOf(
            ":-abp-", ":has-text(", ":xpath(", ":matches-css", ":contains(", ":upward(", ":remove(",
            ":nth-ancestor(", ":min-text-length(", ":watch-attr(", ":others(", "{", "+js("
        )

        fun hostOf(u: String): String? {
            val s = u.indexOf("://")
            if (s < 0) return null
            val i = s + 3
            var end = i
            while (end < u.length && u[end] != '/' && u[end] != '?' && u[end] != '#') end++
            var h = u.substring(i, end)
            val at = h.lastIndexOf('@')
            if (at >= 0) h = h.substring(at + 1)
            if (h.startsWith("[")) {
                val b = h.indexOf(']')
                return if (b > 0) h.substring(0, b + 1) else h
            }
            val c = h.indexOf(':')
            if (c >= 0) h = h.substring(0, c)
            return if (h.isEmpty()) null else h
        }

        /** 「同じサイト」かを判定するための、ざっくりとした登録ドメイン(example.co.jp など) */
        fun regDomain(host: String): String {
            if (host.isEmpty() || host.all { it.isDigit() || it == '.' || it == ':' || it == '[' || it == ']' }) return host
            val parts = host.split('.')
            if (parts.size <= 2) return host
            val last2 = parts[parts.size - 2] + "." + parts[parts.size - 1]
            return if (TWO_LEVEL.contains(last2) && parts.size >= 3) {
                parts[parts.size - 3] + "." + last2
            } else last2
        }

        private fun isTok(c: Char) = (c in 'a'..'z') || (c in '0'..'9') || c == '%'

        private fun tokensOf(u: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < u.length && out.size < 80) {
                if (isTok(u[i])) {
                    var j = i
                    while (j < u.length && isTok(u[j])) j++
                    if (j - i >= 3) out.add(u.substring(i, j))
                    i = j
                } else i++
            }
            return out
        }

        private fun pickToken(p: String, startAnchored: Boolean, endAnchored: Boolean): String? {
            var best: String? = null
            var i = 0
            while (i < p.length) {
                if (isTok(p[i])) {
                    var j = i
                    while (j < p.length && isTok(p[j])) j++
                    val before = if (i > 0) p[i - 1] != '*' else startAnchored
                    val after = if (j < p.length) p[j] != '*' else endAnchored
                    val b = best
                    if (before && after && j - i >= 3 && (b == null || j - i > b.length)) best = p.substring(i, j)
                    i = j
                } else i++
            }
            return best
        }

        private fun hostIs(h: String, d: String) = h == d || h.endsWith(".$d")
    }

    class Rule(
        private val pattern: String,
        private val anchorDomain: Boolean,
        private val anchorStart: Boolean,
        private val anchorEnd: Boolean,
        private val typeMask: Int,
        private val party: Int,            // 0=どちらも 1=サードパーティのみ 2=ファーストパーティのみ
        private val incDomains: Array<String>?,
        private val excDomains: Array<String>?
    ) {
        private val plain = !anchorDomain && !anchorStart && !anchorEnd && pattern.indexOf('*') < 0 && pattern.indexOf('^') < 0
        private val regex: Regex? by lazy(LazyThreadSafetyMode.PUBLICATION) { if (plain) null else buildRegex() }

        private fun buildRegex(): Regex {
            val sb = StringBuilder()
            if (anchorDomain) sb.append("^[a-z][a-z0-9+.\\-]*://(?:[^/?#]*\\.)?") else if (anchorStart) sb.append("^")
            for (c in pattern) {
                when (c) {
                    '*' -> sb.append(".*")
                    '^' -> sb.append("(?:[^a-z0-9_.%\\-]|$)")
                    else -> {
                        if ("\\.[]{}()+-?|$".indexOf(c) >= 0) sb.append('\\')
                        sb.append(c)
                    }
                }
            }
            if (anchorEnd) sb.append("$")
            return Regex(sb.toString())
        }

        fun matches(url: String, third: Boolean, pageHost: String?, type: Int): Boolean {
            if ((typeMask and type) == 0) return false
            if (party == 1 && !third) return false
            if (party == 2 && third) return false
            if (incDomains != null || excDomains != null) {
                val ph = pageHost ?: ""
                if (incDomains != null && incDomains.none { hostIs(ph, it) }) return false
                if (excDomains != null && excDomains.any { hostIs(ph, it) }) return false
            }
            return if (plain) url.contains(pattern) else regex!!.containsMatchIn(url)
        }
    }

    private val block = HashMap<String, ArrayList<Rule>>()
    private val blockNoToken = ArrayList<Rule>()
    private val allow = HashMap<String, ArrayList<Rule>>()
    private val allowNoToken = ArrayList<Rule>()
    private val genericSel = ArrayList<String>()
    private val domainSel = HashMap<String, ArrayList<String>>()
    private var genericJson: String? = null

    var ruleCount = 0
        private set
    var cosmeticCount = 0
        private set

    fun addLines(reader: BufferedReader) {
        var line = reader.readLine()
        while (line != null) {
            try { addLine(line) } catch (_: Exception) { }
            line = reader.readLine()
        }
    }

    fun addLine(raw: String) {
        val line = raw.trim()
        if (line.isEmpty() || line[0] == '!' || line[0] == '[') return
        if (line.contains("#@#") || line.contains("#?#") || line.contains("#\$#") || line.contains("#%#") || line.contains("#@\$#")) return
        val ci = line.indexOf("##")
        if (ci >= 0) {
            addCosmetic(line.substring(0, ci), line.substring(ci + 2))
            return
        }
        addNetwork(line)
    }

    private fun addCosmetic(domains: String, selector: String) {
        val sel = selector.trim()
        if (sel.isEmpty()) return
        for (b in BAD_SELECTOR) if (sel.contains(b)) return
        if (domains.isEmpty()) {
            if (genericSel.size < MAX_GENERIC_SELECTORS) { genericSel.add(sel); cosmeticCount++ }
            return
        }
        var any = false
        for (d in domains.split(',')) {
            val dd = d.trim().lowercase()
            if (dd.isEmpty() || dd.startsWith("~")) continue
            domainSel.getOrPut(dd) { ArrayList(2) }.add(sel)
            any = true
        }
        if (any) cosmeticCount++
    }

    private fun addNetwork(line: String) {
        var s = line
        var exception = false
        if (s.startsWith("@@")) { exception = true; s = s.substring(2) }
        var opts: String? = null
        val d = s.lastIndexOf('$')
        if (d >= 0) {
            val tail = s.substring(d + 1)
            if (OPT_RE.matches(tail)) { opts = tail; s = s.substring(0, d) }
        }
        var mask = 0
        var neg = 0
        var party = 0
        var inc: ArrayList<String>? = null
        var exc: ArrayList<String>? = null
        if (opts != null) {
            for (o in opts.split(',')) {
                val ov = o.trim()
                if (ov.isEmpty()) continue
                val negate = ov.startsWith("~")
                val body = if (negate) ov.substring(1) else ov
                val name = body.substringBefore('=').lowercase()
                val value = if (body.contains('=')) body.substringAfter('=') else ""
                val bit = when (name) {
                    "script" -> T_SCRIPT
                    "image" -> T_IMAGE
                    "stylesheet", "css" -> T_STYLE
                    "xmlhttprequest", "xhr" -> T_XHR
                    "subdocument", "frame" -> T_SUBDOC
                    "media" -> T_MEDIA
                    "font" -> T_FONT
                    "other", "object", "ping", "websocket", "webrtc" -> T_OTHER
                    else -> 0
                }
                if (bit != 0) {
                    if (negate) neg = neg or bit else mask = mask or bit
                    continue
                }
                when (name) {
                    "third-party", "3p" -> party = if (negate) 2 else 1
                    "first-party", "1p" -> party = if (negate) 1 else 2
                    "domain" -> {
                        for (dm in value.split('|')) {
                            val x = dm.trim().lowercase()
                            if (x.isEmpty()) continue
                            if (x.startsWith("~")) { if (exc == null) exc = ArrayList(); exc.add(x.substring(1)) }
                            else { if (inc == null) inc = ArrayList(); inc.add(x) }
                        }
                    }
                    "match-case", "important", "all" -> { }
                    else -> return   // 未対応のオプション(popup, csp, redirect, removeparam など)は、ルールごと読み飛ばす
                }
            }
        }
        val finalMask = (if (mask == 0) T_ALL else mask) and neg.inv()
        if (finalMask == 0) return

        var p = s
        var aDomain = false
        var aStart = false
        var aEnd = false
        if (p.startsWith("||")) { aDomain = true; p = p.substring(2) } else if (p.startsWith("|")) { aStart = true; p = p.substring(1) }
        if (p.endsWith("|")) { aEnd = true; p = p.substring(0, p.length - 1) }
        if (p.isEmpty() || p == "*") return
        if (p.length > 2 && p.startsWith("/") && p.endsWith("/") && p.any { "\\()[]{}+|".indexOf(it) >= 0 }) return  // 正規表現ルール
        p = p.lowercase()

        val rule = Rule(p, aDomain, aStart, aEnd, finalMask, party, inc?.toTypedArray(), exc?.toTypedArray())
        val tok = pickToken(p, aDomain || aStart, aEnd)
        if (tok == null) {
            (if (exception) allowNoToken else blockNoToken).add(rule)
        } else {
            (if (exception) allow else block).getOrPut(tok) { ArrayList(2) }.add(rule)
        }
        ruleCount++
    }

    private fun find(
        map: HashMap<String, ArrayList<Rule>>, noTok: ArrayList<Rule>, u: String, toks: List<String>,
        third: Boolean, pageHost: String?, type: Int
    ): Boolean {
        for (t in toks) {
            val l = map[t] ?: continue
            for (r in l) if (r.matches(u, third, pageHost, type)) return true
        }
        for (r in noTok) if (r.matches(u, third, pageHost, type)) return true
        return false
    }

    /** url をブロックするか。type は T_* の組み合わせ(種類が不明なときは、可能性のある種類を全部足して渡す) */
    fun shouldBlock(url: String, pageHost: String?, type: Int): Boolean {
        if (ruleCount == 0) return false
        val u = url.lowercase()
        val reqHost = hostOf(u) ?: return false
        val ph = pageHost?.lowercase()
        val third = ph != null && regDomain(reqHost) != regDomain(ph)
        val toks = tokensOf(u)
        if (!find(block, blockNoToken, u, toks, third, ph, type)) return false
        return !find(allow, allowNoToken, u, toks, third, ph, type)
    }

    private fun jsonArray(items: List<String>): String {
        val sb = StringBuilder("[")
        for ((i, s) in items.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append('"')
            for (c in s) {
                when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '<' -> sb.append("\\u003c")
                    else -> sb.append(c)
                }
            }
            sb.append('"')
        }
        return sb.append(']').toString()
    }

    /** そのサイトで要素(広告枠)を隠すためのスクリプト。何も無ければ null */
    fun cosmeticJs(host: String): String? {
        val h = host.lowercase()
        val sels = ArrayList<String>()
        val labels = h.split('.')
        for (k in 0 until labels.size - 1) {
            val dom = labels.drop(k).joinToString(".")
            domainSel[dom]?.let { sels.addAll(it) }
        }
        if (genericSel.isEmpty() && sels.isEmpty()) return null
        var g = genericJson
        if (g == null) { g = jsonArray(genericSel); genericJson = g }
        return "(function(){if(window.__narraCss)return;try{var st=document.createElement('style');" +
            "(document.head||document.documentElement).appendChild(st);window.__narraCss=1;" +
            "var a=" + g + ".concat(" + jsonArray(sels) + ");var sh=st.sheet;" +
            "for(var i=0;i<a.length;i++){try{sh.insertRule(a[i]+'{display:none!important}',sh.cssRules.length);}catch(e){}}" +
            "}catch(e){}})();"
    }
}
