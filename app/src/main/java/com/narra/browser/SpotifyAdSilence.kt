package com.narra.browser

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Spotify の広告の音声ファイルへの通信を、ごく短い無音の MP3 に差し替えます(広告の音声を、ダウンロードも再生もしない)。
 * 広告はほぼ一瞬で終わった扱いになるため、16倍速の早送りよりさらに速く次の曲へ進みます。
 *
 * 広告の音声かどうかの判定:
 *  1. 広告専用のホスト・パス(mp3-ad など)
 *  2. ページ内のスクリプト(SpotifyAds.kt の ID 収集)が、再生状態の通信から見つけた「広告のファイルID」を含む URL
 * 仕組み上、Spotify 側の仕様変更で、広告を見逃すことがあります(その場合は SpotifyAds.kt の早送りが働きます)。
 */
object SpotifyAdSilence {
    private const val MAX_IDS = 32
    private const val MIN_ID_LEN = 16
    private const val FRAMES = 6
    private const val FRAME_LEN = 417   // MPEG-1 Layer III / 128kbps / 44.1kHz / モノラル(パディング無し)

    private val lock = Any()
    private val ids = LinkedHashSet<String>()
    @Volatile private var idSnapshot: List<String> = emptyList()
    private val logLines = ArrayList<String>()

    /** 無音の MP3(約0.16秒)。先頭4バイトのヘッダだけ付けた、中身が空のフレームを並べたもの */
    private val silent: ByteArray by lazy {
        val b = ByteArray(FRAME_LEN * FRAMES)
        for (i in 0 until FRAMES) {
            val o = i * FRAME_LEN
            b[o] = 0xFF.toByte(); b[o + 1] = 0xFB.toByte(); b[o + 2] = 0x90.toByte(); b[o + 3] = 0xC4.toByte()
        }
        b
    }

    private val AD_HOST_PATH = listOf(
        "scdn.co/mp3-ad/", "/mp3-ad/", "mp3ad.scdn.co", "audio-ads.spotify.com",
        "adstudio-assets.scdn.co", "ads-akp.spotify.com", "ads-fa.spotify.com"
    )

    fun log(m: String) {
        synchronized(lock) {
            logLines.add(m)
            while (logLines.size > 60) logLines.removeAt(0)
        }
    }

    fun logText(): String = synchronized(lock) { logLines.joinToString("\n") }

    /** ページ側が見つけた広告のファイルIDを記録する(JSON 配列の文字列) */
    fun recordIds(list: List<String>) {
        var changed = false
        synchronized(lock) {
            for (raw in list) {
                val s = raw.trim()
                if (s.length < MIN_ID_LEN || s.length > 128) continue
                if (!s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }) continue
                val existed = ids.remove(s)
                ids.add(s)
                if (!existed) changed = true
            }
            while (ids.size > MAX_IDS) { val it = ids.iterator(); it.next(); it.remove() }
            if (changed) idSnapshot = ArrayList(ids)
        }
        if (changed) log("広告のファイルIDを記録 計" + idSnapshot.size + "件")
    }

    fun isAdUrl(url: String): Boolean {
        for (p in AD_HOST_PATH) if (url.contains(p)) return true
        val snap = idSnapshot
        for (id in snap) if (url.contains(id)) return true
        return false
    }

    /** 広告の音声へのリクエストなら無音の応答を返す(それ以外は null) */
    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        if (!isAdUrl(url)) return null
        val h = request.requestHeaders ?: emptyMap()
        val range = h.entries.firstOrNull { it.key.equals("Range", true) }?.value
        val origin = h.entries.firstOrNull { it.key.equals("Origin", true) }?.value
        val headers = HashMap<String, String>()
        if (origin != null) { headers["Access-Control-Allow-Origin"] = origin; headers["Access-Control-Allow-Credentials"] = "true"; headers["Vary"] = "Origin" }
        else headers["Access-Control-Allow-Origin"] = "*"
        headers["Accept-Ranges"] = "bytes"
        headers["Cache-Control"] = "no-store"
        val total = silent.size
        log("広告の音声を無音に差し替え " + url.substringBefore('?').takeLast(60) + (if (range != null) " range=$range" else ""))
        if (range != null && range.startsWith("bytes=")) {
            try {
                val parts = range.substring(6).split("-")
                val start = (parts[0].toLongOrNull() ?: 0L).coerceIn(0L, (total - 1).toLong()).toInt()
                val endReq = if (parts.size > 1 && parts[1].isNotEmpty()) parts[1].toLong() else (total - 1).toLong()
                val end = endReq.coerceIn(start.toLong(), (total - 1).toLong()).toInt()
                val body = silent.copyOfRange(start, end + 1)
                headers["Content-Range"] = "bytes $start-$end/$total"
                headers["Content-Length"] = body.size.toString()
                return WebResourceResponse("audio/mpeg", null, 206, "Partial Content", headers, ByteArrayInputStream(body))
            } catch (_: Exception) { }
        }
        headers["Content-Length"] = total.toString()
        return WebResourceResponse("audio/mpeg", null, 200, "OK", headers, ByteArrayInputStream(silent))
    }
}

/** ページのスクリプト(SpotifyAds.kt)から、広告のファイルIDを受け取る窓口(JS からは NarraSpotAd として見える) */
class SpotifyAdBridge {
    @android.webkit.JavascriptInterface
    fun recAdIds(json: String?) {
        if (json.isNullOrEmpty() || json.length > 20000) return
        try {
            val a = org.json.JSONArray(json)
            val list = ArrayList<String>(a.length())
            for (i in 0 until a.length()) list.add(a.optString(i, ""))
            SpotifyAdSilence.recordIds(list)
        } catch (_: Exception) { }
    }
}
