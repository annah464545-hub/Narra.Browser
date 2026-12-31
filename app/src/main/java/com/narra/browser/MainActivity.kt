package com.narra.browser

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.util.Base64
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import org.json.JSONArray
import org.json.JSONObject


/** 共有アイコン: 左の点から右上・右下の点へ線でつないだ、アップロードされたデザインどおりの描画 */
class ShareIconView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    init { isClickable = true; contentDescription = "共有" }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat() * 0.41f
        val ox = (width - size) / 2f; val oy = (height - size) / 2f
        val lx = ox + size * 0.24f; val ly = oy + size * 0.38f
        val rx = ox + size * 0.76f; val ty = oy + size * 0.20f; val by = oy + size * 0.80f
        paint.style = Paint.Style.STROKE; paint.strokeWidth = size * 0.10f
        canvas.drawLine(lx, ly, rx, ty, paint)
        canvas.drawLine(lx, ly, rx, by, paint)
        paint.style = Paint.Style.FILL
        val r = size * 0.16f
        canvas.drawCircle(lx, ly, r, paint)
        canvas.drawCircle(rx, ty, r, paint)
        canvas.drawCircle(rx, by, r, paint)
    }
}

/** 翻訳アイコン: あ と A の角丸四角が重なり、曲線矢印で行き来する、アップロードされたデザインどおりの描画 */
class TranslateIconView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    init { isClickable = true; contentDescription = "日本語に翻訳" }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat() * 0.38f
        val ox = (width - size) / 2f; val oy = (height - size) / 2f
        fun x(f: Float) = ox + size * f
        fun y(f: Float) = oy + size * f
        paint.style = Paint.Style.STROKE; paint.strokeWidth = size * 0.07f
        canvas.drawRoundRect(RectF(x(0.06f), y(0.06f), x(0.58f), y(0.58f)), size * 0.14f, size * 0.14f, paint)
        canvas.drawRoundRect(RectF(x(0.42f), y(0.42f), x(0.94f), y(0.94f)), size * 0.14f, size * 0.14f, paint)
        // 右上の曲線矢印 (A側から あ側へ)
        val top = Path().apply {
            moveTo(x(0.94f), y(0.34f)); quadTo(x(0.94f), y(0.10f), x(0.72f), y(0.10f))
        }
        canvas.drawPath(top, paint)
        val topHead = Path().apply {
            moveTo(x(0.62f), y(0.10f)); lineTo(x(0.76f), y(0.02f)); lineTo(x(0.76f), y(0.18f)); close()
        }
        // 左下の曲線矢印 (あ側から A側へ)
        val bottom = Path().apply {
            moveTo(x(0.06f), y(0.66f)); quadTo(x(0.06f), y(0.90f), x(0.28f), y(0.90f))
        }
        canvas.drawPath(bottom, paint)
        val bottomHead = Path().apply {
            moveTo(x(0.38f), y(0.90f)); lineTo(x(0.24f), y(0.82f)); lineTo(x(0.24f), y(0.98f)); close()
        }
        paint.style = Paint.Style.FILL
        canvas.drawPath(topHead, paint)
        canvas.drawPath(bottomHead, paint)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.34f
        paint.isFakeBoldText = true
        canvas.drawText("あ", x(0.32f), y(0.32f) - (paint.descent() + paint.ascent()) / 2f, paint)
        canvas.drawText("A", x(0.68f), y(0.68f) - (paint.descent() + paint.ascent()) / 2f, paint)
    }
}

/** タブアイコン: □ の中に開いているタブ数を表示 */
class TabCountView(ctx: Context) : View(ctx) {
    var count: Int = 1
        set(value) { if (field != value) { field = value; invalidate() } }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    init { isClickable = true; contentDescription = "タブ" }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat() * 0.33f
        val ox = (width - size) / 2f; val oy = (height - size) / 2f
        paint.style = Paint.Style.STROKE; paint.strokeWidth = size * 0.09f
        canvas.drawRoundRect(RectF(ox, oy, ox + size, oy + size), size * 0.16f, size * 0.16f, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.52f
        paint.isFakeBoldText = true
        canvas.drawText(count.toString(), width / 2f, height / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
    }
}

/** 更新/停止アイコン: 文字グリフは大きさが揃わないため描画。ホーム(48px相当)に合わせた直径 */
class ReloadIconView(ctx: Context) : View(ctx) {
    var stopping: Boolean = false
        set(value) { if (field != value) { field = value; contentDescription = if (value) "停止" else "再読み込み"; invalidate() } }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        style = Paint.Style.STROKE
    }
    init { isClickable = true; contentDescription = "再読み込み" }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat() * 0.38f
        val cx = width / 2f; val cy = height / 2f
        paint.strokeWidth = size * 0.11f
        if (stopping) {
            val r = size * 0.36f
            canvas.drawLine(cx - r, cy - r, cx + r, cy + r, paint)
            canvas.drawLine(cx + r, cy - r, cx - r, cy + r, paint)
        } else {
            val r = size * 0.42f
            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -60f, 300f, false, paint)
            val tipX = cx + r * 0.5f; val tipY = cy - r * 0.87f
            val head = Path().apply {
                moveTo(tipX, tipY)
                lineTo(tipX - size * 0.30f, tipY - size * 0.02f)
                lineTo(tipX - size * 0.04f, tipY + size * 0.28f)
                close()
            }
            paint.style = Paint.Style.FILL
            canvas.drawPath(head, paint)
            paint.style = Paint.Style.STROKE
        }
    }
}

class BrowserTab(val id: Int, var url: String) {
    /** ページから開かれ、まだ画面に出していないタブ */
    var hiddenPopup = false
    var openerId = -1
    /** 検出した動画・音声の URL → Referer */
    val media: MutableMap<String, String> = java.util.Collections.synchronizedMap(LinkedHashMap())
    var webView: WebView? = null
    var title: String = ""
    var progress: Int = 100
    var desktop = false
    @Volatile var pageHost: String? = null
    val blocked = AtomicInteger(0)
    val blockedLog: MutableList<String> = java.util.Collections.synchronizedList(ArrayList<String>())
    val consoleLog: MutableList<String> = java.util.Collections.synchronizedList(ArrayList<String>())   // ページのコンソールのエラー・警告(診断用)
    val handles = ArrayList<ScriptHandler>()
}

/**
 * Spotify 向けの通信を、WebView のネットワークではなくアプリ側（HttpURLConnection）で送るための橋。
 * WebView はアプリ名のヘッダ（X-Requested-With）を付けて送ることがあり、Spotify はそれを見て
 * 「アプリ内ブラウザ」と判定する。ここではそのヘッダを付けず、デスクトップ Chrome と同じ
 * User-Agent / Client Hints で送ることで、通常のブラウザと同じ見え方にする。
 */
class NarraNetBridge(
    private val wv: WebView,
    private val desktopProvider: () -> Boolean,
    private val uaProvider: () -> String,
    private val fullVersionProvider: () -> String,
    private val pageHostProvider: () -> String?
) {
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeConns = ConcurrentHashMap<String, HttpURLConnection>()
    private val cancelledIds: MutableSet<String> = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private fun errJson(code: String, phase: String, msg: String = code): String =
        JSONObject().put("error", msg).put("code", code).put("phase", phase).toString()

    @android.webkit.JavascriptInterface
    fun cancel(id: String) {
        try {
            cancelledIds.add(id)
            activeConns.remove(id)?.disconnect()
        } catch (_: Exception) {}
    }

    @android.webkit.JavascriptInterface
    fun fetchAsync(id: String, url: String, method: String, headersJson: String, bodyB64: String?, referer: String?, metaJson: String?) {
        executor.execute {
            val result = try {
                val ph = pageHostProvider()?.lowercase()
                when {
                    !desktopProvider() -> errJson("not-desktop", "pre-send")
                    ph == null || !(ph == "spotify.com" || ph.endsWith(".spotify.com")) -> errJson("not-spotify-page", "pre-send")
                    else -> doFetch(id, url, method, headersJson, bodyB64, referer, metaJson)
                }
            } catch (e: Exception) {
                errJson("native-exception", "post-send", e.javaClass.simpleName + ": " + (e.message ?: ""))
            } finally {
                cancelledIds.remove(id)
                activeConns.remove(id)
            }
            val js = "window.__narraNetCb && window.__narraNetCb(" + JSONObject.quote(id) + "," + JSONObject.quote(result) + ");"
            mainHandler.post { try { wv.evaluateJavascript(js, null) } catch (_: Exception) {} }
        }
    }

    private fun hostAllowed(host: String): Boolean {
        val h = host.lowercase()
        return h in ALLOWED_HOSTS || h.endsWith("-spclient.spotify.com")
    }

    private fun originOf(u: URL): String {
        val portPart = if (u.port != -1 && u.port != u.defaultPort) ":" + u.port else ""
        return u.protocol + "://" + u.host + portPart
    }

    private fun siteOf(host: String): String {
        val parts = host.lowercase().split(".")
        return if (parts.size >= 2) parts[parts.size - 2] + "." + parts[parts.size - 1] else host.lowercase()
    }

    private fun readCapped(stream: InputStream?, cap: Int, deadline: Long): ByteArray? {
        if (stream == null) return ByteArray(0)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0
        stream.use { s ->
            while (true) {
                if (System.currentTimeMillis() > deadline) throw java.net.SocketTimeoutException("deadline")
                val n = s.read(buf)
                if (n < 0) break
                total += n
                if (total > cap) return null
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun doFetch(id: String, url: String, method: String, headersJson: String, bodyB64: String?, referer: String?, metaJson: String?): String {
        val deadline = System.currentTimeMillis() + 50000
        var phase = "pre-send"
        val meta = try { JSONObject(metaJson ?: "{}") } catch (_: Exception) { JSONObject() }
        val credentials = meta.optString("credentials")
        val mode = meta.optString("mode")
        val redirectMode = meta.optString("redirect")
        val referrerPolicy = meta.optString("referrerPolicy")
        var currentMethod = method.uppercase()
        if (currentMethod == "PATCH") return errJson("unsupported-method", "pre-send")
        if (currentMethod !in ALLOWED_METHODS) return errJson("unsupported-method", "pre-send")
        var bodyBytes: ByteArray? = if (bodyB64.isNullOrEmpty()) null else try {
            Base64.decode(bodyB64, Base64.DEFAULT)
        } catch (_: Exception) {
            return errJson("bad-body", "pre-send")
        }
        if (bodyBytes != null && bodyBytes.size > MAX_BODY) return errJson("body-too-large", "pre-send")
        val headers = try { JSONObject(headersJson) } catch (_: Exception) { JSONObject() }
        var currentUrl = url
        var redirects = 0
        var cookieNames = ""
        while (true) {
            if (cancelledIds.contains(id)) return errJson("aborted", phase)
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return errJson("timeout", phase)
            val u = try { URL(currentUrl) } catch (_: Exception) { return errJson("bad-url", "pre-send") }
            if (u.protocol.lowercase() != "https") return errJson("scheme-not-allowed", phase)
            if (!hostAllowed(u.host ?: "")) return errJson("host-not-allowed", phase)
            val conn = u.openConnection() as HttpURLConnection
            activeConns[id] = conn
            var pooled = false
            try {
                conn.requestMethod = currentMethod
                conn.connectTimeout = minOf(10000L, remaining).toInt().coerceAtLeast(1)
                conn.readTimeout = minOf(20000L, remaining).toInt().coerceAtLeast(1)
                conn.instanceFollowRedirects = false
                val keys = headers.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val lk = k.lowercase()
                    if (lk == "x-requested-with" || lk == "host" || lk == "content-length" || lk == "connection" || lk == "accept-encoding" || lk == "user-agent" || lk == "origin" || lk == "referer" || lk == "cookie" || lk.startsWith("sec-fetch-") || lk.startsWith("sec-ch-")) continue
                    conn.setRequestProperty(k, headers.optString(k))
                }
                val full = fullVersionProvider()
                val major = full.substringBefore('.')
                conn.setRequestProperty("User-Agent", uaProvider())
                conn.setRequestProperty("Sec-CH-UA", "\"Chromium\";v=\"$major\", \"Google Chrome\";v=\"$major\", \"Not_A Brand\";v=\"24\"")
                conn.setRequestProperty("Sec-CH-UA-Mobile", "?0")
                conn.setRequestProperty("Sec-CH-UA-Platform", "\"Windows\"")
                conn.setRequestProperty("Sec-CH-UA-Platform-Version", "\"15.0.0\"")
                conn.setRequestProperty("Sec-CH-UA-Arch", "\"x86\"")
                conn.setRequestProperty("Sec-CH-UA-Bitness", "\"64\"")
                conn.setRequestProperty("Sec-CH-UA-Model", "\"\"")
                conn.setRequestProperty("Sec-CH-UA-Full-Version-List", "\"Chromium\";v=\"$full\", \"Google Chrome\";v=\"$full\", \"Not_A Brand\";v=\"24.0.0.0\"")
                conn.setRequestProperty("Accept-Encoding", "gzip")
                val refUrl = try { if (referer.isNullOrEmpty()) null else URL(referer) } catch (_: Exception) { null }
                val targetOrigin = originOf(u)
                val refOrigin = refUrl?.let { originOf(it) }
                val sameOrigin = refOrigin != null && refOrigin == targetOrigin
                val secFetchSite = when {
                    refUrl == null -> "none"
                    sameOrigin -> "same-origin"
                    siteOf(refUrl.host) == siteOf(u.host) -> "same-site"
                    else -> "cross-site"
                }
                conn.setRequestProperty("Sec-Fetch-Site", secFetchSite)
                conn.setRequestProperty("Sec-Fetch-Mode", if (mode in FETCH_MODES) mode else "cors")
                conn.setRequestProperty("Sec-Fetch-Dest", "empty")
                if (refOrigin != null && (!sameOrigin || (currentMethod != "GET" && currentMethod != "HEAD"))) {
                    conn.setRequestProperty("Origin", refOrigin)
                }
                if (refUrl != null && refOrigin != null && referrerPolicy != "no-referrer") {
                    val refValue: String? = when {
                        referrerPolicy == "origin" -> refOrigin + "/"
                        sameOrigin -> (referer ?: "").substringBefore("#")
                        referrerPolicy == "same-origin" -> null
                        else -> refOrigin + "/"
                    }
                    if (refValue != null) conn.setRequestProperty("Referer", refValue)
                }
                val lang = java.util.Locale.getDefault().toLanguageTag()
                conn.setRequestProperty("Accept-Language", if (lang.isEmpty()) "en" else "$lang,en;q=0.8")
                val sendCookies = when (credentials) {
                    "omit" -> false
                    "same-origin" -> sameOrigin
                    else -> true
                }
                if (sendCookies) {
                    val cookie = CookieManager.getInstance().getCookie(currentUrl)
                    if (!cookie.isNullOrEmpty()) {
                        conn.setRequestProperty("Cookie", cookie)
                        val path = u.path ?: ""
                        if (cookieNames.isEmpty() && ((u.host ?: "").equals("clienttoken.spotify.com", true) || path.contains("/api/token"))) {
                            cookieNames = cookie.split(";").map { it.substringBefore("=").trim() }
                                .filter { it.matches(Regex("[A-Za-z0-9_.-]+")) }
                                .joinToString(",").take(200)
                        }
                    }
                }
                if (bodyBytes != null && currentMethod != "GET" && currentMethod != "HEAD") {
                    conn.doOutput = true
                    phase = "post-send"
                    conn.outputStream.use { it.write(bodyBytes) }
                }
                if (cancelledIds.contains(id)) return errJson("aborted", phase)
                phase = "post-send"
                val status = conn.responseCode
                if (status < 100 || status > 599) return errJson("bad-status", "post-send")
                if (sendCookies) {
                    try {
                        val setCookies = conn.headerFields["Set-Cookie"]
                        if (setCookies != null) {
                            val cm = CookieManager.getInstance()
                            for (sc in setCookies) cm.setCookie(currentUrl, sc)
                            cm.flush()
                        }
                    } catch (_: Exception) {}
                }
                val location = conn.getHeaderField("Location")
                val isRedirect = (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) && !location.isNullOrEmpty()
                if (isRedirect && redirectMode == "error") return errJson("redirect-error", "post-send")
                if (isRedirect && redirectMode != "manual" && redirects < 5) {
                    try { conn.inputStream?.close() } catch (_: Exception) {}
                    redirects++
                    currentUrl = URL(u, location).toString()
                    if (status == 303 || ((status == 301 || status == 302) && currentMethod == "POST")) {
                        currentMethod = "GET"
                        bodyBytes = null
                    }
                    continue
                }
                val enc = (conn.contentEncoding ?: "").lowercase().trim()
                if (enc.isNotEmpty() && enc != "gzip" && enc != "identity") return errJson("unknown-encoding", "post-send")
                var bytes: ByteArray
                if (currentMethod == "HEAD") {
                    bytes = ByteArray(0)
                } else {
                    val rawStream = try { conn.inputStream } catch (e: Exception) { conn.errorStream }
                    val raw = readCapped(rawStream, MAX_RESPONSE, deadline) ?: return errJson("response-too-large", "post-send")
                    bytes = if (enc == "gzip" && raw.isNotEmpty()) {
                        readCapped(GZIPInputStream(ByteArrayInputStream(raw)), MAX_RESPONSE, deadline) ?: return errJson("response-too-large", "post-send")
                    } else raw
                }
                val outHeaders = JSONArray()
                for ((k, v) in conn.headerFields) {
                    if (k == null) continue
                    val lk = k.lowercase()
                    if (lk == "set-cookie" || lk == "content-encoding" || lk == "content-length" || lk == "transfer-encoding" || lk == "connection") continue
                    for (value in v) outHeaders.put(JSONArray().put(k).put(value))
                }
                val out = JSONObject()
                    .put("status", status)
                    .put("statusText", conn.responseMessage ?: "")
                    .put("headers", outHeaders)
                    .put("bodyB64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    .put("finalUrl", currentUrl)
                    .put("redirected", redirects > 0)
                if (cookieNames.isNotEmpty()) out.put("cookieNames", cookieNames)
                pooled = true
                return out.toString()
            } catch (e: java.net.SocketTimeoutException) {
                return errJson("timeout", phase, "SocketTimeoutException: " + (e.message ?: ""))
            } catch (e: Exception) {
                return errJson("native-io", phase, e.javaClass.simpleName + ": " + (e.message ?: ""))
            } finally {
                if (!pooled) try { conn.disconnect() } catch (_: Exception) {}
                activeConns.remove(id, conn)
            }
        }
    }

    companion object {
        private val ALLOWED_HOSTS = setOf(
            "clienttoken.spotify.com", "api.spotify.com", "open.spotify.com",
            "spclient.wg.spotify.com", "spclient.spotify.com", "apresolve.spotify.com", "api-partner.spotify.com"
        )
        private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS")
        private val FETCH_MODES = setOf("cors", "no-cors", "same-origin", "navigate", "websocket")
        private const val MAX_BODY = 2 * 1024 * 1024
        private const val MAX_RESPONSE = 16 * 1024 * 1024
    }
}

class MainActivity : ComponentActivity() {

    // ---- Android メディアコントロール (MediaSession + メディア通知) ----
    private var lastMediaSig = ""
    private var fgServiceOn = false
    private var mediaSession: android.media.session.MediaSession? = null
    private var mediaPlaying = false
    private var starBtn: TextView? = null
    private var mediaIsVideo = false      // 小窓(PiP)は映像の再生中だけ
    // 再生を続けたい意思 (手動一時停止とは別に持つ)。背景で勝手に止まった時だけ自動再開する
    private var wantPlaying = false
    private var userPaused = false
    private var appInBackground = false
    private var resumeScheduled = false
    private var resumeTries = 0
    private var lastPlayingAt = 0L
    private var fgPauseClearScheduled = false
    private var pipAutoEnter = false
    private var ytResumeTries = 0
    private var ytPlayingSince = 0L

    // 小窓表示: video の祖先全部を全画面化する。戻る時はクラスと style を外す
    private val PIP_FILL_JS =
        "(function(){var v=document.querySelector('video');if(!v)return;" +
        "var st=document.getElementById('narra-pip');" +
        "if(!st){st=document.createElement('style');st.id='narra-pip';" +
        "(document.head||document.documentElement).appendChild(st)}" +
        "st.textContent='html,body{margin:0!important;padding:0!important;overflow:hidden!important;background:#000!important}" +
        ".narra-pip-anc{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;" +
        "max-width:none!important;max-height:none!important;transform:none!important;overflow:visible!important;" +
        "background:#000!important;z-index:2147483647!important;" +
        "margin:0!important;padding:0!important}" +
        "video{position:absolute!important;inset:0!important;width:100%!important;height:100%!important;transform:none!important;" +
        "object-fit:contain!important;background:#000!important}';" +
        "var e=v.parentElement;while(e&&e!==document.documentElement){e.classList.add('narra-pip-anc');e=e.parentElement}})()"
    private val PIP_UNFILL_JS =
        "(function(){var st=document.getElementById('narra-pip');var had=!!st;if(st)st.remove();" +
        "var els=document.querySelectorAll('.narra-pip-anc');" +
        "for(var i=0;i<els.length;i++)els[i].classList.remove('narra-pip-anc');" +
        // 小窓の寸法で YouTube が video に付けた inline の width/height が残ると
        // 戻った後も映像が小さく切れる (v1.8.62 の動画) ため、小窓表示を
        // 付けていた時だけ外して resize で組み直させる。
        // top/left/position/transform 等は YouTube が通常表示で video を
        // プレイヤーの窓に収めるために付けている指定なので、外すと再生画面が
        // 窓から外れて下へ落ち、黒い窓だけ残る (v1.8.86-88 実機: 復帰直後は
        // 正常で、700ms 後の解除で下がって見えなくなる)。位置系は触らない。
        // 小窓表示が無い時の解除 (タッチ・前面復帰・タスク復帰) は何もしない
        "var v=document.querySelector('video');" +
        "if(had&&v){['width','height','max-width','max-height'].forEach(function(k){v.style.removeProperty(k)})}" +
        "if(had)window.dispatchEvent(new Event('resize'))})()"
    private val resumeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var mediaTitle = ""
    private var mediaArtist = ""
    private var notifAsked = false

    // 再生状態を受け持つページ。複数のタブが同時に報告すると、車載画面と通知の
    // 「再生/一時停止」が1秒ごとに入れ替わるので、受け付けるページを1つに絞る
    private var mediaSource: WebView? = null
    private var mediaSourceAt = 0L

    private fun liveMediaSource(): WebView? =
        mediaSource?.takeIf { s -> s === spWebView || tabs.any { it.webView === s } }

    private fun acceptMediaReport(from: WebView, playing: Boolean): Boolean {
        val src = liveMediaSource()
        val now = android.os.SystemClock.elapsedRealtime()
        // 別のページは、今のページが無い・5秒以上報告が無い・止まっていて別ページが再生を始めた、の時だけ引き継ぐ
        if (src != null && src !== from && now - mediaSourceAt < 5000 && (mediaPlaying || !playing)) return false
        mediaSource = from
        mediaSourceAt = now
        return true
    }

    inner class MediaBridge(private val owner: WebView) {
        @android.webkit.JavascriptInterface
        fun state(playing: Boolean, video: Boolean, title: String, artist: String, positionMs: Long, durationMs: Long) {
            runOnUiThread {
                if (!acceptMediaReport(owner, playing)) return@runOnUiThread
                mediaIsVideo = video
                updateMediaControls(playing, title, artist, positionMs, durationMs)
            }
        }
    }

    private fun setupMediaSession() {
        mediaSession = narraSession(applicationContext)
        mediaActionHandler = { action -> runOnUiThread { mediaKey(action) } }
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm?.createNotificationChannel(
            android.app.NotificationChannel(MEDIA_CHANNEL, "メディア再生", android.app.NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun updateMediaControls(playing: Boolean, title: String, artist: String, positionMs: Long, durationMs: Long) {
        val ms = mediaSession ?: return
        mediaPlaying = playing; if (playing) { wantPlaying = true }
        if (title.isNotBlank()) mediaTitle = title
        mediaArtist = artist
        val meta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, mediaTitle.ifBlank { "Narra Browser" })
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, mediaArtist)
        if (durationMs > 0) meta.putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, durationMs)
        val builtMeta = meta.build()
        if (playing) carOwnsMedia = false
        if (!carOwnsMedia) ms.setMetadata(builtMeta)
        val builtState =
            android.media.session.PlaybackState.Builder()
                .setState(
                    if (playing) android.media.session.PlaybackState.STATE_PLAYING
                    else android.media.session.PlaybackState.STATE_PAUSED,
                    positionMs.coerceAtLeast(0), if (playing) 1f else 0f
                )
                .setActions(
                    android.media.session.PlaybackState.ACTION_PLAY or
                    android.media.session.PlaybackState.ACTION_PAUSE or
                    android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or
                    android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    android.media.session.PlaybackState.ACTION_SEEK_TO
                ).build()
        if (!carOwnsMedia) ms.setPlaybackState(builtState)
        ms.isActive = true
        if (playing && android.os.Build.VERSION.SDK_INT >= 33 && !notifAsked &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifAsked = true
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9101)
        }
        if (playing) {
            // 小窓で長く止まった後に再生が始まったら、利用者が再生ボタンを
            // 押したものとして穏やかな再開の回数を戻す。戻さないと上限3回を
            // 使い切った後は手で再生しても一瞬動いて止まったままになる。
            // 自前の再開は一時停止の2.5秒後なので、10秒以上の間隔で区別できる
            if (isInPictureInPictureMode && lastPlayingAt > 0 &&
                android.os.SystemClock.elapsedRealtime() - lastPlayingAt > 10000) ytResumeTries = 0
            // 小窓で15秒以上続けて再生できたら、再開回数を戻す。戻さないと
            // 一瞬動いて止まるを繰り返すうちに上限を使い切り、止まったままになる
            if (isInPictureInPictureMode) {
                if (ytPlayingSince == 0L) ytPlayingSince = android.os.SystemClock.elapsedRealtime()
                else if (android.os.SystemClock.elapsedRealtime() - ytPlayingSince > 15000) ytResumeTries = 0
            }
            wantPlaying = true; userPaused = false; resumeTries = 0
            lastPlayingAt = android.os.SystemClock.elapsedRealtime()
            updatePipAutoEnter(mediaIsVideo)
        } else if (!appInBackground && !isInPictureInPictureMode) {
            ytPlayingSince = 0L
            // 画面を見ている時の一時停止は、利用者が止めたものとする。小窓にも、
            // 閉じた後の自動再開にもしない。画面を離れる瞬間にサイトが止めた分は
            // 除くため、少し待って、まだ画面が前面にある時だけ確定する
            if (!fgPauseClearScheduled) {
                fgPauseClearScheduled = true
                resumeHandler.postDelayed({
                    fgPauseClearScheduled = false
                    if (!mediaPlaying && !appInBackground && !isInPictureInPictureMode && hasWindowFocus()) {
                        wantPlaying = false
                        lastPlayingAt = 0L
                        updatePipAutoEnter(false)
                    }
                }, 500)
            }
        } else if (wantPlaying && !userPaused) {
            ytPlayingSince = 0L
            // 背景・小窓で勝手に止まった場合だけ、ネイティブ側から再開を試す
            scheduleMediaResume()
        }
        val sig = playing.toString() + "|" + mediaTitle
        if (sig != lastMediaSig) { lastMediaSig = sig; showMediaNotification() }
        val keepFg = playing || (wantPlaying && !userPaused)
        if (keepFg != fgServiceOn) {
            try {
                val svc = Intent(this, PlaybackService::class.java)
                if (keepFg) startForegroundService(svc) else {
                    stopService(svc)
                    resumeHandler.postDelayed({ if (!mediaPlaying) showMediaNotification() }, 500)
                }
                fgServiceOn = keepFg
            } catch (_: Exception) {}
        }
    }

    private fun mediaActionIntent(action: String): android.app.PendingIntent {
        val intent = Intent(this, MediaActionReceiver::class.java).setAction(MEDIA_ACTION).putExtra("action", action)
        return android.app.PendingIntent.getBroadcast(
            this, action.hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showMediaNotification() {
        val ms = mediaSession ?: return
        val openIntent = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val builder = android.app.Notification.Builder(this, MEDIA_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle(mediaTitle.ifBlank { "Narra Browser" })
            .setContentText(mediaArtist)
            .setContentIntent(openIntent)
            .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
            .setOngoing(mediaPlaying).setOnlyAlertOnce(true)
            .addAction(android.app.Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                "前へ", mediaActionIntent("prev")).build())
            .addAction(android.app.Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(
                    this, if (mediaPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
                if (mediaPlaying) "一時停止" else "再生",
                mediaActionIntent(if (mediaPlaying) "pause" else "play")).build())
            .addAction(android.app.Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_next),
                "次へ", mediaActionIntent("next")).build())
            .setStyle(android.app.Notification.MediaStyle()
                .setMediaSession(ms.sessionToken)
                .setShowActionsInCompactView(0, 1, 2))
        try {
            getSystemService(android.app.NotificationManager::class.java)?.notify(MEDIA_NOTIF_ID, builder.build())
        } catch (_: SecurityException) {
            // 通知権限が無い間は MediaSession のみ
        }
    }

    // PiP のパラメータは必ずここで作る。手動 enterPictureInPictureMode に
    // autoEnter 無しのパラメータを渡すと設定済みの自動 PiP が上書きで消え、
    // pipAutoEnter フラグが立ったまま再設定もされなくなるため
    private fun pipParams(autoEnter: Boolean): android.app.PictureInPictureParams {
        val b = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 9))
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(autoEnter)
        // sourceRectHint は付けない。WebView 全体の矩形を渡すと小窓の表示が
        // 右へ寄って左が黒く切れる (v1.8.48 の実機スクリーンショット)
        return b.build()
    }

    private fun updatePipAutoEnter(enabled: Boolean, force: Boolean = false) {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        if (!force && pipAutoEnter == enabled) return
        pipAutoEnter = enabled
        try {
            setPictureInPictureParams(pipParams(enabled))
        } catch (_: Exception) { }
    }

    /** 内蔵プレイヤーを開く前に、ページ側の再生と自動再開を止める */
    fun silenceWebMedia() {
        userPaused = true; wantPlaying = false
        resumeHandler.removeCallbacksAndMessages(null); resumeScheduled = false
        updatePipAutoEnter(false)
        tabs.forEach { it.webView?.evaluateJavascript(YtNative.SILENCE_JS, null) }
    }

    private fun scheduleMediaResume() {
        if (YtNative.active) return
        // YouTube は自動再開しない (v1.8.56)。v1.8.54 では小窓で再生と
        // 一時停止を小刻みに繰り返したため、再開の押し合いが原因かどうかを
        // 切り分ける。再開を止めても止まるなら YouTube 側が止めている。
        // 小窓表示の全画面化 (PIP_FILL_JS) は v1.8.54 で直ったのでそのまま残す
        if (resumeScheduled || resumeTries >= 60) return
        resumeScheduled = true
        resumeHandler.postDelayed({
            resumeScheduled = false
            if (!wantPlaying || userPaused || mediaPlaying) return@postDelayed
            resumeTries++
            val wv = liveMediaSource() ?: currentTab()?.webView ?: return@postDelayed
            // Spotify は公式の再生ボタン経由が確実。無ければメディア要素を直接再生する
            wv.evaluateJavascript(
                "(function(){var b=document.querySelector('[data-testid=\"control-button-playpause\"]');" +
                "if(b){var l=b.getAttribute('aria-label')||'';if(/play|再生/i.test(l)){b.click();return}}" +
                "var els=Array.prototype.slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[]);" +
                "els=els.filter(function(m){return m.paused&&!m.ended&&(m.readyState>0||m.currentTime>0)});" +
                "els.sort(function(a,b){return (b.videoWidth||0)*(b.videoHeight||0)-(a.videoWidth||0)*(a.videoHeight||0)});" +
                "for(var i=0;i<els.length;i++){try{var p=els[i].play();if(p&&p.catch)p.catch(function(){})}catch(e){}}})()",
                null
            )
            scheduleMediaResume()
        }, 800)
    }

    private fun mediaKey(action: String) {
        // 車載画面が再生を始めた時: Spotify の一時停止ボタンは押さない。スマホ側のボタンは
        // 「別のデバイス(車載)で再生中」の曲を操作するため、車載側の再生が止まってしまう
        if (action == "pauseLocal") {
            userPaused = true; wantPlaying = false; fgPauseClearScheduled = false; updatePipAutoEnter(false)
            resumeHandler.removeCallbacksAndMessages(null); resumeScheduled = false
            val js = "window.__narraKeep=0;[].slice.call(document.querySelectorAll('video,audio'))" +
                ".concat(window.__narraMediaEls||[]).forEach(function(m){if(!m.paused)m.pause()})"
            (tabs.mapNotNull { it.webView } + listOfNotNull(spWebView)).distinct().forEach { it.evaluateJavascript(js, null) }
            return
        }
        if (action == "pause") {
            userPaused = true; wantPlaying = false; fgPauseClearScheduled = false; updatePipAutoEnter(false)
            resumeHandler.removeCallbacksAndMessages(null); resumeScheduled = false
        } else if (action == "play") {
            userPaused = false; wantPlaying = true; resumeTries = 0; ytResumeTries = 0
        }
        // Spotify 専用画面が出ている時は、その裏のページが再生の本体。
        // 現在のタブだけを見ると、専用画面のタブとずれた時に曲送りが届かない
        val wv = liveMediaSource() ?: spWebView ?: currentTab()?.webView ?: return
        logMediaState(wv, "before $action")
        wv.postDelayed({ logMediaState(wv, "after $action") }, 1500)
        if (action == "next" || action == "prev") {
            // 専用画面の曲送りボタンと同じ経路(__narraSp.cmd)を使う。
            // 無ければ従来のボタン探索に落とす
            wv.evaluateJavascript(
                "if(window.__narraSp){window.__narraSp.cmd('" + action + "',null)}else{" +
                (if (action == "next") MEDIA_NEXT_JS else MEDIA_PREV_JS) + "}", null)
            return
        }
        val js = when {
            action == "play" -> "(function(){var b=document.querySelector('[data-testid=\"control-button-playpause\"]');if(b){if(/play|再生/i.test(b.getAttribute('aria-label')||''))b.click();return}var m=window.__narraMediaEl||document.querySelector('video,audio');if(m)m.play();})()"
            action == "pause" -> "(function(){window.__narraKeep=0;var b=document.querySelector('[data-testid=\"control-button-playpause\"]');if(b){if(/pause|一時停止/i.test(b.getAttribute('aria-label')||''))b.click();return}var m=window.__narraMediaEl||document.querySelector('video,audio');if(m)m.pause();})()"
            action.startsWith("seek:") -> "(function(){var m=window.__narraMediaEl||document.querySelector('video,audio');if(m)m.currentTime=" + action.removePrefix("seek:") + ";})()"
            action == "next" -> MEDIA_NEXT_JS
            action == "prev" -> MEDIA_PREV_JS
            else -> "void 0"
        }
        if (action == "play" && appInBackground) wv.evaluateJavascript("window.__narraKeep=1;window.__narraTouched=0", null)
        wv.evaluateJavascript(js, null)
    }

    /** 調査用: adb logcat の NarraMedia に、操作対象ページの状態を出す(曲名やURLのパスは出さない) */
    private fun logMediaState(wv: WebView, label: String) {
        wv.evaluateJavascript(
            "(function(){var b=document.querySelector('[data-testid=\\\"control-button-playpause\\\"]');" +
                "var m=window.__narraMediaEl;" +
                "return location.host+' sp='+!!window.__narraSp+' button='+(b?(b.getAttribute('aria-label')||'no-label')+(b.disabled?'(disabled)':''):'none')+" +
                "' media='+document.querySelectorAll('video,audio').length+'+'+(window.__narraMediaEls||[]).length+" +
                "' element='+(m?(m.paused?'paused':'playing')+'@'+Math.round(m.currentTime):'none')})()"
        ) { r -> android.util.Log.i("NarraMedia", "$label: $r") }
    }

    private val tabs = ArrayList<BrowserTab>()
    private var cur = -1
    private var nextId = 1

    private lateinit var rootFrame: FrameLayout
    private lateinit var column: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var urlBox: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var reloadBtn: ReloadIconView
    private lateinit var tabsBtn: TabCountView
    private lateinit var backBtn: TextView
    private lateinit var fwdBtn: TranslateIconView
    private lateinit var pcBtn: BarIconView
    private lateinit var dlBtn: BarIconView
    private lateinit var fullscreenHost: FrameLayout
    private var spPlayer: SpotifyPlayerView? = null   // Spotify のアプリ側再生画面
    private var spWebView: WebView? = null            // その画面が操作している(裏の)ページ

    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback
        fileCallback = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
    }

    private var defaultUa = ""
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun currentTab(): BrowserTab? = tabs.getOrNull(cur)
    private fun isCurrent(t: BrowserTab) = currentTab() === t

    // ------------------------------------------------------------------ 画面の組み立て
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            android.webkit.ServiceWorkerController.getInstance().setServiceWorkerClient(
                object : android.webkit.ServiceWorkerClient() {
                    override fun shouldInterceptRequest(request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? = null
                }
            )
        } catch (e: Exception) {
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setupMediaSession()
        buildUi()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { handleBack() }
        })

        val session = Prefs.loadSession()
        if (session != null) {
            session.first.forEachIndexed { i, u ->
                tabs.add(BrowserTab(nextId++, u).apply { desktop = session.third.getOrElse(i) { false } })
            }
            selectTab(session.second.coerceIn(0, tabs.size - 1))
        }
        handleIntent(intent)
        if (tabs.isEmpty()) openNewTab(Prefs.homepage)
        askCarSpeedPermissionOnce()
        getSystemService(android.media.AudioManager::class.java)?.registerAudioDeviceCallback(audioDevices, null)
        VideoDelay.currentMs = if (bluetoothAudioConnected()) savedVideoDelay() else 0
        // v1.9.17 で「音声のみ」にした端末は、車載画面を元に戻す
        packageManager.setComponentEnabledSetting(
            android.content.ComponentName(this, CarBrowserService::class.java),
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            android.content.pm.PackageManager.DONT_KILL_APP
        )
    }

    // ---------------- Bluetooth の音ズレ補正 ----------------
    private val audioDevices = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>?) = applyVideoDelayAll()
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>?) = applyVideoDelayAll()
    }

    private fun bluetoothAudioConnected(): Boolean {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return false
        return am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
            // 26 / 27 は Bluetooth LE Audio のイヤホンとスピーカー(Android 12 以降)
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26 || it.type == 27
        }
    }

    private fun savedVideoDelay(): Int = getSharedPreferences("narra", MODE_PRIVATE).getInt("bt_video_delay", 0)

    /** 補正は Bluetooth の出力先がある時だけ効かせる */
    private fun applyVideoDelay(wv: WebView) {
        val ms = if (bluetoothAudioConnected()) savedVideoDelay() else 0
        VideoDelay.currentMs = ms
        wv.evaluateJavascript(VideoDelay.JS + "($ms)", null)
    }

    private fun applyVideoDelayAll() {
        tabs.mapNotNull { it.webView }.forEach { applyVideoDelay(it) }
    }

    private fun showVideoDelayDialog() {
        fun label(ms: Int) = "映像を遅らせる時間: ${ms} ミリ秒" +
            if (bluetoothAudioConnected()) "" else "\n(Bluetooth 未接続のため、今は効きません)"
        val text = TextView(this)
        text.textSize = 16f
        text.setText(label(savedVideoDelay()))
        val bar = android.widget.SeekBar(this)
        bar.max = 30                     // 20ミリ秒きざみで 0〜600
        bar.progress = savedVideoDelay() / 20
        fun save(ms: Int) {
            getSharedPreferences("narra", MODE_PRIVATE).edit().putInt("bt_video_delay", ms).apply()
            text.setText(label(ms))
            applyVideoDelayAll()
        }
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) save(p * 20) }
            override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
        })
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(text)
        box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        val dialog = AlertDialog.Builder(this)
            .setTitle("Bluetooth の音ズレ補正")
            .setView(box)
            .setPositiveButton("閉じる", null)
            .setNeutralButton("0に戻す") { _, _ -> save(0) }
            .create()
        dialog.show()
        // 映像を見ながら合わせられるように、画面の下に出して暗くしない
        dialog.window?.setGravity(Gravity.BOTTOM)
        dialog.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    /** Android Auto の停車判定に使う車速の許可。一度だけ聞く(Android Auto が無い端末では、何も表示されない) */
    private fun askCarSpeedPermissionOnce() {
        try {
            val perm = "com.google.android.gms.permission.CAR_SPEED"
            if (checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val sp = getSharedPreferences("narra", MODE_PRIVATE)
            if (sp.getBoolean("car_speed_asked", false)) return
            sp.edit().putBoolean("car_speed_asked", true).apply()
            requestPermissions(arrayOf(perm), 9104)
        } catch (_: Exception) { }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val data = i.data ?: return
        if (i.action == Intent.ACTION_VIEW && (data.scheme == "http" || data.scheme == "https")) {
            openNewTab(data.toString())
            i.data = null
        }
    }

    @SuppressLint("SetTextI18n")
    private fun buildUi() {
        rootFrame = FrameLayout(this)
        rootFrame.setBackgroundColor(Color.BLACK)
        column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setBackgroundColor(Ui.BAR)

        // 上のバー: アドレス欄＋更新/停止
        val top = LinearLayout(this)
        topBar = top
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(8), dp(6), dp(4), dp(6))
        urlBox = EditText(this)
        urlBox.background = null
        urlBox.setTextColor(Ui.TEXT)
        urlBox.setHintTextColor(Ui.SUB)
        urlBox.hint = "検索または URL を入力"
        urlBox.textSize = 14f
        urlBox.setSingleLine(true)
        urlBox.setSelectAllOnFocus(true)
        urlBox.setPadding(dp(16), 0, dp(48), 0); urlBox.includeFontPadding=false; urlBox.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        urlBox.imeOptions = EditorInfo.IME_ACTION_GO
        urlBox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        urlBox.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                loadFromBox(v.text.toString())
                v.clearFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }
        // 入力をやめてページに移ったら、今のページの URL に戻す
        urlBox.setOnFocusChangeListener { _, focused -> if (!focused) updateBar() }
        val urlFrame = FrameLayout(this)
        urlFrame.background = roundedBg(Ui.FIELD, 20)
        urlFrame.addView(urlBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        starBtn = flatButton("☆") { val t=currentTab(); val u=t?.webView?.url ?: t?.url ?: ""; if (u.startsWith("http")) { if (Prefs.isBookmarked(u)) { Prefs.removeBookmark(u); updateStar(); toast("ブックマークを削除しました") } else addBookmarkWithName(t?.title ?: u, u) } }
        val star = starBtn!!
        star.textSize = 28f; star.includeFontPadding = false; star.setPadding(0, 0, 0, 0); star.gravity = Gravity.CENTER
        star.contentDescription = "ブックマーク"
        urlFrame.addView(star, FrameLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL))
        top.addView(urlFrame, LinearLayout.LayoutParams(0, dp(48), 1f))
        reloadBtn = ReloadIconView(this)
        reloadBtn.setOnClickListener {
            val t = currentTab()
            val wv = t?.webView
            if (t != null && wv != null) { if (t.progress < 100) wv.stopLoading() else { applyUa(t); installScripts(t, wv); wv.reload() } }
        }
        top.addView(reloadBtn, LinearLayout.LayoutParams(dp(52), dp(52)))
        val shareBtn = ShareIconView(this)
        shareBtn.setOnClickListener { val t=currentTab(); val u=t?.webView?.url ?: t?.url ?: ""; if (u.isNotEmpty()) { val i=Intent(Intent.ACTION_SEND).apply { type="text/plain"; putExtra(Intent.EXTRA_TEXT, u) }; startActivity(Intent.createChooser(i, "共有")) } }
        top.addView(shareBtn, LinearLayout.LayoutParams(dp(52), dp(52)))
        column.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progressBar.max = 100
        progressBar.visibility = View.INVISIBLE
        column.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))

        content = FrameLayout(this)
        content.setBackgroundColor(Color.WHITE)
        column.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // 下のバー
        val bottom = LinearLayout(this)
        bottomBar = bottom
        bottom.orientation = LinearLayout.HORIZONTAL
        backBtn = flatButton("◀") { currentTab()?.webView?.let { if (it.canGoBack()) it.goBack() } }
        fwdBtn = TranslateIconView(this)
        fwdBtn.setOnClickListener { val t=currentTab(); val u=t?.webView?.url ?: t?.url ?: ""; if (u.startsWith("http")) t?.webView?.loadUrl("https://translate.google.com/translate?sl=auto&tl=ja&u=" + android.net.Uri.encode(u)) }
        pcBtn = BarIconView(this, R.drawable.ic_pc_mode, "PCモード")
        pcBtn.active = false
        pcBtn.setOnClickListener { togglePcMode() }
        dlBtn = BarIconView(this, R.drawable.ic_media_download, "動画・音声ダウンロード")
        dlBtn.setOnClickListener { openMediaSaver() }
        tabsBtn = TabCountView(this)
        tabsBtn.setOnClickListener { showTabsDialog() }
        val menuBtn = flatButton("☰") { showMenu() }
        backBtn.textSize = 22f; menuBtn.textSize = 28f
        for (b in listOf(backBtn, menuBtn)) b.includeFontPadding = false
        for (b in listOf(fwdBtn, pcBtn, dlBtn, tabsBtn)) b.translationY = dp(6).toFloat()
        for (b in listOf<View>(backBtn, fwdBtn, pcBtn, dlBtn, tabsBtn, menuBtn)) bottom.addView(b, LinearLayout.LayoutParams(0, dp(56), 1f))
        column.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        rootFrame.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        fullscreenHost = FrameLayout(this)
        fullscreenHost.setBackgroundColor(Color.BLACK)
        fullscreenHost.visibility = View.GONE
        rootFrame.addView(fullscreenHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(rootFrame)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            // 横画面は、下のジェスチャー線の余白を3分の1にする(キーボード表示中はそのまま)
            val bottomPad = if (isLandscape() && !insets.isVisible(WindowInsetsCompat.Type.ime())) b.bottom / 3 else b.bottom
            if (isInPictureInPictureMode) column.setPadding(0, 0, 0, 0) else column.setPadding(b.left, b.top, b.right, bottomPad)
            // キーボードが出ている間は、下の「戻る/進む/ホーム…」のバーを隠して、表示を広くする
            bottom.visibility = if (isInPictureInPictureMode || insets.isVisible(WindowInsetsCompat.Type.ime())) View.GONE else View.VISIBLE
            insets
        }
        applyOrientation()
    }

    private fun isLandscape() =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    /** 横画面では上下のバーを薄くして、ページの高さを広げる */
    private fun applyOrientation() {
        if (!::topBar.isInitialized || !::bottomBar.isInitialized) return
        val land = isLandscape()
        fun size(v: View, h: Int, w: Int? = null) {
            val lp = v.layoutParams ?: return
            lp.height = dp(h)
            if (w != null) lp.width = dp(w)
            v.layoutParams = lp
        }
        topBar.setPadding(dp(8), dp(if (land) 2 else 6), dp(4), dp(if (land) 2 else 6))
        val urlFrame = topBar.getChildAt(0) as ViewGroup
        size(urlFrame, if (land) 34 else 48)
        (urlFrame.getChildAt(1) as? android.widget.TextView)?.textSize = if (land) 22f else 28f
        for (i in 1 until topBar.childCount) size(topBar.getChildAt(i), if (land) 36 else 52, if (land) 44 else 52)
        for (i in 0 until bottomBar.childCount) {
            val v = bottomBar.getChildAt(i)
            size(v, if (land) 38 else 56)
            v.setPadding(v.paddingLeft, if (land) 0 else v.paddingTop, v.paddingRight, if (land) 0 else v.paddingBottom)
            (v as? android.widget.TextView)?.let {
                it.minHeight = 0; it.minimumHeight = 0
                it.textSize = if (i == 0) (if (land) 18f else 22f) else (if (land) 22f else 28f)
                it.gravity = Gravity.CENTER
            }
        }
        for (b in listOf(fwdBtn, pcBtn, dlBtn, tabsBtn)) b.translationY = dp(if (land) 0 else 6).toFloat()
        // ☰(6番目)は、他のアイコンと下端がそろうように少し下げる
        bottomBar.getChildAt(5)?.translationY = dp(if (land) 0 else 1).toFloat()
        applyStatusBar()
    }

    /** 横画面では通知領域を隠す(画面の上端から下へなぞると、一時的に表示される) */
    private fun applyStatusBar() {
        if (customView != null) return
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isLandscape()) c.hide(WindowInsetsCompat.Type.statusBars()) else c.show(WindowInsetsCompat.Type.statusBars())
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation()
        ViewCompat.requestApplyInsets(rootFrame)
    }

    // ------------------------------------------------------------------ 広告中の黒い四角
    private var adMaskView: View? = null

    /** 広告のあいだ、ミニプレーヤーのジャケット画像の位置に、アプリ側の黒い四角を重ねる(ページの表示は変えない) */
    private fun applyAdMask(wv: WebView, json: String) {
        try {
            val o = JSONObject(json).optJSONObject("adMask")
            val shown = o != null && currentTab()?.webView === wv && wv.width > 0
            if (!shown) { adMaskView?.visibility = View.GONE; return }
            val vw = o!!.optDouble("vw", 0.0)
            if (vw <= 0.0) return
            val k = wv.width / vw
            val lp = FrameLayout.LayoutParams(
                (o.optDouble("w") * k).toInt().coerceAtLeast(1),
                (o.optDouble("h") * k).toInt().coerceAtLeast(1)
            )
            lp.leftMargin = (o.optDouble("x") * k).toInt()
            lp.topMargin = (o.optDouble("y") * k).toInt()
            var v = adMaskView
            if (v == null) {
                v = View(this)
                v.setBackgroundColor(Color.BLACK)
                adMaskView = v
            }
            if (v.parent !== content) {
                (v.parent as? ViewGroup)?.removeView(v)
                content.addView(v, lp)
            } else {
                v.layoutParams = lp
            }
            v.visibility = View.VISIBLE
            v.bringToFront()
        } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ タブ
    private fun openNewTab(url: String, select: Boolean = true) {
        val t = BrowserTab(nextId++, url)
        tabs.add(t)
        if (select) selectTab(tabs.size - 1) else updateBar()
    }

    /** アドレス欄の選択やキーボードを解除する(解除しないと、前の URL が残る) */
    private fun releaseUrlBox() {
        if (!::urlBox.isInitialized || !urlBox.hasFocus()) return
        urlBox.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlBox.windowToken, 0)
    }

    private fun selectTab(i: Int) {
        releaseUrlBox()
        cur = i
        val t = tabs[i]
        ensureWebView(t)
        content.removeAllViews()
        val wv = t.webView!!
        (wv.parent as? ViewGroup)?.removeView(wv)
        content.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        updateBar()
        persistSession()
    }

    private fun revealPopup(t: BrowserTab) {
        if (!t.hiddenPopup || t !in tabs) return
        t.hiddenPopup = false
        selectTab(tabs.indexOf(t))
    }

    /** ダウンロードのためだけに開いた(何も表示していない)タブを閉じて、元のタブに戻る */
    private fun closeIfBlank(t: BrowserTab, wv: WebView) {
        val shown = wv.copyBackForwardList().currentItem?.url
        if (shown != null && shown != "about:blank") return
        t.hiddenPopup = false
        content.post {
            if (t !in tabs) return@post
            if (tabs.indexOf(t) == cur) {
                val opener = tabs.firstOrNull { it.id == t.openerId }
                if (opener != null) selectTab(tabs.indexOf(opener))
            }
            closeTab(tabs.indexOf(t))
        }
    }

    private fun closeTab(i: Int) {
        val t = tabs.removeAt(i)
        t.webView?.let { content.removeView(it); it.destroy() }
        t.webView = null
        if (tabs.isEmpty()) { cur = -1; openNewTab(Prefs.homepage); return }
        val wasCurrent = i == cur
        if (i < cur) cur--
        if (wasCurrent) selectTab(minOf(i, tabs.size - 1)) else { updateBar(); persistSession() }
    }

    private fun ensureWebView(t: BrowserTab) {
        if (t.webView != null) return
        val wv = createWebView(t)
        t.webView = wv
        wv.loadUrl(t.url)
    }

    private fun updateBar() {
        tabsBtn.count = tabs.size
        val t = currentTab() ?: return
        pcBtn.active = t.desktop
        val wv = t.webView
        CarBrowserBridge.phoneUrl = t.url
        CarBrowserBridge.phoneDesktop = t.desktop
        if (!urlBox.hasFocus()) urlBox.setText(if (t.url == "about:blank") "" else t.url)
        updateStar()
        reloadBtn.stopping = t.progress < 100
        progressBar.progress = t.progress
        progressBar.visibility = if (t.progress < 100) View.VISIBLE else View.INVISIBLE
        backBtn.alpha = if (wv != null && wv.canGoBack()) 1f else 0.4f
        fwdBtn.alpha = 1f
    }

    /** ブックマークに登録してあるページは、星を Narra.Browser の青で塗る */
    private fun updateStar() {
        val star = starBtn ?: return
        val t = currentTab() ?: return
        val marked = t.url.startsWith("http") && Prefs.isBookmarked(t.url)
        star.text = if (marked) "★" else "☆"
        star.setTextColor(if (marked) 0xFF1953E3.toInt() else Ui.TEXT)
    }

    private fun loadUrl(url: String) {
        val t = currentTab() ?: return
        ensureWebView(t)
        releaseUrlBox()
        t.url = url
        t.webView?.loadUrl(url)
        updateBar()
    }

    private fun toUrl(input: String): String {
        val t = input.trim()
        if (t.isEmpty()) return Prefs.homepage
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*://.*").matches(t)) return t
        if (t == "about:blank") return t
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?").matches(t)) return "http://$t"
        if (!t.contains(' ') && (t.contains('.') || t.startsWith("localhost")) && !t.endsWith(".")) return "https://$t"
        return Prefs.searchUrl(t)
    }

    private fun loadFromBox(text: String) { loadUrl(toUrl(text)) }

    // ------------------------------------------------------------------ WebView
    private fun defaultUaString(): String {
        if (defaultUa.isEmpty()) defaultUa = WebSettings.getDefaultUserAgent(this)
        return defaultUa
    }

    private fun mobileUa(): String = defaultUaString().replace("; wv", "").replace(" Version/4.0", "")

    /** この端末の WebView(Chromium)のバージョン。PC 用の UA・Client Hints・JS のすべてで同じ値を使い、食い違いを無くす */
    private fun chromeFullVersion(): String =
        Regex("Chrome/([0-9.]+)").find(defaultUaString())?.groupValues?.get(1) ?: "131.0.0.0"

    private fun desktopUa(): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + chromeFullVersion() + " Safari/537.36"

    /** UA 文字列と、HTTP ヘッダの Client Hints(Sec-CH-UA-Platform など)の両方を、タブの PC/スマホ設定に合わせる */
    private fun applyUa(t: BrowserTab) {
        val wv = t.webView ?: return
        wv.settings.userAgentString = if (t.desktop) desktopUa() else mobileUa()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            try {
                val md = if (t.desktop) {
                    val full = chromeFullVersion()
                    val major = full.substringBefore('.')
                    fun brand(b: String, major: String, full: String) =
                        UserAgentMetadata.BrandVersion.Builder().setBrand(b).setMajorVersion(major).setFullVersion(full).build()
                    UserAgentMetadata.Builder()
                        .setBrandVersionList(listOf(
                            brand("Chromium", major, full),
                            brand("Google Chrome", major, full),
                            brand("Not_A Brand", "24", "24.0.0.0")
                        ))
                        .setFullVersion(full)
                        .setPlatform("Windows")
                        .setPlatformVersion("15.0.0")
                        .setMobile(false)
                        .setModel("")
                        .setArchitecture("x86")
                        .setBitness(64)
                        .setWow64(false)
                        .build()
                } else {
                    UserAgentMetadata.Builder().build()   // 標準に戻す
                }
                WebSettingsCompat.setUserAgentMetadata(wv.settings, md)
            } catch (_: Exception) { }
        }
    }

    /**
     * アプリの名前を伝えるヘッダ(X-Requested-With)を送らないようにする。
     * WebView は、何も指定しないと、すべてのサイトにこのアプリの名前を伝える。サイト側はこれで「アプリ内ブラウザ」と判断し、
     * Spotify の「アプリをインストール」案内や、ログインの拒否などに使うことがある。
     */
    private fun applyRequestedWith(wv: WebView?) {
        if (wv == null) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) return
        try {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(wv.settings, if (Prefs.hideRequestedWith) emptySet() else setOf("*"))
        } catch (_: Exception) { }
    }

    /** PC モードのときに、ページの読み込み前に差し込む JavaScript(navigator の偽装と、画面幅 1280px の指定) */
    private fun desktopJs(): String {
        val full = chromeFullVersion()
        return DESKTOP_JS.replace("@@FULL@@", full).replace("@@MAJOR@@", full.substringBefore('.'))
    }

    // 再生中は、ホーム画面・画面消灯・他アプリへ移っても WebView へ「見えている」と伝え続ける。
    // onPause で一度だけ dispatch しても、その後にシステムが不可視を dispatch して上書きするため、
    // WebView 自身が不可視通知を受け取る場所で止める必要がある。
    private inner class BgWebView : WebView(this@MainActivity) {
        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(if (mediaPlaying || wantPlaying) View.VISIBLE else visibility)
        }
        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, if (mediaPlaying || wantPlaying) View.VISIBLE else visibility)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createWebView(t: BrowserTab): WebView {
        val wv = BgWebView()
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
        }
        t.webView = wv
        applyUa(t)
        applyRequestedWith(wv)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !Prefs.blockThirdPartyCookies)
        wv.addJavascriptInterface(GmBridge(wv) { url -> openNewTab(url) }, UserScripts.BRIDGE_NAME)
        wv.addJavascriptInterface(NativeBridge(this, wv), "NarraNative")
        wv.addJavascriptInterface(MediaBridge(wv), "NarraMedia")
        // Bitwarden などの自動入力の対象にする
        wv.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        // パスキー: ブラウザとして、開いているサイトのパスキーを端末の管理アプリに渡す
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) runCatching {
            androidx.webkit.WebSettingsCompat.setWebAuthenticationSupport(
                wv.settings, androidx.webkit.WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER
            )
        }
        wv.addJavascriptInterface(VideoDelay.Bridge(), "NarraDelay")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(wv, VideoDelay.MSE_JS, setOf("*")) }
        }
        wv.addJavascriptInterface(SpotifyAdBridge(), "NarraSpotAd")
        wv.addJavascriptInterface(SpotifyPlayerBridge({ json -> if (json.startsWith("{\"skipMute\"")) { if (t.pageHost == "open.spotify.com" || YoutubeAds.isYoutubeHost(t.pageHost ?: "")) { val ms = json.filter { it.isDigit() }.toLongOrNull() ?: 0L; if (ms > 0) { if (Prefs.skipDeviceMute) SkipMute.on(this, ms) } else SkipMute.off() } } else if (json.startsWith("{\"keepOn\"")) { wv.keepScreenOn = json.contains("true") } else if (json.startsWith("{\"adMask\"")) { wv.post { applyAdMask(wv, json) } } else if (spWebView == null || spWebView === wv) spPlayer?.update(json) }, { showSpotifyPlayer(wv) }), "NarraSpPlayer")
        wv.addJavascriptInterface(NarraNetBridge(wv, { t.desktop }, { desktopUa() }, { chromeFullVersion() }, { t.pageHost }), "NarraNet")
        wv.webViewClient = BrowserClient(t)
        wv.webChromeClient = BrowserChrome(t)
        wv.setDownloadListener { url, ua, cd, mime, _ ->
            if (url.substringBefore('?').lowercase().endsWith(".user.js")) UserScriptUi.installFromUrl(this, url)
            else enqueueDownload(url, ua, cd, mime)
            closeIfBlank(t, wv)
        }
        wv.setOnLongClickListener { onLongPress(wv) }
        installScripts(t, wv)
        return wv
    }

    private fun installScripts(t: BrowserTab, wv: WebView) {
        for (h in t.handles) { try { h.remove() } catch (_: Exception) { } }
        t.handles.clear()
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, PrivacyGuard.script(), setOf("*")))
            t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, "Object.defineProperty(document,'visibilityState',{get:()=>'visible'});Object.defineProperty(document,'hidden',{get:()=>false});document.hasFocus=()=>true;var _p=HTMLMediaElement.prototype.pause;HTMLMediaElement.prototype.pause=function(){if(window.__narraKeep&&window.innerWidth<600&&window.innerHeight<600)return;return _p.call(this)};['visibilitychange','blur','pagehide'].forEach(e=>{document.addEventListener(e,ev=>ev.stopImmediatePropagation(),true);window.addEventListener(e,ev=>ev.stopImmediatePropagation(),true)});", setOf("*")))
        } catch (_: Exception) { }
        try {
            t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, SPOTIFY_EME_JS, SPOTIFY_ORIGINS))
        } catch (_: Exception) { }
        if (Prefs.spotifyAdMode != 0) {
            try {
                t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, SpotifyAds.js(Prefs.spotifyAdMode), SpotifyAds.ORIGINS))
            } catch (_: Exception) { }
        }
        try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, SpotifyDump.JS, SpotifyLayout.ORIGINS)) } catch (_: Exception) { }
        try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, AppPromo.SPOTIFY_JS, SpotifyLayout.ORIGINS)) } catch (_: Exception) { }
        if (Prefs.hideAppPromo) try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, AppPromo.JS, setOf("*"))) } catch (_: Exception) { }
        if (t.desktop && Prefs.spotifyLayout) {
            try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, SpotifyLayout.js(Prefs.spotifyLayoutWidth), SpotifyLayout.ORIGINS)) } catch (_: Exception) { }
            try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, SpotifyPlayerJs.JS, SpotifyLayout.ORIGINS)) } catch (_: Exception) { }
        }
        if (t.desktop) {
            try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, desktopJs(), setOf("*"))) } catch (_: Exception) { }
        }
        if (Prefs.youtubeMode != 0) {
            try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, YoutubeAds.js(Prefs.youtubeMode, YoutubeRules.json), YoutubeAds.ORIGINS)) } catch (_: Exception) { }
        }
        // 次の動画に切り替わるときの雑音対策(広告対策の方式に関係なく使う)
        try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, YoutubeSkip.JS, YoutubeAds.ORIGINS)) } catch (_: Exception) { }
        for (s in UserScripts.all()) {
            if (!s.enabled) continue
            try { t.handles.add(WebViewCompat.addDocumentStartJavaScript(wv, UserScripts.wrapper(s), setOf("*"))) } catch (_: Exception) { }
        }
    }


    // ミニプレーヤー (PiP): 再生中にホーム画面などへ移ったら小窓にする
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 再生中(または直前まで再生)で、利用者が止めていない時だけ小窓にする。
        // 無条件だと、再生していない時もホームへ移るたび小窓になってしまう
        val recent = !userPaused && lastPlayingAt > 0 &&
            android.os.SystemClock.elapsedRealtime() - lastPlayingAt < 30000
        if ((mediaPlaying || wantPlaying || recent) && !userPaused) {
            // 離れる直前に一時停止阻止を有効化する。再生報告のたびに有効化すると
            // 手動の一時停止まで止めてしまうため、ここでだけ立てる。
            // 自動 PiP の早期 return より前に置くこと
            currentTab()?.webView?.evaluateJavascript("window.__narraKeep=1;window.__narraTouched=0", null)
            if ((currentTab()?.url ?: "").contains("youtube")) { currentTab()?.webView?.evaluateJavascript("(function(){var mp=document.getElementById('movie_player');if(mp&&mp.setPlaybackQuality){if(!window.__narraSavedQuality&&mp.getPlaybackQuality)window.__narraSavedQuality=mp.getPlaybackQuality();mp.setPlaybackQuality('small')}})()", null) }
        }
        // 小窓にするのは映像の再生中だけ。音声や一時停止中はメディアコントロールのみ
        val pip = (mediaPlaying || wantPlaying) && mediaIsVideo && !userPaused
        if (!pip && !isInPictureInPictureMode) updatePipAutoEnter(false)
        if (pip && android.os.Build.VERSION.SDK_INT >= 26 && !isInPictureInPictureMode) {
            // Android 12+ で自動 PiP が有効な時はシステムが小窓へ移す。
            // ここで手動でも enter すると競合して小窓が出ないことがあるため任せる
            if (android.os.Build.VERSION.SDK_INT >= 31 && pipAutoEnter) return
            try {
                pipAutoEnter = true
                enterPictureInPictureMode(pipParams(true))
            } catch (_: Exception) { }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // 小窓ではアドレス欄と下のバーを隠して映像だけにする。戻ったら元に戻す
        val v = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        if (isInPictureInPictureMode) { ytResumeTries = 0; ytPlayingSince = 0L }
        // 小窓では余白を消して映像を窓いっぱいに。戻ったら insets で復元
        if (::column.isInitialized) {
            if (isInPictureInPictureMode) column.setPadding(0, 0, 0, 0)
            else ViewCompat.requestApplyInsets(column)
        }
        if (::topBar.isInitialized) topBar.visibility = v
        // YouTube 小窓では映像を窓いっぱいにする。video 要素だけを fixed にしても、
        // 親のプレイヤーが transform / overflow:hidden を持つと fixed はその親の
        // 中に閉じ込められて右へ寄り、左が黒く切れる (v1.8.52 までの実機表示)。
        // そのため video から body までの祖先全部に同じ全画面指定を付ける。
        // TVer など小窓表示が正常なサイトには触らない
        tabs.forEach { it.webView?.evaluateJavascript(
            if (isInPictureInPictureMode && (it.url ?: "").contains("youtube")) PIP_FILL_JS else PIP_UNFILL_JS, null) }
        // 移行の瞬間にサイト側が止めた場合、800ms 周期の自動再開を待つと
        // 一瞬の停止が長く感じる。再生を続けたい時だけ即時と400ms後に
        // 止まっていたら再生し直す (再生中なら何もしない)
        if (wantPlaying && !userPaused) {
            val wv2 = currentTab()?.webView
            for (delay in longArrayOf(0L, 150L, 400L, 800L)) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (wantPlaying && !userPaused) wv2?.evaluateJavascript(
                        "(function(){var m=window.__narraMediaEl||document.querySelector('video,audio');" +
                        "if(m&&m.paused&&!m.ended){try{var p=m.play();if(p&&p.catch)p.catch(function(){})}catch(e){}}})()",
                        null)
                }, delay)
            }
        }
        if (!isInPictureInPictureMode) {
            currentTab()?.webView?.setInitialScale(0); currentTab()?.webView?.requestLayout()
            // 戻った直後は WebView の寸法がまだ小窓のままのことがあり、その時点で
            // resize を送っても YouTube は小さい寸法で組み直してしまう。
            // 寸法が戻ってから効くよう、少し待って2回送る
            val wv = currentTab()?.webView
            for (delay in longArrayOf(350L, 900L)) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (!isInPictureInPictureMode) {
                        // 戻る遷移中に onPause が小窓表示を付け直すと、最初の解除が
                        // 空振りして再生画面だけ残ることがある。resize と一緒に
                        // 解除も送り直す (v1.8.81)
                        wv?.evaluateJavascript(PIP_UNFILL_JS, null)
                        wv?.evaluateJavascript(
                            "window.dispatchEvent(new Event('resize'))", null)
                    }
                }, delay)
            }
        }
        if (::bottomBar.isInitialized) bottomBar.visibility = v
        if (::progressBar.isInitialized && isInPictureInPictureMode) progressBar.visibility = View.INVISIBLE
        // 小窓から戻ったら、再生中なら自動 PiP を確実に再設定する
        if (!isInPictureInPictureMode) {
            releaseKeepAndSync()
            if (mediaPlaying) updatePipAutoEnter(mediaIsVideo, force = true)
        }
    }

    // 小窓から戻ったら、一時停止阻止を解除するだけでなく再生状態を同期し直す。
    // 小窓中は YouTube の pause() を止めるため、YouTube 側の表示だけ
    // 「一時停止中」になって実再生とずれることがある (戻った後に再生マークが
    // 出て一時停止できない、v1.8.64/v1.8.70/v1.8.72 の実機症状)。
    // v1.8.73〜74 は実 pause→play で同期したが、戻った時の一瞬の停止に
    // なった。v1.8.75 は同期自体を外したため一時停止が再発する恐れがある。
    // v1.8.76 は再生を止めず play/playing イベントだけ送って同期を試みる。
    // 小窓を×で閉じた場合 (背景のまま) は同期しない。
    private fun releaseKeepAndSync() {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!isInPictureInPictureMode && !appInBackground) {
                // 触れた時・前面復帰時にも小窓表示の解除を送る。解除は
                // onPictureInPictureModeChanged の1回だけだと、遷移中の
                // 付け直しで再生画面だけ残ることがある (v1.8.81)
                tabs.forEach { it.webView?.evaluateJavascript(PIP_UNFILL_JS, null) }
                currentTab()?.webView?.evaluateJavascript(
                    "(function(){window.__narraKeep=0;" +
                    "var mp=document.getElementById('movie_player');" +
                    "if(mp&&mp.setPlaybackQuality&&window.__narraSavedQuality&&window.__narraSavedQuality!='small')mp.setPlaybackQuality(window.__narraSavedQuality);" +
                    "window.__narraSavedQuality=null;" +
                    "var m=window.__narraMediaEl||document.querySelector('video,audio');" +
                    // 実 pause->play は戻った時の一瞬の停止になるため、再生中なら
                    // play/playing イベントだけを送って表示を実再生に合わせる
                    "if(m&&!m.paused){try{m.dispatchEvent(new Event('play'));" +
                    "m.dispatchEvent(new Event('playing'))}catch(e){}}})()",
                    null
                )
            }
        }, 700)
    }

    override fun onStart() {
        super.onStart()
        appInBackground = false
    }

    override fun onStop() {
        super.onStop()
        appInBackground = true
        if (!userPaused && !mediaPlaying && lastPlayingAt > 0 &&
            android.os.SystemClock.elapsedRealtime() - lastPlayingAt < 10000) wantPlaying = true
        if (wantPlaying && !userPaused && !mediaPlaying) scheduleMediaResume()
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        // 触れたら解除+同期を予約する (単に解除だけだと表示のずれが残る)
        if (!isInPictureInPictureMode) releaseKeepAndSync()
        return super.dispatchTouchEvent(ev)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // タスク一覧から戻った時は focus 復帰でも解除+同期する (v1.8.86)
        if (hasFocus && !isInPictureInPictureMode) releaseKeepAndSync()
        if (hasFocus && !isInPictureInPictureMode) applyStatusBar()
    }

    override fun onResume() {
        super.onResume()
        // 前面に戻ったら一時停止阻止を解除し、再生状態を同期し直す
        releaseKeepAndSync()
        SkipMute.recover(this)   // 端末のミュートを解除し損ねていたら、ここで戻す
        if (YtNative.active) YtNative.notifyEnd(tabs.map { it.webView })   // 内蔵プレイヤーから戻った
        tabs.forEach { applyRequestedWith(it.webView) }   // 設定の変更を反映
        if (Prefs.youtubeMode in 5..7) YtNative.warmup()   // 再生開始を早くする準備
        for (t in tabs) {
            val wv = t.webView ?: continue
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !Prefs.blockThirdPartyCookies)
            installScripts(t, wv)
        }
        // VPN のアプリから戻った時などに、状態が変わっていれば Spotify を接続し直す
        if (VpnSwitch.changed(this)) resetSpotifyConnection(false)
    }

    /** Spotify のタブの通信キャッシュと Service Worker を消して読み込み直す(ログインは残る) */
    private fun resetSpotifyConnection(manual: Boolean) {
        var count = 0
        for (t in tabs) {
            val wv = t.webView ?: continue
            val host = Uri.parse(wv.url ?: continue).host ?: continue
            if (host != "spotify.com" && !host.endsWith(".spotify.com")) continue
            wv.clearCache(true)
            wv.evaluateJavascript(
                "(function(){var done=false;function go(){if(!done){done=true;location.reload();}}" +
                "setTimeout(go,3000);(async function(){try{" +
                "var r=await navigator.serviceWorker.getRegistrations();await Promise.all(r.map(function(x){return x.unregister();}));" +
                "var k=await caches.keys();await Promise.all(k.map(function(x){return caches.delete(x);}));" +
                "}catch(e){}go();})();})()", null)
            count++
        }
        if (count > 0) toast("Spotify を接続し直しています")
        else if (manual) toast("開いている Spotify のタブがありません")
    }

    override fun onPause() {
        super.onPause()
        // 画面消灯など onUserLeaveHint が来ない離脱でも、再生中なら一時停止を阻止する
        if ((mediaPlaying || wantPlaying) && !userPaused) {
            currentTab()?.webView?.evaluateJavascript("window.__narraKeep=1;window.__narraTouched=0", null)
            // ここでは小窓表示 (PIP_FILL) を付けない。タスク一覧を開いただけでも
            // onPause は来るため、小窓にならない離脱で付けると戻った時に
            // 再生画面だけ/位置ずれが残る (2026-12-22 実機: タスクを並べて戻すと発生)。
            // 小窓表示は実際に小窓へ入った時 (onPictureInPictureModeChanged(true)) だけ付ける
        }
        CookieManager.getInstance().flush()
        persistSession()
    }

    private fun persistSession() {
        val kept = tabs.filter { (it.webView?.url ?: it.url) != "about:blank" }
        if (kept.isEmpty()) {
            Prefs.saveSession(listOf(Prefs.homepage), 0, listOf(false))
        } else {
            Prefs.saveSession(
                kept.map { it.webView?.url ?: it.url },
                kept.indexOf(currentTab()).coerceAtLeast(0),
                kept.map { it.desktop }
            )
        }
    }

    override fun onDestroy() {
        resumeHandler.removeCallbacksAndMessages(null)
        try { stopService(Intent(this, PlaybackService::class.java)) } catch (_: Exception) {}
        mediaActionHandler = null
        try { getSystemService(android.app.NotificationManager::class.java)?.cancel(MEDIA_NOTIF_ID) } catch (_: Exception) {}
        // セッションは車載側と共用なので解放しない
        if (!carOwnsMedia) {
            mediaSession?.setPlaybackState(carPlaybackState(false, 0L))
            mediaSession?.isActive = false
        }
        mediaSession = null
        SkipMute.off()
        for (t in tabs) { t.webView?.destroy(); t.webView = null }
        super.onDestroy()
    }

    private fun guessType(r: WebResourceRequest): Int {
        val path = (r.url.path ?: "").lowercase()
        val accept = r.requestHeaders["Accept"] ?: ""
        return when {
            path.endsWith(".js") || path.endsWith(".mjs") -> FilterEngine.T_SCRIPT
            path.endsWith(".css") -> FilterEngine.T_STYLE
            path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".gif") ||
                path.endsWith(".webp") || path.endsWith(".svg") || path.endsWith(".ico") || path.endsWith(".avif") ||
                accept.startsWith("image/") -> FilterEngine.T_IMAGE
            path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".mp3") || path.endsWith(".m3u8") ||
                path.endsWith(".ts") || path.endsWith(".m4s") -> FilterEngine.T_MEDIA
            path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") || path.endsWith(".otf") -> FilterEngine.T_FONT
            accept.contains("text/html") -> FilterEngine.T_SUBDOC
            else -> FilterEngine.T_SCRIPT or FilterEngine.T_XHR or FilterEngine.T_OTHER
        }
    }

    private inner class BrowserClient(val tab: BrowserTab) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // 診断用: Spotify の再生に関わりそうな通信(接続の登録・再生の命令・DRM のライセンスなど)の宛先を覚えておく
            val h0 = request.url.host ?: ""
            MediaGrabber.sniff(tab.media, request)
            if (!request.isForMainFrame && (h0.endsWith("spotify.com") || h0.endsWith("scdn.co") || h0.endsWith("spotifycdn.com") || h0.endsWith("akamaized.net")) && tab.consoleLog.size < 200) {
                try {
                    val pathH = request.url.path ?: ""
                    val keyPath = listOf("track-playback", "connect-state", "clienttoken", "player/command").any { pathH.contains(it) }
                    val hdrCap = if (keyPath) 24 else 8
                    if (tab.consoleLog.count { it.startsWith("R HDR") } < hdrCap) {
                        val hd = request.requestHeaders
                        fun hv(k: String): String = hd.entries.firstOrNull { it.key.equals(k, true) }?.value ?: "無"
                        tab.consoleLog.add("R HDR " + request.method + " " + h0 + pathH.take(40) + " xrw=" + hv("X-Requested-With") + " ch-ua=" + hv("Sec-CH-UA") + " ch-mobile=" + hv("Sec-CH-UA-Mobile") + " ch-platform=" + hv("Sec-CH-UA-Platform") + " ch-pv=" + hv("Sec-CH-UA-Platform-Version") + " ch-model=" + hv("Sec-CH-UA-Model") + " ch-arch=" + hv("Sec-CH-UA-Arch") + " ch-bitness=" + hv("Sec-CH-UA-Bitness") + " ch-wow64=" + hv("Sec-CH-UA-WoW64") + " ch-fullver=" + hv("Sec-CH-UA-Full-Version-List"))
                    }
                } catch (_: Exception) { }
                val path0 = request.url.path ?: ""
                if (listOf("connect-state", "track-playback", "widevine", "license", "playback", "command", "audio", "melody", "gabo", "token", "metadata", "storage-resolve", "apresolve", "dealer", "manifest", "keymaster").any { path0.contains(it) }) {
                    tab.consoleLog.add("R " + request.method + " " + h0 + path0.take(90))
                }
            }
            // Spotify の広告の音声は、通信の段階で無音データに差し替える(早送りより速く広告が終わる)
            if (Prefs.spotifyAdMode != 0 && !request.isForMainFrame) {
                val ph = tab.pageHost ?: ""
                if (ph == "spotify.com" || ph.endsWith(".spotify.com")) {
                    try { SpotifyAdSilence.intercept(request)?.let { return it } } catch (_: Exception) { }
                }
            }
            if (!Prefs.adBlock || request.isForMainFrame) return null
            val scheme = request.url.scheme
            if (scheme != "http" && scheme != "https") return null
            val host = tab.pageHost
            if (Prefs.isSiteAllowed(host)) return null
            // YouTube では、通常の広告ブロック(通信の遮断)は使わず、広告の処理を専用のスクリプトに任せる。
            // 両方を重ねると、YouTube が広告の通信の失敗を検知して再生開始が遅れる
            if (Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(host)) return null
            if (AdBlocker.shouldBlock(request.url.toString(), host, guessType(request))) {
                tab.blocked.incrementAndGet()
                if (tab.blockedLog.size < 300) tab.blockedLog.add(request.url.toString())
                return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            val scheme = u.scheme?.lowercase() ?: return true
            if (scheme == "tel" || scheme == "mailto" || scheme == "sms") {
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) { }
                return true
            }
            if (scheme != "http" && scheme != "https") return true   // アプリ起動・ストア誘導(intent: market: など)は開かない
            if (!request.isForMainFrame) return false
            val s = u.toString()
            if (request.hasGesture() && s.substringBefore('?').substringBefore('#').lowercase().endsWith(".user.js")) {
                UserScriptUi.installFromUrl(this@MainActivity, s)
                return true
            }
            var out = s
            if (Prefs.deAmp) out = Tracking.deAmpUrl(out)
            if (Prefs.trackingRemoval) out = Tracking.clean(out)
            if (out != s) {
                view.loadUrl(out)
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            tab.progress = 0
            if (url != null) { tab.url = url; tab.pageHost = FilterEngine.hostOf(url.lowercase()) }
            tab.blocked.set(0)
            tab.blockedLog.clear()
            tab.media.clear()
            persistSession()
            tab.consoleLog.clear()
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                if (tab.desktop) view.evaluateJavascript(desktopJs(), null)
                if (Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(tab.pageHost)) view.evaluateJavascript(YoutubeAds.js(Prefs.youtubeMode, YoutubeRules.json), null)
                for (s in UserScripts.all()) if (s.enabled) view.evaluateJavascript(UserScripts.wrapper(s), null)
            }
            if (isCurrent(tab)) updateBar()
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            applyCosmetic(view, tab)
            if (url != null && url != "about:blank") revealPopup(tab)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            tab.progress = 100
            if (url != null) tab.url = url
            applyCosmetic(view, tab)
            if (Prefs.deAmp) view.evaluateJavascript(DEAMP_JS, null)
            view.evaluateJavascript(MEDIA_REPORT_JS, null)
            applyVideoDelay(view)
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) Prefs.addHistory(tab.title, url)
            if (isCurrent(tab)) updateBar()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (url != null) { tab.url = url; tab.pageHost = FilterEngine.hostOf(url.lowercase()) }
            if (isCurrent(tab)) updateBar()
        }

        /** 読み込みに失敗した通信(名前解決・接続の失敗など)と、HTTP の失敗(400番台以上)を、診断用に覚えておく */
        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (tab.consoleLog.size < 200) tab.consoleLog.add("H " + errorResponse.statusCode + " " + request.method + " " + (request.url.host ?: "") + (request.url.path ?: "").take(120))
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) {
                if (tab.consoleLog.size < 200) tab.consoleLog.add("N " + error.description + " " + request.method + " " + (request.url.host ?: "") + (request.url.path ?: "").take(120))
                return
            }
            val failing = request.url.toString()
            val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
                "<body style='font-family:sans-serif;padding:24px;color:#333'><h3>ページを開けませんでした</h3>" +
                "<p style='word-break:break-all'>" + android.text.TextUtils.htmlEncode(failing) + "</p>" +
                "<p>" + android.text.TextUtils.htmlEncode(error.description.toString()) + "</p></body></html>"
            view.loadDataWithBaseURL(failing, html, "text/html", "UTF-8", failing)
        }
    }

    private fun applyCosmetic(view: WebView, tab: BrowserTab) {
        if (!Prefs.adBlock || Prefs.isSiteAllowed(tab.pageHost)) return
        val host = tab.pageHost ?: return
        if (Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(host)) return   // YouTube は専用の CSS を使う(大量のセレクタで画面が重くなるのを避ける)
        val js = AdBlocker.cosmeticJs(host) ?: return
        view.evaluateJavascript(js, null)
    }

    private inner class BrowserChrome(val tab: BrowserTab) : WebChromeClient() {
        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            val u = view.url ?: return
            if (icon != null) Favicons.save(applicationContext, u, icon)
        }

        /** ページのコンソールに出たエラーと警告を覚えておく(「ページの診断」で見られる) */
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR || m.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                if (tab.consoleLog.size < 200) {
                    val src = (m.sourceId() ?: "").substringAfterLast('/').take(40)
                    tab.consoleLog.add((if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) "E " else "W ") + m.message().take(300) + (if (src.isNotEmpty()) " [" + src + ":" + m.lineNumber() + "]" else ""))
                }
            } else if (tab.consoleLog.size < 200) {
                // 再生・DRM に関係しそうな、通常のログも少し残す
                val low = m.message().lowercase()
                if (listOf("drm", "widevine", "license", "mediakey", "encrypted", "playback", "autoplay", "notallowed", "play()").any { low.contains(it) }) {
                    tab.consoleLog.add("I " + m.message().take(300))
                }
            }
            return false
        }

        /** 動画の読み込み中に出る、灰色の背景に黒い再生マークの画像を、真っ黒な画像に置き換える */
        override fun getDefaultVideoPoster(): Bitmap? {
            val b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.BLACK)
            return b
        }

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
            if (isCurrent(tab)) updateBar()
        }

        override fun onReceivedTitle(view: WebView, title: String?) { tab.title = title ?: "" }

        override fun onPermissionRequest(request: PermissionRequest) {
            // DRM(Widevine)の再生に必要な権限だけ、https のサイトに許可する。カメラ・マイクなどは許可しない
            val ok = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            if (ok.isNotEmpty() && request.origin?.scheme == "https") request.grant(ok.toTypedArray()) else request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            callback?.invoke(origin, false, false)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) { callback.onCustomViewHidden(); return }
            customView = view
            customCallback = callback
            fullscreenHost.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            fullscreenHost.visibility = View.VISIBLE
            WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        }

        override fun onHideCustomView() { hideCustomView() }

        override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = filePathCallback
            return try {
                fileLauncher.launch(params.createIntent())
                true
            } catch (_: Exception) {
                fileCallback = null
                false
            }
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
            if (!isUserGesture) return false
            val nt = BrowserTab(nextId++, "about:blank")
            nt.desktop = tabs.firstOrNull { it.webView === view }?.desktop == true
            nt.webView = createWebView(nt)
            tabs.add(nt)
            nt.hiddenPopup = true
            nt.openerId = tabs.firstOrNull { it.webView === view }?.id ?: -1
            content.addView(nt.webView, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            content.postDelayed({ revealPopup(nt) }, 1500)
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = nt.webView
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            val i = tabs.indexOfFirst { it.webView === window }
            if (i >= 0) closeTab(i)
        }

        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            AlertDialog.Builder(this@MainActivity).setMessage(message)
                .setPositiveButton("OK") { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            AlertDialog.Builder(this@MainActivity).setMessage(message)
                .setPositiveButton("OK") { _, _ -> result.confirm() }
                .setNegativeButton("キャンセル") { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
            val et = EditText(this@MainActivity)
            et.setText(defaultValue ?: "")
            AlertDialog.Builder(this@MainActivity).setMessage(message).setView(et)
                .setPositiveButton("OK") { _, _ -> result.confirm(et.text.toString()) }
                .setNegativeButton("キャンセル") { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }
    }

    private fun hideCustomView() {
        val v = customView ?: return
        fullscreenHost.removeView(v)
        fullscreenHost.visibility = View.GONE
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        applyStatusBar()
    }

    // ------------------------------------------------------------------ Spotify のアプリ側再生画面
    private fun showSpotifyPlayer(wv: WebView) {
        if (spPlayer?.parent != null) return
        spWebView = wv
        val v = SpotifyPlayerView(this, { name, arg -> spCommand(name, arg) }, { hideSpotifyPlayer() })
        spPlayer = v
        content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        spCommand("active", 1.0)
    }

    private fun hideSpotifyPlayer() {
        spCommand("active", 0.0)
        spPlayer?.let { content.removeView(it) }
        spPlayer = null
        spWebView = null
    }

    private fun spCommand(name: String, arg: Double) {
        val wv = spWebView ?: currentTab()?.webView ?: return
        val a = if (arg.isNaN()) "null" else arg.toString()
        wv.evaluateJavascript("window.__narraSp&&window.__narraSp.cmd('" + name + "'," + a + ")", null)
    }

    private fun handleBack() {
        if (customView != null) { hideCustomView(); return }
        if (spPlayer?.parent != null) { hideSpotifyPlayer(); return }
        val wv = currentTab()?.webView
        if (wv != null && wv.canGoBack()) { wv.goBack(); return }
        if (tabs.size > 1) { closeTab(cur); return }
        finish()
    }

    // ------------------------------------------------------------------ ダウンロード・長押し
    private fun enqueueDownload(url: String, ua: String?, cd: String?, mime: String?, fileName: String? = null) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) { toast("このリンクは保存できません"); return }
        try {
            val name = fileName ?: URLUtil.guessFileName(url, cd, mime)
            val req = DownloadManager.Request(Uri.parse(url))
            req.setTitle(name)
            val anyWifi = !Prefs.downloadOnMobile && Prefs.meteredWifiOk
            req.setAllowedOverMetered(Prefs.downloadOnMobile || anyWifi)
            if (anyWifi) req.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
            req.setAllowedOverRoaming(Prefs.downloadOnMobile)
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            req.addRequestHeader("User-Agent", ua ?: mobileUa())
            currentTab()?.url?.let { req.addRequestHeader("Referer", it) }
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            val id = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            DownloadHistory.add(this, name, null, id)
            toast(if (MediaGrabber.blockedByMetered(this)) "Wi-Fi 接続後にダウンロードします: $name" else "ダウンロードを開始: $name")
        } catch (e: Exception) {
            toast("ダウンロードできませんでした: " + (e.message ?: ""))
        }
    }

    private fun onLongPress(wv: WebView): Boolean {
        val r = wv.hitTestResult
        val extra = r.extra ?: return false
        when (r.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> { showLinkMenu(extra, null); return true }
            WebView.HitTestResult.IMAGE_TYPE -> { showLinkMenu(null, extra); return true }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val h = Handler(Looper.getMainLooper()) { m ->
                    showLinkMenu(m.data?.getString("url"), extra)
                    true
                }
                wv.requestFocusNodeHref(h.obtainMessage())
                return true
            }
        }
        return false
    }

    private fun showLinkMenu(link: String?, image: String?) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (link != null) {
            items.add("新しいタブで開く" to { openNewTab(link) })
            items.add("リンクをコピー" to { copyText(link) })
            items.add("リンクを共有" to { shareText(link) })
        }
        if (image != null) {
            items.add("画像を保存" to { enqueueDownload(image, null, null, null) })
            items.add("画像を新しいタブで開く" to { openNewTab(image) })
        }
        if (items.isEmpty()) return
        AlertDialog.Builder(this).setTitle(link ?: image)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show()
    }

    private fun copyText(s: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", s))
        toast("コピーしました")
    }

    private fun shareText(s: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s)
        startActivity(Intent.createChooser(i, "共有"))
    }

    // ------------------------------------------------------------------ ダイアログ
    private fun showTabsDialog() {
        val grid = android.widget.GridLayout(this).apply { columnCount = 2; setPadding(24,24,24,24); layoutParams = android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT) }
        val scroll = android.widget.ScrollView(this).apply { addView(grid) }
        lateinit var d: AlertDialog
        // タブを閉じた後は一覧を開いたまま、中身だけを作り直す
        fun fill() {
        grid.removeAllViews()
        tabs.forEachIndexed { i, t ->
            val card = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(12,12,12,12) }
            val head = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val mark = android.widget.ImageView(this).apply { layoutParams = android.widget.LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(6); gravity = Gravity.CENTER_VERTICAL } }
            Favicons.into(mark, t.webView?.url ?: t.url)
            head.addView(mark)
            head.addView(android.widget.TextView(this).apply { text = (if (i==cur) "● " else "") + t.title.ifEmpty { t.url }; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
            head.addView(android.widget.TextView(this).apply { text = "×"; textSize = 32f; gravity = Gravity.CENTER; includeFontPadding = false; contentDescription = "タブを閉じる"; layoutParams = android.widget.LinearLayout.LayoutParams(dp(48), dp(48)); setOnClickListener {
                val index = tabs.indexOf(t)
                if (index >= 0) {
                    // 最後の1件を閉じた時は、新しいタブが開くので一覧も閉じる
                    val last = tabs.size == 1
                    closeTab(index)
                    if (last) d.dismiss() else fill()
                }
            } })
            card.addView(head)
            val img = android.widget.ImageView(this).apply { layoutParams = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 560); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
            try { val wv=t.webView; if (wv!=null && wv.width>0) { val bmp=android.graphics.Bitmap.createBitmap(wv.width, wv.height, android.graphics.Bitmap.Config.ARGB_8888); wv.draw(android.graphics.Canvas(bmp)); img.setImageBitmap(bmp) } } catch (_: Exception) {}
            card.addView(img)
            card.setOnClickListener { d.dismiss(); selectTab(tabs.indexOf(t)) }
            card.layoutParams = android.widget.GridLayout.LayoutParams().apply { width = 0; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f) }; grid.addView(card)
        }
        }
        fill()
        d = AlertDialog.Builder(this).setTitle("タブ").setView(scroll)
            .setPositiveButton("新しいタブ") { _, _ -> openNewTab(Prefs.homepage) }
            .setNegativeButton("閉じる", null).create()
        d.show()
    }

    private fun togglePcMode() {
        val t = currentTab() ?: return
        t.desktop = !t.desktop
        pcBtn.active = t.desktop
        persistSession()
        applyUa(t)
        t.webView?.let { installScripts(t, it); it.reload() }
        toast(if (t.desktop) "PC版表示: ON" else "PC版表示: OFF")
    }

    private fun openMediaSaver() {
        val t = currentTab() ?: return
        if (t.webView?.url?.startsWith("http") != true) { toast("このページでは使えません"); return }
        MediaGrabber.show(this, t) { u, mime, name -> enqueueDownload(u, t.webView?.settings?.userAgentString, null, mime, name) }
    }

    private fun showMenu() {
        val t = currentTab() ?: return
        val url = t.webView?.url ?: t.url
        val host = t.pageHost
        val web = url.startsWith("http://") || url.startsWith("https://")
        val items = ArrayList<Pair<String, () -> Unit>>()
        val toggles = HashMap<String, () -> Boolean>()
        // 普段は隠す項目(テストモードと診断)。設定画面の題名「設定」を5回タップすると、メニューの「設定」の下に出る
        val hidden = ArrayList<Pair<String, () -> Unit>>()
        items.add("新しいタブ" to { openNewTab(Prefs.homepage) })
        items.add("ブックマーク" to { showBookmarks() })
        val aaTest = getSharedPreferences("narra", MODE_PRIVATE).getBoolean("android_auto_test", false)
        val aaLabel = "Android Auto テストモード（停車扱い）"
        toggles[aaLabel] = { getSharedPreferences("narra", MODE_PRIVATE).getBoolean("android_auto_test", false) }
        hidden.add(aaLabel to {
            fun save(on: Boolean) {
                getSharedPreferences("narra", MODE_PRIVATE).edit().putBoolean("android_auto_test", on).apply()
                toast(if (on) "テストモード ON（停車扱い）" else "テストモード OFF")
            }
            if (getSharedPreferences("narra", MODE_PRIVATE).getBoolean("android_auto_test", false)) save(false)
            else AlertDialog.Builder(this)
                .setTitle("Android Auto テストモード")
                .setMessage("車速と停車の確認を省略して、車載画面にブラウザを表示します。\n\nパソコン上のDHUや、停車中の動作確認だけに使ってください。運転中は絶対に使用しないでください。確認が終わったらオフに戻してください。")
                .setPositiveButton("オンにする") { _, _ -> save(true) }
                .setNegativeButton("キャンセル", null)
                .show()
        })
        items.add("履歴" to { showHistory() })
        items.add("ダウンロード" to { DownloadHistory.show(this) })
        if (web && host != null) {
            val allowed = Prefs.isSiteAllowed(host)
            val label = if (!Prefs.adBlock) "広告ブロックは設定でオフです"
            else if (allowed) "このサイトの広告ブロック"
            else "このサイトの広告ブロック(${t.blocked.get()}件)"
            if (Prefs.adBlock) toggles[label] = { !Prefs.isSiteAllowed(host) }
            // YouTube の動画ページでは「ネイティブで再生」に置き換える
            if (YoutubeAds.isYoutubeHost(host) && YtNative.idFromUrl(url) != null) {
                items.add("この動画をネイティブで再生(広告なし)" to { playNative(t, url) })
            } else if (!(Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(host))) items.add(label to {
                if (Prefs.adBlock) { Prefs.toggleSiteAllowed(host); t.webView?.reload() }
            })
            hidden.add("ブロックした通信を見る(診断)" to { showBlockedLog(t) })
            hidden.add("ページの診断(UA・DRM・エラー)" to { diagnosePage(t) })
            if (Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(host)) hidden.add("YouTube の診断ログを見る" to { showYtLog(t) })
            if (Prefs.spotifyAdMode != 0 && (host == "open.spotify.com" || host.endsWith(".spotify.com"))) hidden.add("Spotify 広告スキップの記録を見る" to { showSpotifyAdLog(t) })
            if (host == "open.spotify.com" || host.endsWith(".spotify.com")) hidden.add("Spotify 画面の構造をコピー" to { showSpotifyLayoutDump(t) })
        }
        items.add("Bluetooth の音ズレ補正" to { showVideoDelayDialog() })
        items.add("アドオン(ユーザースクリプト)" to { startActivity(Intent(this, UserScriptsActivity::class.java)) })
        items.add("VPN の切り替え" to { VpnSwitch.show(this) { resetSpotifyConnection(true) } })
        items.add("設定" to { startActivity(Intent(this, SettingsActivity::class.java)) })
        if (getSharedPreferences("narra", MODE_PRIVATE).getBoolean("show_hidden_menu", false)) items.addAll(hidden)
        showSwitchMenu(this, items, toggles)
    }

    /** メニューから: いま開いている YouTube の動画を、内蔵プレイヤーで再生する */
    private fun playNative(t: BrowserTab, url: String) {
        val id = YtNative.idFromUrl(url) ?: return
        val wv = t.webView ?: return
        wv.evaluateJavascript("(function(){var v=document.querySelector('video.html5-main-video')||document.querySelector('video');return v?Math.floor(v.currentTime||0):0})()") { r ->
            val sec = r?.trim()?.toIntOrNull() ?: 0
            if (!YtNative.launch(this, wv, id, try { android.net.Uri.parse(url).getQueryParameter("list") } catch (_: Exception) { null }, sec)) toast("ネイティブ再生を準備中、または再生中です")
        }
    }

    /** メニューから: Spotify の広告スキップの経過(検知・早送り・元に戻した時刻)を表示する */
    private fun showSpotifyAdLog(t: BrowserTab) {
        val wv = t.webView ?: return
        wv.evaluateJavascript("(window.__narraAdLog||['(記録がありません: Spotify のページを開き直してください)']).join('\\n')") { r ->
            val text = try { (org.json.JSONTokener(r).nextValue() as? String) ?: "" } catch (_: Exception) { r ?: "" }
            val nat = SpotifyAdSilence.logText()
            val full = if (nat.isEmpty()) text else text + "\n--- アプリ側(無音への差し替え) ---\n" + nat
            val shown = if (full.length > 6000) "…\n" + full.takeLast(6000) else full
            AlertDialog.Builder(this).setTitle("Spotify 広告スキップの記録(モード " + Prefs.spotifyAdMode + ")")
                .setMessage(shown.ifEmpty { "(空)" })
                .setPositiveButton("閉じる", null)
                .setNeutralButton("コピー") { _, _ -> copyText(full) }.show()
        }
    }

    /** メニューから: Spotify の画面の構造(部品名・位置・大きさ)を取り出す。専用レイアウトの CSS を合わせ直すための資料 */
    private fun showSpotifyLayoutDump(t: BrowserTab) {
        val wv = t.webView ?: return
        wv.evaluateJavascript("(window.__narraLayoutDump?window.__narraLayoutDump():'(専用レイアウトはオフです)')+'\\n\\n'+(window.__narraSpDump?window.__narraSpDump():'(構造の書き出しスクリプトが動いていません。PC 表示にして、ページを開き直してください)')") { r ->
            val text = try { (org.json.JSONTokener(r).nextValue() as? String) ?: "" } catch (_: Exception) { r ?: "" }
            AlertDialog.Builder(this).setTitle("Spotify 画面の構造")
                .setMessage(if (text.length > 6000) text.take(6000) + "\n…(続きは、コピーに含まれます)" else text.ifEmpty { "(空)" })
                .setPositiveButton("閉じる", null)
                .setNeutralButton("コピー") { _, _ -> copyText(text) }.show()
        }
    }

    private fun showYtLog(t: BrowserTab) {
        val wv = t.webView ?: return
        wv.evaluateJavascript("(window.__narraYtLog||['(ログがありません: YouTube のページを開き直してください)']).join('\\n')") { r ->
            val text = try { (org.json.JSONTokener(r).nextValue() as? String) ?: "" } catch (_: Exception) { r ?: "" }
            val shown = if (text.length > 6000) "…\n" + text.takeLast(6000) else text
            AlertDialog.Builder(this).setTitle("YouTube の診断ログ")
                .setMessage(shown.ifEmpty { "(空)" })
                .setPositiveButton("閉じる", null)
                .setNeutralButton("コピー") { _, _ -> copyText(text) }.show()
        }
    }

    /** ページから見える UA・端末情報・DRM(Widevine)の対応状況と、コンソールのエラーを表示する */
    private fun diagnosePage(t: BrowserTab) {
        val wv = t.webView ?: return
        val js = "(function(){var r={};r.ua=navigator.userAgent;r.platform=navigator.platform;r.touch=navigator.maxTouchPoints;" +
            "try{var u=navigator.userAgentData;r.uad=u?(u.platform+' mobile='+u.mobile+' brands='+u.brands.map(function(b){return b.brand+'/'+b.version}).join(',')):'なし';}catch(e){r.uad='取得失敗';}" +
            "r.screen=screen.width+'x'+screen.height+' inner='+innerWidth+'x'+innerHeight+' dpr='+devicePixelRatio;r.eme='確認中';window.__narraDiag=r;" +
            "try{r.vis=document.visibilityState+' focus='+document.hasFocus();r.ms=(navigator.mediaSession?navigator.mediaSession.playbackState:'なし');" +
            "r.media=Array.prototype.map.call(document.querySelectorAll('audio,video'),function(e){return e.tagName+' paused='+e.paused+' ready='+e.readyState+' net='+e.networkState+' t='+(e.currentTime||0).toFixed(1)+' muted='+e.muted+' vol='+e.volume+' err='+(e.error?(e.error.code+':'+(e.error.message||'')):'-')+' keys='+(e.mediaKeys?'有':'無')+' src='+(e.currentSrc||'').slice(0,50);}).join('\\n')||'なし';" +
            "r.tracked=(window.__narraMediaEls||[]).map(function(e){return e.tagName+' paused='+e.paused+' ready='+e.readyState+' net='+e.networkState+' t='+(e.currentTime||0).toFixed(1)+' err='+(e.error?e.error.code:'-')+' keys='+(e.mediaKeys?'有':'無')+' src='+(e.currentSrc||'').slice(0,50);}).join('\\n')||'なし';" +
            "window.__narraDiagProbe=true;r.codec=['audio/mp4;codecs=\"mp4a.40.2\"','audio/mp4;codecs=\"flac\"','audio/webm;codecs=\"opus\"','audio/mp4;codecs=\"ec-3\"'].map(function(t){return t.replace(/;.*/,'')+'/'+(t.match(/codecs=\"([^\"]+)/)||[])[1]+'='+(window.MediaSource&&MediaSource.isTypeSupported(t))}).join(' ');window.__narraDiagProbe=false;}catch(e){r.media='取得失敗: '+e;}" +
            "r.emelog=((window.__narraEmeLog||[]).join(' / '))||'なし';r.v22log=((window.__narraV22Log||[]).join(' / '))||'なし';r.keylog=((window.__narraKeyLog||[]).join(' / '))||'なし';r.cmdreach=((r.emelog.indexOf('track-playback命令')>=0)?'replace_state到達あり':'replace_state到達なし')+' / '+((r.emelog.indexOf('cluster到達')>=0)?'cluster到達あり':'cluster到達なし');r.emestrict='確認中';r.mseprobe='確認中';" +
            "try{var E=(r.keylog||'')+' / '+r.v22log+' / '+r.emelog;var compOk=E.indexOf('登録native成功 type=computer')>=0;var smOk=E.indexOf('登録native成功 type=smartphone')>=0;var fbOk=E.indexOf('登録通常fetch成功')>=0;var nRej=E.indexOf('登録native拒否')>=0;var fbFail=E.indexOf('登録通常fetchも失敗')>=0;var wsDisc=E.indexOf('WS切断 code=1006')>=0;var tokFail=E.indexOf('token失敗')>=0;var hasR=(E.indexOf('replace_state到達')>=0||E.indexOf('track-playback命令')>=0);var playing=(E.indexOf('setMediaKeys 成功')>=0||E.indexOf('ライセンス要求生成')>=0||E.indexOf('appendBuffer #')>=0);var pf=E.indexOf('曲情報 playable=false')>=0;var actT=E.indexOf('自端末active=true')>=0;var actF=(E.indexOf('自端末active=false')>=0||E.indexOf('active=空')>=0);var sess=E.indexOf('session=有')>=0;var rb=(E.indexOf('再命令後cluster')>=0||E.indexOf('再バインド後cluster')>=0||E.indexOf('再接続後cluster')>=0);var wsc=E.indexOf('WSを閉じます')>=0;var ack=(E.indexOf('最終段監視開始')>=0||E.indexOf('再バインド監視開始')>=0||E.indexOf('命令応答')>=0||E.indexOf('再命令開始')>=0);r.verdict=(compOk&&playing&&wsDisc)?'v23: computer登録で再生できていましたが、接続が切れて止まりました。「v23 重要ログ」のtoken失敗の詳細（例外名）が決め手です。再読み込みで回復するか確認してください':(compOk&&playing)?'v23: computer登録（デスクトップ端末）で再生できています。曲戻し・シーク・シャフル解除ができるか確認してください':(tokFail&&!compOk)?'v23: トークン取得に失敗しています。「v23 重要ログ」の例外名が決め手です':(compOk&&hasR)?'v23: computer登録がnative経由で受理され、再生命令も届きました。曲戻しとシャフル解除ができるか確認してください':(compOk)?'v23: computer登録は受理されましたが再生命令が届いていません。dealer（WebSocket）経路が次の壁です':(fbOk&&hasR)?'v22: native登録は拒否されましたが通常fetchで登録が受理され、再生命令も届きました。通常経路はアプリ名ヘッダが付くため、再現するか確認してください':(fbOk)?'v22: native登録は拒否され、通常fetchでは受理されましたが再生命令が届いていません':(smOk)?'v22: 登録は受理されましたがtype=smartphoneでした。computer登録になっていないためデスクトップ側の操作はできません。登録本文のdevice_typeを確認してください':(nRej&&fbFail)?'v22: native・通常fetchとも登録が拒否されました。壁は通信ヘッダ以外（登録本文・トークン）です。「登録値」と「v22 cookie名」の行が決め手です':(nRej)?'v22: native経由の登録が拒否されました。「v22 native拒否のため通常fetchへ」と「登録値」の行を確認してください':(E.indexOf('replace_state到達')>=0&&E.indexOf('type=computer')>=0)?'computer登録（デスクトップ端末）で再生命令が届きました。曲戻しやシャフル解除などデスクトップ側の操作ができるか確認してください':(E.indexOf('PREMIUM_REQUIRED')>=0||E.indexOf('premium_only_device')>=0)?'サーバが「premium_only_device」で登録を拒否しました。UA文字列までモバイルに揃えても拒否される場合は、登録本文かトークン側の見え方が壁です。診断のUA行と「登録値」を確認してください':(E.indexOf('登録が拒否されました')>=0)?'スマホ登録が403で拒否されました。サーバが登録内容の整合性を検証しています。「v16 登録が拒否されました」の応答が決め手です':(E.indexOf('スマホ登録実験で再生命令が届きました')>=0)?'スマホ登録実験で再生命令が届きました。サーバ側の端末判定（computer登録）が壁でした':(E.indexOf('スマホ登録実験でも再生命令が届きませんでした')>=0)?'スマホ登録でも有効化されません。登録値以外の要因（通信の見え方等）です':playing?'再生開始の記録あり（setMediaKeys/ライセンス/appendBuffer）。音が出ない場合はメディア事象と鍵状態を見てください':hasR?'再生命令は届いています。エンジン側（形式判定・鍵・MSE）で止まっています':pf?'曲側で再生不可と判定されています（playable=false）。別の曲・別の場所での結果と合わせてください':actT?'サーバ側では有効化済み（active=true）ですが再生命令のpushが届いていません（dealer経路）':sess?'サーバ側でセッションは作られていますが、再生命令のpushが届いていません':wsc?'再接続・再送まで試しましたが有効化されません。「登録値」と「曲情報」の値が決め手です':(rb&&actF)?'再送後も有効化されていません（active=false）。サーバが転送・有効化を受け付けていません':ack?'命令は受理されていますが判定前の記録です。再生を押して30秒待ってから診断を開き直してください':'再生命令の記録がありません。再生ボタンを押した直後の診断か確認してください';}catch(e){r.verdict='判定失敗: '+e;}" +
            "try{var pv=document.createElement('video');var pms=new MediaSource();pv.src=URL.createObjectURL(pms);pms.addEventListener('sourceopen',function(){try{var psb=pms.addSourceBuffer('audio/mp4; codecs=\"mp4a.40.2\"');r.mseprobe='MSE開通・SourceBuffer追加成功';}catch(e){r.mseprobe='SourceBuffer追加失敗: '+e;}});setTimeout(function(){if(r.mseprobe==='確認中')r.mseprobe='sourceopenが来ない';},3000);}catch(e){r.mseprobe='MSE作成失敗: '+e;}" +
            "try{var scfg=[{initDataTypes:['cenc'],sessionTypes:['persistent-license'],persistentState:'required',distinctiveIdentifier:'required',audioCapabilities:[{contentType:'audio/mp4;codecs=\"mp4a.40.2\"',robustness:'SW_SECURE_CRYPTO'}],videoCapabilities:[{contentType:'video/mp4;codecs=\"avc1.42E01E\"',robustness:'HW_SECURE_ALL'}]}];" +
            "window.__narraRawProbe=(window.__narraRawProbe||0)+1;navigator.requestMediaKeySystemAccess('com.widevine.alpha',scfg).then(function(){r.emestrict='厳格条件でも可(生)';window.__narraRawProbe=Math.max(0,(window.__narraRawProbe||0)-1);}).catch(function(e){r.emestrict='厳格条件は不可(生): '+e;window.__narraRawProbe=Math.max(0,(window.__narraRawProbe||0)-1);});}catch(e){r.emestrict='厳格条件は不可(生): '+e;window.__narraRawProbe=Math.max(0,(window.__narraRawProbe||0)-1);}" +
            "r.workerprobe='確認中';r.workletprobe='確認中';r.hdcpprobe='確認中';r.swprobe='確認中';r.envprobe='SharedWorker='+(typeof window.SharedWorker)+' ManagedMS='+(typeof window.ManagedMediaSource)+' canConstructInWorker='+((window.MediaSource&&MediaSource.canConstructInDedicatedWorker)!==undefined?MediaSource.canConstructInDedicatedWorker:'-');" +
            "try{var wb=new Blob([\"self.onmessage=function(e){self.postMessage('pong')}\"],{type:'text/javascript'});var wk=new Worker(URL.createObjectURL(wb));wk.onmessage=function(){r.workerprobe='Worker開通';try{wk.terminate();}catch(e){}};wk.onerror=function(e){r.workerprobe='Workerエラー: '+((e&&e.message)||'');};wk.postMessage('ping');setTimeout(function(){if(r.workerprobe==='確認中')r.workerprobe='Worker応答なし';},3000);}catch(e){r.workerprobe='Worker作成失敗: '+e;}" +
            "r.workerenvir='確認中';try{var wb2=new Blob([\"self.onmessage=function(e){var u=navigator.userAgentData||{};self.postMessage(JSON.stringify({ua:navigator.userAgent.slice(0,80),platform:navigator.platform,brands:(u.brands||[]).map(function(b){return b.brand+'/'+b.version}).join(','),uadPlatform:u.platform||'-',mobile:u.mobile,ws:typeof WebSocket,sw:typeof SharedWorker}))}\"],{type:'text/javascript'});var wk2=new Worker(URL.createObjectURL(wb2));wk2.onmessage=function(e){r.workerenvir=e.data;try{wk2.terminate();}catch(x){}};wk2.onerror=function(e){r.workerenvir='Worker環境エラー: '+((e&&e.message)||'');};wk2.postMessage('go');setTimeout(function(){if(r.workerenvir==='確認中')r.workerenvir='Worker環境応答なし';},3000);}catch(e){r.workerenvir='Worker環境作成失敗: '+e;}" +
            "try{var ac2=new (window.AudioContext||window.webkitAudioContext)();var wblob=new Blob([\"registerProcessor('narra-probe',class extends AudioWorkletProcessor{process(){return true}})\"],{type:'text/javascript'});ac2.audioWorklet.addModule(URL.createObjectURL(wblob)).then(function(){r.workletprobe='AudioWorklet開通 state='+ac2.state;try{ac2.close();}catch(e){}}).catch(function(e){r.workletprobe='AudioWorklet拒否: '+e;});setTimeout(function(){if(r.workletprobe==='確認中')r.workletprobe='AudioWorklet応答なし';},3000);}catch(e){r.workletprobe='AudioWorklet作成失敗: '+e;}" +
            "try{window.__narraRawProbe=(window.__narraRawProbe||0)+1;navigator.requestMediaKeySystemAccess('com.widevine.alpha',[{initDataTypes:['cenc'],sessionTypes:['temporary'],audioCapabilities:[{contentType:'audio/mp4;codecs=\"mp4a.40.2\"',robustness:'SW_SECURE_CRYPTO'}],persistentState:'optional',distinctiveIdentifier:'optional'}]).then(function(a){return a.createMediaKeys();}).then(function(mk){return Promise.all(['','1.4','2.0','2.2','2.3'].map(function(v){return mk.getStatusForPolicy({minHdcpVersion:v}).then(function(s){return (v||'なし')+':'+s;}).catch(function(e){return (v||'なし')+':拒否';});}));}).then(function(rs){r.hdcpprobe=rs.join(' ');window.__narraRawProbe=Math.max(0,(window.__narraRawProbe||0)-1);}).catch(function(e){r.hdcpprobe='HDCP確認失敗: '+e;window.__narraRawProbe=Math.max(0,(window.__narraRawProbe||0)-1);});}catch(e){r.hdcpprobe='HDCP確認失敗: '+e;window.__narraRawProbe=Math.max(0,(window.__narraRawProbe||0)-1);}" +
            "try{if(navigator.serviceWorker&&navigator.serviceWorker.getRegistrations){navigator.serviceWorker.getRegistrations().then(function(rs){r.swprobe='登録'+rs.length+' controller='+(navigator.serviceWorker.controller?'有':'無');}).catch(function(e){r.swprobe='SW確認失敗: '+e;});}else{r.swprobe='serviceWorker APIなし';}}catch(e){r.swprobe='SW確認失敗: '+e;}" +
            "try{var cfg=[{initDataTypes:['cenc'],audioCapabilities:[{contentType:'audio/mp4;codecs=\"mp4a.40.2\"',robustness:'SW_SECURE_CRYPTO'}],videoCapabilities:[{contentType:'video/mp4;codecs=\"avc1.42E01E\"',robustness:'SW_SECURE_CRYPTO'}]}];" +
            "navigator.requestMediaKeySystemAccess('com.widevine.alpha',cfg).then(function(a){r.eme='Widevine 利用可';return a.createMediaKeys();}).then(function(){r.eme+=' / 鍵の作成も成功';}).catch(function(e){r.eme='使えません: '+e;});}catch(e){r.eme='使えません: '+e;}" +
            "r.net='確認中';(function(){var hs=['apresolve.spotify.com','dealer.spotify.com','gae2-dealer.spotify.com','gae2-spclient.spotify.com'],out=[],left=hs.length;" +
            "hs.forEach(function(h){var t0=Date.now(),done=false,c=window.AbortController?new AbortController():null;" +
            "var fin=function(m){if(done)return;done=true;out.push(h+'='+m+'('+(Date.now()-t0)+'ms)');if(--left===0)r.net=out.join(' ');};" +
            "setTimeout(function(){if(c)c.abort();fin('時間切れ');},4000);" +
            "try{fetch('https://'+h+'/',{mode:'no-cors',cache:'no-store',signal:c?c.signal:undefined}).then(function(){fin('到達')}).catch(function(e){fin('失敗')});}catch(e){fin('失敗')}});})();" +
            "return 'ok';})()"
        wv.evaluateJavascript(js, null)
        toast("診断しています(5秒ほどかかります)…")
        Handler(Looper.getMainLooper()).postDelayed({
            wv.evaluateJavascript("JSON.stringify(window.__narraDiag||{})") { raw ->
                var info = ""
                try {
                    val str = org.json.JSONTokener(raw ?: "\"{}\"").nextValue() as? String ?: "{}"
                    val o = org.json.JSONObject(str)
                    info = "UA: " + o.optString("ua") + "\nplatform: " + o.optString("platform") + "\nuserAgentData: " + o.optString("uad") +
                        "\nタッチ点数: " + o.optString("touch") + "\n画面: " + o.optString("screen") + "\nDRM(Widevine): " + o.optString("eme", "不明") + "\nDRM厳格条件: " + o.optString("emestrict", "不明") + "\nMSEプローブ: " + o.optString("mseprobe", "不明") + "\nWorkerプローブ: " + o.optString("workerprobe", "不明") + "\nAudioWorkletプローブ: " + o.optString("workletprobe", "不明") + "\nHDCPプローブ: " + o.optString("hdcpprobe", "不明") + "\nSWプローブ: " + o.optString("swprobe", "不明") + "\n環境プローブ: " + o.optString("envprobe", "不明") + "\nWorker環境プローブ: " + o.optString("workerenvir", "不明") + "\n再生命令の到達: " + o.optString("cmdreach", "不明") + "\n判定: " + o.optString("verdict", "不明") + "\nv23 重要ログ: " + o.optString("keylog", "なし") + "\n橋ログ: " + o.optString("v22log", "なし") + "\nEME交渉ログ: " + o.optString("emelog", "なし") +
                        "\n到達確認: " + o.optString("net") + "\nページの状態: " + o.optString("vis") + " / メディアセッション: " + o.optString("ms") + "\n再生できる形式: " + o.optString("codec") +
                        "\n音声・動画の要素:\n" + o.optString("media", "なし") +
                        "\n追跡中のメディア要素(DOM外含む):\n" + o.optString("tracked", "なし")
                } catch (e: Exception) { info = "ページの情報を取得できませんでした: " + (e.message ?: "") }
                val raw0 = synchronized(t.consoleLog) { ArrayList(t.consoleLog) }
                // 同じ内容は「×回数」にまとめ、重要なもの(E/N/H)→警告(W)→情報(I)→Spotify の通信(R)の順に並べる
                val counts = LinkedHashMap<String, Int>()
                for (l in raw0) counts[l] = (counts[l] ?: 0) + 1
                val order = listOf("E ", "N ", "H ", "W ", "I ", "R ")
                val con = counts.entries.sortedBy { e -> order.indexOfFirst { e.key.startsWith(it) }.let { if (it < 0) 9 else it } }
                    .map { e -> (if (e.value > 1) e.key.take(170) + " ×" + e.value else e.key.take(170)) }
                val text = info + "\nアプリ名のヘッダを送らない: " + (if (Prefs.hideRequestedWith) "オン" else "オフ") + " (WebViewの対応: " + (if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) "対応" else "非対応") + ")" +
                    "\nこのページでブロックした通信: " + t.blocked.get() + "件\n\n--- ページのエラー・警告(" + con.size + "件・まとめて最大60件。E=コンソール W=警告 N=通信の失敗 H=HTTPエラー R=Spotifyの再生関係の通信) ---\n" +
                    (if (con.isEmpty()) "なし" else con.take(60).joinToString("\n")) +
                    "\n\n--- ブロックした通信(最大30件) ---\n" + synchronized(t.blockedLog) { if (t.blockedLog.isEmpty()) "なし" else t.blockedLog.take(30).joinToString("\n") { it.take(160) } }
                AlertDialog.Builder(this).setTitle("ページの診断").setMessage(text.take(7000))
                    .setPositiveButton("閉じる", null)
                    .setNeutralButton("コピー") { _, _ -> copyText(text) }.show()
            }
        }, 4800)
    }

    private fun showBlockedLog(t: BrowserTab) {
        val list = synchronized(t.blockedLog) { ArrayList(t.blockedLog) }
        val text = if (list.isEmpty()) "このページでブロックした通信はありません" else list.joinToString("\n")
        AlertDialog.Builder(this).setTitle("ブロックした通信 ${list.size} 件")
            .setMessage(text.take(6000))
            .setPositiveButton("閉じる", null)
            .setNeutralButton("コピー") { _, _ -> copyText(text) }.show()
    }

    /** 名前の入力欄。初めから今の名前が入る */
    private fun bookmarkNameField(name: String): Pair<View, EditText> {
        val field = EditText(this)
        field.setSingleLine(true)
        field.setText(name)
        field.setSelection(field.text.length)
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(field)
        return box to field
    }

    private fun addBookmarkWithName(title: String, url: String) {
        val (box, field) = bookmarkNameField(title.ifEmpty { url })
        AlertDialog.Builder(this).setTitle("ブックマークに追加").setView(box)
            .setPositiveButton("追加") { _, _ ->
                Prefs.addBookmark(field.text.toString().trim().ifEmpty { url }, url)
                updateStar()
                toast("ブックマークに追加しました")
            }
            .setNegativeButton("キャンセル", null).show()
    }

    private fun editBookmark(entry: Prefs.Entry) {
        val (box, field) = bookmarkNameField(entry.title)
        AlertDialog.Builder(this).setTitle("ブックマークの編集").setView(box)
            .setPositiveButton("保存") { _, _ ->
                Prefs.renameBookmark(entry.url, field.text.toString().trim().ifEmpty { entry.url })
                showBookmarks()
            }
            .setNeutralButton("削除") { _, _ -> Prefs.removeBookmark(entry.url); updateStar(); showBookmarks() }
            .setNegativeButton("キャンセル") { _, _ -> showBookmarks() }
            .show()
    }

    private fun showBookmarks() {
        val list = Prefs.bookmarks()
        if (list.isEmpty()) { toast("ブックマークはまだありません"); return }
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = list.size
            override fun getItem(position: Int) = list[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(12), dp(20), dp(12))
                    addView(android.widget.ImageView(context), LinearLayout.LayoutParams(dp(24), dp(24)))
                    addView(TextView(context).apply {
                        textSize = 16f
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(dp(14), 0, 0, 0)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                Favicons.into(row.getChildAt(0) as android.widget.ImageView, list[position].url)
                (row.getChildAt(1) as TextView).text = list[position].title
                return row
            }
        }
        val d = AlertDialog.Builder(this).setTitle("ブックマーク(長押しで編集)")
            .setAdapter(adapter) { _, i -> loadUrl(list[i].url) }
            .setNegativeButton("閉じる", null).create()
        d.show()
        d.listView.setOnItemLongClickListener { _, _, pos, _ ->
            d.dismiss()
            editBookmark(list[pos])
            true
        }
    }

    private fun showHistory() {
        val list = Prefs.history()
        if (list.isEmpty()) { toast("履歴はまだありません"); return }
        AlertDialog.Builder(this).setTitle("履歴")
            .setItems(list.take(200).map { it.title }.toTypedArray()) { _, i -> loadUrl(list[i].url) }
            .setPositiveButton("履歴を消去") { _, _ -> Prefs.clearHistory(); toast("消去しました") }
            .setNegativeButton("閉じる", null).show()
    }

    companion object {
        /** Spotify のデスクトップ版プレーヤーが要求する EME(Widevine)設定を、WebView が受け付けられる形に落として再試行する互換シム */
        private val SPOTIFY_ORIGINS = setOf("https://open.spotify.com")

        // SPOTIFY_EME_JS は JVM の文字列定数上限（UTF-8 65535バイト）を超えるため、分割して結合する
        private const val EME_PART1 = """
(function(){
  try{
    if(!window.NarraNet || typeof window.NarraNet.fetchAsync!=='function') return;
    try{ sessionStorage.removeItem('narraStage3Smartphone'); }catch(e){}
    var seq=0; var cbs={}; var relayCbs={};
    var isTop=false; try{ isTop=(window===window.top); }catch(e){ isTop=true; }
    var frameToken=isTop?'top':('f'+Math.random().toString(36).slice(2,8));
    var realFetch=window.fetch;
    var stats={native:0,fallback:0,xhr:0};
    var cookieLogged=false;
    function keyLog(m){ try{ var K=(window.__narraKeyLog=window.__narraKeyLog||[]); K.push('v23 '+m); if(K.length>60) K.shift(); }catch(e){} }
    function log22(m){ try{ var L=(window.__narraV22Log=window.__narraV22Log||[]); L.push('v23 '+m); if(L.length>200) L.shift(); var E=(window.__narraEmeLog=window.__narraEmeLog||[]); E.push('v23 '+m); if(E.length>460) E.shift(); }catch(e){} }
    window.__narraBridgeActiveV22=function(){ var a=false; try{ a=!!(window.NarraNet && typeof window.NarraNet.fetchAsync==='function' && window.__narraDesktopMode); }catch(e){} if(a && !window.__narraV22GateLogged){ window.__narraV22GateLogged=true; log22('橋有効のため旧実験を無効化'); } return a; };
    function hostPath(u){ try{ var x=new URL(u, location.href); return x.host+x.pathname; }catch(e){ return String(u||'').split('?')[0].slice(0,80); } }
    function route(u){
      try{
        var url=new URL(u, location.href);
        var h=url.hostname, p=url.pathname;
        if(h==='clienttoken.spotify.com') return true;
        if(h==='api.spotify.com') return true;
        if(h==='apresolve.spotify.com') return true;
        if(h==='api-partner.spotify.com') return true;
        if(h==='open.spotify.com' && p.indexOf('/api/token')===0) return true;
        if(h==='spclient.wg.spotify.com' || h==='spclient.spotify.com' || h.slice(-21)==='-spclient.spotify.com'){
          if(p.indexOf('gabo')>=0) return false;
          return true;
        }
      }catch(e){}
      return false;
    }
    function isRegistration(urlStr, method){
      try{
        var m=String(method||'GET').toUpperCase();
        if(m!=='POST' && m!=='PUT') return false;
        var p=new URL(urlStr, location.href).pathname;
        return /\/track-playback\/v1\/devices(\/[^\/]+)?$/.test(p);
      }catch(e){ return false; }
    }
    function isTokenReq(urlStr){
      try{
        var x=new URL(urlStr, location.href);
        if(x.hostname==='clienttoken.spotify.com') return true;
        if(x.pathname.indexOf('/api/token')>=0) return true;
        return false;
      }catch(e){ return false; }
    }
    function deviceTypeOf(bytes){
      try{
        if(!bytes || !bytes.length) return '不明';
        var t=new TextDecoder().decode(bytes);
        var j=JSON.parse(t);
        var v=(j && j.device && j.device.device_type) || (j && j.device_type) || '';
        v=String(v||'');
        return /^[A-Za-z0-9_-]{1,32}$/.test(v) ? v : '不明';
      }catch(e){ return '不明'; }
    }
    function b64encode(bytes){
      var bin=''; var CH=0x8000;
      for(var i=0;i<bytes.length;i+=CH){ bin+=String.fromCharCode.apply(null, bytes.subarray(i,i+CH)); }
      return btoa(bin);
    }
    function b64decode(b64){
      var bin=atob(b64||''); var out=new Uint8Array(bin.length);
      for(var i=0;i<bin.length;i++) out[i]=bin.charCodeAt(i);
      return out;
    }
    function bodyToBytes(body){
      return new Promise(function(resolve){
        try{
          if(body==null){ resolve({bytes:null,contentType:null}); return; }
          if(typeof body==='string'){ resolve({bytes:new TextEncoder().encode(body),contentType:'text/plain;charset=UTF-8'}); return; }
          if(typeof URLSearchParams!=='undefined' && body instanceof URLSearchParams){ resolve({bytes:new TextEncoder().encode(String(body)),contentType:'application/x-www-form-urlencoded;charset=UTF-8'}); return; }
          if(body instanceof ArrayBuffer){ resolve({bytes:new Uint8Array(body),contentType:null}); return; }
          if(ArrayBuffer.isView(body)){ resolve({bytes:new Uint8Array(body.buffer, body.byteOffset, body.byteLength),contentType:null}); return; }
          if(typeof Blob!=='undefined' && body instanceof Blob){ body.arrayBuffer().then(function(ab){ resolve({bytes:new Uint8Array(ab),contentType:(body.type||null)}); }, function(){ resolve({bytes:undefined,contentType:null}); }); return; }
          resolve({bytes:undefined,contentType:null});
        }catch(e){ resolve({bytes:undefined,contentType:null}); }
      });
    }
    function headersToObj(h){
      var o={};
      try{
        if(!h) return o;
        if(Array.isArray(h)){ h.forEach(function(pair){ if(pair && pair.length>=2) o[pair[0]]=pair[1]; }); }
        else if(typeof h.forEach==='function'){ h.forEach(function(v,k){ o[k]=v; }); }
        else { Object.keys(h).forEach(function(k){ o[k]=h[k]; }); }
      }catch(e){}
      return o;
    }
    function hasHeader(o,name){ var n=name.toLowerCase(); for(var k in o){ if(k.toLowerCase()===n) return true; } return false; }
    function abortError(){ try{ return new DOMException('The operation was aborted','AbortError'); }catch(e){ var x=new Error('The operation was aborted'); x.name='AbortError'; return x; } }
    function idempotent(m){ return m==='GET' || m==='HEAD' || m==='PUT' || m==='DELETE' || m==='OPTIONS'; }
    function nativeCancel(id){ try{ if(window.NarraNet && typeof window.NarraNet.cancel==='function') window.NarraNet.cancel(id); }catch(e){} }
    window.__narraNetCb=function(id,result){
      var cb=cbs[id]; if(cb){ delete cbs[id]; cb(result); return; }
      var rc=relayCbs[id]; if(rc){ delete relayCbs[id]; rc(result); }
    };
    try{
      window.addEventListener('message', function(ev){
        try{
          var d=ev.data; if(!d || typeof d!=='object') return;
          if(d.__narraNetReq && isTop){
            if(ev.origin!==location.origin) return;
            var rid=String(d.id||''); if(!rid) return;
            var src=ev.source; var org=ev.origin;
            relayCbs[rid]=function(resultStr){ try{ src.postMessage({__narraNetRes:1,id:rid,result:resultStr}, org); }catch(e){} };
            try{ window.NarraNet.fetchAsync(rid, String(d.url||''), String(d.method||'GET'), String(d.headersJson||'{}'), (d.bodyB64==null?null:String(d.bodyB64)), String(d.referer||location.href), String(d.metaJson||'{}')); }
            catch(e){ delete relayCbs[rid]; try{ src.postMessage({__narraNetRes:1,id:rid,result:JSON.stringify({error:'橋呼び出し失敗',code:'bridge-call-failed',phase:'pre-send'})}, org); }catch(e2){} }
            return;
          }
          if(d.__narraNetCancel && isTop){
            if(ev.origin!==location.origin) return;
            delete relayCbs[String(d.id||'')]; nativeCancel(String(d.id||''));
            return;
          }
          if(d.__narraNetRes && !isTop){
            var cb2=cbs[d.id]; if(cb2){ delete cbs[d.id]; cb2(d.result); }
            return;
          }
        }catch(e){}
      });
    }catch(e){}
    window.fetch=function(input, init){
      var urlStr, method='GET', headers={}, body=null, req=null, hasBody=false, signal=null;
      var meta={credentials:'',mode:'',redirect:'',referrerPolicy:''};
      var referer=location.href;
      var self=this; var origArgs=arguments;
      try{
        if(typeof input==='string' || (typeof URL!=='undefined' && input instanceof URL)){ urlStr=String(input); }
        else if(input && typeof input.url==='string'){
          req=input; urlStr=input.url; method=input.method||'GET'; headers=headersToObj(input.headers); signal=input.signal||null;
          meta.credentials=input.credentials||''; meta.mode=input.mode||''; meta.redirect=input.redirect||''; meta.referrerPolicy=input.referrerPolicy||'';
          if(input.referrer) referer=input.referrer;
        }
        else { return realFetch.apply(this,arguments); }
        if(init){
          if(init.method) method=init.method;
          if(init.headers) headers=headersToObj(init.headers);
          if(init.body!=null){ body=init.body; hasBody=true; }
          if(init.signal) signal=init.signal;
          if(init.credentials) meta.credentials=init.credentials;
          if(init.mode) meta.mode=init.mode;
          if(init.redirect) meta.redirect=init.redirect;
          if(init.referrerPolicy) meta.referrerPolicy=init.referrerPolicy;
          if(init.referrer) referer=init.referrer;
        }
        method=String(method||'GET').toUpperCase();
        if(!window.__narraDesktopMode) return realFetch.apply(this,arguments);
        if(!route(urlStr)) return realFetch.apply(this,arguments);
        var absUrl=new URL(urlStr, location.href).href;
        var hp=hostPath(absUrl);
        if(method==='PATCH'){ log22('PATCH未対応のため通常fetchへ '+hp); return realFetch.apply(self, origArgs); }
        if(signal && signal.aborted) return Promise.reject(abortError());
        var reg=isRegistration(absUrl, method);
        var tok=isTokenReq(absUrl);
        var tokenClass=tok || absUrl.indexOf('apresolve.spotify.com')>=0;
        var bridgeRetried=false;
        var doBridge=function(packed){
          var bytes=packed.bytes;
          if(bytes===undefined){ log22('未対応の本文形式のため通常fetchへ '+hp); return realFetch.apply(self, origArgs); }
          if(packed.contentType && !hasHeader(headers,'content-type')) headers['Content-Type']=packed.contentType;
          var dtype=reg ? deviceTypeOf(bytes) : '';
          return new Promise(function(resolve,reject){
            var settled=false;
            var id=frameToken+'-'+(++seq);
            var onAbort=null;
            var timer=null;
            var finish=function(fn,val){ if(settled) return; settled=true; if(timer) clearTimeout(timer); delete cbs[id]; if(signal && onAbort && signal.removeEventListener){ try{ signal.removeEventListener('abort',onAbort); }catch(e){} } fn(val); };
            var realOnce=function(){ var p; try{ p=realFetch.apply(self, origArgs); }catch(e){ finish(reject,e); return null; } return p; };
            var fallback=function(why, phase){
              if(settled) return;
              if(tokenClass) keyLog('token失敗 '+why+' '+hp);
              if(tokenClass && !bridgeRetried){ bridgeRetried=true; log22('token系 bridge再試行 '+hp); setTimeout(function(){ if(settled) return; doBridge(packed).then(function(rr){ finish(resolve,rr); }, function(e){ finish(reject,e); }); }, 800); return; }
              if(phase==='post-send' && !idempotent(method) && !tokenClass){ log22('送信後失敗のため再送しません 理由='+why+' '+hp); finish(reject, new TypeError('Failed to fetch')); return; }
              stats.fallback++;
              log22('native失敗のため通常fetchへ fallback='+stats.fallback+' 理由='+why+' '+hp);
              var p=realOnce(); if(!p) return;
              p.then(function(r){ finish(resolve,r); }, function(e){ finish(reject,e); });
            };
            timer=setTimeout(function(){
              if(settled) return;
              delete cbs[id];
              if(isTop) nativeCancel(id);
              else { try{ window.top.postMessage({__narraNetCancel:1,id:id}, '*'); }catch(e){} }
              fallback('timeout','post-send');
            }, 60000);
            if(signal && signal.addEventListener){
              onAbort=function(){
                if(settled) return;
                delete cbs[id];
                if(isTop) nativeCancel(id);
                else { try{ window.top.postMessage({__narraNetCancel:1,id:id}, '*'); }catch(e){} }
                finish(reject, abortError());
              };
              try{ signal.addEventListener('abort', onAbort); }catch(e){}
            }
            cbs[id]=function(resultStr){
              if(settled) return;
              try{
                var r=JSON.parse(resultStr);
                if(r.error){
                  if(r.code==='unsupported-method'){
                    log22('PATCH未対応のため通常fetchへ '+hp);
                    stats.fallback++;
                    var p2=realOnce(); if(!p2) return;
                    p2.then(function(rr){ finish(resolve,rr); }, function(e){ finish(reject,e); });
                    return;
                  }
                  var det23=String(r.error||'').replace(/[^\x20-\x7E]/g,'').slice(0,90); fallback('error:'+(r.code||'')+(det23?':'+det23:''), r.phase||'post-send');
                  return;
                }
                stats.native++;
                var volCat=(hp.indexOf('extended-metadata')>=0)?'em':(hp.indexOf('pathfinder')>=0)?'pf':(hp.indexOf('collection/v2/contains')>=0)?'col':'';
                if(volCat){ var vc=(window.__narraVolCnt=window.__narraVolCnt||{}); vc[volCat]=(vc[volCat]||0)+1; if(vc[volCat]<=5 || vc[volCat]%50===0) log22('native fetch '+method+' '+hp+' status='+r.status+' ('+volCat+' '+vc[volCat]+'件目)'); }
                else log22('native fetch '+method+' '+hp+' status='+r.status);
                if(r.cookieNames && !cookieLogged){ cookieLogged=true; log22('cookie名: '+String(r.cookieNames).slice(0,200)); }
                if(absUrl.indexOf('clienttoken.spotify.com')>=0){ log22('clienttoken native status='+r.status); if(r.status!==200) keyLog('clienttoken native status='+r.status); }
                if((r.status===401 || r.status===403) && (reg || tok)){
                  if(reg){ log22('登録native拒否 status='+r.status+' type='+dtype); keyLog('登録native拒否 status='+r.status+' type='+dtype); }
                  log22('native拒否のため通常fetchへ status='+r.status+' '+hp);
                  var p3=realOnce(); if(!p3){ if(reg) log22('登録通常fetchも失敗 理由=例外'); return; }
                  p3.then(function(rr){
                    if(rr && rr.ok){ log22('通常fetchで成功 status='+rr.status+' '+hp); if(reg){ log22('登録通常fetch成功 type='+dtype+' status='+rr.status); keyLog('登録通常fetch成功 type='+dtype+' status='+rr.status); } }
                    else if(reg){ log22('登録通常fetchも失敗 status='+(rr?rr.status:'?')); keyLog('登録通常fetchも失敗 status='+(rr?rr.status:'?')); }
                    finish(resolve,rr);
                  }, function(e){ if(reg){ log22('登録通常fetchも失敗 理由=通信失敗'); keyLog('登録通常fetchも失敗 理由=通信失敗'); } finish(reject,e); });
                  return;
                }
                if(reg){
                  if(r.status>=200 && r.status<300){ log22('登録native成功 type='+dtype+' status='+r.status+' native件数='+stats.native+' fallback='+stats.fallback); keyLog('登録native成功 type='+dtype+' status='+r.status); }
                  else {
                    var tx=''; try{ tx=new TextDecoder().decode(b64decode(r.bodyB64||'').slice(0,512)); }catch(e){}
                    if(tx.indexOf('premium_only_device')>=0 || tx.indexOf('PREMIUM_REQUIRED')>=0){ log22('登録native拒否 premium_only_device status='+r.status+' type='+dtype); keyLog('登録native拒否 premium_only_device status='+r.status+' type='+dtype); }
                    else { log22('登録native拒否 status='+r.status+' type='+dtype); keyLog('登録native拒否 status='+r.status+' type='+dtype); }
                  }
                }
                if(!(r.status>=200 && r.status<=599)){ fallback('bad-status','post-send'); return; }
                var pairs=[];
                if(Array.isArray(r.headers)){ r.headers.forEach(function(pr){ if(pr && pr.length>=2) pairs.push([String(pr[0]),String(pr[1])]); }); }
                else if(r.headers){ Object.keys(r.headers).forEach(function(k){ pairs.push([k,String(r.headers[k])]); }); }
                var respBytes=b64decode(r.bodyB64||'');
                var nullBody=(r.status===204 || r.status===205 || r.status===304);
                var stText=String(r.statusText||'').replace(/[^\x09\x20-\x7E\x80-\xFF]/g,'');
                var resp=new Response(nullBody?null:respBytes,{status:r.status,statusText:stText,headers:pairs});
                var finalUrl=r.finalUrl||absUrl;
                try{ Object.defineProperty(resp,'url',{value:finalUrl}); }catch(e){}
                try{ Object.defineProperty(resp,'redirected',{value:!!r.redirected}); }catch(e){}
                try{ var fo=new URL(finalUrl, location.href).origin; Object.defineProperty(resp,'type',{value:(fo===location.origin?'basic':'cors')}); }catch(e){}
                finish(resolve, resp);
              }catch(e){ fallback('応答処理失敗','post-send'); }
            };
            try{
              var b64=bytes ? b64encode(bytes) : null;
              if(isTop){ window.NarraNet.fetchAsync(id, absUrl, method, JSON.stringify(headers), b64, referer, JSON.stringify(meta)); }
              else { window.top.postMessage({__narraNetReq:1,id:id,url:absUrl,method:method,headersJson:JSON.stringify(headers),bodyB64:b64,referer:referer,metaJson:JSON.stringify(meta)}, '*'); }
            }catch(e){ fallback('橋呼び出し失敗','pre-send'); }
          });
        };
        if(hasBody) return bodyToBytes(body).then(function(packed){ if(signal && signal.aborted) return Promise.reject(abortError()); return doBridge(packed); });
        if(req && method!=='GET' && method!=='HEAD'){
          return req.clone().arrayBuffer().then(function(ab){
            if(signal && signal.aborted) return Promise.reject(abortError());
            var ct=null; try{ ct=(req.headers && req.headers.get) ? req.headers.get('content-type') : null; }catch(e){}
            return doBridge({bytes:new Uint8Array(ab),contentType:ct});
          }, function(){ return realFetch.apply(self, origArgs); });
        }
        return doBridge({bytes:null,contentType:null});
      }catch(e){ return realFetch.apply(this,arguments); }
    };
    try{
      var XO=XMLHttpRequest.prototype.open, XS=XMLHttpRequest.prototype.send;
      var xhrSeen={};
      XMLHttpRequest.prototype.open=function(m,u){ try{ this.__narraUrl=String(u); this.__narraMethod=String(m||'GET'); }catch(e){} return XO.apply(this,arguments); };
      XMLHttpRequest.prototype.send=function(){
        try{
          if(window.__narraDesktopMode && this.__narraUrl && route(this.__narraUrl)){
            var key=this.__narraMethod+' '+hostPath(this.__narraUrl);
            if(!xhrSeen[key]){ xhrSeen[key]=1; stats.xhr++; log22('XHR経由検出 '+key+'（この経路は橋を通りません）'); }
          }
        }catch(e){}
        return XS.apply(this,arguments);
      };
    }catch(e){}
    try{
      var OrigWS23=window.WebSocket;
      if(OrigWS23 && !window.__narraWs23){
        window.__narraWs23=1;
        var WS23=function(u,p){ var s=(p!==undefined)?new OrigWS23(u,p):new OrigWS23(u); try{ s.addEventListener('close',function(ev){ keyLog('WS切断 code='+(ev&&ev.code)); }); s.addEventListener('open',function(){ keyLog('WS接続成功'); }); }catch(e){} return s; };
        WS23.prototype=OrigWS23.prototype; WS23.CONNECTING=OrigWS23.CONNECTING; WS23.OPEN=OrigWS23.OPEN; WS23.CLOSING=OrigWS23.CLOSING; WS23.CLOSED=OrigWS23.CLOSED;
        window.WebSocket=WS23;
      }
    }catch(e){}
    log22('橋修正版 native fetch有効化');
    try{ window.__narraBridgeActiveV22(); }catch(e){}
  }catch(e){}
})();
/*v22-bridge-end*/
(function(){
  try{
    window.__narraEmeLog = window.__narraEmeLog || [];
    window.__narraMediaEls = window.__narraMediaEls || [];
    function log(m){ try{ window.__narraEmeLog.push(m); if(window.__narraEmeLog.length>320) window.__narraEmeLog.shift(); }catch(e){} }
    function shortUrl(u){ try{ var x=new URL(u, location.href); return x.host+x.pathname; }catch(e){ return String(u||'').split('?')[0].slice(0,100); } }
    function errName(e){ try{ return (e&&e.name?e.name+': ':'')+String(e&&e.message?e.message:e).slice(0,120); }catch(x){ return '不明'; } }
    log('v5記録開始');

    // ---- requestMediaKeySystemAccess: v4の緩和ラダーを維持 ----
    var orig = navigator.requestMediaKeySystemAccess && navigator.requestMediaKeySystemAccess.bind(navigator);
    if(orig){
      function caps(list){
        if(!list) return list;
        return list.map(function(x){
          var y={}; for(var k in x) y[k]=x[k];
          if(y.robustness && y.robustness.indexOf('HW_SECURE')===0) y.robustness='SW_SECURE_DECODE';
          return y;
        });
      }
      function downgrade(cfg){
        var c={}; for(var k in cfg) c[k]=cfg[k];
        if(c.persistentState==='required') c.persistentState='optional';
        if(c.distinctiveIdentifier==='required') c.distinctiveIdentifier='optional';
        if(c.sessionTypes){
          var st=[], seen={};
          c.sessionTypes.forEach(function(t){ var u=(t==='persistent-license')?'temporary':t; if(!seen[u]){seen[u]=1; st.push(u);} });
          c.sessionTypes=st;
        }
        c.audioCapabilities=caps(c.audioCapabilities);
        c.videoCapabilities=caps(c.videoCapabilities);
        return c;
      }
      navigator.requestMediaKeySystemAccess=function(ks,configs){
        if(window.__narraRawProbe) return orig(ks,configs);
        if(ks.indexOf('widevine')<0) return orig(ks,configs);
        return orig(ks,configs).then(function(a){ log('EME成功(そのまま)'); return a; }).catch(function(e){
          log('EME拒否(そのまま): '+errName(e));
          var dg=configs.map(downgrade);
          return orig(ks,dg).then(function(a){ log('EME成功(条件を落として)'); return a; }).catch(function(e2){
            log('EME拒否(条件を落としても): '+errName(e2));
            var minimal=dg.map(function(c){
              return {initDataTypes:c.initDataTypes||['cenc'],sessionTypes:['temporary'],audioCapabilities:(c.audioCapabilities&&c.audioCapabilities.length)?c.audioCapabilities:[{contentType:'audio/mp4;codecs="mp4a.40.2"',robustness:'SW_SECURE_CRYPTO'}],persistentState:'optional',distinctiveIdentifier:'optional'};
            });
            return orig(ks,minimal).then(function(a){ log('EME成功(最小構成)'); return a; }).catch(function(e3){ log('EME拒否(最小構成でも): '+errName(e3)); throw e3; });
          });
        });
      };
    }

    // ---- createMediaKeys / 採用された設定の記録 ----
    if(window.MediaKeySystemAccess && MediaKeySystemAccess.prototype && MediaKeySystemAccess.prototype.createMediaKeys){
      var ocmk = MediaKeySystemAccess.prototype.createMediaKeys;
      MediaKeySystemAccess.prototype.createMediaKeys = function(){
        var self=this;
        var r = ocmk.call(this);
        if(r && r.then){
          r.then(function(){
            try{
              var c = self.getConfiguration ? self.getConfiguration() : null;
              if(c){
                var ac=(c.audioCapabilities||[]).map(function(x){ return (x.robustness||'-')+(x.encryptionScheme?('/'+x.encryptionScheme):''); }).join(',');
                log('createMediaKeys成功 設定: st='+(c.sessionTypes||[]).join(',')+' idt='+(c.initDataTypes||[]).join(',')+' ac='+ac);
              } else log('createMediaKeys成功');
            }catch(e){ log('createMediaKeys成功'); }
          }).catch(function(e){ log('createMediaKeys拒否: '+errName(e)); });
        }
        return r;
      };
    }

    // ---- getStatusForPolicy(HDCP確認): 使えない場合はHDCP要求なしで再試行 ----
    if(window.MediaKeys && MediaKeys.prototype && MediaKeys.prototype.getStatusForPolicy){
      var ogsp = MediaKeys.prototype.getStatusForPolicy;
      MediaKeys.prototype.getStatusForPolicy = function(policy){
        if(window.__narraRawProbe) return ogsp.call(this, policy);
        var self=this;
        var hdcp = (policy && policy.minHdcpVersion) || '';
        var r;
        try{ r = ogsp.call(this, policy); }catch(e){ log('getStatusForPolicy例外: '+errName(e)); throw e; }
        if(r && r.then){
          return r.then(function(st){
            log('getStatusForPolicy(hdcp='+hdcp+')='+st);
            if(st==='usable' || !hdcp) return st;
            return ogsp.call(self, {minHdcpVersion:''}).then(function(st2){
              log('getStatusForPolicy再試行(hdcpなし)='+st2);
              return st2;
            }).catch(function(){ return st; });
          }).catch(function(e){
            log('getStatusForPolicy拒否(hdcp='+hdcp+'): '+errName(e));
            if(!hdcp) throw e;
            return ogsp.call(self, {minHdcpVersion:''}).then(function(st2){
              log('getStatusForPolicy再試行(hdcpなし)='+st2);
              return st2;
            });
          });
        }
        return r;
      };
    }

    // ---- setServerCertificate の記録 ----
    if(window.MediaKeys && MediaKeys.prototype && MediaKeys.prototype.setServerCertificate){
      var ossc = MediaKeys.prototype.setServerCertificate;
      MediaKeys.prototype.setServerCertificate = function(cert){
        var r = ossc.call(this, cert);
        if(r && r.then){ r.then(function(ok){ log('setServerCertificate結果='+ok); }).catch(function(e){ log('setServerCertificate拒否: '+errName(e)); }); }
        else log('setServerCertificate呼び出し');
        return r;
      };
    }

    // ---- セッションの記録(v4維持+initData情報) ----
    function instrumentSession(s){
      try{
        s.addEventListener('message', function(ev){ log('ライセンス要求生成: '+ev.messageType+' ('+(ev.message?ev.message.byteLength:0)+' bytes) sid='+(s.sessionId||'-')); });
        s.addEventListener('keystatuseschange', function(){ try{ var ks=[]; s.keyStatuses.forEach(function(v,k){ ks.push(v); }); log('鍵状態: '+ks.join(',')); }catch(e){} });
        var ogr = s.generateRequest.bind(s);
        s.generateRequest = function(t, d){ log('generateRequest: '+t+' ('+(d?d.byteLength:0)+' bytes)'); var r=ogr(t,d); if(r&&r.then){ r.then(function(){ log('generateRequest 成功'); }).catch(function(e){ log('generateRequest 拒否: '+errName(e)); }); } return r; };
        var oup = s.update.bind(s);
        s.update = function(d){ log('ライセンス応答を適用 ('+(d?d.byteLength:0)+' bytes)'); var r=oup(d); if(r&&r.then){ r.then(function(){ log('ライセンス適用 成功'); }).catch(function(e){ log('ライセンス適用 拒否: '+errName(e)); }); } return r; };
      }catch(e){}
      return s;
    }
    if(window.MediaKeys && MediaKeys.prototype && MediaKeys.prototype.createSession){
      var ocs = MediaKeys.prototype.createSession;
      MediaKeys.prototype.createSession = function(sessionType){
        var st = sessionType || 'temporary';
        try{
          var s = ocs.call(this, st);
          log('セッション作成成功: '+st);
          return instrumentSession(s);
        }catch(e){
          log('セッション作成拒否('+st+'): '+errName(e));
          if(st!=='temporary'){
            var s2 = ocs.call(this, 'temporary');
            log('セッション作成成功(temporaryに落として)');
            return instrumentSession(s2);
          }
          throw e;
        }
      };
    }

    // ---- setMediaKeys の記録(v4維持) ----
    if(window.HTMLMediaElement && HTMLMediaElement.prototype && HTMLMediaElement.prototype.setMediaKeys){
      var osmk = HTMLMediaElement.prototype.setMediaKeys;
      HTMLMediaElement.prototype.setMediaKeys = function(mk){
        log('setMediaKeys 呼び出し');
        var r = osmk.call(this, mk);
        if(r && r.then){ r.then(function(){ log('setMediaKeys 成功'); }).catch(function(e){ log('setMediaKeys 拒否: '+errName(e)); }); }
        return r;
      };
    }

    // ---- メディア要素の追跡: DOM外の要素(new Audio等)も捕まえる ----
    function trackMedia(el){
      try{
        if(!el || el.__narraTracked) return el;
        el.__narraTracked = true;
        window.__narraMediaEls.push(el);
        log('メディア要素作成: '+el.tagName);
        ['encrypted','waitingforkey','error','play','playing','pause','waiting','stalled','canplay','canplaythrough','loadedmetadata','emptied','loadstart'].forEach(function(t){
          el.addEventListener(t, function(ev){
            var extra='';
            if(t==='encrypted'){ extra=' initDataType='+(ev.initDataType||'-')+' ('+(ev.initData?ev.initData.byteLength:0)+' bytes)'; }
            if(t==='error'){ extra=' err='+(el.error?el.error.code+':'+(el.error.message||''):'-'); }
            log('メディア事象 '+t+' ready='+el.readyState+' net='+el.networkState+extra);
          });
        });
      }catch(e){}
      return el;
    }
    try{
      var oce = document.createElement.bind(document);
      document.createElement = function(tag){
        var el = oce.apply(document, arguments);
        var tg = String(tag||'').toLowerCase();
        if(tg==='audio' || tg==='video') trackMedia(el);
        return el;
      };
    }catch(e){}
    try{
      if(window.Audio){
        var OAudio = window.Audio;
        window.Audio = function(src){ var el = src ? new OAudio(src) : new OAudio(); return trackMedia(el); };
        window.Audio.prototype = OAudio.prototype;
      }
    }catch(e){}
    if(window.HTMLMediaElement && HTMLMediaElement.prototype){
      var oplay = HTMLMediaElement.prototype.play;
      HTMLMediaElement.prototype.play = function(){
        trackMedia(this);
        log('play()呼び出し ready='+this.readyState);
        var r = oplay.call(this);
        if(r && r.then){ r.then(function(){ log('play()成功'); }).catch(function(e){ log('play()拒否: '+errName(e)); }); }
        return r;
      };
      var oload = HTMLMediaElement.prototype.load;
      HTMLMediaElement.prototype.load = function(){ trackMedia(this); log('load()呼び出し'); return oload.call(this); };
    }

    // ---- MediaSource / SourceBuffer の記録 ----
    try{
      if(window.MediaSource){
        var OMS = window.MediaSource;
        var omsSupported = OMS.isTypeSupported && OMS.isTypeSupported.bind(OMS);
        if(omsSupported){
          var seenFalse = {};
          OMS.isTypeSupported = function(t){
            var ok = omsSupported(t);
            if(!ok && !seenFalse[t] && !window.__narraDiagProbe){ seenFalse[t]=1; log('isTypeSupported=false: '+String(t).slice(0,80)); }
            return ok;
          };
        }
        var oasb = OMS.prototype && OMS.prototype.addSourceBuffer;
        if(oasb){
          OMS.prototype.addSourceBuffer = function(type){
            log('SourceBuffer追加: '+String(type).slice(0,80));
            var sb;
            try{ sb = oasb.call(this, type); }catch(e){ log('SourceBuffer追加拒否: '+errName(e)); throw e; }
            try{
              sb.addEventListener('error', function(){ log('SourceBuffer エラー'); });
              var oab = sb.appendBuffer.bind(sb);
              var n = 0;
              sb.appendBuffer = function(d){ n++; if(n<=3) log('appendBuffer #'+n+' ('+(d?d.byteLength:0)+' bytes)'); return oab(d); };
            }catch(e){}
            return sb;
          };
        }
        window.MediaSource = function(){
          var ms = new OMS();
          log('MediaSource作成');
          try{
            ms.addEventListener('sourceopen', function(){ log('MediaSource sourceopen'); });
            ms.addEventListener('sourceended', function(){ log('MediaSource sourceended'); });
            ms.addEventListener('sourceclose', function(){ log('MediaSource sourceclose'); });
          }catch(e){}
          return ms;
        };
        window.MediaSource.prototype = OMS.prototype;
        window.MediaSource.isTypeSupported = OMS.isTypeSupported;
        if(OMS.canConstructInDedicatedWorker!==undefined){ try{ window.MediaSource.canConstructInDedicatedWorker = OMS.canConstructInDedicatedWorker; }catch(e){} }
      }
    }catch(e){}

    // ---- 通信の記録(fetch/XHR)。クエリ文字列は記録しない ----
    function interesting(u){ return /license|widevine|\/audio\/|audio-ak|token|playback|metadata|storage-resolve|apresolve|dealer|manifest|keymaster|connect-state|track-playback/i.test(u||''); }
    if(window.fetch){
      var of = window.fetch.bind(window);
      window.fetch = function(input, init){
        var u = (typeof input==='string') ? input : (input && input.url) || '';
        var r = of(input, init);
        if(interesting(u)){ log('fetch '+((init&&init.method)||'GET')+' '+shortUrl(u)); r.then(function(res){ log('fetch結果 '+res.status+' '+shortUrl(u)); }).catch(function(e){ log('fetch失敗 '+errName(e)+' '+shortUrl(u)); }); }
        return r;
      };
    }
    try{
      if(window.XMLHttpRequest){
        var oxopen = XMLHttpRequest.prototype.open;
        var oxsend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function(method, url){ try{ this.__narraUrl=String(url||''); this.__narraMethod=method; }catch(e){} return oxopen.apply(this, arguments); };
        XMLHttpRequest.prototype.send = function(){
          var xhr=this;
          try{
            if(xhr.__narraUrl && interesting(xhr.__narraUrl)){
              log('XHR '+(xhr.__narraMethod||'GET')+' '+shortUrl(xhr.__narraUrl));
              xhr.addEventListener('loadend', function(){ log('XHR結果 '+xhr.status+' '+shortUrl(xhr.__narraUrl)); });
            }
          }catch(e){}
          return oxsend.apply(this, arguments);
        };
      }
    }catch(e){}

    // ---- dealer等のWebSocketの記録 ----
    try{
      if(window.WebSocket){
        var OWS = window.WebSocket;
        window.WebSocket = function(url, protocols){
          var ws = protocols ? new OWS(url, protocols) : new OWS(url);
          var label = shortUrl(url);
          var got = 0;
          log('WS接続開始 '+label);
          try{
            ws.addEventListener('open', function(){ log('WS接続成功 '+label); });
            ws.addEventListener('error', function(){ log('WSエラー '+label); });
            ws.addEventListener('close', function(ev){ log('WS切断 '+label+' code='+ev.code+' clean='+ev.wasClean+' 受信='+got); });
            ws.addEventListener('message', function(){ got++; if(got===1) log('WS初回メッセージ受信 '+label); });
          }catch(e){}
          return ws;
        };
        window.WebSocket.prototype = OWS.prototype;
        window.WebSocket.CONNECTING = OWS.CONNECTING; window.WebSocket.OPEN = OWS.OPEN;
        window.WebSocket.CLOSING = OWS.CLOSING; window.WebSocket.CLOSED = OWS.CLOSED;
      }
    }catch(e){}

    // ---- AudioContext の記録 ----
    try{
      var OAC = window.AudioContext || window.webkitAudioContext;
      if(OAC){
        var NAC = function(){ var ac = arguments.length ? new OAC(arguments[0]) : new OAC(); log('AudioContext作成 state='+ac.state); try{ ac.addEventListener('statechange', function(){ log('AudioContext state='+ac.state); }); var oresume = ac.resume.bind(ac); ac.resume = function(){ var r=oresume(); if(r&&r.then){ r.then(function(){ log('AudioContext resume成功 state='+ac.state); }).catch(function(e){ log('AudioContext resume拒否: '+errName(e)); }); } return r; }; }catch(e){} return ac; };
        NAC.prototype = OAC.prototype;
        window.AudioContext = NAC;
        if(window.webkitAudioContext) window.webkitAudioContext = NAC;
      }
    }catch(e){}

    // ---- 未処理の例外を記録 ----
    try{
      window.addEventListener('unhandledrejection', function(ev){ log('未処理の拒否: '+errName(ev.reason)); });
      var seenErr = {};
      window.addEventListener('error', function(ev){
        var m = String(ev.message||'').slice(0,140);
        if(m && !seenErr[m]){ seenErr[m]=1; log('ページ例外: '+m); }
      });
    }catch(e){}
  }catch(e){}

  // ---- mediaCapabilities.decodingInfo: 記録+保護レベルを落として再試行 ----
  try{
    var mc=navigator.mediaCapabilities;
    if(mc && mc.decodingInfo){
      var odi=mc.decodingInfo.bind(mc);
      function logResult(tag, info, r){
        try{
          var k = info && info.keySystemConfiguration;
          log('decodingInfo'+tag+': ks='+(k?k.keySystem:'-')+' rob='+(k?(k.robustness||'-'):'-')+' ct='+String((info&&info.audio&&info.audio.contentType)||(info&&info.video&&info.video.contentType)||'-').slice(0,60)+' => supported='+(r?r.supported:'?')+' smooth='+(r?r.smooth:'?')+' power='+(r?r.powerEfficient:'?'));
        }catch(e){}
      }
      mc.decodingInfo=function(info){
        return odi(info).then(function(r){
          logResult('', info, r);
          if(r && r.supported) return r;
          if(!info || !info.keySystemConfiguration) return r;
          var ladder=['SW_SECURE_DECODE','SW_SECURE_CRYPTO'];
          function tryNext(i){
            if(i>=ladder.length){
              // 最終手段: 実在のWidevineアクセスを付けて「再生可」と返す(実際の復号可否はCDMが決める)
              var origReq = navigator.requestMediaKeySystemAccess;
              if(!origReq) return Promise.resolve(r);
              return origReq.call(navigator, info.keySystemConfiguration.keySystem || 'com.widevine.alpha', [{initDataTypes:['cenc'],sessionTypes:['temporary'],audioCapabilities:[{contentType:'audio/mp4;codecs="mp4a.40.2"',robustness:'SW_SECURE_CRYPTO'}],persistentState:'optional',distinctiveIdentifier:'optional'}]).then(function(access){
                log('decodingInfo最終手段: 実アクセス付きで再生可を返す');
                return {supported:true, smooth:true, powerEfficient:true, keySystemAccess:access};
              }).catch(function(){ return r; });
            }
            var c2=JSON.parse(JSON.stringify(info));
            c2.keySystemConfiguration.robustness=ladder[i];
            return odi(c2).then(function(r2){
              logResult('(rob='+ladder[i]+')', c2, r2);
              if(r2 && r2.supported) return r2;
              return tryNext(i+1);
            }).catch(function(){ return tryNext(i+1); });
          }
          return tryNext(0);
        }).catch(function(e){ log('decodingInfo例外: '+errName(e)); return odi(info); });
      };
    }
  }catch(e){}
})();(function(){
  try{
    window.__narraEmeLog = window.__narraEmeLog || [];
    function log(m){ try{ window.__narraEmeLog.push(m); if(window.__narraEmeLog.length>320) window.__narraEmeLog.shift(); }catch(e){} }
    log('v6記録開始 setServerCertificate=' + (window.MediaKeys && MediaKeys.prototype ? typeof MediaKeys.prototype.setServerCertificate : 'MediaKeysなし') + ' chrome=' + (window.chrome ? '有' : '無') + ' plugins=' + (navigator.plugins ? navigator.plugins.length : 'なし') + ' SAB=' + (typeof SharedArrayBuffer));
    if(!window.chrome){ try{ window.chrome = {}; log('window.chrome を補完'); }catch(e){} }
    try{
      if(navigator.plugins && navigator.plugins.length===0){
        var pl = [{name:'PDF Viewer',filename:'internal-pdf-viewer',description:'Portable Document Format'},{name:'Chrome PDF Viewer',filename:'internal-pdf-viewer',description:'Portable Document Format'},{name:'Chromium PDF Viewer',filename:'internal-pdf-viewer',description:'Portable Document Format'},{name:'Microsoft Edge PDF Viewer',filename:'internal-pdf-viewer',description:'Portable Document Format'},{name:'WebKit built-in PDF',filename:'internal-pdf-viewer',description:'Portable Document Format'}];
        pl.item = function(i){ return pl[i]||null; };
        pl.namedItem = function(n){ for(var i=0;i<pl.length;i++) if(pl[i].name===n) return pl[i]; return null; };
        pl.refresh = function(){};
        Object.defineProperty(navigator, 'plugins', { get: function(){ return pl; }, configurable: true });
        log('navigator.plugins を補完');
      }
    }catch(e){}
    try{
      var OWS = window.WebSocket;
      if(OWS){
        var nws = 0;
        window.WebSocket = function(url, protocols){
          var ws = protocols ? new OWS(url, protocols) : new OWS(url);
          var id = ++nws;
          ws.addEventListener('message', function(ev){
            try{
              var d = ev.data;
              if(typeof d === 'string'){
                var info = 'len=' + d.length;
                try{
                  var j = JSON.parse(d);
                  info += ' type=' + (j.type||'-');
                  if(j.payloads && j.payloads[0]) info += ' payloadKeys=' + Object.keys(j.payloads[0]).slice(0,6).join(',');
                  if(j.headers) info += ' headerKeys=' + Object.keys(j.headers).slice(0,6).join(',');
                }catch(e2){}
                log('WS受信#'+id+' '+info);
              } else {
                log('WS受信#'+id+' バイナリ');
              }
            }catch(e){}
          });
          ws.addEventListener('close', function(ev){ log('WS切断#'+id+' code='+ev.code); });
          ws.addEventListener('error', function(){ log('WSエラー#'+id); });"""
        private const val EME_PART2 = """          return ws;
        };
        window.WebSocket.prototype = OWS.prototype;
        window.WebSocket.CONNECTING = OWS.CONNECTING; window.WebSocket.OPEN = OWS.OPEN; window.WebSocket.CLOSING = OWS.CLOSING; window.WebSocket.CLOSED = OWS.CLOSED;
      }
    }catch(e){}
    try{
      var OW = window.Worker;
      if(OW){
        window.Worker = function(url, opts){
          log('Worker作成: ' + String(url).slice(0,60));
          var w = opts ? new OW(url, opts) : new OW(url);
          w.addEventListener('error', function(ev){ log('Workerエラー: ' + (ev.message||ev.type||'')); });
          return w;
        };
        window.Worker.prototype = OW.prototype;
      }
    }catch(e){}
    try{
      var ocpt = HTMLMediaElement.prototype.canPlayType;
      var ncpt = 0;
      HTMLMediaElement.prototype.canPlayType = function(t){
        var r = ocpt.call(this, t);
        if(ncpt < 12){ ncpt++; log('canPlayType '+t+' = '+(r||'不可')); }
        return r;
      };
    }catch(e){}
    try{
      var mc = navigator.mediaCapabilities;
      if(mc && mc.decodingInfo){
        var odi2 = mc.decodingInfo.bind(mc);
        var ndi = 0;
        mc.decodingInfo = function(info){
          var r = odi2(info);
          if(ndi < 12){ ndi++; var desc = ''; try{ desc = (info.type||'')+' '+((info.audio&&info.audio.contentType)||(info.video&&info.video.contentType)||'')+' ks='+((info.keySystemConfiguration&&info.keySystemConfiguration.keySystem)||'-')+' rob='+((info.keySystemConfiguration&&info.keySystemConfiguration.robustness)||'-'); }catch(e){} r.then(function(res){ log('decodingInfo '+desc+' -> supported='+(res&&res.supported)+' smooth='+(res&&res.smooth)); }).catch(function(e){ log('decodingInfo拒否 '+desc+': '+e); }); }
          return r;
        };
      }
    }catch(e){}
    try{
      var ocou = URL.createObjectURL.bind(URL);
      URL.createObjectURL = function(obj){
        var r = ocou(obj);
        try{ if(obj && window.MediaSource && obj instanceof MediaSource) log('MediaSourceのURL作成'); }catch(e){}
        return r;
      };
    }catch(e){}
  }catch(e){}
})();
(function(){
  try{
    window.__narraEmeLog = window.__narraEmeLog || [];
    function log(m){ try{ window.__narraEmeLog.push(m); if(window.__narraEmeLog.length>320) window.__narraEmeLog.shift(); }catch(e){} }
    function keysOf(o, n){ try{ return Object.keys(o).slice(0, n||8).join(','); }catch(e){ return '-'; } }
    log('v8記録開始 crossOriginIsolated=' + window.crossOriginIsolated + ' SAB=' + (typeof SharedArrayBuffer) + ' AudioWorklet=' + (typeof AudioWorkletNode) + ' locks=' + (navigator.locks ? '有' : '無') + ' BC=' + (typeof BroadcastChannel) + ' SW=' + (typeof SharedWorker));
    // ---- dealer WebSocket: 送信と受信の中身の種類を記録(値やトークンは記録しない) ----
    try{
      var OWS3 = window.WebSocket;
      if(OWS3){
        window.WebSocket = function(url, protocols){
          var ws = protocols ? new OWS3(url, protocols) : new OWS3(url);
          var osend = ws.send.bind(ws);
          var nsend = 0;
          ws.send = function(d){
            nsend++;
            if(nsend <= 10){
              var info = '';
              try{
                if(typeof d === 'string'){
                  var j = JSON.parse(d);
                  info = 'type=' + (j.type||'-') + ' keys=' + keysOf(j,6);
                  if(j.uri) info += ' uri=' + String(j.uri).slice(0,60);
                  if(j.payloads && j.payloads[0] && typeof j.payloads[0] === 'object') info += ' payloadKeys=' + keysOf(j.payloads[0],6);
                } else info = 'バイナリ ' + (d && d.byteLength ? d.byteLength : '?') + ' bytes';
              }catch(e){ info = '文字列 len=' + String(d).length; }
              log('WS送信 ' + info);
            }
            return osend(d);
          };
          ws.addEventListener('message', function(ev){
            try{
              var d = ev.data;
              if(typeof d !== 'string') return;
              if(d.length <= 20) return;
              var j2 = JSON.parse(d);
              var extra = '';
              if(j2.uri) extra += ' uri=' + String(j2.uri).slice(0,60);
              if(j2.headers) extra += ' headerKeys=' + keysOf(j2.headers,6);
              if(j2.payloads && j2.payloads.length){
                extra += ' payloads=' + j2.payloads.length;
                var p0 = j2.payloads[0];
                if(typeof p0 === 'string'){
                  extra += ' payload文字列 len=' + p0.length;
                  try{ var pj = JSON.parse(p0); extra += ' payload内keys=' + keysOf(pj,8); if(pj.type) extra += ' payload内type=' + pj.type; if(pj.uri) extra += ' payload内uri=' + String(pj.uri).slice(0,60); }catch(e3){}
                } else if(p0 && typeof p0 === 'object'){
                  extra += ' payloadKeys=' + keysOf(p0,8);
                  if(p0.type) extra += ' payloadType=' + p0.type;
                  if(p0.uri) extra += ' payloadUri=' + String(p0.uri).slice(0,60);
                }
              }
              log('WS受信詳細 type=' + (j2.type||'-') + extra);
            }catch(e){}
          });
          return ws;
        };
        window.WebSocket.prototype = OWS3.prototype;
        window.WebSocket.CONNECTING = OWS3.CONNECTING; window.WebSocket.OPEN = OWS3.OPEN; window.WebSocket.CLOSING = OWS3.CLOSING; window.WebSocket.CLOSED = OWS3.CLOSED;
      }
    }catch(e){}
    // ---- SharedWorker の作成記録 ----
    try{
      var OSW = window.SharedWorker;
      if(OSW){
        window.SharedWorker = function(url, opts){
          log('SharedWorker作成: ' + String(url).slice(0,60));
          return opts ? new OSW(url, opts) : new OSW(url);
        };
        window.SharedWorker.prototype = OSW.prototype;
      }
    }catch(e){}
    // ---- 命令・デバイス登録の送信本文の項目と、応答の項目を記録 ----
    try{
      if(window.fetch){
        var of3 = window.fetch.bind(window);
        window.fetch = function(input, init){
          var u = (typeof input==='string') ? input : (input && input.url) || '';
          var r = of3(input, init);
          try{
            if(/player\/command|connect\/transfer|connect-state\/v1\/devices|track-playback\/v1\/devices/.test(u) && init && init.body){
              var b = '';
              try{
                var bj = JSON.parse(init.body);
                b = 'keys=' + keysOf(bj,8);
                if(bj.command){ b += ' commandKeys=' + keysOf(bj.command,8); if(bj.command.endpoint) b += ' endpoint=' + bj.command.endpoint; }
                if(bj.device) b += ' deviceKeys=' + keysOf(bj.device,8);
                if(bj.endpoint) b += ' endpoint=' + bj.endpoint;
              }catch(e){ b = '本文 len=' + String(init.body).length; }
              log('送信本文 ' + u.split('/').slice(-2).join('/') + ' ' + b);
            }
            if(/player\/command|connect\/transfer|track-playback\/v1\/devices\/.+\/state/.test(u)){
              r.then(function(res){
                try{
                  res.clone().text().then(function(t){
                    var info = 'len=' + t.length;
                    try{ var rj = JSON.parse(t); info += ' keys=' + keysOf(rj,8); if(rj.error) info += ' errorKeys=' + keysOf(rj.error,6); }catch(e4){}
                    log('命令応答 ' + u.split('/').slice(-2).join('/') + ' ' + info);
                  }).catch(function(){});
                }catch(e){}
              }).catch(function(){});
            }
            if(/melody\/v1\/msg\/batch/.test(u)){
              r.then(function(res){
                try{
                  res.clone().text().then(function(t){
                    var info = 'len=' + t.length;
                    try{
                      var mj = JSON.parse(t);
                      info += ' keys=' + keysOf(mj,8);
                      var arr = mj.messages || mj.msgs || mj.payloads || null;
                      if(arr && arr.length !== undefined){
                        info += ' 件数=' + arr.length;
                        for(var i=0;i<Math.min(arr.length,3);i++){
                          var it = arr[i];
                          if(it && typeof it === 'object') info += ' [' + i + ']keys=' + keysOf(it,6) + (it.type ? ' type=' + it.type : '') + (it.uri ? ' uri=' + String(it.uri).slice(0,40) : '');
                          else info += ' [' + i + ']文字列 len=' + String(it).length;
                        }
                      }
                    }catch(e5){ info += ' JSONでない'; }
                    log('melody応答 ' + info);
                  }).catch(function(){});
                }catch(e){}
              }).catch(function(){});
            }
          }catch(e){}
          return r;
        };
      }
    }catch(e){}
    // ---- AudioContext / AudioWorklet の記録 ----
    try{
      var OAC3 = window.AudioContext || window.webkitAudioContext;
      if(OAC3){
        var NAC3 = function(opts){
          var ac = opts ? new OAC3(opts) : new OAC3();
          log('AudioContext作成 state=' + ac.state + ' rate=' + ac.sampleRate);
          try{
            if(ac.audioWorklet && ac.audioWorklet.addModule){
              var oam = ac.audioWorklet.addModule.bind(ac.audioWorklet);
              ac.audioWorklet.addModule = function(u){ log('AudioWorklet追加: ' + String(u).slice(0,60)); var r = oam(u); if(r && r.then){ r.then(function(){ log('AudioWorklet追加 成功'); }).catch(function(e){ log('AudioWorklet追加 拒否: ' + e); }); } return r; };
            } else {
              log('AudioWorkletなし');
            }
          }catch(e){}
          return ac;
        };
        NAC3.prototype = OAC3.prototype;
        window.AudioContext = NAC3;
        if(window.webkitAudioContext) window.webkitAudioContext = NAC3;
      }
    }catch(e){}
    // ---- mediaSession 操作登録の記録 ----
    try{
      if(navigator.mediaSession && navigator.mediaSession.setActionHandler){
        var osah = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
        navigator.mediaSession.setActionHandler = function(a, h){ log('mediaSession操作登録: ' + a); return osah(a, h); };
      }
    }catch(e){}
  }catch(e){}
})();
(function(){
  try{
    window.__narraEmeLog = window.__narraEmeLog || [];
    function log(m){ try{ window.__narraEmeLog.push(m); if(window.__narraEmeLog.length>300) window.__narraEmeLog.shift(); }catch(e){} }
    function prim(k, v){
      if(v === null) return 'null';
      var t = typeof v;
      if(t === 'boolean' || t === 'number') return String(v);

      if(t === 'string'){
        if(k && /(^|_)(id|ref)$|token|connection|secret/i.test(k)) return '有(len=' + v.length + ')';
        return v.length > 40 ? v.slice(0,40) : v;
      }
      if(Array.isArray(v)) return '[' + v.slice(0,6).map(function(x){ return prim(k, x); }).join(',') + ']';
      return '{...}';
    }
    function dumpObj(label, o){
      try{
        if(!o || typeof o !== 'object'){ log(label + ': なし'); return; }
        var parts = [];
        Object.keys(o).slice(0,14).forEach(function(k){ parts.push(k + '=' + prim(k, o[k])); });
        log(label + ' ' + parts.join(' '));
      }catch(e){}
    }
    log('v9記録開始 SW=' + (typeof navigator.serviceWorker) + ' userActivation=' + (navigator.userActivation ? navigator.userActivation.isActive : '不明'));
    try{
      if(navigator.serviceWorker && navigator.serviceWorker.register){
        var oreg = navigator.serviceWorker.register.bind(navigator.serviceWorker);
        navigator.serviceWorker.register = function(u, o){
          log('SW登録試行: ' + String(u).split('?')[0].slice(-50));
          var r = oreg(u, o);
          if(r && r.then){ r.then(function(){ log('SW登録 成功'); }).catch(function(e){ log('SW登録 拒否: ' + e); }); }
          return r;
        };
      }
    }catch(e){}
    try{
      if(window.fetch){
        var of9 = window.fetch.bind(window);
        window.fetch = function(input, init){
          var u = (typeof input==='string') ? input : (input && input.url) || '';
          var r = of9(input, init);
          try{
            if(/track-playback\/v1\/devices$/.test(u.split('?')[0]) && init && init.body){
              var bj = JSON.parse(init.body);
              if(bj.device){
                dumpObj('デバイス能力', bj.device.capabilities);
                log('デバイス種別 type=' + prim('device_type', bj.device.device_type) + ' platform=' + prim('platform_identifier', bj.device.platform_identifier) + ' model=' + prim('model', bj.device.model) + ' brand=' + prim('brand', bj.device.brand) + ' name=' + prim('name', bj.device.name));
              }
            }
            if(/connect-state\/v1\/devices\/hobs_/.test(u) && init && init.body){
              var hj = JSON.parse(init.body);
              log('hobs member_type=' + prim('member_type', hj.member_type));
              if(hj.device) dumpObj('hobs device_info', hj.device.device_info);
            }
            if(/track-playback\/v1\/devices\/[^/]+\/state/.test(u)){
              r.then(function(res){ try{ res.clone().text().then(function(t){
                try{
                  var sj = JSON.parse(t);
                  if(sj.state_machine) dumpObj('状態機械', sj.state_machine);
                  log('状態応答 endsong=' + prim('endsong', sj.endsong) + ' connection_id有無=' + (sj.connection_id ? '有' : '無'));
                }catch(e){ log('状態応答 解析不可 len=' + t.length); }
              }).catch(function(){}); }catch(e){} }).catch(function(){});
            }
          }catch(e){}
          return r;
        };
      }
    }catch(e){}
    try{
      var OWS9 = window.WebSocket;
      if(OWS9){
        window.WebSocket = function(url, protocols){
          var ws = protocols ? new OWS9(url, protocols) : new OWS9(url);
          var osend = ws.send.bind(ws);
          var n = 0;
          ws.send = function(d){
            n++;
            if(n <= 30){
              var info = '';
              try{
                if(typeof d === 'string'){ var j = JSON.parse(d); info = 'type=' + (j.type||'-') + (j.uri ? ' uri=' + j.uri : ''); }
                else info = 'バイナリ';
              }catch(e){ info = '文字列 len=' + String(d).length; }
              log('WS送信#' + n + ' ' + info);
            }
            return osend(d);
          };
          return ws;
        };
        window.WebSocket.prototype = OWS9.prototype;
        window.WebSocket.CONNECTING = OWS9.CONNECTING; window.WebSocket.OPEN = OWS9.OPEN; window.WebSocket.CLOSING = OWS9.CLOSING; window.WebSocket.CLOSED = OWS9.CLOSED;
      }
    }catch(e){}
  }catch(e){}
})();
(function(){
  try{
    window.__narraEmeLog = window.__narraEmeLog || [];
    function log(m){ try{ window.__narraEmeLog.push('t=+' + Math.round((window.performance && performance.now) ? performance.now() : 0) + 'ms ' + m); if(window.__narraEmeLog.length>320) window.__narraEmeLog.shift(); }catch(e){} }
    function keysOf(o, n){ try{ return Object.keys(o).slice(0, n||8).join(','); }catch(e){ return '-'; } }
    // 値を安全な形で出す: 数値・真偽はそのまま、文字列は短く、ID/URI/トークン系は中身を出さない
    function safeVal(k, v){
      try{
        var t = typeof v;
        if(t === 'boolean' || t === 'number') return String(v);
        if(t === 'string'){
          if(/uri/i.test(k)){ var seg = v.split(':'); return seg.length > 1 ? seg[0] + ':' + seg[1] : v.slice(0,20); }
          if(/(^|_)(id|ref)$|token|connection|secret|key$/i.test(k)) return '有(len=' + v.length + ')';
          return v.length > 30 ? v.slice(0,30) : v;
        }
        if(Array.isArray(v)) return '配列' + v.length + '件';
        if(v && t === 'object') return '項目[' + keysOf(v,6) + ']';
        return String(v);
      }catch(e){ return '-'; }
    }
    function safeDump(label, o, maxEntries){
      try{
        if(!o || typeof o !== 'object'){ log(label + ': なし'); return; }
        var parts = [];
        var limit = maxEntries || 16;
        (function walk(obj, prefix, depth){
          if(parts.length >= limit || depth > 3) return;
          Object.keys(obj).slice(0,20).forEach(function(k){
            if(parts.length >= limit) return;
            var v = obj[k];
            var path = prefix ? prefix + '.' + k : k;
            if(v && typeof v === 'object' && !Array.isArray(v) && depth < 3){ walk(v, path, depth+1); }
            else if(Array.isArray(v) && v.length && typeof v[0] === 'object' && depth < 3){ parts.push(path + '=配列' + v.length + '件'); walk(v[0], path + '[0]', depth+1); }
            else parts.push(path + '=' + safeVal(k, v));
          });
        })(o, '', 0);
        log(label + ' ' + parts.join(' '));
      }catch(e){}
    }
    function uriType(u){ try{ var s = String(u||'').split(':'); return s.length > 1 ? s[0] + ':' + s[1] : (u ? '有' : 'なし'); }catch(e){ return '-'; } }
    function clusterSummary(label, cj){
      try{
        var cl = (cj && cj.cluster) ? cj.cluster : cj;
        if(!cl || typeof cl !== 'object'){ log(label + ': clusterなし keys=' + keysOf(cj,8)); return; }
        var devs = cl.devices || {};
        var devIds = Object.keys(devs);
        var own = window.__narraDeviceId || '';
        var ownEntry = null, ownKey = '';
        devIds.forEach(function(id){ if(id === own || (own && id.indexOf(own.slice(0,20)) === 0) || (own && own.indexOf(id.slice(0,20)) === 0)){ ownEntry = devs[id]; ownKey = id; } });
        var active = cl.active_device_id || '';
        var isOwnActive = !!(active && own && (active === own || active.indexOf(own.slice(0,20)) === 0 || own.indexOf(active.slice(0,20)) === 0));
        var ps = cl.player_state || {};
        log(label + ' devices=' + devIds.length + ' 自端末active=' + isOwnActive + ' 自端末登録=' + (ownEntry ? '有' : '無') + ' player: paused=' + ps.is_paused + ' speed=' + ps.playback_speed + ' track=' + uriType(ps.track && ps.track.uri) + ' buffering=' + ps.is_buffering + ' restrictions=[' + keysOf(ps.restrictions||{},6) + ']');
        if(ownEntry){
          var di = ownEntry.device_info || ownEntry;
          if(di.capabilities) safeDump(label + ' 自端末capabilities(サーバ側)', di.capabilities, 14);
          log(label + ' 自端末 type=' + safeVal('device_type', di.device_type) + ' brand=' + safeVal('brand', di.brand) + ' model=' + safeVal('model', di.model) + ' restricted=' + ownEntry.is_restricted + ' volume=' + ownEntry.volume_percent);
        }
      }catch(e){}
    }
    log('v10記録開始 SharedWorker=' + (typeof window.SharedWorker) + ' ManagedMediaSource=' + (typeof window.ManagedMediaSource) + ' secureContext=' + window.isSecureContext + ' cores=' + (navigator.hardwareConcurrency||'-') + ' deviceMemory=' + (navigator.deviceMemory||'-'));

    // ---- SharedWorker が無い WebView 向け補完(専用Worker+MessageChannelで単一タブ分を再現) ----
    try{
      if(typeof window.SharedWorker === 'undefined' && window.Worker && window.MessageChannel){
        var __swCache = {};
        window.SharedWorker = function(url, opts){
          var name = (opts && opts.name) || '';
          var type = (opts && opts.type) || 'classic';
          var abs = new URL(url, location.href).href;
          var cacheKey = abs + '|' + name + '|' + type;
          log('SharedWorker補完で作成: ' + abs.split('?')[0].slice(-50) + ' type=' + type);
          var entry = __swCache[cacheKey];
          if(!entry){
            var pre = "var __swPorts=[];var __swReady=false;function __swDispatch(){if(!__swReady)return;while(__swPorts.length){var p=__swPorts.shift();try{var ev;try{ev=new MessageEvent('connect',{ports:[p]});}catch(e){ev=new Event('connect');ev.ports=[p];}self.dispatchEvent(ev);if(typeof self.onconnect==='function')self.onconnect(ev);}catch(e){}}}self.addEventListener('message',function(e){if(e.data&&e.data.__narraSW){__swPorts.push(e.ports&&e.ports[0]);__swDispatch();}});";
            var blobCode;
            if(type === 'module'){ blobCode = pre + "import(" + JSON.stringify(abs) + ").then(function(){__swReady=true;__swDispatch();}).catch(function(e){setTimeout(function(){throw e;},0);});"; }
            else { blobCode = pre + "importScripts(" + JSON.stringify(abs) + ");__swReady=true;__swDispatch();"; }
            var blobUrl = URL.createObjectURL(new Blob([blobCode], {type:'text/javascript'}));
            var w = (type === 'module') ? new Worker(blobUrl, {type:'module'}) : new Worker(blobUrl);
            entry = { worker: w, errHandlers: [] };
            w.addEventListener('error', function(ev){ log('SharedWorker補完エラー: ' + ((ev && ev.message) || '')); entry.errHandlers.slice().forEach(function(f){ try{ f(ev); }catch(e){} }); });
            __swCache[cacheKey] = entry;
          }
          var ch = new MessageChannel();
          var sw = { port: ch.port1, onerror: null };
          sw.addEventListener = function(t, f){ if(t === 'error') entry.errHandlers.push(f); };
          sw.removeEventListener = function(t, f){ if(t === 'error'){ var i = entry.errHandlers.indexOf(f); if(i >= 0) entry.errHandlers.splice(i,1); } };
          entry.worker.postMessage({__narraSW:true}, [ch.port2]);
          return sw;
        };
        log('SharedWorker補完を有効化');
      }
    }catch(e){}

    // ---- window.chrome の参照記録(どの項目をSpotifyが見ているか) ----
    try{
      var __chromeTarget = window.chrome || {};
      if(!__chromeTarget.runtime) __chromeTarget.runtime = {};
      var __chromeSeen = {};
      var __chromeProxy = new Proxy(__chromeTarget, {
        get: function(t, k){
          if(typeof k === 'string' && !__chromeSeen[k]){ __chromeSeen[k] = 1; log('chrome参照: ' + k); }
          return t[k];
        }
      });
      Object.defineProperty(window, 'chrome', { value: __chromeProxy, writable: true, configurable: true });
    }catch(e){}

    // ---- AudioContext の追跡と、操作時のresume試行 ----
    var __acs = [];
    try{
      var OAC10 = window.AudioContext || window.webkitAudioContext;
      if(OAC10){
        var NAC10 = function(){ var ac = arguments.length ? new OAC10(arguments[0]) : new OAC10(); __acs.push(ac); return ac; };
        NAC10.prototype = OAC10.prototype;
        window.AudioContext = NAC10;
        if(window.webkitAudioContext) window.webkitAudioContext = NAC10;
      }
      var __gestureResume = function(){
        __acs.forEach(function(ac){ try{ if(ac.state === 'suspended'){ log('ジェスチャでAudioContext resume試行'); ac.resume(); } }catch(e){} });
      };
      document.addEventListener('pointerdown', __gestureResume, true);
      document.addEventListener('touchend', __gestureResume, true);
    }catch(e){}

    // ---- Worker への送信の記録 ----
    try{
      if(window.Worker && Worker.prototype && Worker.prototype.postMessage){
        var owpm = Worker.prototype.postMessage;
        var nwpm = 0;
        Worker.prototype.postMessage = function(msg){
          if(nwpm < 6 && !(msg && msg.__narraSW)){ nwpm++; try{ log('Worker送信#' + nwpm + ' ' + ((msg && typeof msg === 'object') ? 'keys=' + keysOf(msg,6) + (msg.type ? ' type=' + msg.type : '') : typeof msg)); }catch(e){} }
          return owpm.apply(this, arguments);
        };
      }
    }catch(e){}

    // ---- mediaSession の状態設定の記録 ----
    try{
      if(window.MediaSession && MediaSession.prototype){
        var dps = Object.getOwnPropertyDescriptor(MediaSession.prototype, 'playbackState');
        if(dps && dps.set){
          Object.defineProperty(MediaSession.prototype, 'playbackState', {
            get: dps.get,
            set: function(v){ log('mediaSession playbackState=' + v); return dps.set.call(this, v); },
            configurable: true, enumerable: true
          });
        }
        var dmd = Object.getOwnPropertyDescriptor(MediaSession.prototype, 'metadata');
        if(dmd && dmd.set){
          Object.defineProperty(MediaSession.prototype, 'metadata', {
            get: dmd.get,
            set: function(v){ log('mediaSession metadata設定'); return dmd.set.call(this, v); },
            configurable: true, enumerable: true
          });
        }
      }
    }catch(e){}

    // ---- iframe / window.open の記録 ----
    try{
      var oce10 = document.createElement.bind(document);
      var niframe = 0;
      document.createElement = function(tag){
        var el = oce10.apply(document, arguments);
        try{
          if(String(tag||'').toLowerCase() === 'iframe' && niframe < 6){
            niframe++;
            var id10 = niframe;
            log('iframe作成#' + id10);
            try{
              var oset = el.setAttribute.bind(el);
              el.setAttribute = function(n, v){ if(n === 'src') log('iframe#' + id10 + ' src=' + String(v).split('?')[0].slice(-60)); return oset(n, v); };
            }catch(e){}
          }
        }catch(e){}
        return el;
      };
      var oopen = window.open;
      if(oopen){
        var nopen = 0;
        window.open = function(u){ if(nopen < 4){ nopen++; log('window.open: ' + String(u||'').split('?')[0].slice(-60)); } return oopen.apply(window, arguments); };
      }
    }catch(e){}

    // ---- 命令・状態・cluster の中身(安全な値)と応答の記録 ----
    try{
      if(window.fetch){
        var of10 = window.fetch.bind(window);
        window.fetch = function(input, init){
          var u = (typeof input === 'string') ? input : (input && input.url) || '';
          var r = of10(input, init);
          try{
            var path = u.split('?')[0];
            if(/track-playback\/v1\/devices$/.test(path) && init && init.body){
              try{ var dj = JSON.parse(init.body); if(dj.device && dj.device.device_id) window.__narraDeviceId = dj.device.device_id; }catch(e){}
            }
            if(/player\/command/.test(path)){
              log('再生命令時刻 vis=' + document.visibilityState + ' focus=' + document.hasFocus() + ' uaActive=' + (navigator.userActivation ? navigator.userActivation.isActive : '-') + ' uaHasBeen=' + (navigator.userActivation ? navigator.userActivation.hasBeenActive : '-'));
              if(init && init.body){ try{ var cj2 = JSON.parse(init.body); if(cj2.command) safeDump('命令本文', cj2.command, 18); }catch(e){} }
            }
            if(/connect\/transfer/.test(path) && init && init.body){
              try{ var tj = JSON.parse(init.body); safeDump('転送本文', tj, 10); }catch(e){}
            }
            if(/track-playback\/v1\/devices\/[^/]+\/state/.test(path)){
              if(init && init.body){ try{ var sj2 = JSON.parse(init.body); safeDump('状態送信', sj2, 16); }catch(e){} }
              r.then(function(res){ try{ res.clone().text().then(function(t){ try{ var sr = JSON.parse(t); if(sr.state_machine) safeDump('状態機械詳細', sr.state_machine, 20); log('状態応答 play_metadata=[' + keysOf(sr.play_metadata||{},6) + '] context_metadata=[' + keysOf(sr.context_metadata||{},6) + ']'); }catch(e){} }).catch(function(){}); }catch(e){} }).catch(function(){});
            }
            if(/connect-state\/v1\/devices\/hobs_/.test(path)){
              r.then(function(res){ try{ res.clone().text().then(function(t){ try{ clusterSummary('cluster応答', JSON.parse(t)); }catch(e){ log('cluster応答 解析不可 len=' + t.length); } }).catch(function(){}); }catch(e){} }).catch(function(){});
            }
          }catch(e){}
          return r;
        };
      }
    }catch(e){}

    // ---- dealer WS のcluster系payloadの中身の要約 ----
    try{
      var OWS10 = window.WebSocket;
      if(OWS10){
        window.WebSocket = function(url, protocols){
          var ws = protocols ? new OWS10(url, protocols) : new OWS10(url);
          ws.addEventListener('message', function(ev){
            try{
              var d = ev.data;
              if(typeof d !== 'string' || d.length <= 20) return;
              var j = JSON.parse(d);
              var uri = j.uri || '';
              if(/cluster|connect-state|player/.test(uri)){
                log('WS cluster系 uri=' + uri.slice(0,70));
                if(j.payloads && j.payloads.length){
                  var p0 = j.payloads[0];
                  try{
                    var pj = (typeof p0 === 'string') ? JSON.parse(p0) : p0;
                    clusterSummary('WS cluster', pj);
                  }catch(e){}
                }
              }
            }catch(e){}
          });
          return ws;
        };
        window.WebSocket.prototype = OWS10.prototype;
        window.WebSocket.CONNECTING = OWS10.CONNECTING; window.WebSocket.OPEN = OWS10.OPEN; window.WebSocket.CLOSING = OWS10.CLOSING; window.WebSocket.CLOSED = OWS10.CLOSED;
      }
    }catch(e){}
  }catch(e){}
})();
(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=performance.now();
function ts(){return 't=+'+Math.round(performance.now()-T0)+'ms ';}
function log(s){try{if(L.length<400)L.push(ts()+s);}catch(e){}}
function h8(v){try{v=String(v);var h=0x811c9dc5;for(var i=0;i<v.length;i++){h^=v.charCodeAt(i);h=(h*0x01000193)>>>0;}var s=h.toString(16);while(s.length<8)s='0'+s;return s;}catch(e){return '????????';}}
var frameTag=(window===window.top)?'top':'sub';
log('v11記録開始 frame='+frameTag+' path='+(location.pathname||'').slice(-24));
if(window!==window.top){
  var sent=0;
  setInterval(function(){try{
    var delta=L.slice(sent); sent=L.length;
    delta.forEach(function(en){ var tagged='sub:'+en; var done=false; try{ if(window.top.__narraMergeLog){ window.top.__narraMergeLog(tagged); done=true; } }catch(e){} if(!done){ try{ window.top.postMessage({__narraLogEntry:tagged},'*'); }catch(e2){} } });
  }catch(e){}},1000);
} else {
  window.__narraMergeLog=function(en){ try{ if(typeof en==='string'&&en.length<400&&L.length<400)L.push(en); }catch(e){} };
  window.addEventListener('message',function(ev){ try{ var d=ev.data; if(d&&typeof d.__narraLogEntry==='string') window.__narraMergeLog(d.__narraLogEntry); }catch(e){} });
}
var sockSeq=0; var pusherHash={};
var OrigWS=window.WebSocket;
if(OrigWS){
  function attach(ws,idx){
    ws.addEventListener('message',function(ev){ try{
      var d=ev.data; if(typeof d!=='string')return;
      var o=null; try{o=JSON.parse(d);}catch(e){}
      if(!o)return;
      var uri=o.uri||'';
      if(uri.indexOf('pusher/v1/connections')>=0){ var cid=(o.headers&&o.headers['Spotify-Connection-Id'])||''; pusherHash[idx]=cid?h8(cid):''; log('WS#'+idx+' pusher接続ID#'+(pusherHash[idx]||'無')); return; }
      if(uri.indexOf('track-playback/v1/command')>=0){ var p=o.payload||{}; var sm=p.state_machine||{}; var st=(sm.states&&sm.states[0])||{}; log('track-playback命令 WS#'+idx+' type='+(p.type||o.type||'?')+' paused='+(st.paused===undefined?'?':st.paused)+' seek_to='+(p.seek_to===undefined?'?':p.seek_to)+' state_ref='+(p.state_ref?'有':'無')); return; }
      if(uri.indexOf('connect-state/v1/cluster')>=0){ log('cluster到達 WS#'+idx); return; }
      if(uri.indexOf('connect-state/v1/player/command')>=0){ log('player/command到達 WS#'+idx+' type='+(o.type||'?')); return; }
    }catch(e){} });
    ws.addEventListener('close',function(ev){ log('WS#'+idx+'切断 code='+(ev&&ev.code)); });
  }
  function WS11(url,protocols){ var ws=protocols?new OrigWS(url,protocols):new OrigWS(url); var idx=++sockSeq; try{ log('WS#'+idx+'接続開始(v11) '+(url||'').split('?')[0].slice(0,60)); attach(ws,idx); }catch(e){} return ws; }
  WS11.prototype=OrigWS.prototype; WS11.CONNECTING=0; WS11.OPEN=1; WS11.CLOSING=2; WS11.CLOSED=3;
  window.WebSocket=WS11;
}
var OrigFetch=window.fetch;
var myDevHash=''; var myConnHash='';
function hdrGet(h,name){ try{ if(!h)return ''; if(typeof h.get==='function')return h.get(name)||''; var k=Object.keys(h); for(var i=0;i<k.length;i++){ if(k[i].toLowerCase()===name.toLowerCase())return h[k[i]]; } }catch(e){} return ''; }
if(OrigFetch){ window.fetch=function(input,init){ try{
  var url=(typeof input==='string')?input:((input&&input.url)||'');
  var body=(init&&typeof init.body==='string')?init.body:'';
  var o=null; if(body){ try{o=JSON.parse(body);}catch(e){} }
  if(url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0&&o){
    myDevHash=h8((o.device&&o.device.device_id)||o.device_id||'');
    myConnHash=h8(o.connection_id||'');
    var caps=(o.device&&o.device.capabilities)||o.capabilities||{};
    log('登録(track-playback) 端末#'+myDevHash+' 接続#'+myConnHash+' disable_connect='+caps.disable_connect+' enable_play_token='+caps.enable_play_token+' manifest='+(caps.manifest_formats?caps.manifest_formats.join(','):'?'));
    var match=false; for(var k in pusherHash){ if(pusherHash[k]&&pusherHash[k]===myConnHash)match=true; }
    log('接続ID一致: '+(match?'WSと一致':'WSと不一致'));
  }
  if(url.indexOf('/connect-state/v1/devices/')>=0){
    var hc=hdrGet(init&&init.headers,'x-spotify-connection-id');
    var bc=(o&&o.device&&o.device.device_info&&o.device.device_info.connection_id)||'';
    log('登録(connect-state) header接続#'+(hc?h8(hc):'無')+' body接続#'+(bc?h8(bc):'無')+' member='+(o?o.member_type:'?'));
  }
  var m=url.match(/\/(?:player\/command|connect\/transfer)\/from\/[^/]+\/to\/([^/?]+)/);
  if(m){ var toHash=h8(decodeURIComponent(m[1])); log('命令宛先#'+toHash+' 自端末一致='+(myDevHash?(toHash===myDevHash?'一致':'不一致'):'未登録')); }
  if(url.indexOf('clienttoken')>=0&&o){
    var jsd=(o.client_data&&o.client_data.js_sdk_data)||o.js_sdk_data||{};
    log('clienttoken js_sdk device_type='+(jsd.device_type||'?')+' os='+(jsd.os||'?')+' os_version='+(jsd.os_version||'?'));
  }
}catch(e){} return OrigFetch.apply(this,arguments); }; }
var OrigWorker=window.Worker; var wFrom=0;
if(OrigWorker){ function W11(url,opts){ var w=new OrigWorker(url,opts); try{ w.addEventListener('message',function(ev){ try{ if(wFrom>=12)return; var d=ev.data; if(d&&d.__narraSW)return; wFrom++; var ks=(d&&typeof d==='object')?Object.keys(d).slice(0,6).join(','):(typeof d); log('Worker受信#'+wFrom+' keys='+ks+' type='+((d&&d.type)||'?')); }catch(e){} }); }catch(e){} return w; } W11.prototype=OrigWorker.prototype; window.Worker=W11; }
try{ if(navigator.userAgentData&&navigator.userAgentData.getHighEntropyValues){ navigator.userAgentData.getHighEntropyValues(['platform','platformVersion','architecture','model']).then(function(v){ log('高エントロピー platform='+v.platform+' pv='+v.platformVersion+' arch='+v.architecture+' model='+(v.model||'空')); }).catch(function(){}); } }catch(e){}
}catch(e){}
})();
(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=(window.performance&&performance.now)?performance.now():0;
function now(){return (window.performance&&performance.now)?performance.now():0;}
function ts(){return 't=+'+Math.round(now()-T0)+'ms ';}
function log(s){try{if(L.length<420)L.push(ts()+s);}catch(e){}}
function h8(s){try{s=String(s||'');var h=5381;for(var i=0;i<s.length;i++){h=((h<<5)+h+s.charCodeAt(i))>>>0;}return ('00000000'+h.toString(16)).slice(-8);}catch(e){return '?';}}
log('v12記録開始');
function bg22(){try{return !!(window.__narraBridgeActiveV22&&window.__narraBridgeActiveV22());}catch(e){return false;}}
var cap={hobs:null,devices:null,state:null};
var ownDev='';var lastAckAt=0;var ackKind='';var replaceAt=0;var rebinds=0;var rebindBusy=false;var nextRebindAt=0;
function hdrObj(h){var o={};try{if(!h)return o;if(typeof h.forEach==='function'){h.forEach(function(v,k){o[k]=v;});}else{for(var k in h){o[k]=h[k];}}}catch(e){}return o;}
function clusterSummary(tag,j){try{
  var ps=(j&&j.player_state)||{};var devs=(j&&j.devices)||{};var n=0;for(var k in devs)n++;
  var act=(j&&j.active_device_id)||'';
  var sm=ps.state_machine||null;
  var trk=(ps.track&&ps.track.uri)?(String(ps.track.uri).split(':')[1]||'?'):'なし';
  log(tag+' devices='+n+' active=#'+h8(act)+' 自端末active='+(act&&ownDev?(act===ownDev?'true':'false'):'不明')+' paused='+ps.is_paused+' track='+trk+' state_machine='+(sm?('有 tracks='+((sm.tracks||[]).length)+' states='+((sm.states||[]).length)):'無'));
}catch(e){log(tag+' 解析失敗');}}
var OF=window.fetch;
function replay(c,bodyOverride){try{
  var init={method:c.method,headers:c.headers,body:(bodyOverride!=null?bodyOverride:c.body),credentials:'include'};
  return OF(c.url,init);
}catch(e){return Promise.reject(e);}}
function doRebind(){
  if(bg22()){rebinds++;log('再バインド試行#'+rebinds+' ('+ackKind+'応答後'+Math.round((now()-lastAckAt)/1000)+'秒 replace_stateなし) v22橋有効のため実行省略');nextRebindAt=now()+5000;return;}
  rebindBusy=true;rebinds++;
  log('再バインド試行#'+rebinds+' ('+ackKind+'応答後'+Math.round((now()-lastAckAt)/1000)+'秒 replace_stateなし)');
  var chain=Promise.resolve();
  if(cap.hobs){chain=chain.then(function(){return replay(cap.hobs).then(function(r){log('再バインド hobs再登録 status='+r.status);}).catch(function(e){log('再バインド hobs再登録 失敗');});});}
  if(cap.devices){chain=chain.then(function(){return replay(cap.devices).then(function(r){log('再バインド devices再登録 status='+r.status);}).catch(function(e){log('再バインド devices再登録 失敗');});});}
  if(cap.state){chain=chain.then(function(){
    var b=cap.state.body;var seq='?';
    try{var j=JSON.parse(b);if(typeof j.seq_num==='number'){j.seq_num=j.seq_num+rebinds;seq=j.seq_num;b=JSON.stringify(j);}}catch(e){}
    return replay(cap.state,b).then(function(r){log('再バインド state再送 seq='+seq+' status='+r.status);}).catch(function(e){log('再バインド state再送 失敗');});
  });}
  chain.then(function(){
    var hd=cap.hobs?cap.hobs.headers:{};
    return OF('https://gae2-spclient.spotify.com/connect-state/v1/cluster',{method:'GET',headers:hd,credentials:'include'}).then(function(r){
      return r.clone().json().then(function(j){clusterSummary('再バインド後cluster',j);}).catch(function(){log('再バインド後cluster 解析失敗 status='+r.status);});
    }).catch(function(){log('再バインド後cluster 取得失敗');});
  }).then(function(){rebindBusy=false;nextRebindAt=now()+5000;}).catch(function(){rebindBusy=false;nextRebindAt=now()+5000;});
}
setInterval(function(){try{
  if(ackKind&&!replaceAt&&!rebindBusy&&rebinds<3&&cap.hobs&&now()-lastAckAt>3000&&now()>=nextRebindAt){doRebind();}
}catch(e){}},1000);
window.fetch=function(input,init){
  var url='';var method='GET';var headers={};var body=null;
  try{
    if(typeof input==='string'){url=input;}else if(input&&input.url){url=input.url;}
    method=((init&&init.method)||(input&&input.method)||'GET').toUpperCase();
    headers=hdrObj((init&&init.headers)||(input&&input.headers));
    if(init&&typeof init.body==='string'){body=init.body;}
  }catch(e){}
  function store(kind,b){try{cap[kind]={url:url,method:method,headers:headers,body:(typeof b==='string'?b:null)};}catch(e){}}
  try{
    if(method==='PUT'&&url.indexOf('/connect-state/v1/devices/hobs_')>=0){if(body!=null)store('hobs',body);else if(input&&input.clone){input.clone().text().then(function(t){store('hobs',t);}).catch(function(){});}}
    else if(method==='POST'&&url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0){
      var bd=body;
      var saveDev=function(t){store('devices',t);try{var j=JSON.parse(t);if(j&&j.device&&j.device.device_id){ownDev=j.device.device_id;log('v12 自端末ID#'+h8(ownDev));}}catch(e){}};
      if(bd!=null)saveDev(bd);else if(input&&input.clone){input.clone().text().then(saveDev).catch(function(){});}
    }
    else if(method==='PUT'&&url.indexOf('/track-playback/v1/devices/')>=0&&url.indexOf('/state')>=0){if(body!=null)store('state',body);else if(input&&input.clone){input.clone().text().then(function(t){store('state',t);}).catch(function(){});}}
  }catch(e){}
  var p=OF.apply(this,arguments);
  try{
    var isCmd=(url.indexOf('/player/command/')>=0);var isTr=(url.indexOf('/connect/transfer/')>=0);var isCl=(method==='GET'&&url.indexOf('/connect-state/v1/cluster')>=0);
    if(isCmd||isTr||isCl){
      p.then(function(r){try{
        if((isCmd||isTr)&&r&&r.ok){lastAckAt=now();ackKind=isCmd?'command':'transfer';log('v12 '+ackKind+'応答を記録 再バインド監視開始');}
        if(isCl&&r){r.clone().json().then(function(j){clusterSummary('cluster取得',j);}).catch(function(){});}
      }catch(e){}}).catch(function(){});
    }
  }catch(e){}
  return p;
};
var OW=window.WebSocket;
if(OW){
  var NW=function(u,pr){"""
        private const val EME_PART3 = """    var ws=pr?new OW(u,pr):new OW(u);
    try{ws.addEventListener('message',function(ev){try{
      var d=ev.data;if(typeof d!=='string')return;
      var j=JSON.parse(d);var uri=(j&&j.uri)||'';
      if(uri.indexOf('track-playback/v1/command')>=0){replaceAt=now();log('v12 replace_state到達 uri種別=track-playback-command type='+(j.type||'?'));}
      else if(uri.indexOf('connect-state/v1/cluster')>=0){log('v12 cluster push到達');}
    }catch(e){}});}catch(e){}
    return ws;
  };
  NW.prototype=OW.prototype;
  NW.CONNECTING=OW.CONNECTING;NW.OPEN=OW.OPEN;NW.CLOSING=OW.CLOSING;NW.CLOSED=OW.CLOSED;
  window.WebSocket=NW;
}
}catch(e){}
})();(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=(window.performance&&performance.now)?performance.now():0;
function now(){return (window.performance&&performance.now)?performance.now():0;}
function ts(){return 't=+'+Math.round(now()-T0)+'ms ';}
function log(s){try{if(L.length<460)L.push(ts()+s);}catch(e){}}
function h8(s){try{s=String(s||'');var h=5381;for(var i=0;i<s.length;i++){h=((h<<5)+h+s.charCodeAt(i))>>>0;}return ('00000000'+h.toString(16)).slice(-8);}catch(e){return '?';}}
function prims(o,depth){var out=[];try{for(var k in o){var v=o[k];if(v===null)out.push(k+'=null');else if(typeof v==='string')out.push(k+'='+((/token|product_id|connection|secret|(^|_)id$/i.test(k))?('有len'+v.length):(v.length>40?('len'+v.length):v)));else if(typeof v==='number'||typeof v==='boolean')out.push(k+'='+v);else if(Array.isArray(v))out.push(k+'=配列'+v.length+'件');else if(depth>0)out.push(k+'={'+prims(v,depth-1).join(',')+'}');else out.push(k+'={...}');}}catch(e){}return out;}
log('v13記録開始');
function bg22(){try{return !!(window.__narraBridgeActiveV22&&window.__narraBridgeActiveV22());}catch(e){return false;}}
var cap={command:null,transfer:null};
var kicked=false;var replaceSeen=false;
var OF=window.fetch;
function freshId(){var s='';try{var a=new Uint8Array(16);(window.crypto&&crypto.getRandomValues)?crypto.getRandomValues(a):a.forEach(function(_,i){a[i]=Math.floor(Math.random()*256);});a.forEach(function(b){s+=('0'+b.toString(16)).slice(-2);});}catch(e){s='0123456789abcdef0123456789abcdef';}return s;}
function replayWithNewId(c,kind){
  var b=c.body;
  try{var j=JSON.parse(b);var nid=freshId();
    if(kind==='command'&&j.command&&j.command.logging_params){j.command.logging_params.command_id=nid;}
    if(kind==='transfer'){j.command_id=nid;}
    b=JSON.stringify(j);
  }catch(e){}
  return OF(c.url,{method:c.method,headers:c.headers,body:b,credentials:'include'}).then(function(r){log('再命令 '+kind+'再送 status='+r.status);}).catch(function(){log('再命令 '+kind+'再送 失敗');});
}
function clusterGet(tag){
  var hd=(cap.command&&cap.command.headers)||{};
  return OF('https://gae2-spclient.spotify.com/connect-state/v1/cluster',{method:'GET',headers:hd,credentials:'include'}).then(function(r){
    return r.clone().json().then(function(j){try{
      var ps=j.player_state||{};var act=j.active_device_id||'';
      log(tag+' active='+(act?('#'+h8(act)):'空')+' paused='+ps.is_paused+' session='+(ps.playback_session_id?('有len'+String(ps.playback_session_id).length):'無')+' smid='+(ps.state_machine_id?('有len'+String(ps.state_machine_id).length):'無'));
    }catch(e){log(tag+' 解析失敗');}}).catch(function(){log(tag+' 解析失敗 status='+r.status);});
  }).catch(function(){log(tag+' 取得失敗');});
}
function doKick(){
  if(kicked||replaceSeen)return;kicked=true;
  if(bg22()){log('再命令開始 (再バインド後もreplace_stateなし) v22橋有効のため実行省略');return;}
  log('再命令開始 (再バインド後もreplace_stateなし)');
  var chain=Promise.resolve();
  if(cap.transfer){chain=chain.then(function(){return replayWithNewId(cap.transfer,'transfer');}).then(function(){return clusterGet('再命令後cluster(transfer後)');});}
  if(cap.command){chain=chain.then(function(){return replayWithNewId(cap.command,'command');}).then(function(){return clusterGet('再命令後cluster(command後)');});}
  chain.then(function(){log('再命令完了');});
}
var kickTimer=null;
function armKick(){
  if(kickTimer||kicked)return;
  kickTimer=setTimeout(function(){kickTimer=null;if(!replaceSeen&&(cap.command||cap.transfer)){doKick();}},9000);
}
window.fetch=function(input,init){
  var url='';var method='GET';var headers={};var body=null;
  try{
    if(typeof input==='string'){url=input;}else if(input&&input.url){url=input.url;}
    method=((init&&init.method)||(input&&input.method)||'GET').toUpperCase();
    var hh=(init&&init.headers)||(input&&input.headers);
    if(hh){if(typeof hh.forEach==='function'){hh.forEach(function(v,k){headers[k]=v;});}else{for(var k in hh){headers[k]=hh[k];}}}
    if(init&&typeof init.body==='string'){body=init.body;}
  }catch(e){}
  function hdrInfo(tag){try{
    var cid='';for(var k in headers){if(k.toLowerCase()==='spotify-connection-id')cid=headers[k];}
    log(tag+'ヘッダ connectionId='+(cid?('有#'+h8(cid)):'無'));
  }catch(e){}}
  try{
    if(method==='POST'&&url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0&&body){
      try{var j=JSON.parse(body);var d=j.device||{};
        log('登録値 platform_identifier='+(d.platform_identifier||'無')+' client_version='+(j.client_version||'無')+' volume='+(j.volume===undefined?'無':j.volume)+' metadata={'+prims(d.metadata||{},0).join(',')+'}');
      }catch(e){}
    }
    if(method==='PUT'&&url.indexOf('/connect-state/v1/devices/hobs_')>=0&&body){
      try{var j2=JSON.parse(body);var di=(j2.device&&j2.device.device_info)||{};
        log('hobs値 device_info={'+prims(di,1).join(',')+'}');
      }catch(e){}
    }
    if(method==='PUT'&&url.indexOf('/track-playback/v1/devices/')>=0&&url.indexOf('/state')>=0){hdrInfo('状態送信');}
    if(method==='POST'&&url.indexOf('/player/command/')>=0){hdrInfo('命令');if(body)cap.command={url:url,method:method,headers:headers,body:body};}
    if(method==='POST'&&url.indexOf('/connect/transfer/')>=0){hdrInfo('転送');if(body)cap.transfer={url:url,method:method,headers:headers,body:body};}
  }catch(e){}
  var p=OF.apply(this,arguments);
  try{
    var isState=(method==='PUT'&&url.indexOf('/track-playback/v1/devices/')>=0&&url.indexOf('/state')>=0);
    var isMeta=(method==='GET'&&url.indexOf('/metadata/4/track/')>=0);
    var isCmd=(url.indexOf('/player/command/')>=0);var isTr=(url.indexOf('/connect/transfer/')>=0);
    if(isState||isMeta||isCmd||isTr){
      p.then(function(r){try{
        if((isCmd||isTr)&&r&&r.ok){armKick();}
        if(isState&&r){r.clone().json().then(function(j){try{
          var cid=j.connection_id;var sm=j.state_machine||{};

          log('状態応答値 connection_id='+(cid?('有#'+h8(cid)):'空')+' updated_state_ref='+(j.updated_state_ref?('有len'+String(j.updated_state_ref).length):'無')+' sm_tracks='+((sm.tracks||[]).length));
        }catch(e){}}).catch(function(){});}
        if(isMeta&&r){r.clone().json().then(function(j){try{
          var alts=(j.alternative||[]).length;var files=(j.file||[]).map(function(f){return f.format;}).join(',');
          log('曲情報 playable='+(j.playable===undefined?'項目なし':j.playable)+' restrictions='+(j.restrictions?Object.keys(j.restrictions).join(','):'無')+' alternative='+alts+' formats='+files);
        }catch(e){log('曲情報 解析失敗');}}).catch(function(){});}
      }catch(e){}}).catch(function(){});
    }
  }catch(e){}
  return p;
};
var OW=window.WebSocket;
if(OW){
  var NW=function(u,pr){
    try{var us=String(u||'');var m=us.match(/^wss?:\/\/[^\/]+\/[^?]*/);log('v13 dealer接続先 '+(m?m[0]:'不明'));}catch(e){}
    var ws=pr?new OW(u,pr):new OW(u);
    try{ws.addEventListener('message',function(ev){try{
      var d=ev.data;if(typeof d!=='string')return;
      var j=JSON.parse(d);var uri=(j&&j.uri)||'';
      if(uri.indexOf('track-playback/v1/command')>=0){replaceSeen=true;log('v13 replace_state到達');}
      if(uri.indexOf('connect-state/v1/cluster')>=0){
        var pl=(j.payloads&&j.payloads[0])||{};
        var ps=(pl.cluster&&pl.cluster.player_state)||{};
        log('v13 cluster push update_reason='+(pl.update_reason||'?')+' session='+(ps.playback_session_id?('有len'+String(ps.playback_session_id).length):'無')+' smid='+(ps.state_machine_id?('有len'+String(ps.state_machine_id).length):'無'));
      }
    }catch(e){}});}catch(e){}
    return ws;
  };
  NW.prototype=OW.prototype;
  NW.CONNECTING=OW.CONNECTING;NW.OPEN=OW.OPEN;NW.CLOSING=OW.CLOSING;NW.CLOSED=OW.CLOSED;
  window.WebSocket=NW;
}
}catch(e){}
})();
(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=(window.performance&&performance.now)?performance.now():0;
function now(){return (window.performance&&performance.now)?performance.now():0;}
function ts(){return 't=+'+Math.round(now()-T0)+'ms ';}
function log(s){try{if(L.length<500)L.push(ts()+s);}catch(e){}}
function h8(v){try{v=String(v||'');var h=0x811c9dc5;for(var i=0;i<v.length;i++){h^=v.charCodeAt(i);h=(h*0x01000193)>>>0;}var s=h.toString(16);while(s.length<8)s='0'+s;return s;}catch(e){return '????????';}}
log('v14記録開始');
function bg22(){try{return !!(window.__narraBridgeActiveV22&&window.__narraBridgeActiveV22());}catch(e){return false;}}
var cap={hobs:null,devices:null,state:null,command:null,transfer:null};
var capAt={hobs:0,devices:0,state:0,command:0,transfer:0};
var ownDev='';var dealerWs=null;var dealerPusherHash='';
var replaceAt=0;var ackAt=-1;var closedOnce=false;var closeAt=0;var reconnectedAt=0;var resent=false;var busy=false;
function hdrObj(h){var o={};try{if(!h)return o;if(typeof h.forEach==='function'){h.forEach(function(v,k){o[k]=v;});}else{for(var k in h){o[k]=h[k];}}}catch(e){}return o;}
function originOf(u){try{var x=new URL(u,location.href);return x.origin;}catch(e){return 'https://gae2-spclient.spotify.com';}}
function findConn(o,depth){try{if(!o||typeof o!=='object'||depth>4)return '';var ks=Object.keys(o);for(var i=0;i<ks.length;i++){var k=ks[i];if(k==='connection_id'&&typeof o[k]==='string'&&o[k])return o[k];}for(var j=0;j<ks.length;j++){var v=o[ks[j]];if(v&&typeof v==='object'){var r=findConn(v,depth+1);if(r)return r;}}}catch(e){}return '';}
function capStatus(){return 'hobs='+(cap.hobs?'有':'無')+' devices='+(cap.devices?'有':'無')+' state='+(cap.state?'有':'無')+' command='+(cap.command?'有':'無')+' transfer='+(cap.transfer?'有':'無');}
function freshId(){var s='';try{var a=new Uint8Array(16);(window.crypto&&crypto.getRandomValues)?crypto.getRandomValues(a):a.forEach(function(_,i){a[i]=Math.floor(Math.random()*256);});a.forEach(function(b){s+=('0'+b.toString(16)).slice(-2);});}catch(e){s='0123456789abcdef0123456789abcdef';}return s;}
function clusterCheck(tag){try{
  var base=cap.hobs?originOf(cap.hobs.url):'https://gae2-spclient.spotify.com';
  var hd=cap.hobs?cap.hobs.headers:((cap.command&&cap.command.headers)||{});
  return OF(base+'/connect-state/v1/cluster',{method:'GET',headers:hd,credentials:'include'}).then(function(r){
    return r.clone().json().then(function(j){
      var cl=(j&&j.cluster)?j.cluster:j;
      var topKeys='';try{topKeys=Object.keys(j||{}).slice(0,8).join(',');}catch(e){}
      var ps=(cl&&cl.player_state)||{};var devs=(cl&&cl.devices)||{};var n=0;for(var k in devs)n++;
      var act=(cl&&cl.active_device_id)||'';
      var own=ownDev||window.__narraDeviceId||'';
      var isActive=own?(act===own?'true':'false'):'不明';
      var sm=ps.state_machine||null;
      log(tag+' status='+r.status+' topKeys=['+topKeys+'] devices='+n+' active=#'+h8(act)+' 自端末active='+isActive+' paused='+ps.is_paused+' session='+(ps.playback_session_id?'有':'無')+' state_machine='+(sm?('有 tracks='+((sm.tracks||[]).length)+' states='+((sm.states||[]).length)):'無'));
    }).catch(function(){log(tag+' 解析失敗 status='+r.status);});
  }).catch(function(){log(tag+' 取得失敗');});
}catch(e){return Promise.resolve();}}
function replayNewId(c,kind){try{
  var b=c.body;
  try{var j=JSON.parse(b);var nid=freshId();
    if(kind==='command'&&j.command&&j.command.logging_params){j.command.logging_params.command_id=nid;}
    if(kind==='transfer'){j.command_id=nid;}
    b=JSON.stringify(j);
  }catch(e){}
  return OF(c.url,{method:c.method,headers:c.headers,body:b,credentials:'include'}).then(function(r){log('v14 再接続後'+kind+'再送(新ID) status='+r.status);}).catch(function(){log('v14 再接続後'+kind+'再送 失敗');});
}catch(e){return Promise.resolve();}}
function resendAfterReconnect(){
  if(bg22())return;
  if(resent||busy||replaceAt)return;resent=true;busy=true;
  log('v14 再接続後の再送を開始します 捕捉:'+capStatus());
  var chain=Promise.resolve();
  if(cap.transfer){chain=chain.then(function(){return replayNewId(cap.transfer,'transfer');});}
  if(cap.command){chain=chain.then(function(){return replayNewId(cap.command,'command');});}
  chain.then(function(){return clusterCheck('v14 再接続後cluster');}).then(function(){busy=false;}).catch(function(){busy=false;});
}
setInterval(function(){try{
  if(replaceAt)return;
  if(bg22())return;
  if(ackAt>=0&&!closedOnce&&now()-ackAt>20000){
    closedOnce=true;closeAt=now();
    if(dealerWs&&dealerWs.readyState===1){log('v14 最終段 dealer再接続を促すためWSを閉じます pusher#'+dealerPusherHash+' (応答後'+Math.round((now()-ackAt)/1000)+'秒 replace_stateなし)');try{dealerWs.close(4000,'narra-rebind');}catch(e){log('v14 WSclose失敗');}}
    else{log('v14 最終段 dealer WSが開いていないためclose省略 readyState='+(dealerWs?dealerWs.readyState:'なし'));}
    return;
  }
  if(closedOnce&&!reconnectedAt&&closeAt&&now()-closeAt>10000&&!resent){resent=true;log('v14 再接続が見えません。ページを再読み込みすると再登録されます');return;}
  if(reconnectedAt&&!resent){
    var rereg=(reconnectedAt>0&&capAt.hobs>=reconnectedAt&&capAt.devices>=reconnectedAt);
    if(rereg||now()-reconnectedAt>5000){resendAfterReconnect();}
  }
}catch(e){}},1000);
var OF=window.fetch;
if(OF){window.fetch=function(input,init){
  var url='';var method='GET';var headers={};var body=null;
  try{
    if(typeof input==='string'){url=input;}else if(input&&input.url){url=input.url;}
    method=((init&&init.method)||(input&&input.method)||'GET').toUpperCase();
    headers=hdrObj((init&&init.headers)||(input&&input.headers));
    if(init&&typeof init.body==='string'){body=init.body;}
  }catch(e){}
  function store(kind,b){try{cap[kind]={url:url,method:method,headers:headers,body:(typeof b==='string'?b:null)};capAt[kind]=now();}catch(e){}}
  function withBody(fn){if(body!=null){fn(body);}else if(input&&input.clone){input.clone().text().then(fn).catch(function(){});}}
  try{
    if(method==='PUT'&&url.indexOf('/connect-state/v1/devices/hobs_')>=0){withBody(function(t){store('hobs',t);try{
      var j=JSON.parse(t);var di=(j&&j.device&&j.device.device_info)||{};
      var diKeys='';try{diKeys=Object.keys(di).slice(0,12).join(',');}catch(e){}
      var bc=findConn(j,0);var did=di.device_id||'';
      log('v14 hobs本文 device_infoキー=['+diKeys+'] body接続='+(bc?('#'+h8(bc)):'無')+' device_id='+(did?('#'+h8(did)+' 自端末一致='+((ownDev&&did===ownDev)?'一致':'不一致')):'無'));
      if(reconnectedAt>0&&capAt.hobs>=reconnectedAt)log('v14 再接続後の再登録を検知 (hobs)');
    }catch(e){}});}
    else if(method==='POST'&&url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0){withBody(function(t){store('devices',t);try{var j=JSON.parse(t);if(j&&j.device&&j.device.device_id){ownDev=j.device.device_id;log('v14 自端末ID#'+h8(ownDev));}}catch(e){}});}
    else if(method==='PUT'&&url.indexOf('/track-playback/v1/devices/')>=0&&url.indexOf('/state')>=0){withBody(function(t){store('state',t);});}
    else if(method==='POST'&&url.indexOf('/connect/transfer/')>=0){withBody(function(t){store('transfer',t);});}
    else if(method==='POST'&&url.indexOf('/player/command/')>=0){withBody(function(t){store('command',t);});}
  }catch(e){}
  var p=OF.apply(this,arguments);
  try{
    var isCmd=(url.indexOf('/player/command/')>=0);var isTr=(url.indexOf('/connect/transfer/')>=0);
    var isCl=(method==='GET'&&url.indexOf('/connect-state/v1/cluster')>=0);
    if(isCmd||isTr||isCl){
      p.then(function(r){try{
        if((isCmd||isTr)&&r&&r.ok&&!replaceAt&&ackAt<0){ackAt=now();log('v14 '+(isCmd?'command':'transfer')+'応答 最終段監視開始 捕捉:'+capStatus());}
        if(isCl&&r){r.clone().json().then(function(j){
          var cl=(j&&j.cluster)?j.cluster:j;var ps=(cl&&cl.player_state)||{};var act=(cl&&cl.active_device_id)||'';
          var own=ownDev||window.__narraDeviceId||'';
          var topKeys='';try{topKeys=Object.keys(j||{}).slice(0,8).join(',');}catch(e){}
          log('v14 cluster取得 topKeys=['+topKeys+'] 自端末active='+(own?(act===own?'true':'false'):'不明')+' paused='+ps.is_paused+' session='+(ps.playback_session_id?'有':'無'));
        }).catch(function(){});}
      }catch(e){}}).catch(function(){});
    }
  }catch(e){}
  return p;
};}
var OW=window.WebSocket;
if(OW){
  var sockN=0;
  var NW=function(u,pr){
    var ws=pr?new OW(u,pr):new OW(u);
    var idx=++sockN;var sends=0;
    try{
      var host='?';var qkeys='';
      try{var x=new URL(u,location.href);host=x.host;var qs=[];x.searchParams.forEach(function(v,k){qs.push(k);});qkeys=qs.join(',');}catch(e){}
      log('v14 WS#'+idx+'接続開始 host='+host+' queryキー=['+qkeys+']');
      var osend=ws.send.bind(ws);
      ws.send=function(d){try{if(sends<20){sends++;var kind=typeof d;if(typeof d==='string'){try{var j=JSON.parse(d);kind='type='+(j.type||'?')+' uri種別='+String(j.uri||'').split('/').slice(0,3).join('/');}catch(e){kind='text len='+d.length;}}log('v14 WS#'+idx+'送信#'+sends+' '+kind);}}catch(e){}return osend(d);};
      ws.addEventListener('open',function(){log('v14 WS#'+idx+' open');});
      ws.addEventListener('message',function(ev){try{
        var d=ev.data;if(typeof d!=='string')return;
        var j=JSON.parse(d);var uri=(j&&j.uri)||'';
        if(uri.indexOf('pusher/v1/connections')>=0){
          dealerWs=ws;dealerPusherHash=h8((j.headers&&j.headers['Spotify-Connection-Id'])||'');
          log('v14 WS#'+idx+' pusher接続ID#'+dealerPusherHash+(closedOnce?' (再接続後)':''));
          if(closedOnce&&!reconnectedAt)reconnectedAt=now();
          return;
        }
        if(uri.indexOf('track-playback/v1/command')>=0){replaceAt=now();log('v14 replace_state到達 type='+(j.type||'?'));return;}
        if(uri.indexOf('connect-state/v1/cluster')>=0){log('v14 cluster push到達');return;}
        if(uri){log('v14 WS#'+idx+'受信 uri種別='+uri.split('/').slice(0,4).join('/'));}
      }catch(e){}});
      ws.addEventListener('close',function(ev){log('v14 WS#'+idx+'切断 code='+(ev&&ev.code));});
    }catch(e){}
    return ws;
  };
  NW.prototype=OW.prototype;
  NW.CONNECTING=OW.CONNECTING;NW.OPEN=OW.OPEN;NW.CLOSING=OW.CLOSING;NW.CLOSED=OW.CLOSED;
  window.WebSocket=NW;
}
try{
  if(document.requestStorageAccess){var orsa=document.requestStorageAccess.bind(document);document.requestStorageAccess=function(){log('v14 requestStorageAccess呼び出し');var r=orsa.apply(document,arguments);if(r&&r.then){r.then(function(){log('v14 requestStorageAccess 許可');}).catch(function(e){log('v14 requestStorageAccess 拒否');});}return r;};}
  if(document.hasStorageAccess){var ohsa=document.hasStorageAccess.bind(document);document.hasStorageAccess=function(){var r=ohsa.apply(document,arguments);if(r&&r.then){r.then(function(v){log('v14 hasStorageAccess='+v);}).catch(function(){});}return r;};}
  if(navigator.storage&&navigator.storage.persisted){navigator.storage.persisted().then(function(v){log('v14 storage.persisted='+v);}).catch(function(){});}
}catch(e){}
try{
  var OWorker=window.Worker;
  if(OWorker){var wn=0;var W14=function(url,opts){var w=new OWorker(url,opts);try{wn++;var us=String(url||'');var kind=us.indexOf('blob:')===0?'blob':us.split('?')[0].slice(-60);log('v14 Worker作成#'+wn+' '+kind+' type='+((opts&&opts.type)||'classic'));}catch(e){}return w;};W14.prototype=OWorker.prototype;window.Worker=W14;}
}catch(e){}
}catch(e){}
})();

(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=(window.performance&&performance.now)?performance.now():0;
function now(){return (window.performance&&performance.now)?performance.now():0;}
function ts(){return 't=+'+Math.round(now()-T0)+'ms ';}
function log(s){try{if(L.length<560)L.push(ts()+s);}catch(e){}}
function h8(v){try{v=String(v||'');var h=0x811c9dc5;for(var i=0;i<v.length;i++){h^=v.charCodeAt(i);h=(h*0x01000193)>>>0;}var s=h.toString(16);while(s.length<8)s='0'+s;return s;}catch(e){return '????????';}}
var FLAGKEY='narraStage3Smartphone';
var stage3=false;try{stage3=sessionStorage.getItem(FLAGKEY)==='1';}catch(e){}
log('v15記録開始 スマホ登録実験='+(stage3?'有効':'無効'));
function bg22(){try{return !!(window.__narraBridgeActiveV22&&window.__narraBridgeActiveV22());}catch(e){return false;}}
var ownDev='';var replaceSeen=false;var ackAt=-1;var wsClosedAt=-1;var pusherCount=0;var lastPusherAt=0;var rewrote=false;var clusterDone=false;var flagCleared=false;
function hdrObj(h){var o={};try{if(!h)return o;if(typeof h.forEach==='function'){h.forEach(function(v,k){o[k]=v;});}else{for(var k in h){o[k]=h[k];}}}catch(e){}return o;}
function originOf(u){try{var x=new URL(u,location.href);return x.origin;}catch(e){return 'https://gae2-spclient.spotify.com';}}
function clusterCheck(tag){try{
  return OF(originOf(lastDevUrl)+'/connect-state/v1/cluster',{method:'GET',headers:lastDevHeaders,credentials:'include'}).then(function(r){
    return r.clone().json().then(function(j){
      var cl=(j&&j.cluster)?j.cluster:j;var ps=(cl&&cl.player_state)||{};var act=(cl&&cl.active_device_id)||'';
      log(tag+' status='+r.status+' 自端末active='+(ownDev?(act===ownDev?'true':'false'):'不明')+' paused='+ps.is_paused+' session='+(ps.playback_session_id?'有':'無')+' state_machine='+(ps.state_machine?('有 tracks='+((ps.state_machine.tracks||[]).length)):'無'));
    }).catch(function(){log(tag+' 解析失敗 status='+r.status);});
  }).catch(function(){log(tag+' 取得失敗');});
}catch(e){return Promise.resolve();}}
var lastDevUrl='';var lastDevHeaders={};
function rewriteRegistration(bodyText){
  try{
    var j=JSON.parse(bodyText);var d=j&&j.device;if(!d)return null;
    var before={type:d.device_type,platform:d.platform_identifier,model:d.model,name:d.name,metaKeys:d.metadata?Object.keys(d.metadata).join(','):'無'};
    d.device_type='smartphone';
    var pi=String(d.platform_identifier||'');
    pi=pi.replace(/windows 10/i,'android 16').replace(/;desktop$/,';mobile');
    if(pi.indexOf(';mobile')<0)pi=pi+';mobile';
    d.platform_identifier=pi;
    d.model='mobile_web_player';d.name='Mobile Web Player';
    if(d.capabilities){
      if(d.capabilities.manifest_formats){d.capabilities.manifest_formats=d.capabilities.manifest_formats.filter(function(f){return f!=='manifest_ids_video';});}
      delete d.capabilities.video_playback;
    }
    log('v15 スマホ登録へ書き換え type '+before.type+'→smartphone platform='+pi+' metadataキー=['+before.metaKeys+'] manifestからmanifest_ids_videoを除去 video_playback削除');
    return JSON.stringify(j);
  }catch(e){log('v15 登録書き換え失敗');return null;}
}
var OF=window.fetch;
if(OF){window.fetch=function(input,init){
  var url='';var method='GET';var headers={};var body=null;
  try{
    if(typeof input==='string'){url=input;}else if(input&&input.url){url=input.url;}
    method=((init&&init.method)||(input&&input.method)||'GET').toUpperCase();
    headers=hdrObj((init&&init.headers)||(input&&input.headers));
    if(init&&typeof init.body==='string'){body=init.body;}
  }catch(e){}
  var isDev=(method==='POST'&&url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0);
  var isCmd=(method==='POST'&&url.indexOf('/player/command/')>=0);
  var isTr=(method==='POST'&&url.indexOf('/connect/transfer/')>=0);
  function withBody(fn){if(body!=null){fn(body);}else if(input&&input.clone){input.clone().text().then(fn).catch(function(){});}}
  if(isDev){lastDevUrl=url;lastDevHeaders=headers;withBody(function(t){try{var j=JSON.parse(t);if(j&&j.device&&j.device.device_id){ownDev=j.device.device_id;log('v15 自端末ID#'+h8(ownDev)+' metadataキー=['+Object.keys(j.device.metadata||{}).join(',')+']');}}catch(e){}});}
  var args=arguments;
  if(stage3&&!bg22()&&isCmd&&body!=null){
    try{var cj=JSON.parse(body);if(cj&&cj.command&&cj.command.options&&cj.command.options.license&&cj.command.options.license!=='mft'){log('v15 命令のlicenseを書き換え '+cj.command.options.license+'→mft');cj.command.options.license='mft';var ni={};for(var k in (init||{}))ni[k]=init[k];ni.body=JSON.stringify(cj);args=[input,ni];}}catch(e){}
  }
  var p=OF.apply(this,args);
  try{
    if(isDev&&stage3&&!bg22()&&!rewrote){
      rewrote=true;
      withBody(function(t){
        var nb=rewriteRegistration(t);if(!nb)return;
        p.then(function(){return OF(url,{method:'POST',headers:headers,body:nb,credentials:'include'}).then(function(r){log('v15 スマホ登録実験 登録status='+r.status);}).catch(function(){log('v15 スマホ登録実験 登録失敗');});}).catch(function(){});
      });
    }
    if((isCmd||isTr)&&p&&p.then){p.then(function(r){try{if(r&&r.ok&&ackAt<0){ackAt=now();log('v15 '+(isCmd?'command':'transfer')+'応答を記録');}}catch(e){}}).catch(function(){});}
  }catch(e){}
  return p;
};}
var OW=window.WebSocket;
if(OW){
  var NW=function(u,pr){
    var ws=pr?new OW(u,pr):new OW(u);
    try{
      ws.addEventListener('message',function(ev){try{
        var d=ev.data;if(typeof d!=='string')return;
        var j=JSON.parse(d);var uri=(j&&j.uri)||'';
        if(uri.indexOf('pusher/v1/connections')>=0){pusherCount++;lastPusherAt=now();log('v15 pusher接続#'+pusherCount);}
        if(uri.indexOf('track-playback/v1/command')>=0){replaceSeen=true;log('v15 再生命令到達'+(stage3?' (スマホ登録実験中)':''));}
      }catch(e){}});
      ws.addEventListener('close',function(ev){if(wsClosedAt<0)wsClosedAt=now();log('v15 WS切断を検知 code='+(ev&&ev.code));});
    }catch(e){}
    return ws;
  };
  NW.prototype=OW.prototype;
  NW.CONNECTING=OW.CONNECTING;NW.OPEN=OW.OPEN;NW.CLOSING=OW.CLOSING;NW.CLOSED=OW.CLOSED;
  window.WebSocket=NW;
}
setInterval(function(){try{
  if(replaceSeen){if(stage3&&!flagCleared){flagCleared=true;try{sessionStorage.removeItem(FLAGKEY);}catch(e){}log('v15 スマホ登録実験で再生命令が届きました');}return;}
  if(bg22())return;
  if(!stage3){
    if(wsClosedAt>=0&&pusherCount<2&&now()-wsClosedAt>25000){
      try{sessionStorage.setItem(FLAGKEY,'1');}catch(e){}
      log('v15 再接続が見えないため、スマホ登録実験へ切り替えてページを再読み込みします。再読み込み後に再生を押してください');
      setTimeout(function(){try{location.reload();}catch(e){}},800);
      wsClosedAt=-1;
    }else if(pusherCount>=2&&lastPusherAt&&now()-lastPusherAt>35000){
      try{sessionStorage.setItem(FLAGKEY,'1');}catch(e){}
      log('v15 再接続・再送後も再生命令が来ないため、スマホ登録実験へ切り替えてページを再読み込みします。再読み込み後に再生を押してください');
      setTimeout(function(){try{location.reload();}catch(e){}},800);
      pusherCount=0;
    }
  }else{
    if(ackAt>=0&&!clusterDone&&now()-ackAt>12000){clusterDone=true;clusterCheck('v15 スマホ登録後cluster');}
    if(ackAt>=0&&!flagCleared&&now()-ackAt>60000){flagCleared=true;try{sessionStorage.removeItem(FLAGKEY);}catch(e){}log('v15 スマホ登録実験でも再生命令が届きませんでした');}
  }
}catch(e){}},1000);
}catch(e){}
})();


(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=(window.performance&&performance.now)?performance.now():0;
function now(){return (window.performance&&performance.now)?performance.now():0;}
function ts(){return 't=+'+Math.round(now()-T0)+'ms ';}
function log(s){try{if(L.length<600)L.push(ts()+s);}catch(e){}}
function h8(v){try{v=String(v||'');var h=0x811c9dc5;for(var i=0;i<v.length;i++){h^=v.charCodeAt(i);h=(h*0x01000193)>>>0;}var s=h.toString(16);while(s.length<8)s='0'+s;return s;}catch(e){return '????????';}}
var FLAGKEY='narraStage3Smartphone';
var stage3=false;try{stage3=sessionStorage.getItem(FLAGKEY)==='1';}catch(e){}
log('v16記録開始 スマホ登録実験='+(stage3?'有効（送信時に書き換え）':'無効'));
function bg22(){try{return !!(window.__narraBridgeActiveV22&&window.__narraBridgeActiveV22());}catch(e){return false;}}
var ownDev='';var replaceSeen=false;var ackAt=-1;var wsClosedAt=-1;var pusherCount=0;var lastPusherAt=0;var clusterDone=false;var flagCleared=false;
function hdrObj(h){var o={};try{if(!h)return o;if(typeof h.forEach==='function'){h.forEach(function(v,k){o[k]=v;});}else{for(var k in h){o[k]=h[k];}}}catch(e){}return o;}
function originOf(u){try{var x=new URL(u,location.href);return x.origin;}catch(e){return 'https://gae2-spclient.spotify.com';}}
var lastDevUrl='';var lastDevHeaders={};
function clusterCheck(tag){try{
  return OF(originOf(lastDevUrl)+'/connect-state/v1/cluster',{method:'GET',headers:lastDevHeaders,credentials:'include'}).then(function(r){
    return r.clone().json().then(function(j){
      var cl=(j&&j.cluster)?j.cluster:j;var ps=(cl&&cl.player_state)||{};var act=(cl&&cl.active_device_id)||'';
      var devs=(cl&&cl.devices)||{};var ownType='?';try{var od=devs[ownDev];if(od)ownType=od.device_type||'?';}catch(e){}
      log(tag+' status='+r.status+' 自端末active='+(ownDev?(act===ownDev?'true':'false'):'不明')+' 自端末type='+ownType+' paused='+ps.is_paused+' session='+(ps.playback_session_id?'有':'無')+' state_machine='+(ps.state_machine?('有 tracks='+((ps.state_machine.tracks||[]).length)):'無'));
    }).catch(function(){log(tag+' 解析失敗 status='+r.status);});
  }).catch(function(){log(tag+' 取得失敗');});
}catch(e){return Promise.resolve();}}
function safeSnippet(txt){
  try{
    var s=String(txt||'').slice(0,300);
    s=s.replace(/[A-Za-z0-9_\-]{24,}/g,'*');
    return s;
  }catch(e){return '';}
}
function rewriteRegistration(bodyText){
  try{
    var j=JSON.parse(bodyText);var d=j&&j.device;if(!d)return null;
    var metaKeys=d.metadata?Object.keys(d.metadata).join(','):'無';
    var metaVals='';try{metaVals=Object.keys(d.metadata||{}).map(function(k){var mv=String(d.metadata[k]);return k+'='+((/token|product_id|connection|secret|(^|_)id$/i.test(k))?('有len'+mv.length):mv.slice(0,40));}).join(',');}catch(e){}
    d.device_type='smartphone';
    var pi=String(d.platform_identifier||'');
    pi=pi.replace(/windows 10/i,'android 16').replace(/;desktop$/,';mobile');
    if(pi.indexOf(';mobile')<0)pi=pi+';mobile';
    d.platform_identifier=pi;
    d.model='mobile_web_player';d.name='Mobile Web Player';
    if(d.capabilities){
      if(d.capabilities.manifest_formats){d.capabilities.manifest_formats=d.capabilities.manifest_formats.filter(function(f){return f!=='manifest_ids_video';});}
      delete d.capabilities.video_playback;
    }
    log('v16 登録を送信時にスマホ型へ書き換え platform='+pi+' metadata=['+metaVals+']');
    return JSON.stringify(j);
  }catch(e){log('v16 登録書き換え失敗');return null;}
}
function rewriteClientToken(bodyText){
  try{
    var j=JSON.parse(bodyText);var changed=false;
    function fix(o){
      if(!o||typeof o!=='object')return;
      if(o.device_type){o.device_type='smartphone';changed=true;}
      if(o.os&&String(o.os).toLowerCase().indexOf('windows')>=0){o.os='android';changed=true;}
      if(o.os_version&&String(o.os_version).indexOf('NT')>=0){o.os_version='16';changed=true;}
      if(o.device_model!==undefined&&o.device_model!==null){o.device_model='';}
      for(var k in o){if(o[k]&&typeof o[k]==='object')fix(o[k]);}
    }
    fix(j);
    if(changed){log('v16 clienttokenのjs_sdkをスマホ型へ書き換え');return JSON.stringify(j);}
    log('v16 clienttoken書き換え対象なし keys=['+Object.keys(j||{}).join(',')+']');
    return null;
  }catch(e){return null;}
}
var OF=window.fetch;
if(OF){window.fetch=function(input,init){
  var url='';var method='GET';var headers={};var body=null;
  try{
    if(typeof input==='string'){url=input;}else if(input&&input.url){url=input.url;}
    method=((init&&init.method)||(input&&input.method)||'GET').toUpperCase();
    headers=hdrObj((init&&init.headers)||(input&&input.headers));
    if(init&&typeof init.body==='string'){body=init.body;}
  }catch(e){}
  var isDev=(method==='POST'&&url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0);
  var isCmd=(method==='POST'&&url.indexOf('/player/command/')>=0);
  var isTr=(method==='POST'&&url.indexOf('/connect/transfer/')>=0);
  var isCt=(method==='POST'&&url.indexOf('clienttoken')>=0);
  function withBody(fn){if(body!=null){fn(body);}else if(input&&input.clone){input.clone().text().then(fn).catch(function(){});}}
  if(isDev){lastDevUrl=url;lastDevHeaders=headers;withBody(function(t){try{var j=JSON.parse(t);if(j&&j.device&&j.device.device_id){ownDev=j.device.device_id;log('v16 自端末ID#'+h8(ownDev)+' metadataキー=['+Object.keys(j.device.metadata||{}).join(',')+']');}}catch(e){}});}
  var args=arguments;
  if(stage3&&!bg22()&&body!=null&&(isDev||isCt||isCmd)){
    try{
      var nb=null;
      if(isDev)nb=rewriteRegistration(body);
      else if(isCt)nb=rewriteClientToken(body);
      else if(isCmd){var cj=JSON.parse(body);if(cj&&cj.command&&cj.command.options&&cj.command.options.license&&cj.command.options.license!=='mft'){log('v16 命令のlicenseを書き換え '+cj.command.options.license+'→mft');cj.command.options.license='mft';nb=JSON.stringify(cj);}}
      if(nb){var ni={};for(var k in (init||{}))ni[k]=init[k];ni.body=nb;args=[input,ni];}
    }catch(e){}
  }
  var p=OF.apply(this,args);
  try{
    if(isDev&&p&&p.then){p.then(function(r){try{
      if(r&&!r.ok){r.clone().text().then(function(tx){log('v16 登録が拒否されました status='+r.status+' 応答='+safeSnippet(tx));}).catch(function(){log('v16 登録が拒否されました status='+r.status);});}
      else if(stage3){log('v16 スマホ登録実験 登録status='+(r?r.status:'?'));}
    }catch(e){}}).catch(function(){});}
    if((isCmd||isTr)&&p&&p.then){p.then(function(r){try{if(r&&r.ok&&ackAt<0){ackAt=now();log('v16 '+(isCmd?'command':'transfer')+'応答を記録');}}catch(e){}}).catch(function(){});}
  }catch(e){}
  return p;
};}
var OW=window.WebSocket;
if(OW){
  var NW=function(u,pr){
    var ws=pr?new OW(u,pr):new OW(u);
    try{
      ws.addEventListener('message',function(ev){try{
        var d=ev.data;if(typeof d!=='string')return;
        var j=JSON.parse(d);var uri=(j&&j.uri)||'';
        if(uri.indexOf('pusher/v1/connections')>=0){pusherCount++;lastPusherAt=now();log('v16 pusher接続#'+pusherCount);}
        if(uri.indexOf('track-playback/v1/command')>=0){replaceSeen=true;log('v16 再生命令到達'+(stage3?' (スマホ登録実験中)':''));}
      }catch(e){}});
      ws.addEventListener('close',function(ev){if(wsClosedAt<0)wsClosedAt=now();log('v16 WS切断を検知 code='+(ev&&ev.code));});
    }catch(e){}
    return ws;
  };
  NW.prototype=OW.prototype;
  NW.CONNECTING=OW.CONNECTING;NW.OPEN=OW.OPEN;NW.CLOSING=OW.CLOSING;NW.CLOSED=OW.CLOSED;
  window.WebSocket=NW;
}
setInterval(function(){try{
  if(replaceSeen){if(stage3&&!flagCleared){flagCleared=true;try{sessionStorage.removeItem(FLAGKEY);}catch(e){}log('v16 スマホ登録実験で再生命令が届きました');}return;}
  if(bg22())return;
  if(!stage3){
    if(wsClosedAt>=0&&pusherCount<2&&now()-wsClosedAt>25000){
      try{sessionStorage.setItem(FLAGKEY,'1');}catch(e){}
      log('v16 再接続が見えないため、スマホ登録実験へ切り替えてページを再読み込みします。再読み込み後に再生を押してください');
      setTimeout(function(){try{location.reload();}catch(e){}},800);
      wsClosedAt=-1;
    }else if(pusherCount>=2&&lastPusherAt&&now()-lastPusherAt>35000){
      try{sessionStorage.setItem(FLAGKEY,'1');}catch(e){}
      log('v16 再接続・再送後も再生命令が来ないため、スマホ登録実験へ切り替えてページを再読み込みします。再読み込み後に再生を押してください');
      setTimeout(function(){try{location.reload();}catch(e){}},800);
      pusherCount=0;
    }
  }else{
    if(ackAt>=0&&!clusterDone&&now()-ackAt>12000){clusterDone=true;clusterCheck('v16 スマホ登録後cluster');}
    if(ackAt>=0&&!flagCleared&&now()-ackAt>60000){flagCleared=true;try{sessionStorage.removeItem(FLAGKEY);}catch(e){}log('v16 スマホ登録実験でも再生命令が届きませんでした');}
  }
}catch(e){}},1000);
}catch(e){}
})();


(function(){
try{
var L=window.__narraEmeLog=window.__narraEmeLog||[];
var T0=(window.performance&&performance.now)?performance.now():0;
function now(){return (window.performance&&performance.now)?performance.now():0;}
function ts(){return 't=+'+Math.round(now()-T0)+'ms ';}
function log(s){try{if(L.length<650)L.push(ts()+s);}catch(e){}}
var FLAGKEY='narraStage3Smartphone';
var METAKEY='narraSpotifyMetadata';
var stage3=false;try{stage3=sessionStorage.getItem(FLAGKEY)==='1';}catch(e){}
function capturedMeta(){try{var s=localStorage.getItem(METAKEY);return s?JSON.parse(s):null;}catch(e){return null;}}
var cap0=capturedMeta();
log('v17記録開始 スマホ登録実験='+(stage3?'有効':'無効')+' metadata記録='+(cap0?('有 keys=['+Object.keys(cap0).join(',')+']'):'無'));
function bg22(){try{return !!(window.__narraBridgeActiveV22&&window.__narraBridgeActiveV22());}catch(e){return false;}}
var OF=window.fetch;
if(OF){window.fetch=function(input,init){
  var url='';var method='GET';var body=null;
  try{
    if(typeof input==='string'){url=input;}else if(input&&input.url){url=input.url;}
    method=((init&&init.method)||(input&&input.method)||'GET').toUpperCase();
    if(init&&typeof init.body==='string'){body=init.body;}
  }catch(e){}
  var isDev=(method==='POST'&&url.indexOf('/track-playback/v1/devices')>=0&&url.indexOf('/state')<0);
  var isCmd=(method==='POST'&&url.indexOf('/player/command/')>=0);
  function withBody(fn){if(body!=null){fn(body);}else if(input&&input.clone){input.clone().text().then(fn).catch(function(){});}}
  if(isDev){withBody(function(t){try{
    var j=JSON.parse(t);var md=j&&j.device&&j.device.metadata;
    if(md&&Object.keys(md).length){
      try{localStorage.setItem(METAKEY,JSON.stringify(md));}catch(e){}
      log('v17 metadataを記録 keys=['+Object.keys(md).join(',')+'] product_id='+(md.product_id!==undefined?'有':'無'));
    }
  }catch(e){}});}
  var args=arguments;
  if(stage3&&!bg22()&&body!=null&&isDev){
    try{
      var j=JSON.parse(body);
      if(j&&j.device){
        var cap=capturedMeta();
        if(cap&&cap.product_id!==undefined){
          if(!j.device.metadata)j.device.metadata={};
          j.device.metadata.product_id=cap.product_id;
          var ni={};for(var k in (init||{}))ni[k]=init[k];ni.body=JSON.stringify(j);args=[input,ni];
          log('v17 登録にmetadata product_idを補完しました');
        }else{
          log('v17 metadata記録がないため補完できません（先にモバイル表示で一度再生してください）');
        }
      }
    }catch(e){}
  }
  if(stage3&&!bg22()&&body!=null&&isCmd){
    try{
      var cj=JSON.parse(body);
      if(cj&&cj.command&&cj.command.options&&('license' in cj.command.options)&&cj.command.options.license!=='mft'){
        log('v17 命令のlicenseを書き換え '+(cj.command.options.license||'(空)')+'→mft');
        cj.command.options.license='mft';
        var ni2={};for(var k2 in (init||{}))ni2[k2]=init[k2];ni2.body=JSON.stringify(cj);args=[input,ni2];
      }
    }catch(e){}
  }
  var p=OF.apply(this,args);
  try{
    if(isDev&&stage3&&p&&p.then){p.then(function(r){try{
      if(r&&!r.ok){
        try{sessionStorage.removeItem(FLAGKEY);}catch(e){}
        log('v17 登録拒否のため実験を終了しました。再読み込みすると通常の表示に戻ります');
      }
    }catch(e){}}).catch(function(){});}
  }catch(e){}
  return p;
};}
}catch(e){}
})();"""
        internal val SPOTIFY_EME_JS: String = listOf(EME_PART1, EME_PART2, EME_PART3).joinToString("\n")

        internal const val DESKTOP_JS = """
(function(){
try{ window.__narraDesktopMode=true; }catch(e){}
function def(o,k,g){ try{ Object.defineProperty(o,k,{get:g,configurable:true}); }catch(e){} }
try{
  var NP = window.Navigator && Navigator.prototype;
  if(NP){
    def(NP,'platform',function(){ return 'Win32'; });
    def(NP,'maxTouchPoints',function(){ return 0; });
    var brands=[{brand:'Chromium',version:'@@MAJOR@@'},{brand:'Google Chrome',version:'@@MAJOR@@'},{brand:'Not_A Brand',version:'24'}];
    var fullList=[{brand:'Chromium',version:'@@FULL@@'},{brand:'Google Chrome',version:'@@FULL@@'},{brand:'Not_A Brand',version:'24.0.0.0'}];
    var uad={brands:brands,mobile:false,platform:'Windows',
      getHighEntropyValues:function(h){ return Promise.resolve({brands:brands,mobile:false,platform:'Windows',platformVersion:'15.0.0',architecture:'x86',bitness:'64',model:'',uaFullVersion:'@@FULL@@',fullVersionList:fullList,wow64:false}); },
      toJSON:function(){ return {brands:brands,mobile:false,platform:'Windows'}; }};
    def(NP,'userAgentData',function(){ return uad; });
  }
}catch(e){}
try{
  function fix(){
    var ms=document.querySelectorAll('meta[name=viewport]');
    if(!ms.length){ if(!document.head) return; var n=document.createElement('meta'); n.setAttribute('name','viewport'); document.head.appendChild(n); ms=[n]; }
    var vw=(window.__narraVpW?window.__narraVpW():(window.__narraViewportWidth||1280));
    var W='width='+vw+(window.__narraViewportLock?',user-scalable=no':''); for(var i=0;i<ms.length;i++){ if(ms[i].getAttribute('content')!==W) ms[i].setAttribute('content',W); }
  }
  // 入れ直して、WebView に表示幅をもう一度読ませる
  function reapply(){
    fix();
    var m=document.querySelector('meta[name=viewport]');
    if(m && m.parentNode){ var p=m.parentNode, s=m.nextSibling; p.removeChild(m); p.insertBefore(m,s); }
  }
  var mo=new MutationObserver(fix);
  mo.observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:['content']});
  document.addEventListener('DOMContentLoaded',reapply);
  // 読み込み後は head だけを見続ける(GitHub のように、移動時に head を書き換えるサイトで元に戻らないように)
  window.addEventListener('load',function(){ reapply(); setTimeout(function(){
    if(!document.head) return;
    mo.disconnect(); fix();
    mo.observe(document.head,{childList:true,subtree:true,attributes:true,attributeFilter:['content']});
  },3000); });
  window.addEventListener('orientationchange',function(){ setTimeout(fix,200); setTimeout(fix,800); });
  window.addEventListener('resize',function(){ fix(); });
}catch(e){}
})();
"""
        private const val DEAMP_JS = "(function(){try{var h=document.documentElement;" +
            "if(h&&(h.hasAttribute('amp')||h.hasAttribute('\\u26a1'))){var c=document.querySelector('link[rel=\"canonical\"]');" +
            "if(c&&c.href&&c.href!==location.href&&!/^https?:\\/\\/(www\\.)?google\\./.test(location.href)){location.replace(c.href);}}}catch(e){}})();"
    }
}


// ---- Android メディアコントロール用 ----
private const val MEDIA_CHANNEL = "narra_media"
private const val MEDIA_NOTIF_ID = 9102
private const val MEDIA_ACTION = "com.narra.browser.MEDIA_ACTION"
@Volatile private var mediaActionHandler: ((String) -> Unit)? = null
// Android Auto 用セッション。車側が接続した時に AutoMediaBrowserService が入れ、
// updateMediaControls が題名・再生状態をここにも流す

// メディアセッションはアプリ全体で1つだけ(Narra.TV と同じ形)。通知・Android Auto の
// メディアカード・車載画面の再生が同じものを使う。2つあると車側のカードに再生情報が出ない
private var sharedSession: android.media.session.MediaSession? = null

internal fun narraSession(context: android.content.Context): android.media.session.MediaSession {
    sharedSession?.let { return it }
    val app = context.applicationContext
    val ms = android.media.session.MediaSession(app, "NarraBrowser")
    ms.setCallback(object : android.media.session.MediaSession.Callback() {
        override fun onPlay() { routeMediaAction(app, "play") }
        override fun onPause() { routeMediaAction(app, "pause") }
        override fun onSkipToNext() { routeMediaAction(app, "next") }
        override fun onSkipToPrevious() { routeMediaAction(app, "prev") }
        override fun onSeekTo(pos: Long) { routeMediaAction(app, "seek:" + (pos / 1000.0)) }
        override fun onPlayFromMediaId(mediaId: String?, extras: android.os.Bundle?) { routeMediaAction(app, "play") }
    })
    ms.setSessionActivity(
        android.app.PendingIntent.getActivity(
            app, 0, Intent(app, MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    )
    sharedSession = ms
    BtAutoPlay.start(app, ms)
    return ms
}

private fun routeMediaAction(app: android.content.Context, action: String) {
    val handler = (if (carOwnsMedia) carMediaHandler else null) ?: mediaActionHandler
    android.util.Log.i("NarraMedia", "received=$action carScreen=$carOwnsMedia handler=${handler != null}")
    if (handler != null) {
        handler(action)
    } else {
        // ブラウザがまだ起きていない時は前面に出してから再生を受け付ける
        try {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }
}

// 車載画面の WebView が再生している間は、車のメディアカードと操作ボタンを車載側が受け持つ
@Volatile private var carMediaHandler: ((String) -> Unit)? = null
@Volatile private var carOwnsMedia = false

/** 再生中の表示を車載画面が受け持っているか */
internal fun carOwnsPlayback(): Boolean = carOwnsMedia

internal fun setCarMediaHandler(handler: ((String) -> Unit)?) {
    carMediaHandler = handler
    if (handler == null && carOwnsMedia) {
        carOwnsMedia = false
        sharedSession?.setPlaybackState(carPlaybackState(false, 0L))
    }
}

/** 車載画面の再生状態を、車のメディアカードへ送る */
internal fun reportCarMedia(context: android.content.Context, playing: Boolean, title: String, artist: String, positionMs: Long, durationMs: Long) {
    if (playing) carOwnsMedia = true
    if (!carOwnsMedia) return
    val session = narraSession(context)
    val name = title.ifBlank { "Narra.Browser" }
    val old = session.controller.metadata
    if (old?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) != name ||
        old?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) != durationMs
    ) {
        session.setMetadata(
            android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, name)
                .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, durationMs)
                .build()
        )
    }
    session.setPlaybackState(carPlaybackState(playing, positionMs))
    session.isActive = true
}

private fun carPlaybackState(playing: Boolean, positionMs: Long): android.media.session.PlaybackState {
    val s = android.media.session.PlaybackState.Builder()
    s.setState(
        if (playing) android.media.session.PlaybackState.STATE_PLAYING else android.media.session.PlaybackState.STATE_PAUSED,
        positionMs.coerceAtLeast(0L), if (playing) 1f else 0f
    )
    s.setActions(
        android.media.session.PlaybackState.ACTION_PLAY or
            android.media.session.PlaybackState.ACTION_PAUSE or
            android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or
            android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            android.media.session.PlaybackState.ACTION_SEEK_TO
    )
    return s.build()
}

/** 車のメディアボタンに対応する、車載ページ用の JavaScript */
internal fun carMediaJs(action: String): String {
    val media = "var a=[].slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[]);" +
        "var m=window.__narraCarEl||a[0];"
    val button = "var b=document.querySelector('[data-testid=control-button-playpause]');"
    return when {
        action == "play" -> "(function(){" + button +
            "if(b){if(/play|再生/i.test(b.getAttribute('aria-label')||''))b.click();return}" + media + "if(m)m.play()})()"
        action == "pause" -> "(function(){" + button +
            "if(b){if(/pause|一時停止/i.test(b.getAttribute('aria-label')||''))b.click();return}" + media + "if(m)m.pause()})()"
        action.startsWith("seek:") -> "(function(){" + media + "if(m)m.currentTime=" + action.removePrefix("seek:") + "})()"
        action == "next" -> MEDIA_NEXT_JS
        action == "prev" -> MEDIA_PREV_JS
        else -> "void 0"
    }
}

/** 車載画面で音が出始めた時に、スマホ側の再生を止める */
internal fun pausePhoneMedia() { mediaActionHandler?.invoke("pauseLocal") }

class MediaActionReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: Intent) {
        val action = intent.getStringExtra("action") ?: return
        mediaActionHandler?.invoke(action)
    }
}

private const val MEDIA_REPORT_JS =
    "(function(){if(window.__narraMediaCtl)return;window.__narraMediaCtl=1;" +
    "function pick(){var els=Array.prototype.slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[]);" +
    "els=els.filter(function(m){return m.readyState>0||!m.paused});" +
    "els.sort(function(a,b){var pa=a.paused?0:1,pb=b.paused?0:1;if(pa!==pb)return pb-pa;" +
    "return (b.videoWidth||0)*(b.videoHeight||0)-(a.videoWidth||0)*(a.videoHeight||0)});return els[0]}" +
    "function r(){var m=pick();if(!m||!window.NarraMedia)return;window.__narraMediaEl=m;" +
    "var md=(navigator.mediaSession&&navigator.mediaSession.metadata)||null;" +
    "var v=m.videoWidth>0&&!m.muted&&location.host!=='open.spotify.com';" +
    // YouTube Music の「曲」(静止画つきの音源)は音声扱い。ミュージックビデオなどは映像
    "if(v&&location.host==='music.youtube.com'){try{var d=document.getElementById('movie_player').getPlayerResponse().videoDetails;" +
    "if(d.musicVideoType==='MUSIC_VIDEO_TYPE_ATV')v=false}catch(e){}}" +
    "NarraMedia.state(!m.paused&&!m.ended,v,(md&&md.title)||document.title||'',(md&&md.artist)||''," +
    "Math.round((m.currentTime||0)*1000),isFinite(m.duration)?Math.round(m.duration*1000):0)}" +
    "document.addEventListener('play',r,true);document.addEventListener('pause',r,true);" +
    "document.addEventListener('ended',r,true);setInterval(r,2000);r()})()"

private const val MEDIA_NEXT_JS =
    "(function(){var s=['[data-testid=\"control-button-skip-forward\"]','.ytp-next-button'," +
    "'[aria-label*=\"次\" i]','button[data-testid*=\"skip-forward\"]','[aria-label*=\"次の\"]','[aria-label*=\"Next\" i]','[title*=\"Next\" i]'];" +
    "for(var i=0;i<s.length;i++){var e=document.querySelector(s[i]);if(e){e.click();return}}})()"

private const val MEDIA_PREV_JS =
    "(function(){var s=['[data-testid=\"control-button-skip-back\"]','.ytp-prev-button'," +
    "'[aria-label*=\"前\" i]','button[data-testid*=\"skip-back\"]','[aria-label*=\"前の\"]','[aria-label*=\"Previous\" i]','[title*=\"Previous\" i]'];" +
    "for(var i=0;i<s.length;i++){var e=document.querySelector(s[i]);if(e){e.click();return}}})()"


class PlaybackService : android.app.Service() {
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_DETACH)
        super.onDestroy()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm?.createNotificationChannel(
            android.app.NotificationChannel(MEDIA_CHANNEL, "再生中", android.app.NotificationManager.IMPORTANCE_LOW)
        )
        // すでに出ている再生の通知があれば、それをそのまま使う
        val n = nm?.activeNotifications?.firstOrNull { it.id == MEDIA_NOTIF_ID }?.notification
            ?: android.app.Notification.Builder(this, MEDIA_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_headset)
                .setContentTitle("Narra Browser 再生中").setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(
                    android.app.PendingIntent.getActivity(
                        this, 0, Intent(this, MainActivity::class.java),
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .setStyle(android.app.Notification.MediaStyle().setMediaSession(narraSession(this).sessionToken))
                .build()
        if (android.os.Build.VERSION.SDK_INT >= 29)
            startForeground(MEDIA_NOTIF_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(MEDIA_NOTIF_ID, n)
        return START_STICKY
    }
}

// ---- Android Auto (メディア) ----
// 車載画面に Narra Browser をメディアアプリとして出す入口。
// 車側のメディア一覧では今再生中の音声の題名表示と再生/一時停止/曲送りを受け持つ。
// 車載画面へのブラウザ表示(停車中のみ・テストモード対応)は CarBrowserService が受け持つ。
class AutoMediaBrowserService : android.service.media.MediaBrowserService() {
    override fun onCreate() {
        super.onCreate()
        val ms = narraSession(this)
        ms.isActive = true
        sessionToken = ms.sessionToken
        android.util.Log.i("NarraMedia", "media service created")
    }

    override fun onGetRoot(
        clientPackageName: String, clientUid: Int, rootHints: android.os.Bundle?
    ): BrowserRoot {
        android.util.Log.i("NarraMedia", "media browser connected: $clientPackageName")
        return BrowserRoot("root", null)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<android.media.browse.MediaBrowser.MediaItem>>
    ) {
        val testMode = getSharedPreferences("narra", android.content.Context.MODE_PRIVATE)
            .getBoolean("android_auto_test", false)
        val desc = android.media.MediaDescription.Builder()
            .setMediaId("current")
            .setTitle("現在の再生")
            .setSubtitle(
                if (testMode) "テストモード ON（停車扱い）"
                else "スマホ側で再生中の音声を操作します"
            )
            .build()
        result.sendResult(
            mutableListOf(
                android.media.browse.MediaBrowser.MediaItem(
                    desc, android.media.browse.MediaBrowser.MediaItem.FLAG_PLAYABLE
                )
            )
        )
    }
}
