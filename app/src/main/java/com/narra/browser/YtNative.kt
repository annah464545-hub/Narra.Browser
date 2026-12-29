package com.narra.browser

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.UUID

/**
 * YouTube の「ネイティブ再生」。
 * YouTube のページ(広告の仕組みが動く)を通さず、アプリ用の YouTube 内部 API(visionOS クライアント)から
 * 動画の URL を直接もらい、アプリ内蔵のプレイヤー(NativePlayerActivity)で再生する。NewPipe と同じ考え方。
 * このクライアント名・バージョン・端末情報は、NewPipeExtractor v0.27.1 の値に合わせてある。YouTube 側の変更で、更新が必要になることがある。
 */
object YtNative {
    /** ページの JS からの呼び出しを、このアプリが注入したスクリプトだけに限るための合言葉(起動ごとに作り直す) */
    val token: String = UUID.randomUUID().toString()

    private const val CLIENT_VERSION = "1.04"
    private const val DEVICE_MODEL = "RealityDevice17,1"
    private const val OS_VERSION = "26.6.0.23O770"
    private const val OS_UA_VERSION = "26_6_0"
    const val USER_AGENT = "com.google.visionos.youtube/$CLIENT_VERSION($DEVICE_MODEL; U; CPU visionOS $OS_UA_VERSION like Mac OS X; JP)"
    private const val WEB_VERSION = "2.20260805.01.00"
    private const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val rnd = SecureRandom()
    private val ID_RE = Regex("^[A-Za-z0-9_-]{11}$")

    @Volatile var active = false

    // visitorData は、NewPipe と同じく1回の要求ごとに新しく取る(使い回すと「bot ではないことを確認」と断られやすい)。
    // 待ち時間を増やさないよう、次の1回分を先に取っておく
    @Volatile private var pre: String? = null
    @Volatile private var preAt = 0L
    @Volatile private var prefetching = false

    class VideoOpt(val height: Int, val url: String)
    class Sub(val url: String, val lang: String, val name: String, val auto: Boolean)

    /** 再生に使える URL の候補。内蔵プレイヤーが、うまくいかなければ次の候補に切り替える */
    class Resolved(
        val videoId: String,
        val title: String,
        val label: String,
        val videoOpts: List<VideoOpt>,   // 映像のみ(高い順)。音声と組み合わせる
        val audioUrl: String?,
        val muxedUrl: String?,           // 映像と音声が一体の1本
        val hlsUrl: String?,
        val live: Boolean,
        val subs: List<Sub>
    )

    /** 再生リスト/ミックスの並び(items と、その中の現在位置 sel)と、リスト外の自動再生の候補 */
    class Info(val items: List<String>, val sel: Int, val candidates: List<String>)

    /** 内蔵プレイヤーの経過メモ。戻ってきたとき、診断ログに出す */
    @Volatile var lastTrace: String = ""

    fun isId(s: String) = ID_RE.matches(s)

    /** YouTube の URL から動画 ID を取り出す(watch?v= / youtu.be/ / live/)。ショートは対象外 */
    fun idFromUrl(url: String): String? {
        return try {
            val u = android.net.Uri.parse(url)
            val host = (u.host ?: "").lowercase()
            val path = u.path ?: ""
            val id = when {
                host == "youtu.be" -> path.trim('/').substringBefore('/')
                path.startsWith("/live/") -> path.split('/').getOrNull(2) ?: ""
                path == "/watch" -> u.getQueryParameter("v") ?: ""
                else -> ""
            }
            if (isId(id)) id else null
        } catch (_: Exception) { null }
    }

    private fun randomString(n: Int): String {
        val sb = StringBuilder()
        repeat(n) { sb.append(ALPHABET[rnd.nextInt(ALPHABET.length)]) }
        return sb.toString()
    }

    private fun context(visitorData: String?): JSONObject {
        val client = JSONObject()
            .put("clientName", "VISIONOS")
            .put("clientVersion", CLIENT_VERSION)
            .put("clientScreen", "WATCH")
            .put("platform", "MOBILE")
        if (visitorData != null) client.put("visitorData", visitorData)
        client.put("deviceMake", "Apple")
            .put("deviceModel", DEVICE_MODEL)
            .put("osName", "visionOS")
            .put("osVersion", OS_VERSION)
            .put("hl", "ja-JP")
            .put("gl", "JP")
            .put("utcOffsetMinutes", 0)
        return JSONObject().put("client", client)
    }

    private fun body(visitorData: String?): JSONObject = JSONObject()
        .put("context", context(visitorData)
            .put("request", JSONObject().put("internalExperimentFlags", JSONArray()).put("useSsl", true))
            .put("user", JSONObject().put("lockedSafetyMode", false)))

    private fun post(url: String, json: JSONObject, headers: Map<String, String>): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept-Language", "ja-JP,ja;q=0.9")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw Exception("HTTP $code " + text.take(120))
            return text
        } finally {
            c.disconnect()
        }
    }

    private val visionHeaders = mapOf("User-Agent" to USER_AGENT, "X-Goog-Api-Format-Version" to "2")

    private fun fetchVisitor(): String {
        val text = post("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false", body(null), visionHeaders)
        val vd = JSONObject(text).optJSONObject("responseContext")?.optString("visitorData") ?: ""
        if (vd.isEmpty()) throw Exception("visitorData を取得できません")
        return vd
    }

    private fun prefetch() {
        if (prefetching) return
        prefetching = true
        Thread {
            try { val v = fetchVisitor(); pre = v; preAt = System.currentTimeMillis() } catch (_: Exception) { } finally { prefetching = false }
        }.start()
    }

    /** 先に取っておいたものがあれば使い(使ったら次の分を取り始める)、なければその場で取る */
    private fun takeVisitor(): String {
        val v = pre
        pre = null
        prefetch()
        if (v != null && System.currentTimeMillis() - preAt < 5 * 60 * 1000L) return v
        return fetchVisitor()
    }

    /** 再生を始める前に、通信の準備(visitorData の先取り)だけ済ませておく。再生開始を早くする */
    fun warmup() {
        if (pre == null || System.currentTimeMillis() - preAt > 4 * 60 * 1000L) prefetch()
    }

    private fun items(a: JSONArray?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        if (a == null) return out
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    private fun codecOf(mime: String): String = mime.substringAfter("codecs=\"", "").substringBefore('"')

    private fun textOf(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = o.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text") ?: "")
        return sb.toString()
    }

    /** 動画 ID から、再生に使う URL を取得する(通信するので、メインスレッドでは呼ばない) */
    fun resolve(videoId: String): Resolved {
        var cpn = ""
        var resp = JSONObject()
        for (attempt in 0..2) {
            cpn = randomString(16)
            val vd0 = if (attempt == 0) takeVisitor() else fetchVisitor()
            val b = body(vd0).put("videoId", videoId).put("cpn", cpn).put("contentCheckOk", true).put("racyCheckOk", true)
            resp = JSONObject(post("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false&t=" + randomString(12) + "&id=" + videoId, b, visionHeaders))
            val ps = resp.optJSONObject("playabilityStatus")
            val status = ps?.optString("status") ?: ""
            val reason = ps?.optString("reason") ?: ""
            if (status == "OK") break
            // 「bot ではないことを確認」と断られたときは、新しい visitorData で取り直す(最大2回)
            if (status == "LOGIN_REQUIRED" && reason.contains("bot", true) && attempt < 2) { Thread.sleep(300); continue }
            throw Exception("再生できない動画です(" + status + " " + reason + ")")
        }
        val vd = resp.optJSONObject("videoDetails") ?: throw Exception("動画情報がありません")
        if (vd.optString("videoId") != videoId) throw Exception("動画情報が一致しません")
        val title = vd.optString("title", "")
        val sd = resp.optJSONObject("streamingData") ?: throw Exception("配信情報がありません")
        val live = vd.optBoolean("isLive", false) || vd.optBoolean("isLiveContent", false) && sd.has("hlsManifestUrl")
        val hls = sd.optString("hlsManifestUrl", "")

        fun withCpn(u: String, len: String = "") = u + (if (u.contains('?')) "&" else "?") + "cpn=" + cpn +
            (if (len.isNotEmpty() && !u.contains("clen=")) "#cl=" + len else "")   // 大きさが URL に無いときは、区切って取るための目印を付ける

        // 字幕(NewPipe と同じく、要求済みの形式指定と翻訳指定を取り除いて ttml を指定する)
        val subs = ArrayList<Sub>()
        val tracks = resp.optJSONObject("captions")?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks")
        for (t in items(tracks)) {
            val base = t.optString("baseUrl"); val lang = t.optString("languageCode"); val vss = t.optString("vssId")
            if (base.isEmpty() || lang.isEmpty()) continue
            val clean = base.replace(Regex("&fmt=[^&]*"), "").replace(Regex("&tlang=[^&]*"), "")
            subs.add(Sub(clean + "&fmt=ttml", lang, textOf(t.optJSONObject("name")).ifEmpty { lang }, vss.startsWith("a.")))
        }

        if (live && hls.isNotEmpty()) return Resolved(videoId, title, "ライブ(HLS)", emptyList(), null, null, hls, true, subs)

        val adaptive = items(sd.optJSONArray("adaptiveFormats")).filter { it.optString("url").isNotEmpty() }
        val videoOpts = adaptive.filter {
            val m = it.optString("mimeType")
            m.startsWith("video/mp4") && codecOf(m).startsWith("avc1") && it.optInt("height") in 1..1080
        }.groupBy { it.optInt("height") }
            .map { (h, l) -> val f = l.maxByOrNull { it.optInt("bitrate") }!!; VideoOpt(h, withCpn(f.optString("url"), f.optString("contentLength"))) }
            .sortedByDescending { it.height }
        val audio = adaptive.filter {
            val m = it.optString("mimeType")
            m.startsWith("audio/mp4") && !it.optString("xtags").contains("drc") &&
                (it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) != false)
        }.maxByOrNull { it.optInt("bitrate") }
        val muxed = items(sd.optJSONArray("formats")).filter { it.optString("url").isNotEmpty() && it.optString("mimeType").startsWith("video/mp4") }
            .maxByOrNull { it.optInt("height") }
        val a = if (videoOpts.isNotEmpty() && audio != null) withCpn(audio.optString("url"), audio.optString("contentLength")) else null
        val m = muxed?.let { withCpn(it.optString("url"), it.optString("contentLength")) }
        val h = if (hls.isNotEmpty()) hls else null
        if ((videoOpts.isEmpty() || a == null) && m == null && h == null) throw Exception("使える配信形式がありません(adaptive=" + adaptive.size + ")")
        val label = (if (a != null) "分離 " + videoOpts.joinToString("/") { it.height.toString() } + "p" else "分離なし") +
            (if (m != null) " 一体あり" else " 一体なし") + (if (h != null) " HLS有" else " HLS無") + " 字幕" + subs.size
        return Resolved(videoId, title, label, if (a != null) videoOpts else emptyList(), a, m, h, false, subs)
    }

    private fun findString(o: Any?, key: String): String? {
        when (o) {
            is JSONObject -> {
                if (o.has(key) && o.opt(key) is String) return o.optString(key)
                val it = o.keys()
                while (it.hasNext()) findString(o.opt(it.next()), key)?.let { r -> return r }
            }
            is JSONArray -> for (i in 0 until o.length()) findString(o.opt(i), key)?.let { r -> return r }
        }
        return null
    }

    private fun collectIds(o: Any?, out: MutableSet<String>) {
        when (o) {
            is JSONObject -> {
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = o.opt(k)
                    if ((k == "videoId" || k == "contentId") && v is String && isId(v)) out.add(v) else collectIds(v, out)
                }
            }
            is JSONArray -> for (i in 0 until o.length()) collectIds(o.opt(i), out)
        }
    }

    /** 再生リスト/ミックスの並びと、YouTube の自動再生の候補を調べる */
    fun nextInfo(videoId: String, listId: String?): Info {
        val client = JSONObject().put("hl", "ja-JP").put("gl", "JP").put("clientName", "WEB").put("clientVersion", WEB_VERSION)
            .put("originalUrl", "https://www.youtube.com").put("platform", "DESKTOP").put("utcOffsetMinutes", 0)
        val b = JSONObject().put("context", JSONObject().put("client", client)
            .put("request", JSONObject().put("internalExperimentFlags", JSONArray()).put("useSsl", true))
            .put("user", JSONObject().put("lockedSafetyMode", false)))
            .put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
        if (!listId.isNullOrEmpty()) b.put("playlistId", listId)
        val text = post("https://www.youtube.com/youtubei/v1/next?prettyPrint=false", b, mapOf(
            "User-Agent" to WEB_UA, "Origin" to "https://www.youtube.com", "Referer" to "https://www.youtube.com",
            "X-YouTube-Client-Name" to "1", "X-YouTube-Client-Version" to WEB_VERSION))
        val tw = JSONObject(text).optJSONObject("contents")?.optJSONObject("twoColumnWatchNextResults")
        val renderers = items(tw?.optJSONObject("playlist")?.optJSONObject("playlist")?.optJSONArray("contents"))
            .mapNotNull { it.optJSONObject("playlistPanelVideoRenderer") }
        val ids = renderers.map { it.optString("videoId") }
        val sel = renderers.indexOfFirst { it.optBoolean("selected", false) }
        // 自動再生の候補(先頭)と、関連動画。再生済みを避けて選ぶため、複数を返す
        val cand = LinkedHashSet<String>()
        collectIds(tw?.optJSONObject("autoplay"), cand)
        collectIds(tw?.optJSONObject("secondaryResults"), cand)
        cand.remove(videoId)
        return Info(ids.filter { isId(it) }, if (sel >= 0) ids.take(sel).count { isId(it) } else -1, cand.toList())
    }

    private fun event(wv: WebView?, kind: String, msg: String) {
        if (wv == null) return
        Handler(Looper.getMainLooper()).post {
            try {
                wv.evaluateJavascript("window.__narraNativeEvent&&window.__narraNativeEvent(" + JSONObject.quote(kind) + "," + JSONObject.quote(msg) + ")", null)
            } catch (_: Exception) { }
        }
    }

    /** 内蔵プレイヤーを開く。動画の取得は、開いたプレイヤー側で行う(開始を早くするため) */
    fun launch(act: Activity, wv: WebView?, videoId: String, listId: String?, startSec: Int): Boolean {
        if (active || !isId(videoId)) return false
        active = true
        act.runOnUiThread {
            try {
                (act as? MainActivity)?.silenceWebMedia()
                act.startActivity(Intent(act, NativePlayerActivity::class.java)
                    .putExtra("id", videoId).putExtra("list", listId ?: "").putExtra("startMs", startSec.coerceAtLeast(0) * 1000L))
                event(wv, "start", videoId)
            } catch (e: Exception) {
                active = false
                event(wv, "end", "NOPLAY 画面を開けません: " + (e.message ?: ""))
            }
        }
        return true
    }

    /** ページの音を消して止める。内蔵プレイヤーの間に再生されても、すぐ止める */
    const val SILENCE_JS = "(function(){window.__narraKeep=0;window.__narraNative=1;" +
        "function q(m){if(!m||!m.pause)return;if(!m.muted){m.muted=true;m.__narraMuted=1}m.pause()}" +
        "if(!window.__narraGuard){window.__narraGuard=1;['play','playing'].forEach(function(n){" +
        "document.addEventListener(n,function(e){if(window.__narraNative)q(e.target)},true)})}" +
        "[].slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[]).forEach(q)})()"
    private const val RESTORE_JS = "(function(){window.__narraNative=0;" +
        "[].slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[])" +
        ".forEach(function(m){if(m.__narraMuted){m.muted=false;m.__narraMuted=0}})})()"

    /** 内蔵プレイヤーから戻ってきたとき、ページ側に知らせる */
    fun notifyEnd(wvs: List<WebView?>) {
        if (!active) return
        active = false
        val tr = lastTrace
        lastTrace = ""
        wvs.forEach { it?.evaluateJavascript(RESTORE_JS, null) }
        wvs.forEach { event(it, "end", tr) }
    }
}

/** ページの JS から、内蔵プレイヤーでの再生を頼むための橋渡し(合言葉が合わないものは無視する) */
class NativeBridge(private val act: Activity, private val wv: WebView) {
    @JavascriptInterface
    fun play(tok: String, videoId: String, listId: String, startSec: Int): Boolean {
        if (tok != YtNative.token || !YtNative.isId(videoId)) return false
        if (!wv.isShown) return false   // いま見えていない(裏の)タブからの依頼は受けない
        return YtNative.launch(act, wv, videoId, listId.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{2,64}$")) }, startSec)
    }
}
