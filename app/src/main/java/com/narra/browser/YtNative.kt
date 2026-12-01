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
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val MAX_HEIGHT = 1080
    private val rnd = SecureRandom()
    private val ID_RE = Regex("^[A-Za-z0-9_-]{11}$")

    @Volatile var busy = false
    @Volatile var active = false

    @Volatile private var visitor: String? = null
    @Volatile private var visitorAt = 0L

    /** 再生に使える URL の候補。内蔵プレイヤーが、うまくいかなければ次の候補に切り替える */
    class Resolved(
        val title: String,
        val label: String,
        val videoUrl: String?,     // 映像のみ(音声と組み合わせる)
        val audioUrl: String?,
        val muxedUrl: String?,     // 映像と音声が一体の1本
        val hlsUrl: String?,
        val live: Boolean
    )

    /** 内蔵プレイヤーの経過メモ。戻ってきたとき、診断ログに出す */
    @Volatile var lastTrace: String = ""

    fun isId(s: String) = ID_RE.matches(s)

    /** YouTube の URL から動画 ID を取り出す(watch?v= / youtu.be/ / shorts/ / live/ / embed/) */
    fun idFromUrl(url: String): String? {
        return try {
            val u = android.net.Uri.parse(url)
            val host = (u.host ?: "").lowercase()
            val path = u.path ?: ""
            val id = when {
                host == "youtu.be" -> path.trim('/').substringBefore('/')
                path.startsWith("/shorts/") || path.startsWith("/live/") || path.startsWith("/embed/") -> path.split('/').getOrNull(2) ?: ""
                else -> u.getQueryParameter("v") ?: ""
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
        return JSONObject()
            .put("client", client)
    }

    private fun body(visitorData: String?): JSONObject = JSONObject()
        .put("context", context(visitorData)
            .put("request", JSONObject().put("internalExperimentFlags", JSONArray()).put("useSsl", true))
            .put("user", JSONObject().put("lockedSafetyMode", false)))

    private fun post(url: String, json: JSONObject): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("X-Goog-Api-Format-Version", "2")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept-Language", "ja-JP,ja;q=0.9")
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

    private fun visitorData(): String {
        val v = visitor
        if (v != null && System.currentTimeMillis() - visitorAt < 30 * 60 * 1000L) return v
        val text = post("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false", body(null))
        val vd = JSONObject(text).optJSONObject("responseContext")?.optString("visitorData") ?: ""
        if (vd.isEmpty()) throw Exception("visitorData を取得できません")
        visitor = vd
        visitorAt = System.currentTimeMillis()
        return vd
    }

    private fun items(a: JSONArray?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        if (a == null) return out
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    private fun codecOf(mime: String): String = mime.substringAfter("codecs=\"", "").substringBefore('"')

    /** 動画 ID から、再生に使う URL を取得する(通信するので、メインスレッドでは呼ばない) */
    fun resolve(videoId: String): Resolved {
        val cpn = randomString(16)
        val b = body(visitorData()).put("videoId", videoId).put("cpn", cpn).put("contentCheckOk", true).put("racyCheckOk", true)
        val text = post("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false&t=" + randomString(12) + "&id=" + videoId, b)
        val resp = JSONObject(text)
        val ps = resp.optJSONObject("playabilityStatus")
        val status = ps?.optString("status") ?: ""
        if (status != "OK") throw Exception("再生できない動画です(" + status + " " + (ps?.optString("reason") ?: "") + ")")
        val vd = resp.optJSONObject("videoDetails") ?: throw Exception("動画情報がありません")
        if (vd.optString("videoId") != videoId) throw Exception("動画情報が一致しません")
        val title = vd.optString("title", "")
        val sd = resp.optJSONObject("streamingData") ?: throw Exception("配信情報がありません")
        val live = vd.optBoolean("isLive", false) || vd.optBoolean("isLiveContent", false) && sd.has("hlsManifestUrl")
        val hls = sd.optString("hlsManifestUrl", "")

        fun withCpn(u: String) = u + (if (u.contains('?')) "&" else "?") + "cpn=" + cpn
        val adaptive = items(sd.optJSONArray("adaptiveFormats")).filter { it.optString("url").isNotEmpty() }

        if (live && hls.isNotEmpty()) return Resolved(title, "ライブ(HLS)", null, null, null, hls, true)

        val video = adaptive.filter {
            val m = it.optString("mimeType")
            m.startsWith("video/mp4") && codecOf(m).startsWith("avc1") && it.optInt("height") in 1..MAX_HEIGHT
        }.maxWithOrNull(compareBy<JSONObject>({ it.optInt("height") }, { it.optInt("bitrate") }))
        val audio = adaptive.filter {
            val m = it.optString("mimeType")
            m.startsWith("audio/mp4") && !it.optString("xtags").contains("drc") &&
                (it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) != false)
        }.maxByOrNull { it.optInt("bitrate") }
        val muxed = items(sd.optJSONArray("formats")).filter { it.optString("url").isNotEmpty() && it.optString("mimeType").startsWith("video/mp4") }
            .maxByOrNull { it.optInt("height") }
        val v = if (video != null && audio != null) withCpn(video.optString("url")) else null
        val a = if (video != null && audio != null) withCpn(audio.optString("url")) else null
        val m = muxed?.let { withCpn(it.optString("url")) }
        val h = if (hls.isNotEmpty()) hls else null
        if (v == null && m == null && h == null) throw Exception("使える配信形式がありません(adaptive=" + adaptive.size + ")")
        val label = (if (v != null) "分離 " + video!!.optInt("height") + "p+" + (audio!!.optInt("bitrate") / 1000) + "k" else "分離なし") +
            (if (m != null) " 一体 " + muxed!!.optInt("height") + "p" else " 一体なし") + (if (h != null) " HLS有" else " HLS無")
        return Resolved(title, label, v, a, m, h, false)
    }

    private fun event(wv: WebView?, kind: String, msg: String) {
        if (wv == null) return
        Handler(Looper.getMainLooper()).post {
            try {
                wv.evaluateJavascript("window.__narraNativeEvent&&window.__narraNativeEvent(" + JSONObject.quote(kind) + "," + JSONObject.quote(msg) + ")", null)
            } catch (_: Exception) { }
        }
    }

    /** 取得に成功したら、内蔵プレイヤーを開く。失敗したら何もせず、ページ側の再生を続ける */
    fun launch(act: Activity, wv: WebView?, videoId: String, startSec: Int): Boolean {
        if (busy || active || !isId(videoId)) return false
        busy = true
        Thread {
            try {
                val t0 = System.currentTimeMillis()
                val r = resolve(videoId)
                val ms = System.currentTimeMillis() - t0
                Handler(Looper.getMainLooper()).post {
                    busy = false
                    if (act.isFinishing || act.isDestroyed) return@post
                    try {
                        act.startActivity(Intent(act, NativePlayerActivity::class.java)
                            .putExtra("v", r.videoUrl).putExtra("a", r.audioUrl).putExtra("m", r.muxedUrl).putExtra("h", r.hlsUrl)
                            .putExtra("live", r.live).putExtra("title", r.title).putExtra("startMs", startSec.coerceAtLeast(0) * 1000L))
                        active = true
                        event(wv, "start", r.label + " (取得 " + ms + "ms)")
                    } catch (e: Exception) {
                        event(wv, "fail", "画面を開けません: " + (e.message ?: ""))
                    }
                }
            } catch (e: Exception) {
                busy = false
                event(wv, "fail", e.message ?: e.javaClass.simpleName)
            }
        }.start()
        return true
    }

    /** 内蔵プレイヤーから戻ってきたとき、ページ側に知らせる */
    fun notifyEnd(wvs: List<WebView?>) {
        if (!active) return
        active = false
        val tr = lastTrace
        lastTrace = ""
        wvs.forEach { event(it, "end", tr) }
    }
}

/** ページの JS から、内蔵プレイヤーでの再生を頼むための橋渡し(合言葉が合わないものは無視する) */
class NativeBridge(private val act: Activity, private val wv: WebView) {
    @JavascriptInterface
    fun play(tok: String, videoId: String, startSec: Int): Boolean {
        if (tok != YtNative.token || !YtNative.isId(videoId)) return false
        return YtNative.launch(act, wv, videoId, startSec)
    }
}
