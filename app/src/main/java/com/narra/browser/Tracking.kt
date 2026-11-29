package com.narra.browser

import java.net.URLDecoder

/** URL からトラッキング用のパラメータを取り除く / AMPのキャッシュURLを通常のURLへ戻す(Android非依存) */
object Tracking {
    private val exact = hashSetOf(
        "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "gad_source", "gad_campaignid", "msclkid",
        "mc_eid", "mc_cid", "igshid", "igsh", "yclid", "ysclid", "twclid", "ttclid", "li_fat_id",
        "_hsenc", "_hsmi", "__hssc", "__hstc", "__hsfp", "hsctatracking", "mkt_tok", "vero_id", "wickedid",
        "s_cid", "_ga", "_gl", "ref_src", "ref_url", "fb_action_ids", "fb_action_types", "fb_source", "fb_ref",
        "rb_clickid", "sc_cid", "cmpid", "trk", "trkcampaign", "spm_id_from", "mibextid", "epik", "ocid", "ncid"
    )
    private val prefixes = listOf("utm_", "pk_", "mtm_", "hsa_", "oly_", "__cf_chl")
    private val hostSpecific = mapOf(
        "si" to listOf("youtube.com", "youtu.be", "open.spotify.com", "spotify.com"),
        "pp" to listOf("youtube.com"),
        "feature" to listOf("youtube.com", "youtu.be")
    )
    private val ampGoogle = Regex("^https?://(?:www\\.)?google\\.[a-z.]+/amp/s/(.+)$", RegexOption.IGNORE_CASE)
    private val ampCdn = Regex("^https?://[a-z0-9.\\-]+\\.cdn\\.ampproject\\.org/[cv]/s/(.+)$", RegexOption.IGNORE_CASE)

    private fun isTracking(key: String, host: String): Boolean {
        if (exact.contains(key)) return true
        for (p in prefixes) if (key.startsWith(p)) return true
        val hosts = hostSpecific[key] ?: return false
        return hosts.any { host == it || host.endsWith(".$it") }
    }

    fun clean(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val hashFirst = url.indexOf('#')
        if (hashFirst in 0 until q) return url      // #/route?x=1 のような、ハッシュの中の疑問符は触らない
        val frag = if (hashFirst >= 0) url.substring(hashFirst) else ""
        val queryEnd = if (hashFirst >= 0) hashFirst else url.length
        val query = url.substring(q + 1, queryEnd)
        val host = (FilterEngine.hostOf(url) ?: "").lowercase()
        val kept = ArrayList<String>()
        var removed = false
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val rawKey = part.substringBefore('=')
            val key = try { URLDecoder.decode(rawKey, "UTF-8") } catch (_: Exception) { rawKey }.lowercase()
            if (isTracking(key, host)) removed = true else kept.add(part)
        }
        if (!removed) return url
        return url.substring(0, q) + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + frag
    }

    /** AMPのキャッシュ(google.com/amp/s/…, *.cdn.ampproject.org/c/s/…)を、元のサイトのURLへ戻す */
    fun deAmpUrl(url: String): String {
        ampGoogle.find(url)?.let { return "https://" + it.groupValues[1] }
        ampCdn.find(url)?.let { return "https://" + it.groupValues[1] }
        return url
    }
}
