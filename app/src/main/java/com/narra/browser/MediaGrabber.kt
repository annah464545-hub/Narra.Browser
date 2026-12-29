package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.activity.ComponentActivity
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.widget.Toast
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** ページ内の動画・音声を見つけて保存する。YouTube は YtGrabber が担当。Spotify と、暗号化(DRM など)された配信は対象外 */
object MediaGrabber {
    private val EXT = Regex("\\.(mp4|m4v|webm|mov|mp3|m4a|aac|ogg|opus|wav|flac|m3u8)$", RegexOption.IGNORE_CASE)
    private val EXCLUDED = listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com", "spotify.com", "scdn.co", "spotifycdn.com")

    @Volatile private var busy = false
    @Volatile private var cancelled = false

    private fun excluded(host: String?): Boolean {
        val h = host ?: return false
        return EXCLUDED.any { h == it || h.endsWith(".$it") }
    }

    fun sniff(found: MutableMap<String, String>, request: WebResourceRequest) {
        val u = request.url
        if (u.scheme != "http" && u.scheme != "https") return
        if (excluded(u.host) || !EXT.containsMatchIn(u.path ?: "")) return
        synchronized(found) {
            if (found.size < 50) found[u.toString()] = request.requestHeaders["Referer"] ?: ""
        }
    }

    fun blockedByMetered(ctx: Context): Boolean {
        if (Prefs.downloadOnMobile) return false
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        if (!cm.isActiveNetworkMetered) return false
        // 設定で許可したときは、テザリングなど従量制の Wi-Fi も通常の Wi-Fi と同じに扱う
        val wifi = cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        return !(Prefs.meteredWifiOk && wifi)
    }

    /** 使える接続になるまで待つ(別スレッドで呼ぶ)。待った場合は true */
    fun await(ctx: Context, stop: () -> Boolean, onWait: () -> Unit): Boolean {
        var waited = false
        while (blockedByMetered(ctx)) {
            if (stop()) throw IOException("中止しました")
            if (!waited) onWait()
            waited = true
            Thread.sleep(3000)
        }
        return waited
    }

    @Volatile private var onWaiting: () -> Unit = {}

    fun cancel() { cancelled = true }

    private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    /** 通信の検出結果に、ページ内の video / audio 要素の URL を足して一覧を出す */
    fun show(act: ComponentActivity, tab: BrowserTab, direct: (String, String?, String) -> Unit) {
        if (YoutubeAds.isYoutubeHost(tab.pageHost)) {
            val page = tab.webView?.url ?: tab.url
            val id = YtNative.idFromUrl(page)
                ?: Regex("/shorts/([A-Za-z0-9_-]{11})").find(page)?.groupValues?.get(1)
            if (id != null) YtGrabber.show(act, id) else toast(act, "動画のページを開いてから、もう一度選んでください")
            return
        }
        if (excluded(tab.pageHost)) { toast(act, "このサイトは保存の対象外です"); return }
        val wv = tab.webView ?: return
        val js = "(function(){return Array.from(document.querySelectorAll('video,audio,video source,audio source'))" +
            ".map(function(e){var a=e.closest('audio')?'audio/mpeg':'video/mp4';return [e.currentSrc||e.src||'',a]})})()"
        wv.evaluateJavascript(js) { r ->
            if (act.isFinishing) return@evaluateJavascript
            val list = LinkedHashMap<String, String?>()
            synchronized(tab.media) { for (u in tab.media.keys) list[u] = null }
            runCatching {
                val a = JSONArray(r)
                for (i in 0 until a.length()) {
                    val u = a.getJSONArray(i).getString(0)
                    if (u.startsWith("http") && !excluded(URL(u).host)) list[u] = a.getJSONArray(i).getString(1)
                }
            }
            val urls = list.keys.toList()
            val b = AlertDialog.Builder(act).setNegativeButton("閉じる", null)
            if (busy) b.setNeutralButton("保存を中止") { _, _ -> cancelled = true }
            if (urls.isEmpty()) {
                b.setTitle("動画・音声を保存").setMessage("見つかりませんでした。再生を始めてから、もう一度開いてください。")
            } else {
                val labels = urls.map { u ->
                    val x = URL(u)
                    val kind = if (x.path.endsWith(".m3u8", true)) "[HLS] " else ""
                    kind + x.path.substringAfterLast('/').take(50) + "\n" + x.host
                }.toTypedArray()
                b.setTitle("保存する動画・音声").setItems(labels) { _, i ->
                    val u = urls[i]
                    val referer = tab.media[u]?.ifEmpty { null } ?: wv.url ?: tab.url
                    val ua = wv.settings.userAgentString
                    val file = URL(u).path.substringAfterLast('/')
                    if (URL(u).path.endsWith(".m3u8", true)) {
                        // 拡張子は中身で決まるので、ここでは名前だけを受け取る
                        SaveTarget.ask(act, wv.title ?: "media", "ts/mp4") { name, tree ->
                            startHls(act, u, referer, ua, name.substringBeforeLast('.'), tree)
                        }
                    } else {
                        val ext = if (EXT.containsMatchIn(file)) file.substringAfterLast('.').lowercase()
                            else if (list[u] == "audio/mpeg") "mp3" else "mp4"
                        SaveTarget.ask(act, file.substringBeforeLast('.').ifBlank { wv.title ?: "media" }, ext) { name, tree ->
                            if (tree == null) direct(u, list[u], name) else startFile(act, u, referer, ua, name, tree)
                        }
                    }
                }
            }
            b.show()
        }
    }

    private class Playlist(val init: String?, val segments: List<String>)

    /** 別のフォルダへ、通常のファイルを保存する */
    private fun startFile(act: Activity, url: String, referer: String, ua: String, name: String, tree: Uri) {
        job(act, name) { ctx, notice ->
            SaveTarget.write(ctx, tree, name, "application/octet-stream") { o ->
                val buf = ByteArray(65536)
                var done = 0L
                var next = 0L
                var total = -1L
                var fails = 0
                while (true) {
                    try {
                        // 中断した場合は、続きの位置から取り直す
                        val c = open(ctx, url, referer, ua, done)
                        if (done > 0 && c.responseCode != 206) throw IllegalStateException("途中から再開できない配信元です")
                        if (total < 0 && c.contentLengthLong >= 0) total = done + c.contentLengthLong
                        c.inputStream.use { input ->
                            while (true) {
                                if (cancelled) throw IOException("中止しました")
                                if (blockedByMetered(ctx)) throw IOException("接続が切り替わりました")
                                val n = input.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                done += n
                                fails = 0
                                if (done >= next) { notice("${done / 1048576} MB"); next += 2097152 }
                            }
                        }
                        if (total > done) throw IOException("途中で切れました")
                        break
                    } catch (e: IOException) {
                        if (cancelled) throw e
                        if (blockedByMetered(ctx)) continue
                        if (++fails >= 3) throw e
                        Thread.sleep(1000L * fails)
                    }
                }
            }
            "保存しました"
        }
    }

    private fun job(act: Activity, title: String, work: (Context, (String) -> Unit) -> String) {
        if (busy) { toast(act, "保存は1件ずつ行います"); return }
        busy = true
        cancelled = false
        DownloadService.begin(act.applicationContext)
        val ctx = act.applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("media_dl", "ダウンロード", NotificationManager.IMPORTANCE_LOW))
        fun notice(text: String, done: Boolean) {
            nm.notify(7301, Notification.Builder(ctx, "media_dl")
                .setSmallIcon(if (done) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_sys_download)
                .setContentTitle(title).setContentText(text).setOngoing(!done).setOnlyAlertOnce(true).build())
        }
        onWaiting = { notice("Wi-Fi 接続待ち", false) }
        toast(act, if (blockedByMetered(act)) "Wi-Fi 接続後に保存します。画面を閉じても続けます" else "保存を開始しました。終わるまで画面を閉じても続けます")
        Thread {
            val result = try {
                work(ctx) { notice(it, false) }
            } catch (e: Exception) {
                "保存できませんでした: " + (e.message ?: e.javaClass.simpleName)
            }
            notice(result, true)
            busy = false
            DownloadService.end()
            act.runOnUiThread { toast(ctx, result) }
        }.start()
    }

    private fun startHls(act: Activity, url: String, referer: String, ua: String, base: String, tree: Uri?) {
        job(act, base) { ctx, notice ->
                var mediaUrl = url
                var audioUrl: String? = null
                val (text, finalUrl) = fetchText(ctx, url, referer, ua)
                val lines = text.lines().map { it.trim() }
                // マスター再生リストなら、最も高画質のものと、それに対応する別音声を選ぶ
                val variants = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }
                if (variants.isNotEmpty()) {
                    val best = variants.maxByOrNull { Regex("[:,]BANDWIDTH=(\\d+)").find(lines[it])?.groupValues?.get(1)?.toLong() ?: 0L }!!
                    mediaUrl = abs(finalUrl, lines.drop(best + 1).first { it.isNotEmpty() && !it.startsWith("#") })
                    val group = attr(lines[best], "AUDIO")
                    if (group != null) {
                        val audios = lines.filter { it.startsWith("#EXT-X-MEDIA:") && it.contains("TYPE=AUDIO") && attr(it, "GROUP-ID") == group }
                        val a = audios.firstOrNull { it.contains("DEFAULT=YES") } ?: audios.firstOrNull()
                        audioUrl = a?.let { attr(it, "URI") }?.let { abs(finalUrl, it) }
                    }
                }
                // 両方を先に確認してから、保存を始める
                val video = parse(ctx, mediaUrl, referer, ua)
                val audio = audioUrl?.let { parse(ctx, it, referer, ua) }
                if (audio == null) {
                    save(ctx, video, base, tree, false, referer, ua) { notice(it) }
                    "保存しました"
                } else merge(ctx, video, audio, base, tree, referer, ua, notice)
        }
    }

    /** 映像と音声を一時ファイルに取り、1本の mp4 にまとめて保存する */
    private fun merge(ctx: Context, video: Playlist, audio: Playlist, base: String, tree: Uri?,
                      referer: String, ua: String, notice: (String) -> Unit): String {
        val temps = ArrayList<File>()
        fun temp() = File.createTempFile("hls_", ".part", ctx.cacheDir).also { temps.add(it) }
        try {
            val v = temp()
            v.outputStream().use { o -> fetchAll(ctx, video, referer, ua, o) { notice("映像 $it") } }
            val a = temp()
            a.outputStream().use { o -> fetchAll(ctx, audio, referer, ua, o) { notice("音声 $it") } }
            notice("結合中")
            val out = temp()
            try {
                if (AudioToAac.needed(a)) {
                    notice("音声を変換中")
                    val aac = temp()
                    AudioToAac.convert(a, aac) { cancelled }
                    notice("結合中")
                    // 変換後の音声は 0 秒から始まるので、映像も 0 秒にそろえる
                    YtGrabber.mux(listOf(v, aac), out, { cancelled }, true)
                } else YtGrabber.mux(listOf(v, a), out, { cancelled })
            } catch (e: Exception) {
                if (cancelled) throw e
                // 結合できない形式のときは、取得したものを捨てずに別々に保存する
                for ((file, p, audioOnly) in listOf(Triple(v, video, false), Triple(a, audio, true))) {
                    val (ext, mime) = format(p, audioOnly)
                    val name = base + (if (audioOnly) "_音声." else ".") + ext
                    SaveTarget.write(ctx, tree, name, mime) { o -> file.inputStream().use { it.copyTo(o) } }
                }
                return "結合できず、映像と音声を別々に保存しました: " + (e.message ?: e.javaClass.simpleName)
            }
            SaveTarget.write(ctx, tree, "$base.mp4", "video/mp4") { o -> out.inputStream().use { it.copyTo(o) } }
            return "保存しました"
        } finally {
            temps.forEach { it.delete() }
        }
    }

    private fun attr(line: String, name: String): String? =
        Regex("[:,]$name=\"([^\"]*)\"").find(line)?.groupValues?.get(1)

    private fun abs(base: String, ref: String) = URL(URL(base), ref).toString()

    private fun open(ctx: Context, url: String, referer: String, ua: String, from: Long = 0): HttpURLConnection {
        if (cancelled) throw IOException("中止しました")
        await(ctx, { cancelled }) { onWaiting() }
        if (excluded(URL(url).host)) throw IOException("対象外の配信元です")
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Referer", referer)
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
        if (c.responseCode !in 200..299) { val code = c.responseCode; c.disconnect(); throw IOException("HTTP $code") }
        return c
    }

    private fun fetchText(ctx: Context, url: String, referer: String, ua: String): Pair<String, String> {
        val c = open(ctx, url, referer, ua)
        val text = c.inputStream.bufferedReader().use { it.readText() }
        return text to c.url.toString()
    }

    private fun parse(ctx: Context, url: String, referer: String, ua: String): Playlist {
        val (text, finalUrl) = fetchText(ctx, url, referer, ua)
        val lines = text.lines().map { it.trim() }
        if (!text.startsWith("#EXTM3U")) throw IOException("再生リストを読めません")
        if (lines.any { it.startsWith("#EXT-X-KEY") && !it.contains("METHOD=NONE") }) throw IOException("暗号化された配信は保存できません")
        if (lines.any { it.startsWith("#EXT-X-BYTERANGE") }) throw IOException("この形式の HLS には未対応です")
        if ("#EXT-X-ENDLIST" !in lines) throw IOException("ライブ配信は保存できません")
        val inits = lines.filter { it.startsWith("#EXT-X-MAP") }.distinct()
        if (inits.size > 1) throw IOException("この形式の HLS には未対応です")
        val init = inits.firstOrNull()?.let { attr(it, "URI") }?.let { abs(finalUrl, it) }
        val segments = lines.filter { it.isNotEmpty() && !it.startsWith("#") }.map { abs(finalUrl, it) }
        if (segments.isEmpty()) throw IOException("データがありません")
        return Playlist(init, segments)
    }

    private fun save(ctx: Context, p: Playlist, name: String, tree: Uri?, audioOnly: Boolean, referer: String, ua: String, progress: (String) -> Unit) {
        val (ext, mime) = format(p, audioOnly)
        SaveTarget.write(ctx, tree, "$name.$ext", mime) { o -> fetchAll(ctx, p, referer, ua, o, progress) }
    }

    private fun format(p: Playlist, audioOnly: Boolean): Pair<String, String> {
        val first = URL(p.segments[0]).path.lowercase()
        return when {
            p.init != null -> if (audioOnly) "m4a" to "audio/mp4" else "mp4" to "video/mp4"
            first.endsWith(".aac") -> "aac" to "audio/aac"
            first.endsWith(".mp3") -> "mp3" to "audio/mpeg"
            else -> "ts" to "video/mp2t"
        }
    }

    private fun fetchAll(ctx: Context, p: Playlist, referer: String, ua: String, o: OutputStream, progress: (String) -> Unit) {
        val all = listOfNotNull(p.init) + p.segments
        var shown = -1
        all.forEachIndexed { i, u ->
            o.write(fetchBytes(ctx, u, referer, ua))
            val pct = (i + 1) * 100 / all.size
            if (pct >= shown + 5) { shown = pct; progress("$pct%") }
        }
    }

    /** 1区切りを丸ごと受け取る(失敗したら3回まで試す) */
    private fun fetchBytes(ctx: Context, url: String, referer: String, ua: String): ByteArray {
        var tries = 0
        while (true) {
            try {
                return open(ctx, url, referer, ua).inputStream.use { it.readBytes() }
            } catch (e: IOException) {
                if (cancelled) throw e
                if (blockedByMetered(ctx)) continue
                if (++tries >= 3) throw e
                Thread.sleep(1000L * tries)
            }
        }
    }
}
