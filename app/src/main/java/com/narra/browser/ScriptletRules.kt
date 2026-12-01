package com.narra.browser

/**
 * uBlock Origin の公開フィルターにある「スクリプトレット指定」(example.com##+js(名前, 引数…))のうち、
 * YouTube 向けのものだけを取り出す。Android に依存しないので、単体でテストできる。
 */
object ScriptletRules {
    class Rule(val hosts: List<String>, val name: String, val args: List<String>)

    private val LINE = Regex("^([^#!\\s][^#]*?)##\\+js\\((.*)\\)\\s*$")
    /** AdGuard 形式: example.com#%#//scriptlet('名前', '引数', …) */
    private val AG_LINE = Regex("^([^#!\\s][^#]*?)#%#//scriptlet\\((.*)\\)\\s*$")

    fun isYoutubeHost(h: String): Boolean =
        h == "youtube.com" || h.endsWith(".youtube.com") ||
            h == "youtube-nocookie.com" || h.endsWith(".youtube-nocookie.com") ||
            h == "youtubekids.com" || h.endsWith(".youtubekids.com") || h == "youtu.be"

    /** 引数を分ける。コンマは \, で書かれたものを除いて区切り。'…' "…" `…` で囲まれた引数は、その中のコンマを区切りとしない */
    fun splitArgs(s: String): List<String> {
        val out = ArrayList<String>()
        val n = s.length
        var i = 0
        while (i <= n) {
            var j = i
            while (j < n && s[j] == ' ') j++
            if (j < n && (s[j] == '\'' || s[j] == '"' || s[j] == '`')) {
                val q = s[j]
                var k = j + 1
                var found = -1
                while (k < n) {
                    if (s[k] == '\\') { k += 2; continue }
                    if (s[k] == q) {
                        var m = k + 1
                        while (m < n && s[m] == ' ') m++
                        if (m >= n || s[m] == ',') { found = k; break }
                    }
                    k++
                }
                if (found >= 0) {
                    out.add(s.substring(j + 1, found))
                    var m = found + 1
                    while (m < n && s[m] == ' ') m++
                    if (m >= n) break
                    i = m + 1
                    continue
                }
            }
            val sb = StringBuilder()
            var k = i
            while (k < n) {
                val c = s[k]
                if (c == '\\' && k + 1 < n && s[k + 1] == ',') { sb.append(','); k += 2; continue }
                if (c == ',') break
                sb.append(c)
                k++
            }
            out.add(sb.toString().trim())
            if (k >= n) break
            i = k + 1
        }
        return out
    }

    /** AdGuard 形式の引数を分ける。'…' または "…" で囲まれ、中の \' や \" は引用符そのもの。それ以外の \ は(正規表現のために)そのまま残す */
    fun splitAgArgs(s: String): List<String> {
        val out = ArrayList<String>()
        val n = s.length
        var i = 0
        while (i < n) {
            while (i < n && (s[i] == ' ' || s[i] == ',')) i++
            if (i >= n) break
            val c = s[i]
            if (c == '\'' || c == '"') {
                val sb = StringBuilder()
                var k = i + 1
                while (k < n) {
                    val d = s[k]
                    if (d == '\\' && k + 1 < n) {
                        if (s[k + 1] == c) { sb.append(c); k += 2; continue }
                        sb.append(d).append(s[k + 1]); k += 2; continue
                    }
                    if (d == c) break
                    sb.append(d)
                    k++
                }
                out.add(sb.toString())
                i = k + 1
            } else {
                var k = i
                while (k < n && s[k] != ',') k++
                out.add(s.substring(i, k).trim())
                i = k + 1
            }
        }
        return out
    }

    fun parse(text: String): List<Rule> {
        val out = ArrayList<Rule>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '!') continue
            val ag = !line.contains("##+js(") && line.contains("#%#//scriptlet(")
            if (!ag && !line.contains("##+js(")) continue
            val m = (if (ag) AG_LINE else LINE).find(line) ?: continue
            val hosts = m.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (hosts.none { !it.startsWith("~") && isYoutubeHost(it.lowercase()) }) continue
            val args = if (ag) splitAgArgs(m.groupValues[2]) else splitArgs(m.groupValues[2])
            if (args.isEmpty() || args[0].isEmpty()) continue
            out.add(Rule(hosts, args[0], args.drop(1)))
        }
        return out
    }

    private fun q(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '<' -> sb.append("\\u003c")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    /** 重複を除いて JSON にする: [{"h":[…],"n":"名前","a":[…]}, …] */
    fun toJson(rules: List<Rule>): String {
        val seen = HashSet<String>()
        val sb = StringBuilder("[")
        var first = true
        for (r in rules) {
            val key = r.hosts.joinToString(",") + "|" + r.name + "|" + r.args.joinToString("\u0001")
            if (!seen.add(key)) continue
            if (!first) sb.append(',')
            first = false
            sb.append("{\"h\":[").append(r.hosts.joinToString(",") { q(it) }).append("],\"n\":").append(q(r.name))
                .append(",\"a\":[").append(r.args.joinToString(",") { q(it) }).append("]}")
        }
        return sb.append(']').toString()
    }
}
